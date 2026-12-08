package com.esquemaon

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Image
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun batteryOk(ctx: Context): Boolean = try {
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
} catch (_: Exception) { false }

private fun askBattery(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: Exception) {
        try { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
    }
}

/** Ajustes: atualização, Bluetooth e bateria, privacidade, dados e sobre. */
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val upd by Updater.state.collectAsState()
    var showDist by remember { mutableStateOf(Prefs.getBool(Prefs.SHOW_DISTANCE, true)) }
    var vibrate by remember { mutableStateOf(Prefs.getBool(Prefs.VIBRATE, true)) }
    var relayCharging by remember { mutableStateOf(Prefs.getBool(Prefs.RELAY_ONLY_CHARGING, false)) }
    var limitMb by remember { mutableStateOf(Prefs.getInt(Prefs.RELAY_LIMIT_MB, 20)) }
    var confirmWipe by remember { mutableStateOf(false) }
    var batteryDone by remember { mutableStateOf(batteryOk(ctx)) }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Ajustes", color = Eo.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)

        // ---------------- Atualização
        EoCard {
            SectionTitle("Atualização", Icons.Outlined.SystemUpdate)
            Text("Versão instalada: ${Updater.localName(ctx)} (${Updater.localCode(ctx)})", color = Eo.Text, fontSize = 14.sp)
            Gap(6)
            val status = when (val s = upd) {
                is Updater.State.Idle -> "Toque em verificar para procurar uma versão nova."
                is Updater.State.Checking -> "Verificando…"
                is Updater.State.UpToDate -> "Você está na versão mais recente."
                is Updater.State.Available -> "Nova versão disponível: ${s.name}"
                is Updater.State.Downloading -> "Baixando… ${s.pct}%"
                is Updater.State.Ready -> "Versão ${s.name} baixada e conferida. Pronta para instalar."
                is Updater.State.Failed -> "Não foi possível concluir: ${s.msg}"
            }
            Text(status, color = Eo.Text2, fontSize = 13.sp)
            if (upd is Updater.State.Checking) { Gap(8); LinearProgressIndicator(color = Eo.On, trackColor = Eo.Border, modifier = Modifier.fillMaxWidth()) }
            val d = upd
            if (d is Updater.State.Downloading) {
                Gap(8)
                LinearProgressIndicator(progress = { d.pct / 100f }, color = Eo.On, trackColor = Eo.Border, modifier = Modifier.fillMaxWidth())
            }
            Gap(12)
            EoButton(
                "Verificar atualização",
                onClick = { Thread { Updater.check(ctx.applicationContext) }.start() },
                icon = Icons.Outlined.Refresh,
                enabled = upd !is Updater.State.Checking && upd !is Updater.State.Downloading,
                modifier = Modifier.fillMaxWidth(),
            )
            if (upd is Updater.State.Available) {
                Gap(8)
                EoButton(
                    "Baixar atualização",
                    onClick = { Thread { Updater.download(ctx.applicationContext) }.start() },
                    icon = Icons.Outlined.Download,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (upd is Updater.State.Ready) {
                Gap(8)
                EoButton(
                    if (Updater.canInstall(ctx)) "Instalar agora" else "Permitir instalar e instalar",
                    onClick = { if (Updater.canInstall(ctx)) Updater.install(ctx) else Updater.openInstallPermission(ctx) },
                    icon = Icons.Outlined.SystemUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Gap(8)
            Text("O arquivo vem do GitHub do projeto (${Updater.REPO}). A internet só é usada quando você toca em verificar.", color = Eo.Text2, fontSize = 11.sp)
        }

        // ---------------- demonstração
        EoCard {
            SectionTitle("Modo demonstração", Icons.Outlined.Refresh)
            var demoOn by remember { mutableStateOf(Demo.on) }
            Text("Põe pessoas de mentira no seu radar e lugares de mentira no mapa, para você testar interesse, aceite, chat e \"indo/lá\" sozinho. Nada sai do celular.", color = Eo.Text2, fontSize = 13.sp)
            if (Session.offToday()) {
                Gap(10)
                Text("Você saiu do radar hoje (\"Não deu certo\"). Volta sozinho às 06:00.", color = Eo.Danger, fontSize = 13.sp)
                Gap(6)
                EoGhostButton("Voltar ao radar agora", { Session.clearBlock(); Toast.makeText(ctx, "Liberado. Aperte Ficar ON.", Toast.LENGTH_LONG).show() }, Modifier.fillMaxWidth())
            }
            Gap(10)
            if (!demoOn) EoButton("Ligar demonstração", {
                if (Demo.start()) { demoOn = true; Places.refresh(ctx); Toast.makeText(ctx, "Demonstração ligada. Fique ON no Radar.", Toast.LENGTH_LONG).show() }
                else Toast.makeText(ctx, "Abra o Radar e permita o Bluetooth primeiro.", Toast.LENGTH_LONG).show()
            }, Modifier.fillMaxWidth())
            else {
                EoButton("Alguém demonstra interesse em mim", {
                    val n = Demo.simulateInterest()
                    Toast.makeText(ctx, if (n != null) "$n demonstrou interesse." else "Fique ON e espere os robôs aparecerem no radar.", Toast.LENGTH_LONG).show()
                }, Modifier.fillMaxWidth())
                Gap(6)
                Text("Para eles receberem interesse seu, toque numa bolinha \"(demo)\" no radar. Ana, Bia, Leo, Alex e o casal aceitam; Carla e Rafa ignoram; Duda aceita mas diz \"agora não\" no fim.", color = Eo.Text2, fontSize = 12.sp)
                Gap(6)
                EoGhostButton("Desligar demonstração", { Demo.stop(); demoOn = false; Places.refresh(ctx) }, Modifier.fillMaxWidth())
            }
        }

        // ---------------- Bluetooth e bateria
        EoCard {
            SectionTitle("Conexão e bateria", Icons.Outlined.BatteryChargingFull)
            val online = com.esquemaon.mesh.MeshState.meshOnline.value
            val err = com.esquemaon.mesh.MeshState.meshError.value
            Text(
                when {
                    !Session.started -> "Radar desligado"
                    err == "bt.off" -> "Bluetooth desligado: ligue para ver quem está perto"
                    online -> "Funcionando · ${com.esquemaon.mesh.MeshState.meshNeighbors.intValue} aparelho(s) ao alcance"
                    else -> "Procurando aparelhos…"
                },
                color = if (online) Eo.On else Eo.Text, fontSize = 14.sp,
            )
            Gap(6)
            Text(
                "O app precisa ficar ligado para ver quem está perto. Em vários celulares o Android encerra apps em segundo plano; liberar a otimização de bateria evita isso.",
                color = Eo.Text2, fontSize = 13.sp,
            )
            Gap(10)
            Text(
                if (com.esquemaon.mesh.MeshHub.relayOnline()) "Internet: conectado ao repasse (ações rápidas)" else "Internet: sem repasse (as ações vão pelo Bluetooth, mais devagar)",
                color = if (com.esquemaon.mesh.MeshHub.relayOnline()) Eo.On else Eo.Text2, fontSize = 13.sp,
            )
            Gap(10)
            EoGhostButton(
                if (batteryDone) "Otimização de bateria já liberada" else "Liberar otimização de bateria",
                onClick = { askBattery(ctx); batteryDone = batteryOk(ctx) },
                enabled = !batteryDone,
                icon = Icons.Outlined.BatteryChargingFull,
                modifier = Modifier.fillMaxWidth(),
            )
            Gap(6)
            EoSwitchRow(
                "Repassar mensagens de outros só carregando",
                "Ajuda a entrega no lugar, mas gasta bateria. Ligado: só repassa com o cabo.",
                relayCharging,
            ) { relayCharging = it; Prefs.putBool(Prefs.RELAY_ONLY_CHARGING, it) }
            Text("Limite diário de repasse", color = Eo.Text, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                listOf(10, 20, 50).forEach { mb ->
                    FilterChip(
                        selected = limitMb == mb,
                        onClick = { limitMb = mb; Prefs.putInt(Prefs.RELAY_LIMIT_MB, mb) },
                        label = { Text("$mb MB") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Eo.On,
                            selectedLabelColor = Eo.Bg,
                            labelColor = Eo.Text,
                        ),
                    )
                }
            }
        }

        // ---------------- Privacidade
        EoCard {
            SectionTitle("Privacidade e avisos", Icons.Outlined.Lock)
            EoSwitchRow(
                "Mostrar faixa de distância no meu card",
                "Os outros veem \"no seu raio\", nunca metros nem posição.",
                showDist,
            ) { showDist = it; Prefs.putBool(Prefs.SHOW_DISTANCE, it) }
            EoSwitchRow(
                "Vibração curta nos avisos",
                "Sem som por padrão, para não chamar atenção.",
                vibrate,
            ) { vibrate = it; Prefs.putBool(Prefs.VIBRATE, it) }
            Gap(6)
            EoGhostButton(
                "Apagar meus dados deste aparelho",
                onClick = { confirmWipe = true },
                icon = Icons.Outlined.Delete,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ---------------- Regras
        EoCard {
            SectionTitle("Como funciona", Icons.Outlined.Info)
            listOf(
                "Só maiores de 18. Fotos tiradas na hora, que expiram às 06:00.",
                "Até ${com.esquemaon.core.Rules.MAX_ACTIVE} interesses ativos e ${com.esquemaon.core.Rules.MAX_PER_NIGHT} por noite.",
                "Recusa e tempo esgotado aparecem igual: \"Interesse expirado.\"",
                "Roupa e ponto de encontro só aparecem depois do aceite.",
                "Em casal, vale o que for primeiro: quem responder decide pelos dois.",
                "Esquema de amigo só sai com a autorização do amigo.",
            ).forEach { Text("• $it", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }

        // ---------------- Sobre
        EoCard {
            SectionTitle("Sobre", Icons.Outlined.Info)
            Image(
                painter = painterResource(R.drawable.logo_esquemaon),
                contentDescription = "EsquemaOn",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(140.dp),
            )
            Gap(8)
            Text("EsquemaOn", color = Eo.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(
                "Versão ${Updater.localName(ctx)}",
                color = Eo.Text2, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            Gap(6)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text("Autor: ", color = Eo.Text2, fontSize = 14.sp)
                Text("Leonardo Correia", color = Eo.On, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("© 2026", color = Eo.Text2, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        Gap(8)
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            containerColor = Eo.Card,
            title = { Text("Apagar tudo?", color = Eo.Text) },
            text = { Text("Perfil, ajustes e dados da noite serão apagados deste aparelho. Não dá para desfazer.", color = Eo.Text2) },
            confirmButton = {
                TextButton(onClick = {
                    Prefs.clearAll()
                    showDist = true; vibrate = true; relayCharging = false; limitMb = 20
                    confirmWipe = false
                }) { Text("Apagar", color = Eo.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancelar", color = Eo.Text) } },
        )
    }
}
