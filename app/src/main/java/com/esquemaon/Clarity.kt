package com.esquemaon

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.core.Vis
import com.esquemaon.mesh.MeshState

/** Faixa fixa quando o simulador está ligado: tudo o que aparece é de mentira. */
@Composable
fun SimBanner(modifier: Modifier = Modifier) {
    if (!Places.sim) return
    Row(
        modifier.fillMaxWidth().background(Eo.Danger.copy(alpha = 0.9f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("SIMULADOR LIGADO: pessoas e fotos fictícias. Mande esquema e veja o que acontece", color = Eo.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text("DESLIGAR", color = Eo.Text, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Places.toggleSim(false) }.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

/** "Como você aparece?": aparece antes do primeiro ON e pode ser aberta de novo pelo chip. */
@Composable
fun VisDialog(first: Boolean, onDone: () -> Unit) {
    var sel by remember { mutableStateOf(if (Session.visChosen) Session.visMode else Vis.PONTO.code) }
    var r by remember { mutableStateOf(Session.viewR) }
    var ok by remember { mutableStateOf(!first) }
    Dialog(onDismissRequest = { if (!first) onDone() }) {
        EoCard {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Como você aparece?", color = Eo.Text, fontSize = 20.sp)
                Text("Lembra de ver alguém interessante na festa e pedir para uma amiga ir lá fazer o esquema? O app é essa amiga, e ela só leva recado entre quem se mostra. Dentro de um lugar, todo mundo se vê. Aqui você escolhe como aparece FORA de um lugar. Todo mundo aqui quer se relacionar: pode ser um papo, uma dança ou algo a mais, sem pressão.", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                Vis.entries.forEach { v ->
                    val on = sel == v.code
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (on) Eo.On.copy(alpha = 0.14f) else Eo.Elev)
                            .border(BorderStroke(if (on) 2.dp else 1.dp, if (on) Eo.On else Eo.Text2.copy(alpha = 0.3f)), RoundedCornerShape(14.dp))
                            .clickable { sel = v.code }.padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (v == Vis.PONTO) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, tint = if (on) Eo.On else Eo.Text2, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(v.title + if (v == Vis.PONTO) "  · padrão" else "", color = Eo.Text, fontSize = 15.sp)
                        }
                        Text(v.desc, color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                Text("Até que distância você enxerga, fora de um lugar?", color = Eo.Text, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    Vis.R_LEVELS.forEach { m ->
                        if (r == m) EoButton("$m m", { r = m }, Modifier.weight(1f)) else EoGhostButton("$m m", { r = m }, Modifier.weight(1f))
                    }
                }
                Text("Duas pessoas se veem dentro do menor alcance entre as duas. Você escolhe 25, 50 ou 100 m e pode trocar rápido no próprio radar.", color = Eo.Text2, fontSize = 11.sp)
                if (first) Row(Modifier.fillMaxWidth().clickable { ok = !ok }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (ok) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null, tint = if (ok) Eo.On else Eo.Text2)
                    Spacer(Modifier.width(8.dp))
                    Text("Combinado: não é não. Se a pessoa recusar ou não responder, eu respeito e sigo em frente.", color = Eo.Text, fontSize = 13.sp)
                }
                Text("Você pode mudar isso a qualquer hora, no chip \"Você:\" do radar ou em Ajustes.", color = Eo.Text2, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoButton(if (first) "Continuar" else "Salvar", { Session.viewR = r; Session.visMode = sel; Prefs.putBool("rule_ok", true); onDone() }, enabled = ok)
                    if (!first) EoGhostButton("Cancelar", onDone)
                }
            }
        }
    }
}

/** Resumo de uma linha: como eu apareço agora. Toque para mudar. */
@Composable
fun VisChip(on: Boolean, inPlace: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val v = Session.vis
    val txt = when {
        !on -> "Você: oculto · radar desligado"
        inPlace -> "Você: visível aqui dentro · fora: " + if (v == Vis.VISIVEL && Session.engine?.showOutside == true) "com foto" else "só ponto"
        v == Vis.PONTO -> "Você: ponto sem foto · alcance ${Session.viewR} m"
        else -> "Você: visível com foto · alcance ${Session.viewR} m"
    }
    val vis = on && (inPlace || v == Vis.VISIVEL)
    Row(
        modifier.clip(RoundedCornerShape(20.dp)).background(Eo.Elev).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (vis) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null, tint = if (vis) Eo.On else Eo.Text2, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(txt, color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(6.dp))
        Text("mudar", color = Eo.On, fontSize = 12.sp)
    }
}

/** Lista única do que falta para ficar ON, com um botão que resolve o primeiro item. */
@Composable
fun ReadyChecklist(ctx: android.content.Context, modifier: Modifier = Modifier) {
    val p = Session.profile
    val bt = MeshState.meshOnline.value
    val gps = Places.loc != null
    val foto = Session.photoOk()
    val perfil = p.nick.isNotBlank() && p.interests.isNotEmpty() && p.adult
    val items = listOf(
        Triple("Bluetooth", bt) { try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} },
        Triple("GPS", gps) { Places.locate(ctx) {} },
        Triple("Foto de hoje", foto) { Session.goTab = 2 },
        Triple("Perfil", perfil) { Session.goTab = 2 },
    )
    val first = items.firstOrNull { !it.second }
    if (first == null) return
    EoCard(modifier) {
        Text("Falta pouco para ficar ON", color = Eo.Text, fontSize = 14.sp)
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items.forEach { (n, ok, _) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (ok) Icons.Outlined.Check else Icons.Outlined.Close, null, tint = if (ok) Eo.On else Eo.Danger, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp)); Text(n, color = if (ok) Eo.Text else Eo.Text2, fontSize = 12.sp)
                }
            }
        }
        EoGhostButton("Resolver: ${first.first}", first.third, Modifier.fillMaxWidth())
    }
}

@Composable
fun GlossaryDialog(onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        EoCard {
            Text("Como funciona, em 6 linhas", color = Eo.Text, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            listOf(
                "ON = você entra no radar e vê quem está por perto. OFF = você some.",
                "Ponto = alguém por perto, sempre com posição aproximada. Foto só de quem está visível: quem vê é visto.",
                "Lugar = retângulo no mapa. Verde: público. Vermelho: privado.",
                "Esquema = você chama a pessoa pela foto. Sem foto, sem esquema. Se ela aceitar, vocês combinam de se encontrar ali mesmo.",
                "Sem resposta é normal: o interesse some sozinho e ninguém fica sabendo.",
                "Não é não. Dá para denunciar e bloquear a qualquer momento.",
            ).forEach { Text("• $it", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp)) }
            Spacer(Modifier.height(8.dp))
            EoButton("Entendi", onClose)
        }
    }
}

/** Botão pequeno em texto, para faixas compactas. */
@Composable
fun MiniBtn(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).background(Eo.Elev).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Eo.Text, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text(text, color = Eo.Text, fontSize = 12.sp, maxLines = 1)
    }
}

/** Olho que anima: aberto e verde (sem corte) ou fechado e vermelho (com o corte riscando por cima). */
@Composable
fun EyeToggleIcon(open: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val cut by androidx.compose.animation.core.animateFloatAsState(if (open) 0f else 1f, androidx.compose.animation.core.tween(160), label = "cut")
    androidx.compose.foundation.Canvas(modifier.size(22.dp)) {
        val w = size.width; val h = size.height; val sw = w * 0.1f
        val eye = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.04f, h * 0.5f)
            cubicTo(w * 0.28f, h * 0.12f, w * 0.72f, h * 0.12f, w * 0.96f, h * 0.5f)
            cubicTo(w * 0.72f, h * 0.88f, w * 0.28f, h * 0.88f, w * 0.04f, h * 0.5f)
            close()
        }
        drawPath(eye, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(sw, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        drawCircle(tint, w * 0.15f, androidx.compose.ui.geometry.Offset(w / 2f, h / 2f))
        if (cut > 0.01f) {
            val a = androidx.compose.ui.geometry.Offset(w * 0.14f, h * 0.1f); val b = androidx.compose.ui.geometry.Offset(w * 0.86f, h * 0.9f)
            val e = androidx.compose.ui.geometry.Offset(a.x + (b.x - a.x) * cut, a.y + (b.y - a.y) * cut)
            drawLine(Eo.Bg, a, e, strokeWidth = sw * 2.6f, cap = androidx.compose.ui.graphics.StrokeCap.Round)   // vão em volta do corte
            drawLine(tint, a, e, strokeWidth = sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

/**
 * Interruptor compacto e instantâneo: a pílula fica verde (olho aberto) ou vermelha (olho cortado), a bolinha desliza e o
 * título diz o estado. O visual muda no mesmo toque; o trabalho de verdade ([onChange]) roda logo depois e, em toques
 * rápidos, só o último estado vale.
 */
@Composable
fun ModeSwitch(title: String, hint: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    var shown by remember(on) { mutableStateOf(on) }
    val realOn by rememberUpdatedState(on)
    val change by rememberUpdatedState(onChange)
    val scope = rememberCoroutineScope()
    val pending = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    androidx.compose.runtime.LaunchedEffect(shown, on) { if (shown != on) { kotlinx.coroutines.delay(1500); shown = on } }   // se o app recusar, volta ao estado real
    val tone by androidx.compose.animation.animateColorAsState(if (shown) Eo.On else Eo.Danger, androidx.compose.animation.core.tween(120), label = "tone")
    val thumb by androidx.compose.animation.core.animateDpAsState(if (shown) 18.dp else 0.dp, androidx.compose.animation.core.tween(120), label = "thumb")
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(tone.copy(alpha = 0.12f))
            .border(BorderStroke(1.dp, tone.copy(alpha = 0.8f)), RoundedCornerShape(14.dp))
            .clickable {
                shown = !shown
                val want = shown
                pending[0]?.cancel()
                pending[0] = scope.launch { kotlinx.coroutines.delay(80); if (want != realOn) change(want) }
            }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EyeToggleIcon(shown, tone); Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Eo.Text, fontSize = 13.sp, maxLines = 1)
            Text(hint, color = Eo.Text2, fontSize = 10.sp, maxLines = 1)
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(width = 42.dp, height = 24.dp).clip(RoundedCornerShape(12.dp)).background(tone)) {
            Box(Modifier.padding(3.dp).offset(x = thumb).size(18.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** Ação principal grande, de um toque: título, explicação curta e seta (estilo "Escanear QR do local"). */
@Composable
fun BigAction(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(20.dp)).background(Eo.On.copy(alpha = 0.08f)).border(BorderStroke(2.dp, Eo.On), RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Eo.Text, modifier = Modifier.size(30.dp)); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Eo.Text, fontSize = 17.sp, maxLines = 1)
            Text(subtitle, color = Eo.Text2, fontSize = 13.sp, maxLines = 1)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = Eo.Text2)
    }
}

/** Quem está dentro do lugar agora: fotos com o contorno verde do lugar. Toque para abrir o perfil. */
@Composable
fun InsideStrip(list: List<com.esquemaon.mesh.Peer>, onOpen: (com.esquemaon.mesh.Peer) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(if (list.isEmpty()) "Ninguém mais aqui dentro ainda." else "Dentro agora (${list.size})", color = Eo.On, fontSize = 12.sp)
        if (list.isNotEmpty()) androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
            items(list.size) { i ->
                val p = list[i]
                Column(Modifier.clickable { onOpen(p) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(p.thumb, p.nick.ifBlank { "?" }, 52.dp, ring = Eo.On, ringWidth = 3.dp)
                    Text(p.nick.ifBlank { "?" }, color = Eo.Text2, fontSize = 10.sp, maxLines = 1, modifier = Modifier.widthIn(max = 56.dp))
                }
            }
        }
    }
}
