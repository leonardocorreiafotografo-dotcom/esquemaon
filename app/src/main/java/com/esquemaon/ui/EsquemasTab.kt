package com.esquemaon.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.*
import com.esquemaon.core.Connection
import com.esquemaon.core.Couple
import com.esquemaon.core.Fichas
import com.esquemaon.core.OutState
import com.esquemaon.core.Rules

/**
 * Aba Esquemas: o encontro em andamento (conversa), o que pede resposta (recebidos e pedidos de apresentação), o que eu
 * mandei e, no fim, as conexões feitas (esquemas que deram certo, guardados só neste aparelho).
 */
@Composable
fun EsquemasTab(s: Snap) {
    if (s.role != null) { ChatScreen(s); return }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); now = System.currentTimeMillis() } }
    var view by remember { mutableStateOf<InUi?>(null) }
    var report by remember { mutableStateOf<PeerUi?>(null) }
    val nothing = s.inbox.isEmpty() && s.sent.isEmpty() && s.intros.isEmpty() && s.accepted == null && s.connections.isEmpty()

    Column(Modifier.fillMaxSize()) {
        ScreenTitle(stringResource(R.string.tab_esquemas))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.notice?.let { n -> item { Text(n, color = Eo.Text2, fontSize = 14.sp) } }
            if (nothing) item {
                EmptyState(Icons.Outlined.FavoriteBorder, stringResource(R.string.esq_empty_title),
                    stringResource(if (s.presence == com.esquemaon.core.Presence.INVISIVEL) R.string.esq_empty_invisible else R.string.esq_empty_hint),
                    action = stringResource(R.string.go_radar)) { Session.openTab(0) }
            }
            s.accepted?.let { a -> item {
                EoCard(elevated = true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(a.from?.thumb, a.from?.nick ?: "?", 48.dp); Spacer(Modifier.width(10.dp))
                        Column { Text(stringResource(R.string.you_accepted, a.from?.nick ?: ""), color = Eo.On, fontSize = 15.sp); Text(stringResource(R.string.you_accepted_hint), color = Eo.Text2, fontSize = 13.sp) }
                    }
                }
            } }
            if (s.intros.isNotEmpty()) item { ListHeader(stringResource(R.string.esq_intros, s.intros.size), Eo.Friend) }
            items(s.intros, key = { "i" + it.id }) { i -> IntroCard(i) }
            if (s.inbox.isNotEmpty()) item { ListHeader(stringResource(R.string.esq_received, s.inbox.size), Eo.On) }
            items(s.inbox, key = { "r" + it.id }) { inc -> ReceivedCard(inc, s, now, { view = inc }) { report = inc.from } }
            if (s.sent.isNotEmpty()) item { ListHeader(stringResource(R.string.esq_sent, s.active, Rules.MAX_ACTIVE)) }
            items(s.sent, key = { "s" + it.id }) { o -> SentCard(o, now) }
            if (s.connections.isNotEmpty()) item { ListHeader(stringResource(R.string.esq_connections, s.connections.size)) }
            items(s.connections, key = { "c" + it.at }) { c -> ConnectionRow(c) }
        }
    }
    view?.let { inc ->
        val p = inc.from
        if (p == null || s.inbox.none { it.id == inc.id }) { LaunchedEffect(inc.id) { view = null } }
        else Dialog(onDismissRequest = { view = null }) {
            EoCard(elevated = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PeerProfile(p)
                    Spacer(Modifier.height(12.dp))
                    EoButton(stringResource(R.string.want_to_meet), { view = null; Session.accept(inc.id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
                    Spacer(Modifier.height(6.dp))
                    EoGhostButton(stringResource(R.string.discard), { view = null; Session.decline(inc.id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Close)
                    EoGhostButton(stringResource(R.string.close), { view = null }, Modifier.fillMaxWidth())
                }
            }
        }
    }
    report?.let { p -> ReportDialog(p.pseudo, p.nick, p.dv) { report = null } }
}

@Composable
private fun IntroCard(i: IntroUi) {
    val t = i.target
    EoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(t?.thumb, t?.nick ?: "?", 52.dp, Eo.Friend)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.intro_request, i.friendNick.ifBlank { stringResource(R.string.a_friend) }, t?.nick ?: stringResource(R.string.someone)), color = Eo.Text, fontSize = 14.sp)
                Text(Fichas.apresentacao.getOrElse(i.ficha) { "" }, color = Eo.Friend, fontSize = 13.sp)
            }
        }
        Text(stringResource(R.string.intro_consent), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EoButton(stringResource(R.string.authorize), { Session.authorizeIntro(i.id) }, Modifier.weight(1f), friend = true, icon = Icons.Outlined.PersonAdd)
            EoGhostButton(stringResource(R.string.dismiss), { Session.declineIntro(i.id) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ReceivedCard(inc: InUi, s: Snap, now: Long, onView: () -> Unit, onReport: () -> Unit) {
    val p = inc.from
    val left = inc.waitMs - Rules.RECEIVER_MARGIN_MS - (now - inc.receivedAt)
    EoCard(elevated = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clickable(onClickLabel = stringResource(R.string.see_profile), onClick = onView)) { Avatar(p?.thumb, p?.nick ?: "?", 64.dp, if (inc.viaNick != null) Eo.Friend else Eo.On) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${p?.nick ?: stringResource(R.string.someone)} · ${p?.age?.label ?: ""}", color = Eo.Text, fontSize = 15.sp)
                Text("${p?.intent?.label ?: ""} · ${fmt(left)}", color = Eo.Text2, fontSize = 13.sp)
                if (s.profile.isCouple) Text(stringResource(if (inc.mode == Couple.BOTH) R.string.couple_interest_both else R.string.couple_interest_me), color = Eo.Text2, fontSize = 12.sp)
                if (inc.viaNick != null) Text(stringResource(R.string.intro_by, inc.viaNick, Fichas.apresentacao.getOrElse(inc.ficha) { "" }), color = Eo.Friend, fontSize = 13.sp)
            }
            if (p != null) IconButton(onClick = onReport) { Icon(Icons.Outlined.Block, stringResource(R.string.report_or_block), tint = Eo.Text2) }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EoButton(stringResource(R.string.want_to_meet), { Session.accept(inc.id) }, Modifier.weight(1f), icon = Icons.Outlined.Check)
            EoGhostButton(stringResource(R.string.discard), { Session.decline(inc.id) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SentCard(o: OutUi, now: Long) {
    val p = o.target
    val ctx = LocalContext.current
    EoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p?.thumb, p?.nick ?: "?", 44.dp, if (o.viaFriend) Eo.Friend else Eo.On)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                if (o.state == OutState.ACEITO) {
                    Text(stringResource(R.string.they_accepted, o.acceptedByNick.ifBlank { p?.nick ?: stringResource(R.string.this_person) }), color = Eo.On, fontSize = 15.sp)
                    Text(stringResource(R.string.tap_to_meet, fmt(Rules.ACCEPT_TAP_MS - (now - o.acceptedAt))), color = Eo.Text2, fontSize = 13.sp)
                } else {
                    Text(stringResource(R.string.interest_in, p?.nick ?: stringResource(R.string.someone)), color = Eo.Text, fontSize = 15.sp)
                    Text(stringResource(R.string.waiting_left, fmt(o.waitMs - (now - o.sentAt))), color = Eo.Text2, fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (o.state == OutState.ACEITO) EoButton(stringResource(R.string.want_to_meet), { Session.wantToMeet(o.id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
        else {
            ChipGroup(Rules.WAITS_MIN, setOf((o.waitMs / 60_000L).toInt()), { ctx.getString(R.string.minutes, it) }, { m -> Session.changeWait(o.id, m) })
            Spacer(Modifier.height(6.dp))
            EoGhostButton(stringResource(R.string.cancel_interest), { Session.cancelInterest(o.id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Close)
        }
    }
}

@Composable
private fun ConnectionRow(c: Connection) {
    var ask by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.FavoriteBorder, null, tint = Eo.On)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(c.nick, color = Eo.Text, fontSize = 15.sp)
            val day = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(c.at))
            Text(listOf(c.place, day).filter { it.isNotBlank() }.joinToString(" · "), color = Eo.Text2, fontSize = 12.sp)
        }
        IconButton(onClick = { ask = true }) { Icon(Icons.Outlined.Close, stringResource(R.string.forget), tint = Eo.Text2) }
    }
    if (ask) ConfirmDialog(stringResource(R.string.forget_q, c.nick), stringResource(R.string.forget_hint), stringResource(R.string.forget), { ask = false; Session.forgetConnection(c) }) { ask = false }
}
