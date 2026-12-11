package com.esquemaon.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.*
import com.esquemaon.R
import com.esquemaon.core.AgeBand
import com.esquemaon.core.Couple
import com.esquemaon.core.Fichas
import com.esquemaon.core.Gender
import com.esquemaon.core.GridFilter
import com.esquemaon.core.PlaceCode
import com.esquemaon.core.Presence
import com.esquemaon.core.Rules
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

/** Permissões que o app pede: localização (radar por GPS e mapa) e, no Android 13+, avisos. */
fun appPerms(): Array<String> {
    val l = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
    return l.toTypedArray()
}

/** A localização foi dada (precisa ou aproximada)? */
fun locGranted(r: Map<String, Boolean>): Boolean =
    r[Manifest.permission.ACCESS_FINE_LOCATION] == true || r[Manifest.permission.ACCESS_COARSE_LOCATION] == true

fun scanOptions(prompt: String): ScanOptions = ScanOptions().setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false)

/**
 * Aba Radar: quem está por perto (posição aproximada do GPS, pela internet) e o mapa dos lugares.
 * No topo, só o essencial: o seletor de presença e, se estiver num lugar, a faixa do lugar.
 */
@Composable
fun RadarTab(s: Snap) {
    val ctx = LocalContext.current
    var mode by rememberSaveable { mutableIntStateOf(0) }          // 0 = Perto, 1 = Mapa
    var open by remember { mutableStateOf<String?>(null) }
    var showFilter by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(false) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (locGranted(r)) Session.enableLocation()
    }
    LaunchedEffect(Unit) { while (true) { if (Places.hasPerm(ctx)) Places.refresh(ctx); kotlinx.coroutines.delay(60_000) } }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val txt = r.contents ?: return@rememberLauncherForActivityResult
        val pl = PlaceCode.decode(txt)
        when {
            pl == null -> Session.say(R.string.err_qr_not_place)
            !PlaceCode.validTonight(pl, ProfileStore.today()) -> Session.say(R.string.err_qr_old)
            else -> Session.joinPlace(pl)
        }
    }

    Column(Modifier.fillMaxSize()) {
        // cabeçalho: Perto/Mapa + estado da conexão + ações do lugar
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Segmented(listOf(stringResource(R.string.radar_near), stringResource(R.string.radar_map)), mode, Modifier.weight(1f)) { mode = it }
            if (mode == 0) {
                IconButton(onClick = { Session.refreshRadar() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.cd_refresh), tint = Eo.Text2) }
                if (s.presence != Presence.INVISIVEL) IconButton(onClick = { showFilter = !showFilter }) { Icon(Icons.Outlined.Tune, stringResource(R.string.cd_filters), tint = if (showFilter) Eo.On else Eo.Text2) }
            }
            if (s.place == null) {
                IconButton(onClick = { scan.launch(scanOptions(ctx.getString(R.string.scan_place))) }) { Icon(Icons.Outlined.QrCodeScanner, stringResource(R.string.cd_scan_place), tint = Eo.Text2) }
                IconButton(onClick = { host = true }) { Icon(Icons.Outlined.Storefront, stringResource(R.string.cd_host), tint = Eo.Text2) }
            }
        }
        PresenceBar(s, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        if (s.place != null) PlaceBar(s)
        ConnectionLine(s) { perms.launch(appPerms()) }
        if (showFilter && mode == 0 && s.presence != Presence.INVISIVEL) FilterBar(s.filter) { Session.setFilter(it) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (mode == 1) CityMap(s)
            else {
                NearbyMap(s, onOpen = { p -> if (p.seesPhoto) open = p.pseudo else Session.say(R.string.msg_need_visible) }, onSelf = { Session.openTab(3) })
                if (s.people.isEmpty()) Column(Modifier.align(Alignment.TopCenter).padding(top = 64.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(if (s.place != null) R.string.radar_empty_place else R.string.radar_empty), color = Eo.Text2, fontSize = 14.sp, textAlign = TextAlign.Center)
                    if (!Places.sim) EoGhostButton(stringResource(R.string.radar_try_sim), { Places.toggleSim(true) }, Modifier.padding(top = 10.dp), icon = Icons.Outlined.Groups)
                }
            }
        }
        if (mode == 0) ActionStrip(s)
    }
    open?.let { id -> PeerSheet(id, s) { open = null } }
    if (host) HostDialog(s) { host = false }
}

@Composable
fun Segmented(items: List<String>, sel: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(Eo.Card).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        items.forEachIndexed { i, t ->
            val on = i == sel
            Text(t, color = if (on) Eo.Bg else Eo.Text2, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (on) Eo.On else Color.Transparent).clickable { onPick(i) }.padding(vertical = 8.dp))
        }
    }
}

/** Seletor de presença com uma linha explicando a escolha atual. */
@Composable
fun PresenceBar(s: Snap, modifier: Modifier = Modifier) {
    Column(modifier) {
        PresenceSelector(s.presence) { Session.setPresence(it) }
        val hint = when {
            s.blockedToday -> stringResource(R.string.msg_off_today)
            !s.ready.ok && s.presence == Presence.INVISIVEL -> stringResource(R.string.presence_need_profile)
            else -> stringResource(presenceHint(s.presence))
        }
        Text(hint, color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, start = 4.dp), maxLines = 2)
    }
}

/** Faixa do lugar em que estou: nome, sair. */
@Composable
private fun PlaceBar(s: Snap) {
    val pl = s.place ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(14.dp))
            .background(Eo.On.copy(alpha = 0.14f)).border(BorderStroke(1.dp, Eo.On), RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.inside_place, pl.name.ifBlank { stringResource(R.string.place_generic) }), color = Eo.On, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = { Session.leavePlace() }) { Icon(Icons.Outlined.Close, stringResource(R.string.leave_place), tint = Eo.Text) }
    }
}

/** Uma linha só sobre a conexão, e só quando há algo a resolver: sem internet, sem permissão de localização ou sem GPS. */
@Composable
private fun ConnectionLine(s: Snap, askLocation: () -> Unit) {
    val m = s.net
    val inPlace = s.place != null
    val (txt, action) = when {
        !m.online -> stringResource(R.string.conn_offline) to null
        !m.locPerm && !inPlace -> stringResource(R.string.conn_loc_perm) to stringResource(R.string.allow)
        !m.gpsOk && !inPlace -> stringResource(R.string.conn_gps_weak) to null
        else -> return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (!m.online) Icons.Outlined.CloudOff else Icons.Outlined.LocationOff, null, tint = Eo.Danger, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(txt, color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Eo.On, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = askLocation).padding(8.dp))
    }
}

/** Atalho para o que pede resposta: alguém aceitou, recebidos, apresentações. */
@Composable
private fun ActionStrip(s: Snap) {
    val ready = s.sent.firstOrNull { it.state == com.esquemaon.core.OutState.ACEITO }
    val nIn = s.inbox.size + s.intros.size
    if (ready == null && nIn == 0) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (ready != null) EoButton(stringResource(R.string.strip_accepted, ready.acceptedByNick.ifBlank { ready.target?.nick ?: "" }), { Session.wantToMeet(ready.id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.FavoriteBorder)
        else EoButton(stringResource(R.string.strip_inbox, nIn), { Session.openTab(2) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.FavoriteBorder, friend = s.intros.isNotEmpty())
    }
}

@Composable
private fun FilterBar(f: GridFilter, onChange: (GridFilter) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        ChipGroup(Gender.entries, f.genders, { it.label }, { x -> onChange(f.copy(genders = f.genders.toggle(x))) })
        ChipGroup(AgeBand.entries, f.ages, { it.label }, { x -> onChange(f.copy(ages = f.ages.toggle(x))) })
        ChipGroup(com.esquemaon.core.Intent.entries, f.intents, { it.label }, { x -> onChange(f.copy(intents = f.intents.toggle(x))) })
    }
}

private fun <T> Set<T>.toggle(x: T): Set<T> = if (x in this) this - x else this + x

/**
 * Ficha de quem eu toquei no radar: fotos e perfil (casal: os dois), mandar esquema, apresentar alguém da minha galera,
 * denunciar ou bloquear.
 */
@Composable
fun PeerSheet(pseudo: String, s: Snap, onClose: () -> Unit) {
    val group = remember(pseudo, s.people) { Session.members(pseudo) }
    val peer = group.firstOrNull { it.pseudo == pseudo } ?: s.people.firstOrNull { it.pseudo == pseudo }
    if (peer == null) { LaunchedEffect(pseudo) { onClose() }; return }
    var wait by remember { mutableIntStateOf(10) }
    var mode by remember { mutableIntStateOf(Prefs.getInt(Prefs.COUPLE_MODE, Couple.BOTH)) }
    var introStep by remember { mutableIntStateOf(0) }       // 0 = ficha, 1 = escolher amigo, 2 = escolher frase
    var friend by remember { mutableStateOf<com.esquemaon.mesh.Friend?>(null) }
    var report by remember { mutableStateOf(false) }
    if (report) { ReportDialog(peer.pseudo, peer.nick, peer.dv) { report = false; onClose() }; return }

    Dialog(onDismissRequest = onClose) {
        EoCard(elevated = true) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (introStep) {
                    1 -> {
                        Text(stringResource(R.string.intro_pick_friend), color = Eo.Friend, fontSize = 17.sp)
                        Text(stringResource(R.string.intro_pick_hint), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                        val fs = Session.introFriends(peer.pseudo)
                        if (fs.isEmpty()) Text(stringResource(R.string.intro_no_friends), color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                        fs.forEach { f ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { friend = f; introStep = 2 }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(null, f.nick.ifBlank { "?" }, 40.dp, Eo.Friend); Spacer(Modifier.width(10.dp))
                                Text(f.nick.ifBlank { stringResource(R.string.no_nick) }, color = Eo.Text, fontSize = 15.sp)
                            }
                        }
                        EoGhostButton(stringResource(R.string.back), { introStep = 0 }, Modifier.fillMaxWidth())
                    }
                    2 -> {
                        Text(stringResource(R.string.intro_how, friend?.nick ?: ""), color = Eo.Friend, fontSize = 17.sp)
                        Spacer(Modifier.height(8.dp))
                        Fichas.apresentacao.forEachIndexed { i, t ->
                            EoGhostButton(t, { friend?.let { Session.proposeIntro(it.pseudo, peer.pseudo, i) }; onClose() }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
                        }
                        EoGhostButton(stringResource(R.string.back), { introStep = 1 }, Modifier.fillMaxWidth())
                    }
                    else -> {
                        val members = group.ifEmpty { listOf(peer) }
                        members.forEach { m -> PeerProfile(m); Spacer(Modifier.height(12.dp)) }
                        if (members.size > 1) {
                            Pill(stringResource(R.string.couple), Eo.Text)
                            Text(stringResource(R.string.couple_pick_hint), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                            val opts = Couple.options(members.map { it.gender })
                            ChipGroup(opts, setOf(mode.takeIf { it in opts } ?: Couple.BOTH), { Couple.label(it) }, { mode = it })
                        }
                        Text(stringResource(R.string.wait_for), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        val ctx = LocalContext.current
                        ChipGroup(Rules.WAITS_MIN, setOf(wait), { ctx.getString(R.string.minutes, it) }, { wait = it })
                        Spacer(Modifier.height(10.dp))
                        val can = s.canSend && peer.canReach
                        if (!peer.canReach) Text(stringResource(R.string.need_visible_to_call), color = Eo.Friend, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
                        Text(stringResource(R.string.limits_line, s.active, Rules.MAX_ACTIVE, s.sentTonight, Rules.MAX_PER_NIGHT), color = Eo.Text2, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        EoButton(stringResource(R.string.send_esquema), {
                            val m = if (members.size > 1 && mode in Couple.options(members.map { it.gender })) mode else Couple.BOTH
                            if (Session.sendInterest(peer.pseudo, wait, m)) onClose()
                        }, Modifier.fillMaxWidth(), icon = Icons.Outlined.FavoriteBorder, enabled = can)
                        if (!can && peer.canReach) Text(
                            stringResource(when {
                                s.role != null -> R.string.cant_in_role
                                s.sentTonight >= Rules.MAX_PER_NIGHT -> R.string.cant_night_limit
                                else -> R.string.cant_active_limit
                            }), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        EoButton(stringResource(R.string.intro_friend), { introStep = 1 }, Modifier.fillMaxWidth(), icon = Icons.Outlined.PersonAdd, friend = true)
                        Text(stringResource(R.string.intro_friend_hint), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EoGhostButton(stringResource(R.string.report_or_block), { report = true }, Modifier.weight(1f), icon = Icons.Outlined.Block)
                            EoGhostButton(stringResource(R.string.close), onClose, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
