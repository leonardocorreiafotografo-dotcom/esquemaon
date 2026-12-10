package com.esquemaon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.core.*

/** Chamado em formato de conversa (estilo WhatsApp): quebra-gelo → resposta → papo → "bora agora?" → ponto de encontro. */
@Composable
fun RoleScreen() {
    Session.tick.let { }
    val e = Session.engine ?: return
    val r = e.role ?: return
    val place = Session.place
    val zones = place?.withZonesOrDefault() ?: Fichas.zonasPadrao
    val peer = e.peers[r.peer]
    var text by remember { mutableStateOf("") }
    var confirmGiveUp by remember { mutableStateOf(false) }
    var confirmDone by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    val rctx = androidx.compose.ui.platform.LocalContext.current
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); nowMs = System.currentTimeMillis() } }
    LaunchedEffect(r.id) { if (peer != null) { Prefs.putString("meet_pseudo", peer.pseudo); Prefs.putString("meet_nick", peer.nick); Prefs.putString("meet_dv", peer.dv); Prefs.putString("meet_day", ProfileStore.today().toString()) } }
    if (r.colorOpen) {
        // abre sozinha nos dois celulares; tocar fecha nos dois
        val ci = MeetColor.index(e.me.pseudo, r.peer, ProfileStore.today() * 31 + r.id.hashCode())   // sorteada por encontro, igual para os dois
        androidx.compose.ui.window.Dialog(onDismissRequest = { e.setColor(false) }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            val bg = androidx.compose.ui.graphics.Color(MeetColor.argb[ci])
            val ink = if (bg.luminance() > 0.5f) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
            Box(Modifier.fillMaxSize().background(bg).clickable { e.setColor(false) }, contentAlignment = Alignment.Center) {
                Text("${MeetColor.names[ci]}\n\nMostre esta cor. Quem estiver com a mesma cor é o seu encontro.\n\n(toque para fechar nos dois celulares)", color = ink, fontSize = 24.sp, modifier = Modifier.padding(32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    if (reportOpen && peer != null) ReportDialog(peer) { reportOpen = false }
    val list = rememberLazyListState()
    val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())

    LaunchedEffect(r.msgs.size, Session.tick) {
        e.markRead()
        if (r.msgs.isNotEmpty()) list.animateScrollToItem(r.msgs.size - 1)
    }

    val canText = r.allowed(MsgKind.TEXT, "x", r.iAccepted)

    var typing by remember { mutableStateOf(false) }

    // como no WhatsApp: cabeçalho fino em cima, a conversa ocupa o meio (sempre visível) e tudo o mais fica compacto embaixo
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Eo.Card).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(peer?.thumb, peer?.nick ?: "?", 38.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(peer?.nick ?: "Seu encontro", color = Eo.Text, fontSize = 16.sp, maxLines = 1)
                Text(peer?.card?.intent?.label ?: "", color = Eo.Text2, fontSize = 11.sp, maxLines = 1)
            }
            IconButton(onClick = { shareTrusted(rctx, peer?.nick ?: "alguém", place?.name, fmt.format(java.util.Date(r.startedAt))) }) { Icon(Icons.Outlined.Share, "Avisar alguém de confiança", tint = Eo.Text2) }
            if (peer != null) IconButton(onClick = { reportOpen = true }) { Icon(Icons.Outlined.Block, "Denunciar", tint = Eo.Text2) }
        }
        CheckInBanner(r.startedAt, peer?.nick ?: "alguém", place?.name, nowMs)

        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Spacer(Modifier.padding(2.dp)) }
            items(r.msgs.toList(), key = { it.mid }) { m ->
                val label = when (m.kind) {
                    MsgKind.ASK -> "Bora se encontrar agora?"
                    MsgKind.YES -> "Bora!"
                    MsgKind.NO -> "Agora não"
                    else -> m.text
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (m.mine) Eo.On.copy(alpha = 0.22f) else Eo.Elev).padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(label, color = Eo.Text, fontSize = 15.sp)
                        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                            Text(fmt.format(java.util.Date(m.ts)), color = Eo.Text2, fontSize = 10.sp)
                            if (m.mine) {
                                Spacer(Modifier.width(4.dp))
                                Text(if (m.status >= 2) "✓✓" else "✓", color = if (m.status >= 3) Eo.On else Eo.Text2, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(Eo.Card).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!typing) {
                Text(
                    when (r.stage) {
                        Stage.ICE -> "Objetivo: se encontrar pessoalmente, agora. Comece quebrando o gelo."
                        Stage.REPLY -> "Responda e já vá combinando de se encontrar."
                        Stage.TALK -> "Conversem pouco e combinem: onde cada um está e como se reconhecer."
                        Stage.ASKED -> "Falta só combinar o encontro agora."
                        Stage.POINT -> "Escolham o ponto, mostrem a Cor e se encontrem. Depois, marque o resultado."
                        Stage.DEAD -> ""
                    }, color = Eo.On, fontSize = 12.sp,
                )
                when (r.stage) {
                    Stage.ICE -> if (r.iAccepted) {
                        val ice = Fichas.quebraGelo(e.me.intent)
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ice.size) { i -> val t = ice[i]; Text(t, color = Eo.Bg, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Eo.On).clickable { e.sendMsg(MsgKind.ICE, t) }.padding(horizontal = 12.dp, vertical = 8.dp)) }
                        }
                    } else Text("Aguardando o quebra-gelo de ${peer?.nick ?: "quem aceitou"}…", color = Eo.Text2, fontSize = 13.sp)
                    Stage.REPLY -> if (r.iAccepted) Text("Aguardando a resposta…", color = Eo.Text2, fontSize = 13.sp)
                    Stage.TALK -> if (r.iAccepted && r.canSend(MsgKind.ASK)) EoButton("Bora se encontrar agora?", { e.sendMsg(MsgKind.ASK) }, Modifier.fillMaxWidth())
                    Stage.ASKED -> if (!r.iAccepted) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        EoButton("Bora!", { e.sendMsg(MsgKind.YES) }, Modifier.weight(1f))
                        EoGhostButton("Agora não", { e.sendMsg(MsgKind.NO) }, Modifier.weight(1f))
                    } else Text("Aguardando a resposta…", color = Eo.Text2, fontSize = 13.sp)
                    Stage.POINT -> {
                        if (r.iAccepted) ChipGroup(zones.indices.toList(), setOf(r.zone), { zones[it] }, { e.updateRole(zone = it) })
                        else if (r.zone >= 0) Text("Ponto: ${zones.getOrElse(r.zone) { "—" }}", color = Eo.On, fontSize = 15.sp)
                        else Text("Definam o ponto de encontro por aqui.", color = Eo.Text2, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EoButton("Cor", { e.setColor(true) }, Modifier.weight(1f), icon = Icons.Outlined.Share)
                            EoButton("Esquema feito", { confirmDone = true }, Modifier.weight(1.4f))
                            EoGhostButton("Não deu", { confirmGiveUp = true }, Modifier.weight(1f))
                        }
                    }
                    Stage.DEAD -> { }
                }
                if (canText) {
                    // respostas prontas, todas puxando para o encontro pessoal na hora
                    val rec = e.me.clothing.ifBlank { null }
                    val quick = if (r.stage == Stage.POINT)
                        listOfNotNull("Cheguei!", "Já estou indo", "Chego em 2 minutos", rec?.let { "Estou de $it" }, "Estou vendo você?", "Mostra a Cor?", "Estou na entrada")
                    else listOfNotNull("Oi! Tudo bem?", "Onde você está agora?", "Estou perto da entrada", rec?.let { "Estou de $it" }, "Posso ir até você?", "Vem até mim?", "Vamos nos encontrar agora?", "Já estou indo!")
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quick.size) { i ->
                            val t = quick[i]
                            Text(t, color = Eo.Text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Eo.Elev).clickable { e.sendMsg(MsgKind.TEXT, t) }.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
                if (r.stage != Stage.POINT && r.stage != Stage.DEAD) Text("Não deu certo", color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { confirmGiveUp = true }.padding(horizontal = 6.dp, vertical = 4.dp))
            }
            if (canText) Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    text, { text = it.take(Rules.MAX_TEXT) }, Modifier.weight(1f).onFocusChanged { typing = it.isFocused },
                    placeholder = { Text("Mensagem") }, colors = eoFieldColors(), maxLines = 3,
                )
                IconButton(onClick = { if (e.sendMsg(MsgKind.TEXT, text)) text = "" }, enabled = text.isNotBlank()) {
                    Icon(Icons.Outlined.Send, contentDescription = "Enviar", tint = if (text.isNotBlank()) Eo.On else Eo.Text2)
                }
            }
        }
    }
    if (confirmDone) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { confirmDone = false }) {
            EoCard(elevated = true) {
                Text("Esquema feito?", color = Eo.Text, fontSize = 18.sp)
                Text("Deu certo, vocês se encontraram. O encontro termina para os dois e o app volta invisível (radar OFF) nos dois celulares.", color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoButton("Esquema feito", { confirmDone = false; e.finishRole() })
                    EoGhostButton("Voltar", { confirmDone = false })
                }
            }
        }
    }
    if (confirmGiveUp) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { confirmGiveUp = false }) {
            EoCard(elevated = true) {
                Text("Esquema não deu certo?", color = Eo.Text, fontSize = 18.sp)
                Text("O encontro termina para os dois. Vocês deixam de se ver nesta noite, e cada um continua no radar do mesmo jeito que estava, com as outras pessoas.", color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoButton("Encerrar", { confirmGiveUp = false; e.giveUp() })
                    EoGhostButton("Voltar", { confirmGiveUp = false })
                }
            }
        }
    }
}
