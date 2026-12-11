package com.esquemaon.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.*

/** Aba Eu: meu perfil (o que os outros veem) e, separado, segurança e ajustes. */
@Composable
fun MeTab(s: Snap) {
    var part by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(s.myThumb, s.profile.nick.ifBlank { "?" }, 52.dp, ring = presenceColor(s.presence))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.profile.nick.ifBlank { stringResource(R.string.no_nick) }, color = Eo.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(stringResource(R.string.me_status, stringResource(presenceLabel(s.presence)), stringResource(if (s.profile.isCouple) R.string.couple else R.string.single)), color = Eo.Text2, fontSize = 13.sp)
            }
        }
        Segmented(listOf(stringResource(R.string.me_profile), stringResource(R.string.me_settings)), part, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) { part = it }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (part == 0) ProfileEditor(s)
            else {
                EoCard {
                    SectionTitle(stringResource(R.string.safety_title), Icons.Outlined.HealthAndSafety)
                    Text(stringResource(R.string.safety_hint), color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    SafetyRow(null, s.place?.name, System.currentTimeMillis())
                    Spacer(Modifier.height(6.dp))
                    EoGhostButton(stringResource(R.string.safety_off_tonight), { Session.blockToday() }, Modifier.fillMaxWidth(), enabled = !s.blockedToday)
                }
                SettingsSection(s)
            }
        }
    }
}

/**
 * Primeira vez no app: o que é (três pilares), a verdade sobre conexões e as permissões. O perfil fica para a aba Eu;
 * dá para usar o mapa e a galera antes de aparecer para alguém.
 */
@Composable
fun Onboarding(onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.filterKeys { it != Manifest.permission.POST_NOTIFICATIONS }.values.all { it }) Session.enableBle()
        step = 2
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.onb_step, step + 1, 3), color = Eo.Text2, fontSize = 13.sp)
        when (step) {
            0 -> {
                Text(stringResource(R.string.onb_title), color = Eo.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Pillar(Icons.Outlined.Groups, R.string.onb_p1_t, R.string.onb_p1_d)
                Pillar(Icons.Outlined.Place, R.string.onb_p2_t, R.string.onb_p2_d)
                Pillar(Icons.Outlined.FavoriteBorder, R.string.onb_p3_t, R.string.onb_p3_d)
                Text(stringResource(R.string.onb_adults), color = Eo.Text2, fontSize = 13.sp)
                EoButton(stringResource(R.string.next), { step = 1 }, Modifier.fillMaxWidth())
            }
            1 -> {
                Text(stringResource(R.string.onb_conn_title), color = Eo.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Pillar(Icons.Outlined.Bluetooth, R.string.onb_ble_t, R.string.onb_ble_d)
                Pillar(Icons.Outlined.Place, R.string.onb_net_t, R.string.onb_net_d)
                Text(stringResource(R.string.onb_conn_privacy, com.esquemaon.mesh.Relay.host()), color = Eo.Text2, fontSize = 13.sp)
                EoButton(stringResource(R.string.allow), { perms.launch(btPerms() + arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, Modifier.fillMaxWidth())
                EoGhostButton(stringResource(R.string.later), { step = 2 }, Modifier.fillMaxWidth())
            }
            else -> {
                Text(stringResource(R.string.onb_presence_title), color = Eo.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                com.esquemaon.core.Presence.entries.forEach { p ->
                    Row(verticalAlignment = Alignment.Top) {
                        androidx.compose.material3.Icon(presenceIcon(p), null, tint = presenceColor(p))
                        Spacer(Modifier.width(10.dp))
                        Column { Text(stringResource(presenceLabel(p)), color = Eo.Text, fontSize = 16.sp); Text(stringResource(presenceHint(p)), color = Eo.Text2, fontSize = 13.sp) }
                    }
                }
                Text(stringResource(R.string.onb_presence_rule), color = Eo.Text2, fontSize = 13.sp)
                EoButton(stringResource(R.string.onb_finish), onDone, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Pillar(icon: androidx.compose.ui.graphics.vector.ImageVector, title: Int, desc: Int) {
    Row(verticalAlignment = Alignment.Top) {
        androidx.compose.material3.Icon(icon, null, tint = Eo.On)
        Spacer(Modifier.width(12.dp))
        Column { Text(stringResource(title), color = Eo.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(desc), color = Eo.Text2, fontSize = 14.sp) }
    }
}
