package com.esquemaon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.core.*

/** Tela exclusiva de marcar encontro: fichas, local, tom e "como me reconhecer". Só fecha ao encerrar. */
@Composable
fun RoleScreen() {
    Session.tick.let { }
    val e = Session.engine ?: return
    val r = e.role ?: return
    val place = Session.place
    val zones = place?.withZonesOrDefault() ?: Fichas.zonasPadrao
    val peer = e.peers[r.peer]
    val now = System.currentTimeMillis()
    var recog by remember { mutableStateOf(Session.profile.clothing) }
    var confirmExit by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(r.id) {
        if (r.iAccepted && r.zone < 0 && Prefs.getBool(Prefs.ZONE_AUTO, false) && zones.isNotEmpty()) e.updateRole(zone = 0)
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Marcar encontro", color = Eo.Text, fontSize = 24.sp)
        EoCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(peer?.thumb, peer?.nick ?: "?", 64.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(peer?.nick ?: "Seu encontro", color = Eo.Text, fontSize = 18.sp)
                    Text(peer?.card?.intent?.label ?: "", color = Eo.Text2, fontSize = 13.sp)
                    if (r.acceptedBy.isNotEmpty()) {
                        val who = if (r.acceptedBy == e.me.pseudo) "você" else (e.peers[r.acceptedBy]?.nick?.ifBlank { null } ?: "o par")
                        Text("Aceitou primeiro: $who", color = Eo.On, fontSize = 13.sp)
                    }
                }
            }
        }

        EoCard {
            SectionTitle("Quebra-gelo", Icons.Outlined.Send)
            val me = e.me.intent
            Fichas.quebraGelo(me).forEachIndexed { i, t ->
                EoGhostButton(if (r.ice == i) "✓ $t" else t, { e.updateRole(ice = i) }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            }
            if (r.peerIce >= 0) {
                Spacer(Modifier.height(8.dp))
                Text("${peer?.nick ?: "Ela(e)"}: ${Fichas.quebraGelo(peer?.card?.intent ?: me).getOrElse(r.peerIce) { "" }}", color = Eo.On, fontSize = 14.sp)
            }
        }

        EoCard {
            SectionTitle("Onde e como", Icons.Outlined.LocationOn)
            if (r.iAccepted) {
                Text("Você escolhe o ponto e o jeito de chegar.", color = Eo.Text2, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                ChipGroup(zones.indices.toList(), setOf(r.zone), { zones[it] }, { e.updateRole(zone = it) })
                Spacer(Modifier.height(6.dp))
                ChipGroup(Tone.entries, setOfNotNull(r.tone), { it.label }, { e.updateRole(tone = it) })
            } else {
                if (r.zone < 0) Text("Aguardando a pessoa escolher o ponto…", color = Eo.Text2, fontSize = 14.sp)
                else Text("Ponto: ${zones.getOrElse(r.zone) { "—" }}", color = Eo.On, fontSize = 16.sp)
                r.tone?.let { Text(Fichas.tom(it), color = Eo.Text, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
            }
        }

        EoCard {
            SectionTitle("Como me reconhecer", Icons.Outlined.Check)
            OutlinedTextField(recog, { recog = it.take(120) }, label = { Text("Ex.: camisa vermelha, perto do bar") }, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            EoGhostButton(if (r.myRecog.isNotEmpty()) "Enviado ✓" else "Enviar", { e.updateRole(recog = recog) }, enabled = recog.isNotBlank())
            if (r.peerRecog.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("${peer?.nick ?: "A pessoa"}: ${r.peerRecog}", color = Eo.On, fontSize = 14.sp)
            }
        }

        val left = Rules.MIN_ROLE_MS - (now - r.startedAt)
        EoButton(if (r.canEnd(now)) "Encerrar encontro" else "Encerrar em ${fmt(left)}", { e.endRole() }, Modifier.fillMaxWidth(), enabled = r.canEnd(now))
        EoGhostButton("Sair do rolê agora", { confirmExit = true }, Modifier.fillMaxWidth())
        Text("Se algo não estiver legal, saia a qualquer momento. A outra pessoa só vê que o encontro terminou.", color = Eo.Text2, fontSize = 12.sp)
        Spacer(Modifier.height(24.dp))
    }
    if (confirmExit) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { confirmExit = false }) {
            EoCard(elevated = true) {
                Text("Sair do rolê?", color = Eo.Text, fontSize = 18.sp)
                Text("O encontro termina para os dois e você volta ao radar.", color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoButton("Sair", { confirmExit = false; e.endRole(force = true) })
                    EoGhostButton("Ficar", { confirmExit = false })
                }
            }
        }
    }
}
