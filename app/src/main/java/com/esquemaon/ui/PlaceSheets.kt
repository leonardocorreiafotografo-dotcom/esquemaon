package com.esquemaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.esquemaon.core.Geo
import com.esquemaon.core.NearPlace
import com.esquemaon.core.Place
import com.esquemaon.core.PlaceCode

/** Texto curto do lugar: tipo e faixa de movimento (sem números abaixo de 10). */
fun placeLine(c: Context, p: NearPlace): String {
    val kind = c.getString(when {
        p.kind == "a" -> R.string.kind_area; p.kind == "s" && !p.fixed -> R.string.kind_new_spot; p.kind == "s" -> R.string.kind_spot
        p.cred -> R.string.kind_venue_cred; else -> R.string.kind_venue
    })
    val mov = when (p.lvl) { 2 -> c.getString(R.string.place_now, p.inside, p.going); 1 -> Geo.FEW_LABEL; else -> c.getString(R.string.place_low) }
    return "$kind · $mov"
}

/** Onda de movimento de hoje: sobe e desce por horário, sem números. */
@Composable
fun Wave(id: String) {
    var w by remember(id) { mutableStateOf<List<Float>>(emptyList()) }
    LaunchedEffect(id) { Places.wave(id) { w = it } }
    if (w.none { it > 0f }) { Text(stringResource(R.string.wave_empty), color = Eo.Text2, fontSize = 12.sp); return }
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val peak = w.indices.maxByOrNull { w[it] } ?: 0
    Text(stringResource(R.string.wave_title, peak), color = Eo.Text2, fontSize = 12.sp)
    val desc = stringResource(R.string.wave_title, peak)
    Canvas(Modifier.fillMaxWidth().height(56.dp).padding(vertical = 4.dp).semanticsDesc(desc)) {
        val stepX = size.width / 23f
        val path = androidx.compose.ui.graphics.Path()
        val area = androidx.compose.ui.graphics.Path()
        w.forEachIndexed { i, v ->
            val x = i * stepX; val y = size.height * (1f - v * 0.9f)
            if (i == 0) { path.moveTo(x, y); area.moveTo(x, size.height); area.lineTo(x, y) }
            else { val px = (i - 1) * stepX; val py = size.height * (1f - w[i - 1] * 0.9f); path.cubicTo(px + stepX / 2, py, x - stepX / 2, y, x, y); area.cubicTo(px + stepX / 2, py, x - stepX / 2, y, x, y) }
        }
        area.lineTo(size.width, size.height); area.close()
        drawPath(area, Eo.On.copy(alpha = 0.15f))
        drawPath(path, Eo.On, style = Stroke(2.dp.toPx()))
        val hx = hour * stepX
        drawLine(Eo.Text2, Offset(hx, 0f), Offset(hx, size.height), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("0h", "6h", "12h", "18h", "23h").forEach { Text(it, color = Eo.Text2, fontSize = 12.sp) }
    }
}

/** Descrição para leitor de tela em desenhos (Canvas), que não têm texto próprio. */
fun Modifier.semanticsDesc(d: String): Modifier = this.semantics { contentDescription = d }

/**
 * Ações do lugar: entrar (ponto avulso, a até 100 m), "estou indo" (some em 1 h), avisar quando encher, chamar amigos,
 * rota, credenciamento e, para o gerente, ajustar o tamanho.
 */
@Composable
internal fun PlaceActions(p: NearPlace, snap: Snap, route: (NearPlace) -> Unit) {
    var claim by remember { mutableStateOf(false) }
    var shape by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val sim = p.id.startsWith("sim-")           // lugar do simulador: dá para entrar e sair de mentira, mesmo sem GPS
        val here = sim || Places.loc?.let { Geo.km(it.first, it.second, p.lat, p.lng) * 1000 <= Geo.RADIUS_M } == true
        val inThis = snap.place?.mapId == p.id
        if (p.openEntry && !inThis) {
            val dist = Places.loc?.let { (Geo.km(it.first, it.second, p.lat, p.lng) * 1000).toInt() } ?: 0
            EoButton(stringResource(R.string.enter_place), { Session.joinPlace(Place.spot(p.id, p.name, p.lat, p.lng, ProfileStore.today())) },
                Modifier.fillMaxWidth(), icon = Icons.Outlined.Login, enabled = here && snap.started)
            Text(
                when {
                    !sim && Places.loc == null -> stringResource(R.string.enter_need_gps)
                    !here -> stringResource(R.string.enter_too_far, dist)
                    else -> stringResource(R.string.enter_ok, dist)
                }, color = Eo.Text2, fontSize = 12.sp,
            )
        } else if (p.kind == "v" && !inThis && here) Text(stringResource(R.string.enter_need_qr), color = Eo.Text2, fontSize = 12.sp)
        if (inThis) EoGhostButton(stringResource(R.string.leave_place), { Session.leavePlace() }, Modifier.fillMaxWidth())
        if (Places.goingId == p.id) EoGhostButton(stringResource(R.string.going_cancel), { Places.cancelGoing() }, Modifier.fillMaxWidth())
        else if (!inThis) EoButton(stringResource(R.string.going_there), { Places.setGoing(p) }, Modifier.fillMaxWidth())
        if (!inThis && !sim) {
            val watching = p.id in Places.watched
            EoGhostButton(stringResource(if (watching) R.string.watch_on else R.string.watch_off), {
                Session.say(if (Places.toggleWatch(p.id)) R.string.msg_watch_on else R.string.msg_watch_off)
            }, Modifier.fillMaxWidth())
        }
        val name = p.name.ifBlank { stringResource(R.string.place_generic) }
        EoGhostButton(stringResource(R.string.invite_friends_to, name), {
            val txt = ctx.getString(R.string.invite_text, name, Updater.APK_URL)
            try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt), ctx.getString(R.string.invite)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }, Modifier.fillMaxWidth())
        if (p.lvl == 2 && p.total >= Geo.ROUTE_MIN) EoGhostButton(stringResource(R.string.open_route), { route(p) }, Modifier.fillMaxWidth())
        if (p.kind != "a" && !p.cred) EoGhostButton(stringResource(R.string.claim_owner), { claim = true }, Modifier.fillMaxWidth())
        if (p.cred && !sim) EoGhostButton(stringResource(R.string.shape_adjust), { shape = true }, Modifier.fillMaxWidth())
    }
    if (shape) ShapeEditorFlow(p) { shape = false }
    if (claim) ClaimDialog(p) { claim = false }
}

/** Pedido de credenciamento: o lugar passa a ter gerente, QR interno próprio e painel (serviço pago). */
@Composable
private fun ClaimDialog(p: NearPlace, onClose: () -> Unit) {
    var who by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose) {
        EoCard {
            Text(stringResource(R.string.claim_title, p.name.ifBlank { stringResource(R.string.place_generic) }), color = Eo.On, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.claim_hint), color = Eo.Text2, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(who, { who = it.take(60) }, label = { Text(stringResource(R.string.claim_who)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(contact, { contact = it.take(80) }, label = { Text(stringResource(R.string.claim_contact)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            EoButton(stringResource(if (sending) R.string.sending else R.string.claim_send), {
                sending = true
                Places.claim(p.id, who, contact) { ok ->
                    sending = false
                    Session.say(if (ok) R.string.msg_claim_ok else R.string.msg_claim_fail)
                    if (ok) onClose()
                }
            }, Modifier.fillMaxWidth(), enabled = contact.isNotBlank() && !sending)
            Spacer(Modifier.height(6.dp))
            EoGhostButton(stringResource(R.string.cancel), onClose, Modifier.fillMaxWidth())
        }
    }
}

/** Criar um lugar que ainda não está no mapa. Fica fixo depois que duas outras pessoas entrarem nele. */
@Composable
internal fun NewSpotDialog(at: Pair<Double, Double>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onClose) {
        EoCard {
            Text(stringResource(R.string.spot_title), color = Eo.On, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.spot_hint), color = Eo.Text2, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.place_name)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth(),
                isError = err.isNotEmpty(), supportingText = if (err.isNotEmpty()) { { Text(err, color = Eo.Danger) } } else null)
            Spacer(Modifier.height(10.dp))
            EoButton(stringResource(if (busy) R.string.creating else R.string.spot_create), {
                busy = true; err = ""
                Places.createSpot(at.first, at.second, name.trim()) { id, e ->
                    busy = false
                    if (id != null) { Session.say(R.string.msg_spot_ok); Places.refresh(ctx); onClose() } else err = e
                }
            }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !busy)
            Spacer(Modifier.height(6.dp))
            EoGhostButton(stringResource(R.string.cancel), onClose, Modifier.fillMaxWidth())
        }
    }
}

/** O gerente gera o QR da noite (com o código do lugar e do gerente que recebeu no credenciamento). */
@Composable
internal fun HostDialog(snap: Snap, onClose: () -> Unit) {
    var name by remember { mutableStateOf(Prefs.getString("host_name", "")) }
    var zones by remember { mutableStateOf(Prefs.getString("host_zones", "")) }
    var vid by remember { mutableStateOf(Prefs.getString("host_vid", "")) }
    var code by remember { mutableStateOf(Prefs.getString("host_code", "")) }
    val idOk = vid.trim().lowercase().matches(Regex("[0-9a-f]{12}")) && code.isNotBlank()
    var place by remember { mutableStateOf<Place?>(null) }
    val ctx = LocalContext.current
    var locating by remember { mutableStateOf(false) }
    val defZones = stringResource(R.string.host_zones_default)
    fun create() {
        Prefs.putString("host_name", name); Prefs.putString("host_zones", zones)
        val v = vid.trim().lowercase().takeIf { it.matches(Regex("[0-9a-f]{12}")) } ?: return
        Prefs.putString("host_vid", v); Prefs.putString("host_code", code.trim())
        val z = zones.ifBlank { defZones }.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(10)
        locating = true
        Places.locate(ctx) { l ->
            locating = false
            place = Place(PlaceCode.newKey(), name.ifBlank { ctx.getString(R.string.place_generic) }, z, ProfileStore.today(), l?.first ?: Double.NaN, l?.second ?: Double.NaN, v)
        }
    }
    val locPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { create() }
    Dialog(onDismissRequest = onClose) {
        EoCard {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.host_title), color = Eo.Text, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                val pl = place
                if (pl == null) {
                    Text(stringResource(R.string.host_hint), color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.place_name)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(zones, { zones = it.take(160) }, label = { Text(stringResource(R.string.host_zones)) }, placeholder = { Text(defZones) }, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(vid, { vid = it.take(12) }, label = { Text(stringResource(R.string.host_vid)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(code, { code = it.take(40) }, label = { Text(stringResource(R.string.host_code)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    EoButton(stringResource(if (locating) R.string.locating else R.string.host_make_qr), {
                        if (Places.hasPerm(ctx)) create() else locPerm.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                    }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && idOk && !locating)
                } else {
                    val bmp = remember(pl) { QrUtils.make(PlaceCode.encode(pl)) }
                    val live = snap.hosting == pl
                    Text(pl.name, color = Eo.On, fontSize = 16.sp)
                    if (!pl.hasGps) Text(stringResource(R.string.host_no_gps), color = Eo.Danger, fontSize = 12.sp)
                    androidx.compose.foundation.Image(bmp.asImageBitmap(), stringResource(R.string.cd_place_qr), Modifier.fillMaxWidth().padding(8.dp))
                    Text(stringResource(R.string.host_qr_hint), color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    if (live) EoGhostButton(stringResource(R.string.host_stop), { Session.host(null) }, Modifier.fillMaxWidth())
                    else EoButton(stringResource(R.string.host_start), { Session.host(pl) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Storefront)
                    Spacer(Modifier.height(8.dp))
                    EoGhostButton(stringResource(R.string.host_again), { Session.host(null); place = null }, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                EoGhostButton(stringResource(R.string.close), onClose, Modifier.fillMaxWidth())
            }
        }
    }
}
