package com.esquemaon

import android.Manifest
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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

    val places = Places.nearby
    val pulse by rememberInfiniteTransition(label = "hot").animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "pulse")
    val dest = Places.dest
    var pin by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val hot = Places.loc?.let { Geo.hot(places, it.first, it.second) } ?: Geo.hot(places, -27.5954, -48.5480, 1e6)
    val sc = 2.0.pow(zoom - W0) * density

    fun spots(): List<Spot> = places.map {
        Spot(it, size.width / 2.0 + (Geo.worldX(it.lng, W0) - cxw) * sc, size.height / 2.0 + (Geo.worldY(it.lat, W0) - cyw) * sc)
    }
    fun groups(): List<Group> = Geo.group(spots(), 40.0 * density)

    fun openRoute(p: NearPlace) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Geo.routeUri(p.lat, p.lng)))) }
        catch (_: Exception) { Toast.makeText(ctx, "Nenhum app de mapas encontrado.", Toast.LENGTH_LONG).show() }
    }

    Box(Modifier.fillMaxSize().background(Eo.Bg)) {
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
                for (g in groups()) {
                    val n = minOf(g.total, 60)
                    val ring = Geo.ring(n)
                    val step = 7f * density
                    val c = Offset(g.x.toFloat(), g.y.toFloat())
                    val rad = (ring.maxOfOrNull { Math.hypot(it.first, it.second) } ?: 0.0).toFloat() * step + 10f * density
                    val sel = g.members.any { it.id in selected }
                    val amber = Color(0xFFFFB300)
                    val isHot = g.total >= Geo.HOT_MIN
                    if (isHot) {
                        val p = pulse
                        drawCircle(amber.copy(alpha = (1f - p) * 0.55f), rad + p * 16f * density, c, style = Stroke(2.5f * density))
                        drawCircle(amber.copy(alpha = if (g.total >= Geo.ROUTE_MIN) 0.32f else 0.22f), rad, c)
                    } else drawCircle(Eo.On.copy(alpha = if (sel) 0.28f else 0.14f), rad, c)
                    if (sel) drawCircle(Color.White, rad, c, style = Stroke(2f * density))
                    ring.forEachIndexed { i, (dx, dy) ->
                        drawCircle(if (i < g.inside) Eo.On else Eo.Friend, 2.8f * density, Offset(c.x + dx.toFloat() * step, c.y + dy.toFloat() * step))
                    }
                    val label = if (zoom >= Geo.NAME_ZOOM && g.members.size == 1) "${g.members[0].name} · ${g.total}" else "${g.total}"
                    val m = measurer.measure(label, TextStyle(color = Color.White, fontSize = 12.sp))
                    drawText(m, topLeft = Offset(c.x - m.size.width / 2f, c.y + rad + 2f * density))
                }
                // destino marcado: anel roxo e linha pontilhada saindo de mim
                pin?.let { (pa, po) ->
                    val px = (size.width / 2.0 + (Geo.worldX(po, W0) - cxw) * sc).toFloat(); val py = (size.height / 2.0 + (Geo.worldY(pa, W0) - cyw) * sc).toFloat()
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
                if (sorted.isEmpty()) item { Text("Nenhum lugar ativo perto agora. Os lugares aparecem quando a casa abre a noite no app.", color = Eo.Text2, fontSize = 14.sp) }
                items(sorted, key = { it.id }) { p ->
                    EoCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, color = Eo.Text, fontSize = 17.sp)
                                Text("${p.inside} lá agora · ${p.going} indo" + (me?.let { " · " + Geo.distLabel(Geo.km(it.first, it.second, p.lat, p.lng)) } ?: ""), color = Eo.Text2, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        PlaceActions(p, ::openRoute)
                    }
                }
            }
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
                    Text("Avise que você está indo pra cá" + (dd?.let { " · $it de você" } ?: "") + ". O mapa mostra quem está e quem vai.", color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    EoButton("Estou indo pra cá", { Places.setGoingAt(pn.first, pn.second); pin = null }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    EoGhostButton("Cancelar", { pin = null }, Modifier.fillMaxWidth())
                }
            }
        }

        // folha do ponto escolhido
        val sel = places.filter { it.id in selected }
        if (!list && sel.isNotEmpty()) {
            val inn = sel.sumOf { it.inside }; val go = sel.sumOf { it.going }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                EoCard(elevated = true) {
                    Text("$inn lá agora · $go indo", color = Eo.Text, fontSize = 18.sp)
                    if (sel.size == 1 && zoom >= Geo.NAME_ZOOM) Text(sel[0].name, color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    if (sel.size == 1) PlaceActions(sel[0], ::openRoute)
                    else {
                        Text("Vários lugares juntos. Aproxime para escolher.", color = Eo.Text2, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        EoButton("Aproximar", {
                            center(sel.sumOf { it.lat } / sel.size, sel.sumOf { it.lng } / sel.size, minOf(zoom + 3.0, 18.0)); selected = emptySet()
                        }, Modifier.fillMaxWidth())
                        val top = sel.maxByOrNull { it.total }!!
                        if (inn + go >= Geo.ROUTE_MIN) { Spacer(Modifier.height(6.dp)); EoGhostButton("Abrir rota no GPS", { openRoute(top) }, Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
}

/** "Estou indo" (some depois de 1 h) e, com 20+ pessoas, o atalho de GPS. */
@Composable
private fun PlaceActions(p: NearPlace, route: (NearPlace) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (Places.goingId == p.id) EoGhostButton("Cancelar: não vou mais", { Places.cancelGoing() }, Modifier.fillMaxWidth())
        else EoButton("Estou indo pra lá", { Places.setGoing(p) }, Modifier.fillMaxWidth())
        if (p.total >= Geo.ROUTE_MIN) EoGhostButton("Abrir rota no GPS", { route(p) }, Modifier.fillMaxWidth())
    }
}
