package com.esquemaon.ui

import com.esquemaon.*

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.core.Geo
import com.esquemaon.core.fromLocal
import com.esquemaon.core.stepCrowd
import com.esquemaon.core.toLocal
import com.esquemaon.core.NearPlace
import com.esquemaon.core.Place
import com.esquemaon.core.Sim
import com.esquemaon.core.Spot
import com.esquemaon.core.Reach
import com.esquemaon.core.Presence
import androidx.compose.ui.res.stringResource
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Verde: público (aparece para quem está fora). Vermelho: privado (só quem está dentro vê). */
internal val PubColor = Color(0xFF2ECC71)
internal val PrivColor = Color(0xFFE53935)
private val PlaceFill = Color(0xFF18242F)       // lugar em tom escuro e discreto (cabe no modo noite)
private val PlaceFooter = Color(0xFF243646)
private val PlaceInk = Color(0xFFE6EDF3)

/** Meia largura e meia altura do retângulo do lugar na tela; encolhe se o vizinho estiver perto, para um não invadir o outro. */
internal fun placeHalf(p: NearPlace, pxPerM: Float, maxHalf: Float, d: Float): Pair<Float, Float> {
    var hw = p.w.toFloat() / 2f * pxPerM; var hh = p.h.toFloat() / 2f * pxPerM
    val big = maxOf(hw, hh)
    if (big > maxHalf) { val s = maxHalf / big; hw *= s; hh *= s }
    hw = hw.coerceAtLeast(minOf(10f * d, maxHalf)); hh = hh.coerceAtLeast(minOf(7f * d, maxHalf * 0.75f))
    return hw to hh
}

/**
 * Lugar como retângulo de cor sólida clara, com o nome no rodapé. De fora, as bolinhas dentro são verdes (públicas) e
 * vermelhas (privadas): só a proporção, nunca quem é quem.
 */
internal fun DrawScope.drawPlaceRect(p: NearPlace, c: Offset, pxPerM: Float, maxHalf: Float, measurer: TextMeasurer, selected: Boolean, pulse: Float, mine: Boolean = false, hereLabel: String = "", phase: Float = 0f, leaving: Int = 0, leaveT: Float = 0f, crowd: Boolean = true,
    me: Offset? = null, rPx: Float = 0f, seenRed: Int = 0, seenGreen: Int = 0) {
    val d = density
    val (hw, hh) = placeHalf(p, pxPerM, maxHalf, d)
    val tl = Offset(c.x - hw, c.y - hh); val sz = Size(2 * hw, 2 * hh)
    val corner = CornerRadius(3f * d, 3f * d)
    val ang = p.a.toFloat()
    val turned = kotlin.math.abs(ang) > 0.5f
    val rad0 = Math.toRadians(ang.toDouble())
    val bbHalfH = (hw * kotlin.math.abs(kotlin.math.sin(rad0)) + hh * kotlin.math.abs(kotlin.math.cos(rad0))).toFloat()   // meia altura da caixa que contém o retângulo girado
    rotate(-ang, c) {
        if (p.lvl == 2 && p.total >= Geo.HOT_MIN) {
            val grow = pulse * 10f * d
            drawRoundRect(Color(0xFFFFB300).copy(alpha = (1f - pulse) * 0.6f), Offset(tl.x - grow, tl.y - grow), Size(sz.width + 2 * grow, sz.height + 2 * grow), corner, style = Stroke(2.5f * d))
        }
        // vidro escuro tingido: verde = maioria pública, roxo = maioria privada; borda com brilho neon
        val tint = if (mine) Eo.On else if (selected) Eo.Friend else if (p.lvl == 0 || p.pg >= 50) PubColor else Eo.Friend
        drawRoundRect(PlaceFill, tl, sz, corner)
        drawRoundRect(tint.copy(alpha = 0.13f), tl, sz, corner)
        drawRoundRect(tint.copy(alpha = if (mine || selected) 0.28f else 0.14f), Offset(tl.x - 3f * d, tl.y - 3f * d), Size(sz.width + 6f * d, sz.height + 6f * d), CornerRadius(7f * d, 7f * d), style = Stroke(7f * d))   // brilho em volta
        drawRoundRect(tint, tl, sz, corner, style = Stroke((if (mine) 3.5f else if (selected) 3f else 2f) * d))
    }
    if (mine) {                                                          // o lugar em que estou fica marcado, sem dúvida
        val tag = measurer.measure(hereLabel, TextStyle(color = Eo.Bg, fontSize = 12.sp))
        val tx = c.x - tag.size.width / 2f; val ty = c.y - bbHalfH - tag.size.height - 4f * d
        drawRoundRect(Eo.On, Offset(tx - 6f * d, ty - 2f * d), Size(tag.size.width + 12f * d, tag.size.height + 4f * d), CornerRadius(8f * d, 8f * d))
        drawText(tag, topLeft = Offset(tx, ty))
    }
    // nome no rodapé do lugar
    var footer = 0f
    if (turned && p.name.isNotBlank() && hw >= 22f * d) {                // girado: o nome fica reto, numa etiqueta logo abaixo
        val m = measurer.measure(if (p.lvl == 2) "${p.name} · ${p.total}" else p.name, TextStyle(color = PlaceInk, fontSize = 12.sp), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = (2 * hw).toInt().coerceAtLeast(1)))
        val tx = c.x - m.size.width / 2f; val ty = c.y + bbHalfH + 3f * d
        drawRoundRect(PlaceFooter, Offset(tx - 4f * d, ty - 1f * d), Size(m.size.width + 8f * d, m.size.height + 2f * d), CornerRadius(5f * d, 5f * d))
        drawText(m, topLeft = Offset(tx, ty))
    } else if (p.name.isNotBlank() && hw >= 22f * d) {
        // etiqueta em pílula no topo do lugar: nome e quantas pessoas
        val maxW = (2 * hw - 14f * d).toInt().coerceAtLeast(1)
        val m = measurer.measure(p.name, TextStyle(color = PlaceInk, fontSize = if (hw >= 50f * d) 12.sp else 10.sp), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = maxW))
        val cnt = when (p.lvl) { 2 -> "${p.total} pessoas"; 1 -> Geo.FEW_LABEL; else -> "" }
        val m2 = if (cnt.isNotEmpty() && hh >= 26f * d) measurer.measure(cnt, TextStyle(color = Eo.Text2, fontSize = 12.sp), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = maxW)) else null
        val pw = maxOf(m.size.width, m2?.size?.width ?: 0) + 14f * d; val ph0 = m.size.height + (m2?.size?.height ?: 0) + 6f * d
        val px = c.x - pw / 2f; val py = tl.y + 4f * d
        drawRoundRect(Color(0xE6101820), Offset(px, py), Size(pw, ph0), CornerRadius(ph0 / 2f, ph0 / 2f))
        drawRoundRect(PlaceFooter, Offset(px, py), Size(pw, ph0), CornerRadius(ph0 / 2f, ph0 / 2f), style = Stroke(1f * d))
        drawText(m, topLeft = Offset(c.x - m.size.width / 2f, py + 3f * d))
        if (m2 != null) drawText(m2, topLeft = Offset(c.x - m2.size.width / 2f, py + 3f * d + m.size.height))
    }
    // pontinhos lá dentro; os que estão dentro do meu raio viram balões (vermelho = oculto), os de fora do raio ficam pontos
    if (crowd && hw >= 14f * d) {
        val wob = maxOf(minOf(sz.width, sz.height) * 0.11f, 5f * d)     // cada um vagueia: nunca é a posição exata de ninguém, e dá para ver que se mexem
        val dots = placeDots(p, c, hw, hh, d, seenRed, seenGreen)
        val r = (sqrt(sz.width * sz.height / maxOf(1, dots.size)) * 0.22f).coerceIn(1.6f * d, 3.4f * d)
        dots.forEachIndexed { i, pd ->
            val ph = phase * 6.2832f * (2 + i % 3) + i * 1.7f            // ciclos inteiros por volta: sem salto quando a fase recomeça
            val loc = Offset(
                (pd.pos.x + kotlin.math.sin(ph) * wob).coerceIn(tl.x + 4f * d, tl.x + sz.width - 4f * d),
                (pd.pos.y + kotlin.math.cos(ph + 1.1f) * wob).coerceIn(tl.y + 4f * d + sz.height * 0.14f, tl.y + sz.height - footer - 4f * d),
            )
            val pos = rotPt(loc, c, -ang)
            val base = rotPt(pd.pos, c, -ang)
            val inRadius = me != null && rPx > 0f && kotlin.math.hypot(base.x - me.x, base.y - me.y) <= rPx
            if (inRadius) drawBalloon(pos, 9f * d, pd.red) else drawCircle(if (pd.red) PrivColor else PubColor, r, pos)
        }
    }
    // gente chegando (indo para lá) e saindo: pontinhos que cruzam a borda, sempre aproximados
    if (crowd && hw >= 14f * d) {
        val rr = java.util.Random(p.id.hashCode().toLong() * 31 + 7)
        val dist = maxOf(hw, hh) * 0.9f + 18f * d
        val rad = (2.2f * d).coerceAtLeast(1.6f * d)
        val ng = minOf(p.going, 8)
        for (i in 0 until ng) {
            val ang = rr.nextFloat() * 6.2832f
            val prog = (phase * 4f + i / maxOf(1, ng).toFloat()) % 1f
            val k = 1f - prog                                               // 1 = longe, 0 = na borda
            val ex = c.x + kotlin.math.cos(ang) * hw * (0.2f + 0.8f * (1f - k)) + kotlin.math.cos(ang) * dist * k
            val ey = c.y + kotlin.math.sin(ang) * hh * (0.2f + 0.8f * (1f - k)) + kotlin.math.sin(ang) * dist * k
            drawCircle(Eo.Friend.copy(alpha = 0.35f + 0.6f * prog), rad, Offset(ex, ey))
        }
        val nl = minOf(leaving, 8)
        for (i in 0 until nl) {
            val ang = rr.nextFloat() * 6.2832f
            val k = leaveT.coerceIn(0f, 1f)
            val ex = c.x + kotlin.math.cos(ang) * (hw * 0.8f + dist * k)
            val ey = c.y + kotlin.math.sin(ang) * (hh * 0.8f + dist * k)
            drawCircle(Color(0xFF9AA5B1).copy(alpha = 1f - k), rad, Offset(ex, ey))
        }
    }
}

internal class PlaceDot(val pos: Offset, val red: Boolean)

/** Gira [p] em volta de [c], [deg] graus no sentido horário da tela (o mesmo sentido de rotate()). */
internal fun rotPt(p: Offset, c: Offset, deg: Float): Offset {
    if (deg == 0f) return p
    val r = Math.toRadians(deg.toDouble()); val cs = kotlin.math.cos(r).toFloat(); val sn = kotlin.math.sin(r).toFloat()
    val dx = p.x - c.x; val dy = p.y - c.y
    return Offset(c.x + dx * cs - dy * sn, c.y + dx * sn + dy * cs)
}

/**
 * Posição (fixa, sem o movimento) de cada pontinho do lugar. Quem eu já vejo como pessoa (seenRed/seenGreen) sai dos pontos,
 * para a contagem total do lugar continuar certa. Vermelho = só dentro (oculto), verde = aparece para fora.
 */
internal fun placeDots(p: NearPlace, c: Offset, hw: Float, hh: Float, d: Float, seenRed: Int, seenGreen: Int): List<PlaceDot> {
    val n = minOf(p.dots, 60); if (n <= 0) return emptyList()
    val green = p.greenDots.coerceAtMost(n); val red = n - green
    val skipR = minOf(seenRed, red); val skipG = minOf(seenGreen, green)
    val x0 = c.x - hw + 5f * d; val w = 2 * hw - 10f * d; val y0 = c.y - hh + 5f * d + 2 * hh * 0.16f; val h = (2 * hh - 10f * d) * 0.74f
    val out = ArrayList<PlaceDot>()
    for (i in 0 until n) {
        val isRed = i < red
        if (isRed && i < skipR) continue
        if (!isRed && i - red < skipG) continue
        val rnd = java.util.Random((p.id.hashCode().toLong() shl 8 xor i.toLong()) * -7046029254386353131L); rnd.nextFloat()
        out += PlaceDot(Offset(x0 + rnd.nextFloat() * w, y0 + rnd.nextFloat() * h), isRed)
    }
    return out
}

/** Balão sem foto: vermelho com faixa diagonal = oculto (só dentro); verde com silhueta = aparece para fora, mas sem foto. */
internal fun DrawScope.drawBalloon(c: Offset, r: Float, hidden: Boolean) {
    if (hidden) {
        drawCircle(PrivColor, r, c)
        drawLine(Color.White, Offset(c.x - r * 0.7f, c.y + r * 0.7f), Offset(c.x + r * 0.7f, c.y - r * 0.7f), strokeWidth = r * 0.4f)
        drawCircle(Color.White, r, c, style = Stroke(r * 0.15f))
    } else {
        drawCircle(Color(0xFFE6EDF3), r, c)
        drawCircle(PubColor, r * 0.28f, Offset(c.x, c.y - r * 0.25f))
        drawArc(PubColor, 180f, 180f, true, Offset(c.x - r * 0.55f, c.y + r * 0.05f), Size(r * 1.1f, r * 0.9f))
        drawCircle(PubColor, r, c, style = Stroke(r * 0.2f))
    }
}

/** Legenda no rodapé do app. */
@Composable
fun Legend(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(Eo.Card).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(PubColor))
        Text(stringResource(R.string.legend_public), color = Eo.Text2, fontSize = 12.sp, maxLines = 1)
        Box(Modifier.size(10.dp).clip(CircleShape).background(PrivColor))
        Text(stringResource(R.string.legend_private), color = Eo.Text2, fontSize = 12.sp, maxLines = 1)
        Box(Modifier.size(10.dp).clip(CircleShape).background(Eo.Friend))
        Text(stringResource(R.string.legend_going), color = Eo.Text2, fontSize = 12.sp, maxLines = 1)
        Box(Modifier.size(width = 14.dp, height = 10.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2A3B4A)).border(BorderStroke(1.dp, Color(0xFF8FA3B5)), RoundedCornerShape(2.dp)))
        Text(stringResource(R.string.legend_place), color = Eo.Text2, fontSize = 12.sp, maxLines = 1)
    }
}

/**
 * Radar local: o mapa bem apagado ao fundo, eu no centro, o círculo do meu alcance (25, 50 ou 100 m) e as pessoas que estão dentro dele.
 * Ninguém aparece no ponto exato: cada um manda uma posição borrada que salta até 20 m ao acaso. De longe os públicos são
 * pontos verdes; chegando perto com o zoom (ou entrando no lugar) viram fotos. Os lugares são retângulos.
 */
@Composable
internal fun NearbyMap(s: Snap, onOpen: (PeerUi) -> Unit, onSelf: () -> Unit) {
    val place = s.place
    val people = s.people
    val selfThumb = s.myThumb
    val selfOn = s.presence != Presence.INVISIVEL
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    val hereLabel = stringResource(R.string.you_are_here)
    val vr = s.viewR                                              // 50 ou 100 m: o que eu escolhi enxergar
    var zoom by remember { mutableStateOf(18.3) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var selected by remember { mutableStateOf<String?>(null) }
    var pan by remember { mutableStateOf(Offset.Zero) }                 // quanto o mapa foi arrastado (metros), no máximo 100 m de mim
    val ppmRef = remember { floatArrayOf(1f) }
    val base = Places.loc ?: (-27.5954 to -48.5480)
    // o pulso só roda se existe lugar "quente"; parado, o radar não é redesenhado a cada quadro (deixava o toque dos botões lento)
    val anyHot = Places.view.any { it.lvl == 2 && it.total >= Geo.HOT_MIN }
    val pulse by (if (anyHot) rememberInfiniteTransition(label = "pulse").animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "p")
                  else remember { mutableStateOf(0f) })
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); nowMs = System.currentTimeMillis() } }
    // entrou num lugar: o zoom vem automático para perto
    // (ajustado mais abaixo, quando já sei o tamanho do lugar)
    // saiu do simulador: sai também do lugar de mentira
    LaunchedEffect(Places.sim) { if (!Places.sim && place?.vid?.startsWith("sim-") == true) Session.leavePlace() }

    Tiles.rev.let { }
    val places = Places.view
    // dentro de um lugar o mapa é DO lugar: a câmera fica no centro dele, as pessoas de dentro ficam dentro do retângulo,
    // e dá para passear (zoom e arrastar) por dentro e até passar das bordas para ver quem está fora.
    val mp = if (place != null) places.firstOrNull { it.id == place.mapId } else null
    val inMode = mp != null
    val (pe, pn) = if (mp != null) Geo.offsetM(base.first, base.second, mp.lat, mp.lng) else (0.0 to 0.0)
    val limX = (mp?.w ?: 0.0) / 2 + 60; val limY = (mp?.h ?: 0.0) / 2 + 60
    LaunchedEffect(place?.mapId, inMode, size.width > 0) {
        selected = null; pan = Offset.Zero
        zoom = if (mp != null && size.width > 0) {
            val ppm0 = Geo.pxPerM(18.3, base.first, density.toDouble())
            val fit = minOf(size.width * 0.85 / (mp.w * ppm0), size.height * 0.8 / (mp.h * ppm0))
            (18.3 + ln(fit) / ln(2.0)).coerceIn(17.0, 21.0).coerceAtLeast(Geo.PHOTO_ZOOM + 0.3)   // sempre perto o bastante para ver as fotos
        } else if (place != null) 19.2 else 18.3
    }
    val ppm = Geo.pxPerM(zoom, base.first, density.toDouble()).toFloat()
    ppmRef[0] = ppm
    // fora de um lugar: eu no centro inferior (arrastar só até 100 m). Dentro: o centro do lugar no meio da tela.
    val cx = if (inMode) size.width / 2f - ((pe + pan.x) * ppm).toFloat() else size.width / 2f - pan.x * ppm
    val cy = if (inMode) size.height / 2f + ((pn + pan.y) * ppm).toFloat() else size.height - 84f * density + pan.y * ppm
    /** Mantém um ponto (em metros) dentro do retângulo do meu lugar. */
    fun clampTo(pl: NearPlace, qe: Double, qn: Double, e: Double, n: Double, seed: Int): Pair<Double, Double> {
        val hw = maxOf(1.0, pl.w / 2 - 3); val hh = maxOf(1.0, pl.h / 2 - 3)
        val (le, ln0) = toLocal(pl, e - qe, n - qn)
        if (kotlin.math.abs(le) <= hw && kotlin.math.abs(ln0) <= hh) return e to n
        // a posição aproximada passou da borda: a pessoa continua dentro, num ponto qualquer (fixo) do lugar, sem amontoar na borda
        val rnd = java.util.Random(seed.toLong())
        val (we, wn) = fromLocal(pl, (rnd.nextDouble() * 2 - 1) * hw * 0.9, (rnd.nextDouble() * 2 - 1) * hh * 0.9)
        return (qe + we) to (qn + wn)
    }
    fun clampIn(e: Double, n: Double, seed: Int): Pair<Double, Double> = if (mp == null) (e to n) else clampTo(mp, pe, pn, e, n, seed)
    /** Posição aproximada de [p] em metros a partir de mim (sem posição, só acontece dentro do lugar: em volta de mim). */
    fun posOf(p: PeerUi): Pair<Double, Double> = if (p.lat.isNaN() || p.lng.isNaN()) {
        val h = p.pseudo.hashCode()
        val a = ((h shr 3) and 0xff) / 255.0 * 6.2832; val r = 12.0 + ((h shr 11) and 0xff) / 255.0 * 28.0
        (kotlin.math.cos(a) * r) to (kotlin.math.sin(a) * r)
    } else Geo.offsetM(base.first, base.second, p.lat, p.lng)
    /** O lugar a que uma pessoa "dentro" pertence: o mais perto cujo retângulo (com folga) a contém. Devolve também o centro (m). */
    fun placeFor(e: Double, n: Double): Triple<NearPlace, Double, Double>? =
        places.mapNotNull { pl ->
            val (qe, qn) = Geo.offsetM(base.first, base.second, pl.lat, pl.lng)
            val (le, ln0) = toLocal(pl, e - qe, n - qn)
            if (kotlin.math.abs(le) <= pl.w / 2 + 60 && kotlin.math.abs(ln0) <= pl.h / 2 + 60) Triple(pl, qe, qn) else null
        }.minByOrNull { (_, qe, qn) -> (e - qe) * (e - qe) + (n - qn) * (n - qn) }
    val myPt = if (inMode) Offset(cx + pe.toFloat() * ppm, cy - pn.toFloat() * ppm) else Offset(cx, cy)   // dentro: eu no centro do lugar
    val close = zoom >= Geo.PHOTO_ZOOM
    val dpm = ppm / density                                              // dp por metro neste zoom: gente e círculo seguem a escala do mapa
    val av = (dpm * 2.5).coerceIn(30.0, 96.0).dp                        // foto: cresce com o zoom (sem teto de zoom), entre 30 e 96 dp
    // casa cheia: as pessoas de dentro encolhem para caber; sem sobreposição (elas desviam umas das outras)
    val insideN = if (inMode) people.count { it.inside } + 1 else 0
    val fitPx = if (mp != null && insideN > 0) sqrt((mp.w * ppm) * (mp.h * ppm) * 0.5 / insideN) else 1e9
    val avIn = minOf(av.value.toDouble(), maxOf(14.0, fitPx / density)).dp
    val cur = remember { HashMap<String, DoubleArray>() }
    val tgt = remember { HashMap<String, DoubleArray>() }
    val geo = remember { DoubleArray(7) }
    var frame by remember { mutableIntStateOf(0) }
    if (mp != null) {
        val diaM = avIn.value.toDouble() * density / ppm
        geo[0] = pe; geo[1] = pn; geo[2] = mp.w; geo[3] = mp.h; geo[4] = mp.a; geo[5] = diaM
        geo[6] = (avIn.value.toDouble() / 2 + 24.0) * density / ppm      // distância mínima entre mim (48 dp) e cada pessoa
    }
    tgt.clear()
    // a multidão de dentro só anima enquanto alguém ainda está se acomodando; parada, o radar não redesenha a cada quadro
    val crowdKey = people.filter { it.inside }.joinToString(",") { "${it.pseudo}:${it.lat}:${it.lng}" }
    LaunchedEffect(inMode, crowdKey, avIn) {
        if (inMode) {
            var last = 0L
            var still = 0
            while (still < 45) {                                         // ~1,5 s sem movimento: para
                androidx.compose.runtime.withFrameNanos { t ->
                    if (last == 0L) last = t
                    val acc = (t - last) / 1e9
                    if (acc >= 0.033) {                                  // ~30 quadros/s
                        last = t
                        val before = cur.values.sumOf { it[0] + it[1] }
                        stepCrowd(cur, tgt, geo, acc.coerceIn(0.0, 0.05)); frame++
                        still = if (kotlin.math.abs(cur.values.sumOf { it[0] + it[1] } - before) < 0.01 && cur.size == tgt.size) still + 1 else 0
                    }
                }
            }
        } else cur.clear()
    }
    val dt = (dpm * 1.2).coerceIn(10.0, 16.0).dp                        // bolinha
    fun at(e: Double, n: Double) = Offset(cx + e.toFloat() * ppm, cy - n.toFloat() * ppm)

    /** (lugar, centro na tela, espaço máximo) com cada lugar limitado pela metade da distância até o vizinho. */
    fun layout(): List<Triple<NearPlace, Offset, Float>> {
        val spots = places.map { pl -> val (e, n) = Geo.offsetM(base.first, base.second, pl.lat, pl.lng); val o = at(e, n); Spot(pl, o.x.toDouble(), o.y.toDouble()) }
        return Geo.group(spots, 1.0).flatMap { g -> g.members.map { m -> val s = spots.first { it.place === m }; Triple(m, Offset(s.x.toFloat(), s.y.toFloat()), g.maxR.toFloat().coerceIn(4f * density, 1e5f)) } }
    }

    // quem eu já vejo como pessoa sai dos pontinhos do lugar (a contagem total do lugar continua a mesma)
    val seenRed = HashMap<String, Int>(); val seenGreen = HashMap<String, Int>()
    if (!inMode) for (p in people) {
        if (!p.inside) continue
        val (e0, n0) = posOf(p); val pl = placeFor(e0, n0)?.first ?: continue
        val m = if (p.vis) seenGreen else seenRed
        m[pl.id] = (m[pl.id] ?: 0) + 1
    }
    // contagens: gente no meu raio (balões) e gente solta até 100 m
    val inRadiusCount = if (inMode) 0 else people.count { val (e, n) = posOf(it); sqrt(e * e + n * n) <= vr } +
        layout().sumOf { (pl, c, mh) ->
            val (hw, hh) = placeHalf(pl, ppm, mh, density)
            if (hw < 14f * density) 0 else placeDots(pl, c, hw, hh, density, seenRed[pl.id] ?: 0, seenGreen[pl.id] ?: 0).count { val q = rotPt(it.pos, c, -pl.a.toFloat()); kotlin.math.hypot(q.x - myPt.x, q.y - myPt.y) <= vr * ppm }
        }
    val looseCount = if (inMode) 0 else s.loose100

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(Eo.Bg).border(BorderStroke(1.dp, Eo.Border), RoundedCornerShape(28.dp)).onSizeChanged { size = it },
    ) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(inMode, limX, limY) {
                    detectTransformGestures { _, p, g, _ ->
                        zoom = (zoom + ln(g.toDouble()) / ln(2.0)).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        val np = Offset(pan.x - p.x / ppmRef[0], pan.y + p.y / ppmRef[0])
                        if (inMode) pan = Offset(np.x.toDouble().coerceIn(-limX, limX).toFloat(), np.y.toDouble().coerceIn(-limY, limY).toFloat())
                        else {
                            val d = sqrt(np.x * np.x + np.y * np.y)
                            pan = if (d > Geo.VIEW_M) Offset((np.x * Geo.VIEW_M / d).toFloat(), (np.y * Geo.VIEW_M / d).toFloat()) else np
                        }
                    }
                }
                .pointerInput(places, zoom, size) {
                    detectTapGestures { off ->
                        val hit = layout().firstOrNull { (p, c, mh) ->
                            val (hw, hh) = placeHalf(p, ppm, mh, density)
                            val q = rotPt(off, c, p.a.toFloat())                // toque no sistema do retângulo girado
                            kotlin.math.abs(q.x - c.x) <= hw + 6 * density && kotlin.math.abs(q.y - c.y) <= hh + 6 * density
                        }
                        selected = hit?.first?.id
                    }
                },
        ) {
            // mapa de fundo, bem apagado
            val z = floor(zoom).toInt().coerceIn(2, 19)
            val tilePx = 256.0 * 2.0.pow(zoom - z) * density
            val wx = Geo.worldX(base.second, z.toDouble()) / 256.0; val wy = Geo.worldY(base.first, z.toDouble()) / 256.0
            val max = (1 shl z) - 1
            for (tx in floor(wx - cx / tilePx).toInt()..floor(wx + (size.width - cx) / tilePx).toInt()) {
                for (ty in floor(wy - cy / tilePx).toInt()..floor(wy + (size.height - cy) / tilePx).toInt()) {
                    if (ty < 0 || ty > max) continue
                    val img = Tiles.get(z, ((tx % (max + 1)) + max + 1) % (max + 1), ty) ?: continue
                    drawImage(
                        img, IntOffset.Zero, IntSize(img.width, img.height),
                        IntOffset((cx + (tx - wx) * tilePx).roundToInt(), (cy + (ty - wy) * tilePx).roundToInt()),
                        IntSize(tilePx.roundToInt() + 1, tilePx.roundToInt() + 1), alpha = 0.32f, colorFilter = darkMap,
                    )
                }
            }
            // círculo do meu alcance (25, 50 ou 100 m), em tamanho real no mapa e sempre em volta de mim, dentro ou fora de um lugar
            val ring = vr.toFloat() * ppm
            drawCircle(Eo.On.copy(alpha = 0.07f), ring, myPt)
            drawCircle(Eo.On.copy(alpha = 0.55f), ring, myPt, style = Stroke(1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f * density, 8f * density))))
            val mr = measurer.measure("$vr m", TextStyle(color = Eo.On, fontSize = 12.sp))
            drawText(mr, topLeft = Offset(myPt.x - mr.size.width / 2f, myPt.y - ring - mr.size.height - 2f * density))
            for ((p, c, mh) in layout().sortedBy { it.first.id == selected }) {
                if (c.x < -300f || c.y < -300f || c.x > size.width + 300f || c.y > size.height + 300f) continue
                drawPlaceRect(p, c, ppm, mh, measurer, p.id == selected, pulse, mine = place?.mapId == p.id, hereLabel = hereLabel, crowd = place?.mapId != p.id,
                    me = myPt, rPx = vr * ppm, seenRed = seenRed[p.id] ?: 0, seenGreen = seenGreen[p.id] ?: 0)
            }
        }

        // eu: sempre no centro
        Column(
            Modifier.offset { IntOffset((myPt.x - 30.dp.toPx()).roundToInt(), (myPt.y - 30.dp.toPx()).roundToInt()) }.width(60.dp).clickable { onSelf() },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val selfHidden = place != null && !selfOn
            Box(contentAlignment = Alignment.Center) {
                Box(Modifier.size(64.dp).clip(CircleShape).background((if (selfHidden) PrivColor else Eo.On).copy(alpha = 0.14f)))   // halo suave: "é você"
                if (selfThumb != null && selfThumb.isNotEmpty()) Avatar(selfThumb, stringResource(R.string.me), 48.dp, ring = Eo.Text)
                else Box(Modifier.size(48.dp).clip(CircleShape).background(Eo.Card).border(BorderStroke(2.dp, Eo.Text), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Person, stringResource(R.string.me), tint = Eo.Text2, modifier = Modifier.size(26.dp))
                }
                // foto oculta: a minha também fica com a faixa
                if (selfHidden) Canvas(Modifier.size(48.dp)) {
                    drawCircle(PrivColor.copy(alpha = 0.55f), this.size.width / 2f)
                    drawLine(Color.White, Offset(this.size.width * 0.18f, this.size.height * 0.82f), Offset(this.size.width * 0.82f, this.size.height * 0.18f), strokeWidth = this.size.width * 0.16f)
                    drawCircle(Color.White, this.size.width / 2f - 1f, style = Stroke(this.size.width * 0.05f))
                }
            }
            Text(
                stringResource(if (selfHidden) R.string.you_hidden_inside else if (place != null) R.string.you_inside else if (selfOn) R.string.you else R.string.you_invisible),
                color = if (selfOn || place != null) Eo.Bg else Eo.Text, fontSize = 12.sp, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (selfHidden) Eo.Danger else if (selfOn || place != null) Eo.On else Eo.Elev).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }

        // pessoas reais por perto, até o meu alcance (posição borrada do GPS; dentro do lugar, sem posição, em volta de mim)
        for (p in people.sortedBy { it.pseudo }) key(p.pseudo) {
            val (e0, n0) = posOf(p)
            val inside = p.inside
            // quem está dentro de um lugar fica DENTRO do retângulo dele (a posição borrada pode passar da borda)
            val (e, n) = if (inside) {
                if (inMode) clampIn(e0, n0, p.pseudo.hashCode())
                else placeFor(e0, n0)?.let { (pl, qe, qn) -> clampTo(pl, qe, qn, e0, n0, p.pseudo.hashCode()) } ?: (e0 to n0)
            } else (e0 to n0)
            if ((inMode && inside) || sqrt(e0 * e0 + n0 * n0) <= vr) {
            // anda devagar de um ponto ao próximo (o ponto novo vem a cada envio, dentro de 20 m)
            val ae by animateFloatAsState(e.toFloat(), tween(3500), label = "e")
            val an by animateFloatAsState(n.toFloat(), tween(3500), label = "n")
            val o = at(ae.toDouble(), an.toDouble())
            val collide = inMode && inside
            if (collide) tgt[p.pseudo] = doubleArrayOf(e, n)
            /** Onde a pessoa está agora: dentro do lugar vem da simulação que as separa; fora, da animação simples. */
            fun now(): Offset = if (collide) { frame.let { }; cur[p.pseudo]?.let { at(it[0], it[1]) } ?: o } else o
            val sz = if (collide) avIn else av
            val couple = p.coupleId.isNotEmpty()
            when {
                // eu estou dentro e só para quem está dentro: quem está fora aparece com a foto coberta por uma faixa (quem vê é visto)
                place != null && !p.seesPhoto && close -> Canvas(Modifier.offset { val q = now(); IntOffset((q.x - (sz / 2).toPx()).roundToInt(), (q.y - (sz / 2).toPx()).roundToInt()) }.size(sz)) {
                    drawBalloon(Offset(this.size.width / 2f, this.size.height / 2f), this.size.width / 2f - 2f, true)
                }
                // dentro de um lugar e sem aceitar ser visto de fora: balão vermelho com faixa, sem foto
                inside && !inMode && !p.vis -> Canvas(Modifier.offset { IntOffset((o.x - 12.dp.toPx()).roundToInt(), (o.y - 12.dp.toPx()).roundToInt()) }.size(24.dp)) {
                    drawBalloon(Offset(this.size.width / 2f, this.size.height / 2f), this.size.width / 2f - 1f, true)
                }
                !p.seesPhoto -> Box(Modifier.offset { val q = now(); IntOffset((q.x - (dt / 2).toPx()).roundToInt(), (q.y - (dt / 2).toPx()).roundToInt()) }.size(dt).clip(CircleShape).background(Eo.On.copy(alpha = 0.55f)).let { m -> if (inside) m.border(BorderStroke(2.dp, Eo.On), CircleShape) else m })
                !close -> Box(
                    Modifier.offset { val q = now(); IntOffset((q.x - (dt / 2).toPx()).roundToInt(), (q.y - (dt / 2).toPx()).roundToInt()) }.size(dt).clip(CircleShape)
                        .background(PubColor).border(BorderStroke(1.5.dp, Color.White), CircleShape).clickable { zoom = Geo.PHOTO_ZOOM + 0.3 },
                )
                else -> Column(
                    Modifier.offset { val q = now(); IntOffset((q.x - (sz / 2).toPx()).roundToInt(), (q.y - (sz / 2).toPx()).roundToInt()) }.clickable { onOpen(p) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // dentro do lugar: contorno da mesma cor do lugar (verde grosso). Quem está fora, contorno fino e neutro.
                    if (inside) Avatar(p.thumb, p.nick.ifBlank { "?" }, sz, ring = Eo.On, ringWidth = (sz.value / 12.0).coerceIn(2.0, 5.0).dp)
                    else Avatar(p.thumb, p.nick.ifBlank { "?" }, sz, ring = if (p.friend) Eo.Friend else if (place != null) Eo.Text2 else if (couple) Eo.Text else PubColor)
                }
            }
            }
        }

        // gente solta além do meu raio (até 100 m): só pontinhos, que se mexem como os balões
        if (!inMode) for (p in s.far.sortedBy { it.pseudo }) key("far${p.pseudo}") {
            val (e, n) = posOf(p)
            val ae by animateFloatAsState(e.toFloat(), tween(3500), label = "fe")
            val an by animateFloatAsState(n.toFloat(), tween(3500), label = "fn")
            val o = at(ae.toDouble(), an.toDouble())
            Box(Modifier.offset { IntOffset((o.x - 4.dp.toPx()).roundToInt(), (o.y - 4.dp.toPx()).roundToInt()) }.size(8.dp).clip(CircleShape).background(PubColor))
        }

        // quem o radar do servidor achou perto mas não mandou perfil (ex.: PWA do iPhone): só um ponto
        if (!inMode) for (d in s.dots) key("dot${d.id}") {
            val ae by animateFloatAsState(d.east.toFloat(), tween(2500), label = "de")
            val an by animateFloatAsState(d.north.toFloat(), tween(2500), label = "dn")
            val o = at(ae.toDouble(), an.toDouble())
            Box(Modifier.offset { IntOffset((o.x - 4.dp.toPx()).roundToInt(), (o.y - 4.dp.toPx()).roundToInt()) }.size(8.dp).clip(CircleShape).background(PubColor))
        }

        // simulador: gente de mentira andando perto, para ver o radar cheio
        if (Places.sim && !inMode) for (sp in Sim.people()) key("sim${sp.id}") {
            val (e, n) = Sim.where(sp, nowMs)
            val dSim = sqrt(e * e + n * n)
            if (dSim <= 300.0) {
            val ae by animateFloatAsState(e.toFloat(), tween(3500), label = "se")
            val an by animateFloatAsState(n.toFloat(), tween(3500), label = "sn")
            val o = at(ae.toDouble(), an.toDouble())
            if (dSim > vr) Box(Modifier.offset { IntOffset((o.x - 4.dp.toPx()).roundToInt(), (o.y - 4.dp.toPx()).roundToInt()) }.size(8.dp).clip(CircleShape).background(PubColor))
            else if (!close || !selfOn) Box(Modifier.offset { IntOffset((o.x - 7.dp.toPx()).roundToInt(), (o.y - 7.dp.toPx()).roundToInt()) }.size(14.dp).clip(CircleShape).background(PubColor).border(BorderStroke(1.5.dp, Color.White), CircleShape))
            else Box(
                Modifier.offset { IntOffset((o.x - 16.dp.toPx()).roundToInt(), (o.y - 16.dp.toPx()).roundToInt()) }.size(32.dp).clip(CircleShape).background(Eo.Card).border(BorderStroke(3.dp, PubColor), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Person, stringResource(R.string.sim_person), tint = Eo.Text2, modifier = Modifier.size(18.dp)) }
            }
        }

        // alcance rápido: 50 ou 100 m, sem sair do radar
        Row(Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(20.dp)).background(Eo.Card).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            Reach.LEVELS.forEach { m ->
                val on = vr == m
                Text(stringResource(R.string.meters, m), color = if (on) Eo.Bg else Eo.Text2, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Eo.On else Color.Transparent).clickable { Session.setViewR(m) }.padding(horizontal = 11.dp, vertical = 7.dp))
            }
        }
        // zoom
        Column(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = { pan = Offset.Zero }, modifier = Modifier.size(44.dp).clip(CircleShape).background(Eo.Card).border(BorderStroke(1.dp, Eo.Border), CircleShape)) { Icon(Icons.Outlined.MyLocation, stringResource(R.string.cd_back_to_me), tint = Eo.Text) }
            IconButton(onClick = { zoom = (zoom + 0.7).coerceAtMost(MAX_ZOOM) }, modifier = Modifier.size(44.dp).clip(CircleShape).background(Eo.Card).border(BorderStroke(1.dp, Eo.Border), CircleShape)) { Icon(Icons.Outlined.Add, stringResource(R.string.cd_zoom_in), tint = Eo.Text) }
            IconButton(onClick = { zoom = (zoom - 0.7).coerceAtLeast(MIN_ZOOM) }, modifier = Modifier.size(44.dp).clip(CircleShape).background(Eo.Card).border(BorderStroke(1.dp, Eo.Border), CircleShape)) { Icon(Icons.Outlined.Remove, stringResource(R.string.cd_zoom_out), tint = Eo.Text) }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!close && selfOn && people.isNotEmpty()) Text(stringResource(R.string.zoom_for_photos), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Eo.Card).padding(horizontal = 10.dp, vertical = 4.dp))
            if (!inMode) Text(stringResource(R.string.radius_counts, vr, inRadiusCount, looseCount), color = Eo.Text, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Eo.Card).padding(horizontal = 10.dp, vertical = 4.dp))
        }

        // lugar tocado
        val sel = places.firstOrNull { it.id == selected }
        if (sel != null) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)) {
            EoCard(elevated = true) {
                Text(sel.name.ifBlank { stringResource(R.string.area) }, color = Eo.Text, fontSize = 18.sp)
                Text(placeLine(LocalContext.current, sel), color = Eo.Text2, fontSize = 13.sp)
                val dentro = place?.mapId == sel.id
                Text(stringResource(if (dentro) R.string.you_are_inside else R.string.you_are_outside), color = if (dentro) Eo.On else Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(8.dp))
                PlaceActions(sel, s) { p ->
                    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Geo.routeUri(p.lat, p.lng)))) }
                    catch (_: Exception) { Session.say(R.string.err_no_maps) }
                }
                Spacer(Modifier.height(6.dp))
                EoGhostButton(stringResource(R.string.close), { selected = null }, Modifier.fillMaxWidth())
            }
        }
    }
}

private fun Double.pow(x: Double) = Math.pow(this, x)

/** Zoom máximo: não há limite prático; o mapa de fundo só tem detalhe até o 19 e depois fica ampliado, mas o resto continua nítido. */
internal const val MAX_ZOOM = 26.0
internal const val MIN_ZOOM = 17.0     // cabe o alcance de 100 m

