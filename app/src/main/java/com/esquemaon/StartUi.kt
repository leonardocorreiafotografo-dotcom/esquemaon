package com.esquemaon

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.mesh.MeshState

private fun btOn(c: Context): Boolean = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true

/** Primeira tela do app: 1) perfil e foto nova  2) Bluetooth  3) ficar ON. Sai sozinha quando o ON liga. */
@Composable
fun StartScreen(onSkip: () -> Unit) {
    val ctx = LocalContext.current
    Session.tick.let { }
    var denied by remember { mutableStateOf(false) }
    var btRev by remember { mutableStateOf(0) }
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { btRev++ }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val ok = r.filterKeys { it != Manifest.permission.POST_NOTIFICATIONS }.values.all { it }
        denied = !ok
        if (ok) {
            Session.startRadar()
            if (!btOn(ctx)) enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }
    }
    val profileOk = Session.canGoOn()
    btRev.let { }
    val btReady = Session.started && btOn(ctx) && MeshState.meshError.value != "bt.off"
    val step = when { !profileOk -> 1; !btReady -> 2; else -> 3 }
    LaunchedEffect(step) { if (step == 2 && !Session.started) perms.launch(btPerms()) }

    Column(Modifier.fillMaxSize().background(Eo.Bg)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Passo $step de 3", color = Eo.Text2, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            androidx.compose.material3.TextButton(onClick = onSkip) { Text("Pular e ver o mapa", color = Eo.Text2, fontSize = 13.sp) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 1..3) Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (i <= step) Eo.On else Eo.Border))
        }
        when (step) {
            1 -> {
                Text("Crie seu perfil e tire a foto de hoje. Marque \"me interesso por\". O próximo passo abre sozinho.", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) { ProfileScreen() }
            }
            2 -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Ligar o Bluetooth", color = Eo.Text, fontSize = 24.sp)
                EoCard {
                    Text(
                        if (denied) "Sem a permissão o radar não funciona. O Bluetooth só mostra quem está perto de você, e as fotos só aparecem para quem está no mesmo lugar."
                        else if (Session.started && !btOn(ctx)) "O Bluetooth está desligado. Ligue para aparecer no radar."
                        else "Permita o Bluetooth para ver e ser visto por perto. A conversa em si vai pela internet.",
                        color = Eo.Text2, fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    EoButton(
                        if (Session.started && !btOn(ctx)) "Ligar Bluetooth" else "Permitir Bluetooth",
                        { if (Session.started) enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) else perms.launch(btPerms()) },
                        Modifier.fillMaxWidth(), icon = Icons.Outlined.Bluetooth,
                    )
                }
            }
            else -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Tudo pronto", color = Eo.Text, fontSize = 26.sp)
                Spacer(Modifier.height(8.dp))
                Text("Todo mundo aqui quer se relacionar: pode ser um papo, uma dança, uma aventura de balada ou algo a mais. Sem pressão. Aperte para entrar no radar.", color = Eo.Text2, fontSize = 14.sp)
                Spacer(Modifier.height(24.dp))
                EoButton("Ficar ON", { Session.goOn() }, Modifier.fillMaxWidth().height(64.dp))
            }
        }
    }
}
