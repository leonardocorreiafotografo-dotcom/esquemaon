package com.esquemaon

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
        Text("SIMULADOR LIGADO: tudo isto é de mentira", color = Eo.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text("DESLIGAR", color = Eo.Text, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Places.sim = false }.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

/** "Quem pode te ver?": aparece antes do primeiro ON e pode ser aberta de novo pelo chip. */
@Composable
fun VisDialog(first: Boolean, onDone: () -> Unit) {
    var sel by remember { mutableStateOf(if (Session.visChosen) Session.visMode else Vis.CHOSEN.code) }
    var ok by remember { mutableStateOf(!first) }
    Dialog(onDismissRequest = { if (!first) onDone() }) {
        EoCard {
            Text("Quem pode te ver?", color = Eo.Text, fontSize = 20.sp)
            Text("Lembra de ver alguém interessante na festa e pedir para uma amiga ir lá fazer o esquema? O app é essa amiga. Aqui você escolhe o quanto quer ser visto(a) antes de alguém aceitar o seu chamado. Todo mundo aqui quer se relacionar: pode ser um papo, uma dança ou algo a mais, sem pressão.", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            Vis.entries.forEach { v ->
                val on = sel == v.code
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (on) Eo.On.copy(alpha = 0.14f) else Eo.Elev)
                        .border(BorderStroke(if (on) 2.dp else 1.dp, if (on) Eo.On else Eo.Text2.copy(alpha = 0.3f)), RoundedCornerShape(14.dp))
                        .clickable { sel = v.code }.padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(when (v) { Vis.CHOSEN -> Icons.Outlined.VisibilityOff; Vis.PLACE -> Icons.Outlined.Lock; Vis.ALL -> Icons.Outlined.Visibility }, null, tint = if (on) Eo.On else Eo.Text2, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(v.title + if (v == Vis.CHOSEN) "  · recomendado" else "", color = Eo.Text, fontSize = 15.sp)
                    }
                    Text(v.desc, color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (first) Row(Modifier.fillMaxWidth().clickable { ok = !ok }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (ok) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null, tint = if (ok) Eo.On else Eo.Text2)
                Spacer(Modifier.width(8.dp))
                Text("Combinado: não é não. Se a pessoa recusar ou não responder, eu respeito e sigo em frente.", color = Eo.Text, fontSize = 13.sp)
            }
            Text("Você pode mudar isso a qualquer hora, no chip \"Você:\" do radar ou em Ajustes.", color = Eo.Text2, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EoButton(if (first) "Continuar" else "Salvar", { Session.visMode = sel; Prefs.putBool("rule_ok", true); onDone() }, enabled = ok)
                if (!first) EoGhostButton("Cancelar", onDone)
            }
        }
    }
}

/** Resumo de uma linha: eu estou oculto ou visível, e para quem. Toque para mudar. */
@Composable
fun VisChip(on: Boolean, inPlace: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val v = Session.vis
    val txt = when {
        !on -> "Você: oculto · radar desligado"
        v == Vis.CHOSEN -> "Você: invisível · só quem você chamar vê"
        v == Vis.PLACE -> if (inPlace) "Você: visível para quem está neste lugar" else "Você: invisível fora de um lugar"
        else -> "Você: visível para quem está até 100 m"
    }
    val vis = on && !(v == Vis.CHOSEN || (v == Vis.PLACE && !inPlace))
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
                "Bolinha = alguém num raio de 100 m, sempre com posição aproximada. Foto aparece de perto.",
                "Lugar = retângulo no mapa. Verde: público. Vermelho: privado.",
                "Interesse = você chama a pessoa. Se ela aceitar, vocês combinam de se encontrar ali mesmo.",
                "Sem resposta é normal: o interesse some sozinho e ninguém fica sabendo.",
                "Não é não. Dá para denunciar e bloquear a qualquer momento.",
            ).forEach { Text("• $it", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp)) }
            Spacer(Modifier.height(8.dp))
            EoButton("Entendi", onClose)
        }
    }
}
