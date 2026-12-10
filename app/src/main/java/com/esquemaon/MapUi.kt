package com.esquemaon

import android.Manifest
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.Icons
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.core.Geo
import com.esquemaon.core.Group
import com.esquemaon.core.NearPlace
import com.esquemaon.core.Spot
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Blocos do mapa da cidade (OpenStreetMap), guardados na memória. Sem foto de ninguém aqui. */
internal object Tiles {
    private val cache = object : android.util.LruCache<String, ImageBitmap>(160) {}
    private val busy = HashSet<String>()
    private val failed = HashMap<String, Long>()
    private val io = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())
    var rev by mutableIntStateOf(0)

    fun get(z: Int, x: Int, y: Int): ImageBitmap? {
        val k = "$z/$x/$y"
        cache.get(k)?.let { return it }
        synchronized(busy) {
            if ((failed[k] ?: 0L) > System.currentTimeMillis() - 30_000) return null
            if (!busy.add(k)) return null
        }
        io.execute {
            var ok = false
            try {
                val c = URL("https://tile.openstreetmap.org/$k.png").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("User-Agent", "EsquemaOn/0.7 (github.com/leonardocorreiafotografo-dotcom/esquemaon)")
                if (c.responseCode == 200) {
                    val bmp = BitmapFactory.decodeStream(c.inputStream)
                    if (bmp != null) { cache.put(k, bmp.asImageBitmap()); ok = true }
                }
                c.disconnect()
            } catch (_: Exception) { }
            synchronized(busy) { busy.remove(k); if (!ok) failed[k] = System.currentTimeMillis() }
            if (ok) main.post { rev++ }
        }
        return null
    }
}

internal const val W0 = 20.0   // zoom de referência do centro do mapa

internal val darkMap = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -0.8f, 0f, 0f, 0f, 235f,
    0f, -0.8f, 0f, 0f, 235f,
    0f, 0f, -0.8f, 0f, 240f,
    0f, 0f, 0f, 1f, 0f,
)))

@Composable
fun MapScreen() {
    val ctx = LocalContext.current
    Session.tick.let { }
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    var zoom by remember { mutableStateOf(13.0) }
    var cxw by remember { mutableStateOf(Geo.worldX(-48.5480, W0)) }
    var cyw by remember { mutableStateOf(Geo.worldY(-27.5954, W0)) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var list by remember { mutableStateOf(false) }
    var centered by remember { mutableStateOf(false) }

    fun center(lat: Double, lng: Double, z: Double? = null) {
        cxw = Geo.worldX(lng, W0); cyw = Geo.worldY(lat, W0); if (z != null) zoom = z
    }

    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { Places.refresh(ctx) }
    LaunchedEffect(Unit) {
        if (Places.hasPerm(ctx)) Places.refresh(ctx) else { perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
        while (true) { kotlinx.coroutines.delay(30_000); Places.refresh(ctx) }
    }
    LaunchedEffect(Places.loc) {
        val l = Places.loc
        if (l != null && !centered) { center(l.first, l.second, 14.0); centered = true }
    }

    val places = Places.view
    val pulse by rememberInfiniteTransition(label = "hot").animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "pulse")
    val dest = Places.dest
    // deriva lenta dos pontinhos (nunca a posição exata de ninguém) e, abaixo, quem saiu de um lugar há pouco
    val phase by rememberInfiniteTransition(label = "drift").animateFloat(0f, 1f, infiniteRepeatable(tween(24_000, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart), label = "ph")
    val prevIn = remember { HashMap<String, Int>() }
    var leaveAt by remember { mutableStateOf<Map<String, Pair<Int, Long>>>(emptyMap()) }
    LaunchedEffect(places) {
        val now = System.currentTimeMillis()
        val m = leaveAt.filter { now - it.value.second < 6000 }.toMutableMap()
        for (pl in places) { val before = prevIn[pl.id]; if (before != null && pl.inside < before) m[pl.id] = (before - pl.inside) to now; prevIn[pl.id] = pl.inside }
        leaveAt = m
    }
    var pin by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var newSpot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val hot = Places.loc?.let { Geo.hot(places, it.first, it.second) } ?: Geo.hot(places, -27.5954, -48.5480, 1e6)
    val sc = 2.0.pow(zoom - W0) * density

    fun spots(): List<Spot> = places.map {
        Spot(it, size.width / 2.0 + (Geo.worldX(it.lng, W0) - cxw) * sc, size.height / 2.0 + (Geo.worldY(it.lat, W0) - cyw) * sc)
    }
    fun groups(): List<Group> = Geo.group(spots(), 14.0 * density)

    fun openRoute(p: NearPlace) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Geo.routeUri(p.lat, p.lng)))) }
        catch (_: Exception) { Toast.makeText(ctx, "Nenhum app de mapas encontrado.", Toast.LENGTH_LONG).show() }
    }

    Column(Modifier.fillMaxSize().background(Eo.Bg)) {
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (!list) {
            Canvas(
                Modifier.fillMaxSize()
                    .onSizeChanged { size = it }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, g, _ ->
                            val s = 2.0.pow(zoom - W0) * density
                            cxw -= pan.x / s; cyw -= pan.y / s
                            zoom = (zoom + ln(g.toDouble()) / ln(2.0)).coerceIn(3.0, 19.0)
                        }
                    }
                    .pointerInput(places, zoom, cxw, cyw, size) {
                        detectTapGestures { off ->
                            val best = groups().minByOrNull { (it.x - off.x) * (it.x - off.x) + (it.y - off.y) * (it.y - off.y) }
                            val d = best?.let { Math.hypot(it.x - off.x, it.y - off.y) } ?: 1e9
                            if (best != null && d < 48.0 * density) { selected = best.members.map { it.id }.toSet(); pin = null }
                            else {
                                // toque num ponto vazio: marca o ponto para dizer que está indo
                                selected = emptySet()
                                val s2 = 2.0.pow(zoom - W0) * density
                                pin = Geo.latAt(cyw + (off.y - size.height / 2.0) / s2, W0) to Geo.lngAt(cxw + (off.x - size.width / 2.0) / s2, W0)
                            }
                        }
                    },
            ) {
                Tiles.rev.let { }
                val z = floor(zoom).toInt().coerceIn(2, 18)
                val tileScale = 2.0.pow(zoom - z) * density
                val tilePx = 256.0 * tileScale
                val ctx0 = cxw / (256.0 * 2.0.pow(W0 - z)); val cty0 = cyw / (256.0 * 2.0.pow(W0 - z))
                val halfW = size.width / 2.0 / tilePx; val halfH = size.height / 2.0 / tilePx
                val max = (1 shl z) - 1
                for (tx in floor(ctx0 - halfW).toInt()..floor(ctx0 + halfW).toInt()) {
                    for (ty in floor(cty0 - halfH).toInt()..floor(cty0 + halfH).toInt()) {
                        if (ty < 0 || ty > max) continue
                        val img = Tiles.get(z, ((tx % (max + 1)) + max + 1) % (max + 1), ty) ?: continue
                        drawImage(
                            img, IntOffset.Zero, IntSize(img.width, img.height),
                            IntOffset((size.width / 2.0 + (tx - ctx0) * tilePx).roundToInt(), (size.height / 2.0 + (ty - cty0) * tilePx).roundToInt()),
                            IntSize(tilePx.roundToInt() + 1, tilePx.roundToInt() + 1), colorFilter = darkMap,
                        )
                    }
                }
                Places.loc?.let { (la, lo) ->
                    val x = (size.width / 2.0 + (Geo.worldX(lo, W0) - cxw) * sc).toFloat(); val y = (size.height / 2.0 + (Geo.worldY(la, W0) - cyw) * sc).toFloat()
                    drawCircle(Color.White, 7f * density, Offset(x, y)); drawCircle(Color(0xFF2979FF), 5f * density, Offset(x, y))
                }
                val pxm = Geo.pxPerM(zoom, Geo.latAt(cyw, W0), density.toDouble()).toFloat()
                for (g in groups()) {
                    if (g.members.size == 1 && g.members[0].kind != "a") {
                        // lugar: retângulo de cor sólida clara, nome no rodapé; bolinhas verdes (públicas) e vermelhas (privadas) lá dentro
                        val pl = g.members[0]
                        val c0 = Offset(g.x.toFloat(), g.y.toFloat())
                        val mh = g.maxR.toFloat().coerceIn(4f * density, 1e5f)
                        val lv = leaveAt[pl.id]?.takeIf { System.currentTimeMillis() - it.second < 6000 }?.first ?: 0
                        drawPlaceRect(pl, c0, pxm, mh, measurer, pl.id in selected, pulse, mine = Session.place?.mapId == pl.id, phase = phase, leaving = lv, leaveT = pulse)
                        val (hw, hh) = placeHalf(pl, pxm, mh, density)
                        val nameOut = if (hw >= 22f * density && pl.name.isNotBlank()) "" else pl.name
                        val lab = listOf(nameOut, pl.label).filter { it.isNotBlank() }.joinToString(" · ")
                        if (lab.isNotEmpty() && (zoom >= 14.0 || pl.lvl > 0)) {
                            val m = measurer.measure(lab, TextStyle(color = Color.White, fontSize = 12.sp))
                            drawText(m, topLeft = Offset(c0.x - m.size.width / 2f, c0.y + hh + 2f * density))
                        }
                        continue
                    }
                    val n = minOf(g.dots, 60)
                    val ring = Geo.ring(n)
                    val c = Offset(g.x.toFloat(), g.y.toFloat())
                    // lugares vizinhos: o círculo encolhe para não invadir o do lado
                    val rad = Geo.radius(g, 7.0 * density, 10.0 * density, 9.0 * density).toFloat()
                    val want = (ring.maxOfOrNull { Math.hypot(it.first, it.second) } ?: 0.0) * 7.0 * density + 10.0 * density
                    val step = (7f * density * (rad / want.toFloat()).coerceAtMost(1f)).coerceAtLeast(2f * density)
                    val sel = g.members.any { it.id in selected }
                    val amber = Color(0xFFFFB300)
                    val isHot = g.lvl == 2 && g.total >= Geo.HOT_MIN
                    // casa e ponto avulso têm um marco fixo (aparecem mesmo sem número); área só aparece com gente
                    if (g.members.any { it.kind != "a" }) {
                        drawCircle(Eo.Card, rad, c); drawCircle(if (g.members.any { it.cred }) Eo.On else Eo.Text2, rad, c, style = Stroke(1.5f * density))
                    }
                    if (isHot) {
                        val p = pulse
                        drawCircle(amber.copy(alpha = (1f - p) * 0.55f), rad + p * 16f * density, c, style = Stroke(2.5f * density))
                        drawCircle(amber.copy(alpha = if (g.total >= Geo.ROUTE_MIN) 0.32f else 0.22f), rad, c)
                    } else drawCircle(Eo.On.copy(alpha = if (sel) 0.28f else 0.14f), rad, c)
                    if (sel) drawCircle(Color.White, rad, c, style = Stroke(2f * density))
                    ring.forEachIndexed { i, (dx, dy) ->
                        val inside = g.lvl < 2 || i < g.inside
                        drawCircle(if (inside) Eo.On else Eo.Friend, (2.8f * density * step / (7f * density)).coerceAtLeast(1.6f * density), Offset(c.x + dx.toFloat() * step, c.y + dy.toFloat() * step))
                    }
                    val name = if (g.members.size == 1 && (zoom >= Geo.NAME_ZOOM || g.members[0].kind != "a")) g.members[0].name else ""
                    val label = listOf(name, g.label).filter { it.isNotBlank() }.joinToString(" · ")
                    if (label.isNotEmpty() && (zoom >= 14.0 || g.lvl > 0)) {
                        val m = measurer.measure(label, TextStyle(color = Color.White, fontSize = 12.sp))
                        drawText(m, topLeft = Offset(c.x - m.size.width / 2f, c.y + rad + 2f * density))
                    }
                }
                // destino marcado: anel roxo e linha pontilhada saindo de mim
                pin?.let { (pa, po) ->
                    val px = (size.width / 2.0 + (Geo.worldX(po, W0) - cxw) * sc).toFloat(); val py = (size.height / 2.0 + (Geo.worldY(pa, W0) - cyw) * sc).toFloat()
                    val phw = (12f * pxm).coerceAtLeast(10f * density); val phh = (8f * pxm).coerceAtLeast(7f * density)
                    drawRoundRect(Color(0xFFE6EDF3).copy(alpha = 0.55f), Offset(px - phw, py - phh), androidx.compose.ui.geometry.Size(2 * phw, 2 * phh), androidx.compose.ui.geometry.CornerRadius(3f * density, 3f * density))
                    drawRoundRect(Eo.Friend, Offset(px - phw, py - phh), androidx.compose.ui.geometry.Size(2 * phw, 2 * phh), androidx.compose.ui.geometry.CornerRadius(3f * density, 3f * density), style = Stroke(2f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f * density, 6f * density))))
                    drawCircle(Eo.Friend.copy(alpha = 0.35f), 16f * density, Offset(px, py)); drawCircle(Color.White, 16f * density, Offset(px, py), style = Stroke(2f * density))
                    drawCircle(Eo.Friend, 5f * density, Offset(px, py))
                }
                if (dest != null) {
                    val dx = (size.width / 2.0 + (Geo.worldX(dest.second, W0) - cxw) * sc).toFloat(); val dy = (size.height / 2.0 + (Geo.worldY(dest.first, W0) - cyw) * sc).toFloat()
                    Places.loc?.let { (la, lo) ->
                        val x = (size.width / 2.0 + (Geo.worldX(lo, W0) - cxw) * sc).toFloat(); val y = (size.height / 2.0 + (Geo.worldY(la, W0) - cyw) * sc).toFloat()
                        drawLine(Eo.Friend, Offset(x, y), Offset(dx, dy), strokeWidth = 3f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f * density, 10f * density)))
                    }
                    drawCircle(Eo.Friend, 26f * density, Offset(dx, dy), style = Stroke(4f * density))
                    val m = measurer.measure("Estou indo", TextStyle(color = Color.White, fontSize = 12.sp))
                    drawText(m, topLeft = Offset(dx - m.size.width / 2f, dy - 26f * density - m.size.height - 4f * density))
                }
            }
        } else {
            val me = Places.loc
            val sorted = places.sortedBy { p -> me?.let { Geo.km(it.first, it.second, p.lat, p.lng) } ?: 0.0 }
            LazyColumn(Modifier.fillMaxSize().padding(top = 64.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sorted.isEmpty()) item { Text("Nenhum lugar ativo perto agora. Toque num ponto do mapa para criar um lugar ou avisar que está indo.", color = Eo.Text2, fontSize = 14.sp) }
                items(sorted, key = { it.id }) { p ->
                    EoCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, color = Eo.Text, fontSize = 17.sp)
                                Text(listOfNotNull(placeLine(p), me?.let { Geo.distLabel(Geo.km(it.first, it.second, p.lat, p.lng)) }).joinToString(" · "), color = Eo.Text2, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        PlaceActions(p, ::openRoute)
                    }
                }
            }
        }

        // zoom e GPS (centraliza em mim)
        if (!list) Column(Modifier.align(Alignment.CenterEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun Round(ic: androidx.compose.ui.graphics.vector.ImageVector, desc: String, go: () -> Unit) = Box(
                Modifier.size(46.dp).clip(CircleShape).background(Eo.Card).border(androidx.compose.foundation.BorderStroke(1.dp, Eo.Border), CircleShape).clickable(onClick = go),
                contentAlignment = Alignment.Center,
            ) { Icon(ic, desc, tint = Eo.Text, modifier = Modifier.size(24.dp)) }
            Round(Icons.Outlined.MyLocation, "Minha localização") {
                val l = Places.loc
                if (l != null) center(l.first, l.second, 16.0)
                Places.locate(ctx) { n -> if (n != null) center(n.first, n.second, 16.0) else if (l == null) perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
            }
            Round(Icons.Outlined.Add, "Aproximar") { zoom = (zoom + 1.0).coerceAtMost(19.0) }
            Round(Icons.Outlined.Remove, "Afastar") { zoom = (zoom - 1.0).coerceAtLeast(3.0) }
        }
        // barra de cima
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EoGhostButton(if (list) "Ver mapa" else "Ver lista", { list = !list; selected = emptySet() })
                EoGhostButton("Minha posição", { Places.locate(ctx) { l -> if (l != null) center(l.first, l.second, 15.0) else perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) } })
            }
            if (dest != null && !list) Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(Eo.Friend.copy(alpha = 0.25f)).clickable { center(dest.first, dest.second, 15.0) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val d = Places.loc?.let { Geo.distLabel(Geo.km(it.first, it.second, dest.first, dest.second)) }
                Text("Indo para o ponto marcado" + (d?.let { " · $it" } ?: "") + " · toque para ver", color = Color.White, fontSize = 13.sp)
            }
            if (hot.isNotEmpty() && !list) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hot.forEach { p ->
                    val d = Places.loc?.let { Geo.distLabel(Geo.km(it.first, it.second, p.lat, p.lng)) }
                    Box(
                        Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF3A2F10)).clickable { center(p.lat, p.lng, 15.5); selected = setOf(p.id) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) { Text("Movimentado · ${p.total} pessoas" + (d?.let { " · $it" } ?: ""), color = Color(0xFFFFB300), fontSize = 13.sp) }
                }
            }
        }
        if (Places.error.isNotEmpty()) {
            Text(Places.error, color = Eo.Danger, fontSize = 12.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 110.dp))
        } else if (!list && places.isEmpty() && !Places.loading) {
            Text("Nenhum lugar ativo perto agora.", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center).background(Eo.Card).padding(10.dp))
        }

        // folha do ponto vazio tocado
        val pn = pin
        if (!list && pn != null && selected.isEmpty()) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                EoCard(elevated = true) {
                    Text("Marcar este ponto", color = Eo.Text, fontSize = 18.sp)
                    val dd = Places.loc?.let { Geo.distLabel(Geo.km(it.first, it.second, pn.first, pn.second)) }
                    Text("Avise que você está indo pra cá" + (dd?.let { " · $it de você" } ?: "") + ", ou crie um lugar que ainda não está no mapa (bar, praça, loja, ponto de encontro).", color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    EoButton("Estou indo pra cá", { Places.setGoingAt(pn.first, pn.second); pin = null }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    val nearPin = Places.loc?.let { Geo.km(it.first, it.second, pn.first, pn.second) * 1000 <= Geo.CREATE_M } == true
                    EoGhostButton("Criar um lugar aqui", { newSpot = pn; pin = null }, Modifier.fillMaxWidth(), enabled = nearPin, icon = Icons.Outlined.AddLocationAlt)
                    if (!nearPin) Text("Para criar um lugar, você precisa estar a até 50 m do ponto dele.", color = Eo.Text2, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    EoGhostButton("Cancelar", { pin = null }, Modifier.fillMaxWidth())
                }
            }
        }

        newSpot?.let { at -> NewSpotDialog(at) { newSpot = null } }

        // folha do ponto escolhido
        val sel = places.filter { it.id in selected }
        if (!list && sel.isNotEmpty()) {
            val inn = sel.sumOf { it.inside }; val go = sel.sumOf { it.going }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                EoCard(elevated = true) {
                    if (sel.size == 1) {
                        val p = sel[0]
                        Text(p.name.ifBlank { "Área" }, color = Eo.Text, fontSize = 18.sp)
                        Text(placeLine(p), color = Eo.Text2, fontSize = 13.sp)
                        if (p.lvl == 2) Text("${p.inside} com o app aberto lá dentro agora · ${p.going} a caminho. As bolinhas são aproximadas, nunca a posição exata de alguém.", color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        Spacer(Modifier.height(6.dp))
                        Wave(p.id)
                    } else Text(Group(0.0, 0.0, sel).label.ifEmpty { "${sel.size} lugares" }, color = Eo.Text, fontSize = 18.sp)
                    Spacer(Modifier.height(8.dp))
                    if (sel.size == 1) PlaceActions(sel[0], ::openRoute)
                    else {
                        Text("Vários lugares juntos. Aproxime para escolher.", color = Eo.Text2, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        EoButton("Aproximar", {
                            center(sel.sumOf { it.lat } / sel.size, sel.sumOf { it.lng } / sel.size, minOf(zoom + 3.0, 18.0)); selected = emptySet()
                        }, Modifier.fillMaxWidth())
                        val top = sel.maxByOrNull { it.total }!!
                        if (top.lvl == 2 && inn + go >= Geo.ROUTE_MIN) { Spacer(Modifier.height(6.dp)); EoGhostButton("Abrir rota no GPS", { openRoute(top) }, Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
    Legend()
    }
}

/** Texto curto do lugar: tipo e faixa de movimento (sem números abaixo de 10). */
fun placeLine(p: NearPlace): String {
    val kind = when { p.kind == "a" -> "Área sem lugar definido"; p.kind == "s" && !p.fixed -> "Lugar novo, criado por alguém"; p.kind == "s" -> "Ponto de encontro"; p.cred -> "Casa credenciada"; else -> "Casa" }
    val mov = when (p.lvl) { 2 -> "${p.inside} lá agora · ${p.going} indo"; 1 -> Geo.FEW_LABEL; else -> "Movimento baixo" }
    return "$kind · $mov"
}

/** Onda de movimento de hoje: sobe e desce por horário, sem números. */
@Composable
fun Wave(id: String) {
    var w by remember(id) { mutableStateOf<List<Float>>(emptyList()) }
    LaunchedEffect(id) { Places.wave(id) { w = it } }
    if (w.none { it > 0f }) { Text("Ainda sem histórico de movimento aqui.", color = Eo.Text2, fontSize = 12.sp); return }
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val peak = w.indices.maxByOrNull { w[it] } ?: 0
    Text("Movimento de hoje por horário · costuma encher às ${peak}h", color = Eo.Text2, fontSize = 12.sp)
    Canvas(Modifier.fillMaxWidth().height(56.dp).padding(vertical = 4.dp)) {
        val stepX = size.width / 23f
        val path = androidx.compose.ui.graphics.Path()
        val area = androidx.compose.ui.graphics.Path()
        w.forEachIndexed { i, v ->
            val x = i * stepX; val y = size.height * (1f - v * 0.9f)
            if (i == 0) { path.moveTo(x, y); area.moveTo(x, size.height); area.lineTo(x, y) }
            else { val px = (i - 1) * stepX; val py = size.height * (1f - w[i - 1] * 0.9f); path.cubicTo(px + stepX / 2, py, x - stepX / 2, y, x, y); area.cubicTo(px + stepX / 2, py, x - stepX / 2, y, x, y) }
        }
        area.lineTo(size.width, size.height); area.close()
        drawPath(area, Eo.On.copy(alpha = 0.15f))
        drawPath(path, Eo.On, style = Stroke(2.dp.toPx()))
        val hx = hour * stepX
        drawLine(Eo.Text2, Offset(hx, 0f), Offset(hx, size.height), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("0h", "6h", "12h", "18h", "23h").forEach { Text(it, color = Eo.Text2, fontSize = 10.sp) }
    }
}

/**
 * Ações do lugar: "Estou indo" (some depois de 1 h), entrar direto (ponto avulso, a até 100 m), pedir para ser o dono
 * ou gerente (credenciamento) e, com 20+ pessoas, o atalho de GPS.
 */
@Composable
internal fun PlaceActions(p: NearPlace, route: (NearPlace) -> Unit) {
    var join by remember { mutableStateOf<com.esquemaon.core.Place?>(null) }
    var claim by remember { mutableStateOf(false) }
    var shape by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val sim = p.id.startsWith("sim-")           // lugar do simulador: dá para entrar e sair de mentira, mesmo sem GPS
        val here = sim || Places.loc?.let { Geo.km(it.first, it.second, p.lat, p.lng) * 1000 <= Geo.RADIUS_M } == true
        val inThis = Session.place?.mapId == p.id
        if (p.openEntry && !inThis) {
            val dist = Places.loc?.let { (Geo.km(it.first, it.second, p.lat, p.lng) * 1000).toInt() } ?: 0
            val ready = here && Session.on
            EoButton("Entrar neste lugar", { join = com.esquemaon.core.Place.spot(p.id, p.name, p.lat, p.lng, ProfileStore.today()) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Login, enabled = ready)
            Text(
                when {
                    !sim && Places.loc == null -> "Sem GPS: ligue a localização para entrar."
                    !here -> "Você está a $dist m do centro. Para entrar, chegue a até 100 m. A entrada é direta, sem QR."
                    !Session.on -> "Aperte \"Ficar ON\" no Radar local para poder entrar."
                    else -> "Você está a $dist m do centro. Toque para entrar; você escolhe se aparece só dentro ou também fora."
                }, color = Eo.Text2, fontSize = 12.sp,
            )
        } else if (p.kind == "v" && !inThis && here) Text("Para entrar nesta casa, leia o QR que fica lá dentro (Radar, ícone de QR).", color = Eo.Text2, fontSize = 12.sp)
        if (inThis) EoGhostButton("Sair deste lugar", { Session.leavePlace() }, Modifier.fillMaxWidth())
        if (Places.goingId == p.id) EoGhostButton("Cancelar: não vou mais", { Places.cancelGoing() }, Modifier.fillMaxWidth())
        else if (!inThis) EoButton("Estou indo pra lá", { Places.setGoing(p) }, Modifier.fillMaxWidth())
        if (!inThis && !sim) {
            val watching = p.id in Places.watched()
            EoGhostButton(if (watching) "Avisando quando encher ✓ (tocar para parar)" else "Avise-me quando encher", {
                val on = Places.toggleWatch(p.id)
                Session.say(if (on) "Combinado: avisamos quando este lugar passar de 10 pessoas." else "Aviso desligado.")
            }, Modifier.fillMaxWidth())
        }
        val ctx2 = LocalContext.current
        EoGhostButton("Chamar amigos para ${p.name.ifBlank { "este lugar" }}", {
            val txt = "Bora para ${p.name.ifBlank { "esse lugar" }}? Estou usando o EsquemaOn para ver onde a noite está rolando e conhecer gente sem pressão: https://github.com/leonardocorreiafotografo-dotcom/esquemaon/releases/download/latest/EsquemaOn-release.apk"
            try { ctx2.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, txt), "Convidar").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }, Modifier.fillMaxWidth())
        if (p.lvl == 2 && p.total >= Geo.ROUTE_MIN) EoGhostButton("Abrir rota no GPS", { route(p) }, Modifier.fillMaxWidth())
        if (p.kind != "a" && !p.cred) EoGhostButton("Sou dono ou gerente deste lugar", { claim = true }, Modifier.fillMaxWidth())
        if (p.cred && !sim) EoGhostButton("Ajustar tamanho do lugar (gerente)", { shape = true }, Modifier.fillMaxWidth())
    }
    if (shape) ShapeEditorFlow(p) { shape = false }
    join?.let { pl -> JoinPlaceDialog(pl) { join = null } }
    if (claim) ClaimDialog(p) { claim = false }
}

/** Pedido de credenciamento: o lugar passa a ter gerente, QR interno próprio e painel com gráficos (serviço pago). */
@Composable
private fun ClaimDialog(p: NearPlace, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var who by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        EoCard {
            Text("Credenciar ${p.name.ifBlank { "este lugar" }}", color = Eo.On, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text("O lugar credenciado tem gerente, QR interno com as configurações da casa e um painel com quantidade de pessoas e horários de movimento. O credenciamento é pago; entraremos em contato para combinar.", color = Eo.Text2, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(who, { who = it.take(60) }, label = { Text("Seu nome e cargo") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(contact, { contact = it.take(80) }, label = { Text("WhatsApp ou e-mail") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            EoButton(if (sending) "Enviando…" else "Pedir credenciamento", {
                sending = true
                Places.claim(p.id, who, contact) { ok ->
                    sending = false
                    Toast.makeText(ctx, if (ok) "Pedido enviado. Vamos entrar em contato." else "Não foi possível enviar agora.", Toast.LENGTH_LONG).show()
                    if (ok) onClose()
                }
            }, Modifier.fillMaxWidth(), enabled = contact.isNotBlank() && !sending)
            Spacer(Modifier.height(6.dp))
            EoGhostButton("Cancelar", onClose, Modifier.fillMaxWidth())
        }
    }
}

/** Criar um lugar que ainda não está no mapa. Ele fica fixo depois que duas outras pessoas entrarem nele. */
@Composable
private fun NewSpotDialog(at: Pair<Double, Double>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        EoCard {
            Text("Criar um lugar", color = Eo.On, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text("Você só dá o nome; o ponto é o que você marcou no mapa, e o lugar aparece como um retângulo. Só dá para criar a até 50 m do ponto. A entrada é direta, sem QR, para quem estiver a até 100 m. Ele fica fixo depois que duas outras pessoas entrarem; se ninguém entrar, some em algumas horas. O QR só é criado pelo dono ou gerente (peça o credenciamento).", color = Eo.Text2, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(name, { name = it.take(40) }, label = { Text("Nome do lugar") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            EoButton(if (busy) "Criando…" else "Criar lugar", {
                busy = true
                Places.createSpot(at.first, at.second, name.trim()) { id, err ->
                    busy = false
                    if (id != null) { Toast.makeText(ctx, "Lugar criado.", Toast.LENGTH_SHORT).show(); Places.refresh(ctx); onClose() }
                    else Toast.makeText(ctx, err, Toast.LENGTH_LONG).show()
                }
            }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !busy)
            Spacer(Modifier.height(6.dp))
            EoGhostButton("Cancelar", onClose, Modifier.fillMaxWidth())
        }
    }
}
