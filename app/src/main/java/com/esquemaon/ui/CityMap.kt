package com.esquemaon.ui

import com.esquemaon.*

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
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Map
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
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
fun CityMap(snap: Snap) {
    val ctx = LocalContext.current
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
    // animações só quando têm o que mostrar: lugar cheio (pulso) e lugar com gente (pontinhos que vagueiam)
    val anyHot = places.any { it.lvl == 2 && it.total >= Geo.HOT_MIN }
    val anyCrowd = places.any { it.lvl == 2 } && zoom >= 14.0
    val pulse by (if (anyHot) rememberInfiniteTransition(label = "hot").animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "pulse") else remember { mutableStateOf(0f) })
    val dest = Places.dest
    // deriva lenta dos pontinhos (nunca a posição exata de ninguém) e, abaixo, quem saiu de um lugar há pouco
    val phase by (if (anyCrowd) rememberInfiniteTransition(label = "drift").animateFloat(0f, 1f, infiniteRepeatable(tween(24_000, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart), label = "ph") else remember { mutableStateOf(0f) })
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
        catch (_: Exception) { Session.say(R.string.err_no_maps) }
    }

    val goingLabel = stringResource(R.string.map_going_here)
    val hereLabel = stringResource(R.string.you_are_here)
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
                        drawPlaceRect(pl, c0, pxm, mh, measurer, pl.id in selected, pulse, mine = snap.place?.mapId == pl.id, hereLabel = hereLabel, phase = phase, leaving = lv, leaveT = pulse)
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
                    val m = measurer.measure(goingLabel, TextStyle(color = Color.White, fontSize = 12.sp))
                    drawText(m, topLeft = Offset(dx - m.size.width / 2f, dy - 26f * density - m.size.height - 4f * density))
                }
            }
        } else {
            val me = Places.loc
            val sorted = places.sortedBy { p -> me?.let { Geo.km(it.first, it.second, p.lat, p.lng) } ?: 0.0 }
            LazyColumn(Modifier.fillMaxSize().padding(top = 64.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sorted.isEmpty()) item { EmptyState(Icons.Outlined.Map, stringResource(R.string.map_empty_title), stringResource(R.string.map_empty_hint)) }
                items(sorted, key = { it.id }) { p ->
                    EoCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, color = Eo.Text, fontSize = 17.sp)
                                Text(listOfNotNull(placeLine(ctx, p), me?.let { Geo.distLabel(Geo.km(it.first, it.second, p.lat, p.lng)) }).joinToString(" · "), color = Eo.Text2, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        PlaceActions(p, snap, ::openRoute)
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
            Round(Icons.Outlined.MyLocation, stringResource(R.string.cd_my_location)) {
                val l = Places.loc
                if (l != null) center(l.first, l.second, 16.0)
                Places.locate(ctx) { n -> if (n != null) center(n.first, n.second, 16.0) else if (l == null) perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
            }
            Round(Icons.Outlined.Add, stringResource(R.string.cd_zoom_in)) { zoom = (zoom + 1.0).coerceAtMost(19.0) }
            Round(Icons.Outlined.Remove, stringResource(R.string.cd_zoom_out)) { zoom = (zoom - 1.0).coerceAtLeast(3.0) }
        }
        // barra de cima
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EoGhostButton(stringResource(if (list) R.string.map_show_map else R.string.map_show_list), { list = !list; selected = emptySet() })
            }
            if (dest != null && !list) Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(Eo.Friend.copy(alpha = 0.25f)).clickable { center(dest.first, dest.second, 15.0) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val d = Places.loc?.let { Geo.distLabel(Geo.km(it.first, it.second, dest.first, dest.second)) }
                Text(stringResource(R.string.map_going_banner) + (d?.let { " · $it" } ?: ""), color = Color.White, fontSize = 13.sp)
            }
            if (hot.isNotEmpty() && !list) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hot.forEach { p ->
                    val d = Places.loc?.let { Geo.distLabel(Geo.km(it.first, it.second, p.lat, p.lng)) }
                    Box(
                        Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF3A2F10)).clickable { center(p.lat, p.lng, 15.5); selected = setOf(p.id) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) { Text(stringResource(R.string.map_hot, p.total) + (d?.let { " · $it" } ?: ""), color = Color(0xFFFFB300), fontSize = 13.sp) }
                }
            }
        }
        if (Places.error.isNotEmpty()) {
            Column(Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(16.dp)).background(Eo.Card)) {
                EmptyState(Icons.Outlined.CloudOff, stringResource(R.string.map_error_title), Places.error, error = true, action = stringResource(R.string.retry)) { Places.refresh(ctx) }
            }
        } else if (!list && places.isEmpty() && !Places.loading) {
            Text(stringResource(R.string.map_empty_title), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center).background(Eo.Card).padding(10.dp))
        }

        // folha do ponto vazio tocado
        val pn = pin
        if (!list && pn != null && selected.isEmpty()) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                EoCard(elevated = true) {
                    Text(stringResource(R.string.map_pin_title), color = Eo.Text, fontSize = 18.sp)
                    val dd = Places.loc?.let { Geo.distLabel(Geo.km(it.first, it.second, pn.first, pn.second)) }
                    Text(stringResource(R.string.map_pin_hint) + (dd?.let { " · $it" } ?: ""), color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    EoButton(stringResource(R.string.going_here), { Places.setGoingAt(pn.first, pn.second); pin = null }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    val nearPin = Places.loc?.let { Geo.km(it.first, it.second, pn.first, pn.second) * 1000 <= Geo.CREATE_M } == true
                    EoGhostButton(stringResource(R.string.create_place_here), { newSpot = pn; pin = null }, Modifier.fillMaxWidth(), enabled = nearPin, icon = Icons.Outlined.AddLocationAlt)
                    if (!nearPin) Text(stringResource(R.string.err_spot_far), color = Eo.Text2, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    EoGhostButton(stringResource(R.string.cancel), { pin = null }, Modifier.fillMaxWidth())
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
                        Text(p.name.ifBlank { stringResource(R.string.area) }, color = Eo.Text, fontSize = 18.sp)
                        Text(placeLine(ctx, p), color = Eo.Text2, fontSize = 13.sp)
                        if (p.lvl == 2) Text(stringResource(R.string.place_live, p.inside, p.going), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        Spacer(Modifier.height(6.dp))
                        Wave(p.id)
                    } else Text(Group(0.0, 0.0, sel).label.ifEmpty { stringResource(R.string.n_places, sel.size) }, color = Eo.Text, fontSize = 18.sp)
                    Spacer(Modifier.height(8.dp))
                    if (sel.size == 1) PlaceActions(sel[0], snap, ::openRoute)
                    else {
                        Text(stringResource(R.string.map_many), color = Eo.Text2, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        EoButton(stringResource(R.string.cd_zoom_in), {
                            center(sel.sumOf { it.lat } / sel.size, sel.sumOf { it.lng } / sel.size, minOf(zoom + 3.0, 18.0)); selected = emptySet()
                        }, Modifier.fillMaxWidth())
                        val top = sel.maxByOrNull { it.total }!!
                        if (top.lvl == 2 && inn + go >= Geo.ROUTE_MIN) { Spacer(Modifier.height(6.dp)); EoGhostButton(stringResource(R.string.open_route), { openRoute(top) }, Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
    Legend()
    }
}


