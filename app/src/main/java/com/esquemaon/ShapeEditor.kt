package com.esquemaon

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.esquemaon.core.Geo
import com.esquemaon.core.NearPlace
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/** Gerente: pede o código (uma vez) e abre o ajuste de tamanho e giro do retângulo do lugar sobre o mapa. */
@Composable
internal fun ShapeEditorFlow(p: NearPlace, onClose: () -> Unit) {
    val key = "mgr_${p.id}"
    var code by remember { mutableStateOf(Prefs.getString(key, "")) }
    if (code.isEmpty()) {
        var typed by remember { mutableStateOf("") }
        var bad by remember { mutableStateOf(false) }
        Dialog(onDismissRequest = onClose) {
            EoCard(elevated = true) {
                Text("Ajustar o lugar", color = Eo.Text, fontSize = 18.sp)
                Text("Só o gerente credenciado pode mudar o tamanho de ${p.name.ifBlank { "este lugar" }}. Digite o código do gerente (o mesmo do painel).", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                OutlinedTextField(typed, { typed = it.take(40); bad = false }, label = { Text("Código do gerente") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                if (bad) Text("Código inválido para este lugar.", color = Eo.Danger, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoButton("Continuar", { Places.checkManager(p.id, typed.trim()) { ok -> if (ok) { Prefs.putString(key, typed.trim()); code = typed.trim() } else bad = true } }, enabled = typed.isNotBlank())
                    EoGhostButton("Cancelar", onClose)
                }
            }
        }
    } else ShapeEditor(p, code, onBadCode = { Prefs.putString(key, ""); code = "" }, onClose = onClose)
}

private enum class Grip { NONE, RIGHT, LEFT, TOP, BOTTOM, TURN }

/**
 * Editor sobre o mapa real: arraste as bordas (círculos nas laterais) para mudar largura e altura, e o círculo de cima
 * para girar. 8 a 200 m. O servidor recusa se o retângulo invadir outro lugar credenciado.
 */
@Composable
private fun ShapeEditor(p: NearPlace, code: String, onBadCode: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    var w by remember { mutableStateOf(p.w) }
    var h by remember { mutableStateOf(p.h) }
    var a by remember { mutableStateOf(p.a) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var grip by remember { mutableStateOf(Grip.NONE) }
    var saving by remember { mutableStateOf(false) }
    // a vista fica parada: cabe um quadrado de pelo menos 100 m (ou 2,4 vezes o lado maior de quando abriu)
    val span = remember { max(100.0, 2.4 * max(p.w, p.h)) }
    val ppm = if (size.width > 0) (minOf(size.width, size.height) / span).toFloat() else 1f
    val zoom = if (size.width > 0) ln(ppm.toDouble() / Geo.pxPerM(0.0, p.lat, density.toDouble())) / ln(2.0) else 18.0
    val cx = size.width / 2f; val cy = size.height / 2f
    val c = Offset(cx, cy)
    val turnDist = 30f * density

    fun handle(g: Grip): Offset = when (g) {
        Grip.RIGHT -> rotPt(Offset(cx + (w / 2).toFloat() * ppm, cy), c, -a.toFloat())
        Grip.LEFT -> rotPt(Offset(cx - (w / 2).toFloat() * ppm, cy), c, -a.toFloat())
        Grip.TOP -> rotPt(Offset(cx, cy - (h / 2).toFloat() * ppm), c, -a.toFloat())
        Grip.BOTTOM -> rotPt(Offset(cx, cy + (h / 2).toFloat() * ppm), c, -a.toFloat())
        else -> rotPt(Offset(cx, cy - (h / 2).toFloat() * ppm - turnDist), c, -a.toFloat())
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Eo.Bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ajustar ${p.name.ifBlank { "o lugar" }}", color = Eo.Text, fontSize = 18.sp)
            Text("Arraste os círculos das laterais para mudar a largura e a altura, e o círculo de cima para girar.", color = Eo.Text2, fontSize = 12.sp)
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Eo.Card).onSizeChanged { size = it }) {
                Canvas(
                    Modifier.fillMaxSize().pointerInput(size, ppm) {
                        detectDragGestures(
                            onDragStart = { off ->
                                val near = listOf(Grip.TURN, Grip.RIGHT, Grip.LEFT, Grip.TOP, Grip.BOTTOM).minByOrNull { g -> (handle(g) - off).getDistance() }
                                grip = if (near != null && (handle(near) - off).getDistance() <= 44f * density) near else Grip.NONE
                            },
                            onDragEnd = { grip = Grip.NONE }, onDragCancel = { grip = Grip.NONE },
                        ) { change, _ ->
                            change.consume()
                            val pos = change.position
                            val loc = rotPt(pos, c, a.toFloat())                                // posição no sistema do retângulo girado
                            when (grip) {
                                Grip.RIGHT, Grip.LEFT -> w = (2.0 * abs(loc.x - cx) / ppm).coerceIn(8.0, 200.0)
                                Grip.TOP, Grip.BOTTOM -> h = (2.0 * abs(loc.y - cy) / ppm).coerceIn(8.0, 200.0)
                                Grip.TURN -> {
                                    var deg = Math.toDegrees(atan2((cy - pos.y).toDouble(), (pos.x - cx).toDouble())) - 90.0
                                    deg = ((deg % 360.0) + 540.0) % 360.0 - 180.0
                                    for (snap in listOf(0.0, 90.0, -90.0, 180.0, -180.0)) if (abs(deg - snap) < 3.0) deg = snap
                                    a = deg
                                }
                                Grip.NONE -> {}
                            }
                        }
                    },
                ) {
                    // mapa de verdade ao fundo
                    val z = floor(zoom).toInt().coerceIn(2, 19)
                    val tilePx = 256.0 * Math.pow(2.0, zoom - z) * density
                    val wx = Geo.worldX(p.lng, z.toDouble()) / 256.0; val wy = Geo.worldY(p.lat, z.toDouble()) / 256.0
                    val mx = (1 shl z) - 1
                    for (tx in floor(wx - cx / tilePx).toInt()..floor(wx + (size.width - cx) / tilePx).toInt()) {
                        for (ty in floor(wy - cy / tilePx).toInt()..floor(wy + (size.height - cy) / tilePx).toInt()) {
                            if (ty < 0 || ty > mx) continue
                            val img = Tiles.get(z, ((tx % (mx + 1)) + mx + 1) % (mx + 1), ty) ?: continue
                            drawImage(
                                img, IntOffset.Zero, IntSize(img.width, img.height),
                                IntOffset((cx + (tx - wx) * tilePx).roundToInt(), (cy + (ty - wy) * tilePx).roundToInt()),
                                IntSize(tilePx.roundToInt() + 1, tilePx.roundToInt() + 1), alpha = 0.7f,
                            )
                        }
                    }
                    val hw = (w / 2).toFloat() * ppm; val hh = (h / 2).toFloat() * ppm
                    rotate(-a.toFloat(), c) {
                        drawRoundRect(Color(0xFFE6EDF3).copy(alpha = 0.35f), Offset(cx - hw, cy - hh), Size(2 * hw, 2 * hh), CornerRadius(3f * density, 3f * density))
                        drawRoundRect(Eo.On, Offset(cx - hw, cy - hh), Size(2 * hw, 2 * hh), CornerRadius(3f * density, 3f * density), style = Stroke(3f * density))
                    }
                    // haste e círculo de giro
                    drawLine(Eo.On, handle(Grip.TOP), handle(Grip.TURN), strokeWidth = 2f * density)
                    drawCircle(Eo.On, 4f * density, c)
                    for (g in Grip.values()) if (g != Grip.NONE) {
                        val r = if (g == grip) 15f * density else 12f * density
                        drawCircle(Color.White, r, handle(g)); drawCircle(if (g == Grip.TURN) Eo.Friend else Eo.On, r - 3f * density, handle(g))
                    }
                }
            }
            Text("Largura ${"%.0f".format(w)} m · Altura ${"%.0f".format(h)} m · Giro ${"%.0f".format(a)}°", color = Eo.Text, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EoButton(if (saving) "Salvando…" else "Salvar", {
                    saving = true
                    Places.saveShape(p.id, code, w, h, a) { res ->
                        saving = false
                        when (res) {
                            204 -> { Toast.makeText(ctx, "Tamanho do lugar salvo.", Toast.LENGTH_SHORT).show(); Places.refresh(ctx); onClose() }
                            409 -> Toast.makeText(ctx, "Esse tamanho invade outro lugar credenciado. Diminua um pouco ou gire.", Toast.LENGTH_LONG).show()
                            403 -> { Toast.makeText(ctx, "Código do gerente inválido.", Toast.LENGTH_LONG).show(); onBadCode() }
                            else -> Toast.makeText(ctx, "Não consegui salvar. Confira a internet e tente de novo.", Toast.LENGTH_LONG).show()
                        }
                    }
                }, Modifier.weight(1f), enabled = !saving)
                EoGhostButton("Zerar giro", { a = 0.0 }, Modifier.weight(1f))
                EoGhostButton("Cancelar", onClose, Modifier.weight(1f))
            }
        }
    }
}
