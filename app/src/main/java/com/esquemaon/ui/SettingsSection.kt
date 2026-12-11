package com.esquemaon.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.*
import com.esquemaon.mesh.Relay
import com.esquemaon.core.Rules
import com.esquemaon.mesh.MeshState

private fun batteryOk(ctx: Context): Boolean = try {
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
} catch (_: Exception) { false }

private fun askBattery(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        try { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
    }
}

/** Ferramentas de teste só aparecem no build de desenvolvimento ou depois de 7 toques na versão (gesto escondido). */
object DevGate {
    var unlocked by mutableStateOf(BuildConfig.DEBUG || Prefs.getBool("dev_tools", false))
        private set
    private var taps = 0
    fun tap() { if (unlocked) return; if (++taps >= 7) { unlocked = true; Prefs.putBool("dev_tools", true); Session.say(R.string.msg_dev_on) } }
    fun lock() { unlocked = BuildConfig.DEBUG; Prefs.putBool("dev_tools", false); taps = 0; if (Places.sim) Places.toggleSim(false) }
}

/** Ajustes: conexão e bateria, avisos, como funciona, atualização, dados e sobre. */
@Composable
fun SettingsSection(s: Snap) {
    val ctx = LocalContext.current
    var vibrate by remember { mutableStateOf(Prefs.getBool(Prefs.VIBRATE, true)) }
    var relayCharging by remember { mutableStateOf(Prefs.getBool(Prefs.RELAY_ONLY_CHARGING, false)) }
    var limitMb by remember { mutableIntStateOf(Prefs.getInt(Prefs.RELAY_LIMIT_MB, 20)) }
    var confirmWipe by remember { mutableStateOf(false) }
    var batteryDone by remember { mutableStateOf(batteryOk(ctx)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // ---------------- Conexão
        EoCard {
            SectionTitle(stringResource(R.string.set_connection), Icons.Outlined.BatteryChargingFull)
            val m = s.mesh
            Text(stringResource(when {
                !m.bleOn -> R.string.set_ble_noperm
                m.btError == "bt.off" -> R.string.conn_bt_off
                m.btOnline -> R.string.set_ble_ok
                else -> R.string.set_ble_search
            }, m.neighbors), color = if (m.btOnline) Eo.On else Eo.Text, fontSize = 14.sp)
            Text(stringResource(if (m.relayOnline) R.string.set_relay_on else R.string.set_relay_off), color = if (m.relayOnline) Eo.On else Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            Text(stringResource(R.string.set_how_it_connects, Relay.host()), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Gap(8)
            EoGhostButton(stringResource(if (batteryDone) R.string.set_battery_ok else R.string.set_battery), { askBattery(ctx); batteryDone = batteryOk(ctx) }, Modifier.fillMaxWidth(), enabled = !batteryDone, icon = Icons.Outlined.BatteryChargingFull)
            EoSwitchRow(stringResource(R.string.set_relay_charging), stringResource(R.string.set_relay_charging_hint), relayCharging) { relayCharging = it; Prefs.putBool(Prefs.RELAY_ONLY_CHARGING, it) }
            Text(stringResource(R.string.set_relay_limit), color = Eo.Text, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            ChipGroup(listOf(10, 20, 50), setOf(limitMb), { "$it MB" }, { limitMb = it; Prefs.putInt(Prefs.RELAY_LIMIT_MB, it) })
        }

        // ---------------- Avisos e dados
        EoCard {
            SectionTitle(stringResource(R.string.set_privacy), Icons.Outlined.Lock)
            EoSwitchRow(stringResource(R.string.set_vibrate), stringResource(R.string.set_vibrate_hint), vibrate) { vibrate = it; Prefs.putBool(Prefs.VIBRATE, it) }
            Gap(6)
            EoGhostButton(stringResource(R.string.set_wipe), { confirmWipe = true }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Delete)
        }

        // ---------------- Regras
        EoCard {
            SectionTitle(stringResource(R.string.set_rules), Icons.Outlined.Info)
            listOf(
                stringResource(R.string.rule_1), stringResource(R.string.rule_2, Rules.MAX_ACTIVE, Rules.MAX_PER_NIGHT), stringResource(R.string.rule_3),
                stringResource(R.string.rule_4), stringResource(R.string.rule_5), stringResource(R.string.rule_6),
            ).forEach { Text("• $it", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }

        UpdateCard()

        // ---------------- Sobre (7 toques na versão liberam as ferramentas de teste)
        EoCard {
            Image(painterResource(R.drawable.logo_esquemaon), stringResource(R.string.app_name), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(96.dp))
            Text(stringResource(R.string.app_name), color = Eo.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.version, Updater.localName(ctx)), color = Eo.Text2, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clickable { DevGate.tap() }.padding(vertical = 6.dp))
            Text(stringResource(R.string.author_line), color = Eo.Text2, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }

        if (DevGate.unlocked) DevTools()
    }

    if (confirmWipe) AlertDialog(
        onDismissRequest = { confirmWipe = false }, containerColor = Eo.Card,
        title = { Text(stringResource(R.string.wipe_q), color = Eo.Text) },
        text = { Text(stringResource(R.string.wipe_hint), color = Eo.Text2) },
        confirmButton = { TextButton(onClick = { confirmWipe = false; Session.wipe() }) { Text(stringResource(R.string.wipe_ok), color = Eo.Danger) } },
        dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text(stringResource(R.string.cancel), color = Eo.Text) } },
    )
}

@Composable
private fun UpdateCard() {
    val ctx = LocalContext.current
    val upd by Updater.state.collectAsState()
    EoCard {
        SectionTitle(stringResource(R.string.set_update), Icons.Outlined.SystemUpdate)
        Text(when (val st = upd) {
            is Updater.State.Idle -> stringResource(R.string.upd_idle)
            is Updater.State.Checking -> stringResource(R.string.upd_checking)
            is Updater.State.UpToDate -> stringResource(R.string.upd_uptodate)
            is Updater.State.Available -> stringResource(R.string.upd_available, st.name)
            is Updater.State.Downloading -> stringResource(R.string.upd_downloading, st.pct)
            is Updater.State.Ready -> stringResource(R.string.upd_ready, st.name)
            is Updater.State.Failed -> stringResource(R.string.upd_failed, st.msg)
        }, color = Eo.Text2, fontSize = 13.sp)
        if (upd is Updater.State.Checking) { Gap(8); LinearProgressIndicator(color = Eo.On, trackColor = Eo.Border, modifier = Modifier.fillMaxWidth()) }
        val d = upd
        if (d is Updater.State.Downloading) { Gap(8); LinearProgressIndicator(progress = { d.pct / 100f }, color = Eo.On, trackColor = Eo.Border, modifier = Modifier.fillMaxWidth()) }
        Gap(10)
        when (upd) {
            is Updater.State.Available -> EoButton(stringResource(R.string.upd_download), { Thread { Updater.download(ctx.applicationContext) }.start() }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Download)
            is Updater.State.Ready -> EoButton(stringResource(if (Updater.canInstall(ctx)) R.string.upd_install else R.string.upd_allow_install), { if (Updater.canInstall(ctx)) Updater.install(ctx) else Updater.openInstallPermission(ctx) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.SystemUpdate)
            else -> EoGhostButton(stringResource(R.string.upd_check), { Thread { Updater.check(ctx.applicationContext) }.start() }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Refresh,
                enabled = upd !is Updater.State.Checking && upd !is Updater.State.Downloading)
        }
        Text(stringResource(R.string.upd_source, Updater.REPO), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Simulador, último erro e diagnóstico da malha: só para teste, fora do fluxo de quem usa o app. */
@Composable
private fun DevTools() {
    var rev by remember { mutableIntStateOf(0) }
    rev.let { }
    EoCard {
        SectionTitle(stringResource(R.string.dev_title), Icons.Outlined.BugReport)
        EoSwitchRow(stringResource(R.string.dev_sim), stringResource(R.string.dev_sim_hint), Places.sim) { Places.toggleSim(it) }
        if (Session.state.value.blockedToday) EoGhostButton(stringResource(R.string.dev_unblock), { Session.clearBlock() }, Modifier.fillMaxWidth())
        val crash = Prefs.getString("last_crash", "")
        if (crash.isNotEmpty()) {
            Text(stringResource(R.string.dev_crash), color = Eo.Text, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Text(crash, color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            EoGhostButton(stringResource(R.string.dev_clear), { Prefs.putString("last_crash", ""); rev++ }, Modifier.fillMaxWidth())
        }
        Text(stringResource(R.string.dev_log), color = Eo.Text, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        Text(MeshState.logText().takeLast(1500).ifBlank { "—" }, color = Eo.Text2, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            EoGhostButton(stringResource(R.string.refresh), { rev++ }, Modifier.weight(1f))
            EoGhostButton(stringResource(R.string.dev_hide), { DevGate.lock() }, Modifier.weight(1f))
        }
    }
}
