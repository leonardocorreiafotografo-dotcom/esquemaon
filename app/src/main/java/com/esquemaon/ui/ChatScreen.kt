package com.esquemaon.ui

import com.esquemaon.*
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.outlined.Call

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

/**
 * Conversa do encontro (estilo WhatsApp), com um objetivo só: se encontrar agora, pessoalmente.
 * Quebra-gelo → resposta → papo → "bora agora?" → ponto de encontro e Cor → "Esquema feito" ou "Não deu".
 */
@Composable
fun ChatScreen(s: Snap) {
    val r = s.role ?: return
    val place = s.place
    val zones = place?.withZonesOrDefault() ?: Fichas.zonasPadrao
    val peer = r.peer
    val peerNick = peer?.nick?.ifBlank { null } ?: stringResource(R.string.your_date)
    var text by remember { mutableStateOf("") }
    var confirmGiveUp by remember { mutableStateOf(false) }
    var confirmDone by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); nowMs = System.currentTimeMillis() } }
    LaunchedEffect(r.id) { if (peer != null) { Prefs.putString("meet_pseudo", peer.pseudo); Prefs.putString("meet_nick", peer.nick); Prefs.putString("meet_dv", peer.dv); Prefs.putString("meet_day", ProfileStore.today().toString()) } }
    if (r.colorOpen) {
        // abre sozinha nos dois celulares; tocar fecha nos dois
        val ci = r.colorIndex
        androidx.compose.ui.window.Dialog(onDismissRequest = { Session.setColor(false) }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            val bg = androidx.compose.ui.graphics.Color(MeetColor.argb[ci])
            val ink = if (bg.luminance() > 0.5f) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
            Box(Modifier.fillMaxSize().background(bg).clickable { Session.setColor(false) }, contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.color_show, MeetColor.names[ci]), color = ink, fontSize = 24.sp, modifier = Modifier.padding(32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    if (reportOpen && peer != null) ReportDialog(peer.pseudo, peer.nick, peer.dv) { reportOpen = false }
    val list = rememberLazyListState()
    val fmt = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }

    LaunchedEffect(r.msgs.size) {
        Session.markRead()
        if (r.msgs.isNotEmpty()) list.animateScrollToItem(r.msgs.size - 1)
    }

    var typing by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Eo.Card).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(peer?.thumb, peerNick, 38.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(peerNick, color = Eo.Text, fontSize = 16.sp, maxLines = 1)
                Text(peer?.intent?.label ?: "", color = Eo.Text2, fontSize = 12.sp, maxLines = 1)
            }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            IconButton(onClick = { shareTrusted(ctx, peerNick, place?.name, fmt.format(java.util.Date(r.startedAt))) }) { Icon(Icons.Outlined.Share, stringResource(R.string.trusted_share), tint = Eo.Text2) }
            IconButton(onClick = { dial190(ctx) }) { Icon(Icons.Outlined.Call, stringResource(R.string.call_190), tint = Eo.Text2) }
            if (peer != null) IconButton(onClick = { reportOpen = true }) { Icon(Icons.Outlined.Block, stringResource(R.string.report_or_block), tint = Eo.Text2) }
        }
        CheckInBanner(r.startedAt, peerNick, place?.name, nowMs)

        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Spacer(Modifier.padding(2.dp)) }
            items(r.msgs, key = { it.mid }) { m ->
                val label = when (m.kind) {
                    MsgKind.ASK -> stringResource(R.string.chat_ask)
                    MsgKind.YES -> stringResource(R.string.chat_yes)
                    MsgKind.NO -> stringResource(R.string.chat_no)
                    else -> m.text
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (m.mine) Eo.On.copy(alpha = 0.22f) else Eo.Elev).padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(label, color = Eo.Text, fontSize = 15.sp)
                        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                            Text(fmt.format(java.util.Date(m.ts)), color = Eo.Text2, fontSize = 12.sp)
                            if (m.mine) {
                                Spacer(Modifier.width(4.dp))
                                Text(if (m.status >= 2) "✓✓" else "✓", color = if (m.status >= 3) Eo.On else Eo.Text2, fontSize = 12.sp,
                                    modifier = Modifier.semanticsDesc(stringResource(if (m.status >= 3) R.string.cd_read else if (m.status >= 2) R.string.cd_delivered else R.string.cd_sent)))
                            }
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(Eo.Card).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!typing) {
                val goal = when (r.stage) {
                    Stage.ICE -> R.string.stage_ice
                    Stage.REPLY -> R.string.stage_reply
                    Stage.TALK -> R.string.stage_talk
                    Stage.ASKED -> R.string.stage_asked
                    Stage.POINT -> R.string.stage_point
                    Stage.DEAD -> null
                }
                if (goal != null) Text(stringResource(goal), color = Eo.On, fontSize = 12.sp)
                when (r.stage) {
                    Stage.ICE -> if (r.iAccepted) {
                        val ice = Fichas.quebraGelo(Session.myIntent())
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ice) { t -> QuickChip(t, primary = true) { Session.sendMsg(MsgKind.ICE, t) } }
                        }
                    } else Text(stringResource(R.string.wait_ice, peerNick), color = Eo.Text2, fontSize = 13.sp)
                    Stage.REPLY -> if (r.iAccepted) Text(stringResource(R.string.wait_reply), color = Eo.Text2, fontSize = 13.sp)
                    Stage.TALK -> if (r.canAsk) EoButton(stringResource(R.string.chat_ask), { Session.sendMsg(MsgKind.ASK) }, Modifier.fillMaxWidth())
                    Stage.ASKED -> if (!r.iAccepted) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        EoButton(stringResource(R.string.chat_yes), { Session.sendMsg(MsgKind.YES) }, Modifier.weight(1f))
                        EoGhostButton(stringResource(R.string.chat_no), { Session.sendMsg(MsgKind.NO) }, Modifier.weight(1f))
                    } else Text(stringResource(R.string.wait_reply), color = Eo.Text2, fontSize = 13.sp)
                    Stage.POINT -> {
                        if (r.iAccepted) ChipGroup(zones.indices.toList(), setOf(r.zone), { zones[it] }, { Session.setZone(it) })
                        else if (r.zone >= 0) Text(stringResource(R.string.point_is, zones.getOrElse(r.zone) { "—" }), color = Eo.On, fontSize = 15.sp)
                        else Text(stringResource(R.string.point_define), color = Eo.Text2, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EoButton(stringResource(R.string.color), { Session.setColor(true) }, Modifier.weight(1f))
                            EoButton(stringResource(R.string.done_esquema), { confirmDone = true }, Modifier.weight(1.4f))
                            EoGhostButton(stringResource(R.string.didnt_work), { confirmGiveUp = true }, Modifier.weight(1f))
                        }
                    }
                    Stage.DEAD -> { }
                }
                if (r.canText) {
                    // respostas prontas, todas puxando para o encontro pessoal na hora
                    val rec = s.profile.clothing.ifBlank { null }
                    val quick = if (r.stage == Stage.POINT)
                        listOfNotNull(stringResource(R.string.q_arrived), stringResource(R.string.q_going), stringResource(R.string.q_2min), rec?.let { stringResource(R.string.q_wearing, it) }, stringResource(R.string.q_see_you), stringResource(R.string.q_color), stringResource(R.string.q_entrance))
                    else listOfNotNull(stringResource(R.string.q_hi), stringResource(R.string.q_where), stringResource(R.string.q_near_entrance), rec?.let { stringResource(R.string.q_wearing, it) }, stringResource(R.string.q_can_go), stringResource(R.string.q_come), stringResource(R.string.q_meet_now), stringResource(R.string.q_going))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quick) { t -> QuickChip(t) { Session.sendMsg(MsgKind.TEXT, t) } }
                    }
                }
                if (r.stage != Stage.POINT && r.stage != Stage.DEAD) Text(stringResource(R.string.didnt_work), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { confirmGiveUp = true }.padding(horizontal = 6.dp, vertical = 6.dp))
            }
            if (r.canText) Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    text, { text = it.take(Rules.MAX_TEXT) }, Modifier.weight(1f).onFocusChanged { typing = it.isFocused },
                    placeholder = { Text(stringResource(R.string.message)) }, colors = eoFieldColors(), maxLines = 3,
                )
                IconButton(onClick = { if (Session.sendMsg(MsgKind.TEXT, text)) text = "" }, enabled = text.isNotBlank()) {
                    Icon(Icons.Outlined.Send, contentDescription = stringResource(R.string.send), tint = if (text.isNotBlank()) Eo.On else Eo.Text2)
                }
            }
        }
    }
    if (confirmDone) ConfirmDialog(stringResource(R.string.done_q), stringResource(R.string.done_hint), stringResource(R.string.done_esquema), { confirmDone = false; Session.finishRole() }) { confirmDone = false }
    if (confirmGiveUp) ConfirmDialog(stringResource(R.string.giveup_q), stringResource(R.string.giveup_hint), stringResource(R.string.end), { confirmGiveUp = false; Session.giveUp() }) { confirmGiveUp = false }
}

@Composable
private fun QuickChip(t: String, primary: Boolean = false, onClick: () -> Unit) {
    Text(t, color = if (primary) Eo.Bg else Eo.Text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (primary) Eo.On else Eo.Elev).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp))
}

@Composable
fun ConfirmDialog(title: String, body: String, ok: String, onOk: () -> Unit, onCancel: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onCancel) {
        EoCard(elevated = true) {
            Text(title, color = Eo.Text, fontSize = 18.sp)
            Text(body, color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EoButton(ok, onOk)
                EoGhostButton(stringResource(R.string.back), onCancel)
            }
        }
    }
}
