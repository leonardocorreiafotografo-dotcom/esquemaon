package com.esquemaon.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.*
import com.esquemaon.core.Crew
import com.esquemaon.core.CrewCode
import com.esquemaon.core.CrewStatus
import com.esquemaon.core.Rules
import com.journeyapps.barcodescanner.ScanContract

/**
 * Aba Galera: o ponto de encontro da turma (ou do casal) no rolê. Quem está junto, quem está a caminho, onde é o ponto,
 * e o meu par quando o perfil é Casal. Uma galera é fechada: só entra quem recebe o convite (QR ou código).
 */
@Composable
fun CrewTab(s: Snap) {
    val ctx = LocalContext.current
    var create by remember { mutableStateOf(false) }
    var join by remember { mutableStateOf(false) }
    var invite by remember { mutableStateOf<Crew?>(null) }
    var point by remember { mutableStateOf<Crew?>(null) }
    var leave by remember { mutableStateOf<Crew?>(null) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { Session.joinCrew(it) } }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle(stringResource(R.string.tab_crew)) {
            IconButton(onClick = { scan.launch(scanOptions(ctx.getString(R.string.scan_crew))) }) { Icon(Icons.Outlined.QrCodeScanner, stringResource(R.string.crew_join_qr), tint = Eo.Text2) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!s.net.crewOk) item {
                Text(stringResource(R.string.crew_server_soon), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Eo.Card).padding(12.dp))
            }
            item { MyStatus(s) }
            if (s.profile.isCouple) item { CoupleCard(s) }
            if (s.crews.isEmpty()) item {
                EmptyState(Icons.Outlined.Groups, stringResource(R.string.crew_empty_title), stringResource(R.string.crew_empty_hint))
            }
            items(s.crews, key = { it.crew.id }) { c -> CrewCard(c, { invite = c.crew }, { point = c.crew }, { leave = c.crew }) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EoButton(stringResource(R.string.crew_create), { create = true }, Modifier.weight(1f), enabled = s.started && s.crews.size < Rules.CREW_MAX)
                    EoGhostButton(stringResource(R.string.crew_join), { join = true }, Modifier.weight(1f), enabled = s.started)
                }
                if (!s.started) Text(stringResource(R.string.crew_starting), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                Text(stringResource(R.string.crew_privacy), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }

    if (create) NameDialog(stringResource(R.string.crew_create), stringResource(R.string.crew_name), Rules.CREW_NAME_MAX, { create = false }) { n ->
        create = false; Session.createCrew(n)?.let { invite = it }
    }
    if (join) NameDialog(stringResource(R.string.crew_join), stringResource(R.string.crew_paste_code), 400, { join = false }) { code ->
        if (Session.joinCrew(code)) join = false
    }
    invite?.let { c -> InviteDialog(c) { invite = null } }
    point?.let { c ->
        NameDialog(stringResource(R.string.crew_point_set), stringResource(R.string.crew_point_hint), Rules.CREW_POINT_MAX, { point = null }) { t -> Session.setCrewPoint(c.id, t); point = null }
    }
    leave?.let { c ->
        ConfirmDialog(stringResource(R.string.crew_leave_q, c.name), stringResource(R.string.crew_leave_hint), stringResource(R.string.crew_leave), { Session.leaveCrew(c.id); leave = null }) { leave = null }
    }
}

/** Onde eu estou, para a galera: longe, a caminho ou no lugar (dentro de um lugar vira "no lugar" sozinho). */
@Composable
private fun MyStatus(s: Snap) {
    val ctx = LocalContext.current
    Column {
        ListHeader(stringResource(R.string.crew_my_status))
        if (s.place != null) Text(stringResource(R.string.crew_status_in_place, s.place.name), color = Eo.On, fontSize = 14.sp)
        else ChipGroup(CrewStatus.entries, setOf(s.myStatus), { ctx.getString(statusLabel(it)) }, { Session.setMyStatus(it) })
    }
}

fun statusLabel(st: CrewStatus) = when (st) { CrewStatus.LONGE -> R.string.status_away; CrewStatus.INDO -> R.string.status_going; CrewStatus.NO_LUGAR -> R.string.status_here }

/** Casal: o par aparece aqui quando está por perto. Os dois têm perfis próprios e decidem juntos no radar. */
@Composable
private fun CoupleCard(s: Snap) {
    EoCard {
        SectionTitle(stringResource(R.string.couple_card), Icons.Outlined.Groups)
        val p = s.partner
        if (p != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.thumb, p.nick.ifBlank { "?" }, 44.dp); Spacer(Modifier.width(10.dp))
            Column { Text(p.nick.ifBlank { stringResource(R.string.no_nick) }, color = Eo.Text, fontSize = 15.sp); Text(stringResource(R.string.couple_near), color = Eo.On, fontSize = 13.sp) }
        } else Text(stringResource(R.string.couple_far), color = Eo.Text2, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.couple_tip), color = Eo.Text2, fontSize = 12.sp)
    }
}

@Composable
private fun CrewCard(c: CrewUi, onInvite: () -> Unit, onPoint: () -> Unit, onLeave: () -> Unit) {
    EoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.crew.name, color = Eo.Text, fontSize = 18.sp)
                val here = c.mates.count { it.status == CrewStatus.NO_LUGAR && it.fresh }
                val going = c.mates.count { it.status == CrewStatus.INDO && it.fresh }
                Text(stringResource(R.string.crew_counts, c.mates.size, here, going), color = Eo.Text2, fontSize = 13.sp)
            }
            IconButton(onClick = onInvite) { Icon(Icons.Outlined.QrCode2, stringResource(R.string.crew_invite), tint = Eo.On) }
            IconButton(onClick = onLeave) { Icon(Icons.Outlined.Close, stringResource(R.string.crew_leave), tint = Eo.Text2) }
        }
        Spacer(Modifier.height(8.dp))
        // ponto de encontro: um só, o mais recente vale
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Place, null, tint = Eo.Friend)
            Spacer(Modifier.width(6.dp))
            val pt = c.point
            Column(Modifier.weight(1f)) {
                if (pt != null) {
                    Text(pt.text, color = Eo.Text, fontSize = 15.sp)
                    Text(listOf(pt.place, stringResource(R.string.by_at, pt.by.ifBlank { "?" }, hhmm(pt.at))).filter { it.isNotBlank() }.joinToString(" · "), color = Eo.Text2, fontSize = 12.sp)
                } else Text(stringResource(R.string.crew_no_point), color = Eo.Text2, fontSize = 13.sp)
            }
            EoGhostButton(stringResource(if (pt == null) R.string.crew_point_mark else R.string.crew_point_change), onPoint)
        }
        Spacer(Modifier.height(8.dp))
        if (c.mates.isEmpty()) Text(stringResource(R.string.crew_alone), color = Eo.Text2, fontSize = 13.sp)
        c.mates.forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(m.thumb, m.nick.ifBlank { "?" }, 40.dp, ring = if (!m.fresh) Eo.Border else if (m.status == CrewStatus.NO_LUGAR) Eo.On else Eo.Friend)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.nick.ifBlank { stringResource(R.string.no_nick) }, color = if (m.fresh) Eo.Text else Eo.Text2, fontSize = 15.sp)
                    val where = listOf(stringResource(statusLabel(m.status)), m.place).filter { it.isNotBlank() }.joinToString(" · ")
                    Text(if (m.fresh) where else stringResource(R.string.crew_no_signal), color = Eo.Text2, fontSize = 12.sp)
                }
                if (m.nearby) Pill(stringResource(R.string.near_you), Eo.On)
            }
        }
    }
}

private fun hhmm(at: Long) = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(at))

/** Convite: QR para quem está do lado, ou o código em texto para mandar por mensagem. */
@Composable
private fun InviteDialog(c: Crew, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val code = remember(c) { CrewCode.encode(c) }
    val bmp = remember(code) { QrUtils.make(code) }
    Dialog(onDismissRequest = onClose) {
        EoCard {
            Text(stringResource(R.string.crew_invite_title, c.name), color = Eo.Text, fontSize = 18.sp)
            Text(stringResource(R.string.crew_invite_hint), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            Image(bmp.asImageBitmap(), stringResource(R.string.cd_crew_qr), Modifier.fillMaxWidth().padding(8.dp))
            EoButton(stringResource(R.string.crew_send_code), {
                val txt = ctx.getString(R.string.crew_invite_text, c.name, code)
                try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt), ctx.getString(R.string.invite)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            EoGhostButton(stringResource(R.string.close), onClose, Modifier.fillMaxWidth())
        }
    }
}

/** Caixa simples com um campo de texto e confirmar. */
@Composable
fun NameDialog(title: String, label: String, max: Int, onCancel: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onCancel) {
        EoCard {
            Text(title, color = Eo.Text, fontSize = 18.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(t, { t = it.take(max) }, label = { Text(label) }, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth(), maxLines = 3)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EoButton(stringResource(R.string.ok), { onOk(t.trim()) }, enabled = t.isNotBlank())
                EoGhostButton(stringResource(R.string.cancel), onCancel)
            }
        }
    }
}
