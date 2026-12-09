package com.esquemaon

import android.Manifest
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Check
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.esquemaon.core.*
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.io.File

@Composable
fun eoFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Eo.Text, unfocusedTextColor = Eo.Text, focusedBorderColor = Eo.On, unfocusedBorderColor = Eo.Border,
    focusedLabelColor = Eo.On, unfocusedLabelColor = Eo.Text2, cursorColor = Eo.On,
)

@Composable
fun ProfileScreen() {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    val p = Session.profile
    fun upd(f: Profile.() -> Unit) { p.f(); Session.save(); Session.refreshMe(); rev++ }
    rev.let { }                         // lê para recompor

    // ----- câmera (só câmera: nada de galeria)
    var shotFile by remember { mutableStateOf<File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = shotFile
        if (ok && f != null) {
            val r = Photos.process(f)
            if (r == null) Toast.makeText(ctx, "Não consegui usar essa foto. Tente de novo.", Toast.LENGTH_SHORT).show()
            else if (ProfileStore.addPhoto(ctx, r, p)) Session.refreshMe()
            else if (false) Toast.makeText(ctx, "Máximo de 3 fotos.", Toast.LENGTH_SHORT).show()
            rev++
        } else f?.delete()
    }
    fun launchCamera() {
        val dir = File(ctx.cacheDir, "shots").also { it.mkdirs() }
        val f = File(dir, "s${System.currentTimeMillis()}.jpg")
        shotFile = f
        val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        takePicture.launch(uri)
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) launchCamera() else Toast.makeText(ctx, "Sem câmera não dá para tirar a foto do dia.", Toast.LENGTH_LONG).show()
    }

    // ----- casal
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val id = r.contents?.let { CoupleCode.parse(it) }
        if (id != null) upd { coupleId = id; member = 2 } else if (r.contents != null) Toast.makeText(ctx, "Código de par inválido.", Toast.LENGTH_SHORT).show()
    }
    var showCode by remember { mutableStateOf(false) }

    fun finish() {
        Session.save()
        if (Session.goOn()) Session.goTab = 0
        else Toast.makeText(ctx, "Faltam itens do perfil.", Toast.LENGTH_SHORT).show()
    }
    val btPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.filterKeys { it != Manifest.permission.POST_NOTIFICATIONS }.values.all { it }) { Session.startRadar(); finish() }
        else Toast.makeText(ctx, "Sem Bluetooth o radar não funciona.", Toast.LENGTH_LONG).show()
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Meu perfil da noite", color = Eo.Text, fontSize = 24.sp)

        EoCard {
            SectionTitle("Fotos da noite", Icons.Outlined.CameraAlt)
            val photos = remember(rev) { ProfileStore.photos(ctx) }
            val ok = ProfileStore.photoOk(ctx, p)
            Text(
                if (ok) "Fotos de hoje prontas (${photos.size}/3). Elas expiram às 06:00 e você tira outras na próxima noite." else "Até 3 fotos tiradas agora, direto da câmera, sem galeria. Expiram às 06:00.",
                color = if (ok) Eo.On else Eo.Text2, fontSize = 14.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                photos.forEachIndexed { i, b -> Avatar(b, "${i + 1}", 72.dp) }
                repeat(3 - photos.size) { Avatar(null, "+", 72.dp, ring = Eo.Border) }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EoButton(if (photos.isEmpty()) "Tirar foto" else "Mais uma", { camPerm.launch(Manifest.permission.CAMERA) }, icon = Icons.Outlined.CameraAlt, enabled = photos.size < 3)
                if (photos.isNotEmpty()) EoGhostButton("Apagar", { ProfileStore.clearPhotos(ctx, p); rev++ }, icon = Icons.Outlined.Delete)
            }
        }

        EoCard {
            SectionTitle("Sobre você", Icons.Outlined.Person)
            OutlinedTextField(p.nick, { upd { nick = it.take(20) } }, label = { Text("Apelido") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(p.phrase, { upd { phrase = it.take(60) } }, label = { Text("Frase de efeito") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Label("Gênero (você define)")
            ChipGroup(listOf(Gender.HOMEM, Gender.MULHER, Gender.OUTRO), setOf(p.gender), { it.label }, { upd { gender = it } })
            Label("Faixa de idade")
            ChipGroup(AgeBand.entries, setOf(p.age), { it.label }, { upd { age = it } })
            Label("Quero nesse momento")
            ChipGroup(Intent.entries, setOf(p.intent), { it.label }, { upd { intent = it } })
            Label(if (p.interests.isEmpty()) "Me interesso por · obrigatório (só você sabe)" else "Me interesso por (só você sabe)", if (p.interests.isEmpty()) Eo.Danger else Eo.Text2)
            ChipGroup(Interest.entries, p.interests, { it.label }, { x -> upd { interests = if (x in interests) interests - x else interests + x } })
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(p.clothing, { upd { clothing = it.take(120) } }, label = { Text("Como me reconhecer (só aparece depois do aceite)") }, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            var birth by remember { mutableStateOf(Prefs.getString("birth", "")) }
            val cal = java.util.Calendar.getInstance()
            val age = Birth.age(birth, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
            OutlinedTextField(
                birth, { v -> birth = v.filter { it.isDigit() || it == '/' }.take(10); Prefs.putString("birth", birth)
                    val a = Birth.age(birth, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
                    upd { adult = (a ?: 0) >= 18 } },
                label = { Text("Data de nascimento (dd/mm/aaaa)") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(when { birth.length < 10 -> "O app é só para maiores de 18 anos. A data fica só no seu celular."; age == null -> "Data inválida."; age < 18 -> "Menores de 18 anos não podem usar o EsquemaOn."; else -> "Ok, maior de idade." }, color = if (age != null && age < 18 || (birth.length == 10 && age == null)) Eo.Danger else Eo.Text2) },
            )
        }

        EoCard {
            SectionTitle("Preferências do encontro", Icons.Outlined.Tune)
            var cm by remember { mutableIntStateOf(Prefs.getInt(Prefs.COUPLE_MODE, Couple.BOTH)) }
            var za by remember { mutableStateOf(Prefs.getBool(Prefs.ZONE_AUTO, false)) }
            Text("Gostar de casais define quem aparece no seu radar. Ao marcar interesse num casal, você escolhe com quem é a interação. Este é o padrão:", color = Eo.Text2, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            ChipGroup(listOf(Couple.BOTH, Couple.SHE, Couple.HE), setOf(cm), { Couple.label(it) }, { cm = it; Prefs.putInt(Prefs.COUPLE_MODE, it) })
            Label("Ponto de encontro")
            ChipGroup(listOf(false, true), setOf(za), { if (it) "Automático" else "Manual" }, { za = it; Prefs.putBool(Prefs.ZONE_AUTO, it) })
            Text(if (za) "Quando você aceitar, o app já sugere o primeiro ponto do lugar. Dá para trocar." else "Você escolhe o ponto do lugar no rolê.", color = Eo.Text2, fontSize = 12.sp)
        }

        EoCard {
            SectionTitle("Individual ou Casal", Icons.Outlined.Groups)
            ChipGroup(listOf(false, true), setOf(p.isCouple), { if (it) "Casal" else "Individual" }, { c ->
                if (c && !p.isCouple) upd { coupleId = CoupleCode.newId(); member = 1 } else if (!c) upd { coupleId = ""; member = 1 }
            })
            if (p.isCouple) {
                Spacer(Modifier.height(8.dp))
                Text("Cada um tem seu perfil. Os dois precisam aceitar para o encontro acontecer. Quem sair do casal volta a Individual.", color = Eo.Text2, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoGhostButton("Mostrar meu código", { showCode = true }, icon = Icons.Outlined.QrCode2)
                    EoGhostButton("Ler código do par", { scan.launch(ScanOptions().setPrompt("Aponte para o código do seu par").setBeepEnabled(false).setOrientationLocked(false)) }, icon = Icons.Outlined.QrCodeScanner)
                }
            }
        }
        // ----- conclusão do perfil
        val photoDone = ProfileStore.photoOk(ctx, p)
        val steps = listOf(
            "Foto de hoje" to photoDone,
            "Apelido" to p.nick.isNotBlank(),
            "Tenho 18 anos ou mais" to p.adult,
            "Me interesso por" to p.interests.isNotEmpty(),
        )
        val done = steps.count { it.second }
        EoCard(elevated = true) {
            SectionTitle("Conclusão do perfil", Icons.Outlined.Check)
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { done / steps.size.toFloat() }, modifier = Modifier.weight(1f).height(8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
                    color = Eo.On, trackColor = Eo.Border,
                )
                Spacer(Modifier.width(10.dp))
                Text("$done/${steps.size}", color = if (done == steps.size) Eo.On else Eo.Text2, fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            steps.forEach { (label, ok) ->
                Text((if (ok) "✓  " else "○  ") + label, color = if (ok) Eo.On else Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
            Spacer(Modifier.height(12.dp))
            val ready = Session.canGoOn()
            when {
                Session.offToday() -> EoGhostButton("Você saiu do radar hoje · volta às 06:00", { }, Modifier.fillMaxWidth(), enabled = false)
                Session.on -> EoButton("Salvar", { Session.save(); Session.refreshMe(); Toast.makeText(ctx, "Perfil salvo.", Toast.LENGTH_SHORT).show() }, Modifier.fillMaxWidth())
                else -> EoButton("Salvar e ficar ON", {
                    if (Session.started) finish() else btPermLauncher.launch(btPerms())
                }, Modifier.fillMaxWidth(), enabled = ready)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showCode) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showCode = false }) {
            EoCard {
                Text("Mostre ao seu par", color = Eo.Text, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                val bmp = remember(p.coupleId) { QrUtils.make(CoupleCode.make(p.coupleId)) }
                androidx.compose.foundation.Image(bmp.asImageBitmap(), "Código do par", Modifier.fillMaxWidth().padding(8.dp))
                EoButton("Fechar", { showCode = false }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Label(t: String, c: androidx.compose.ui.graphics.Color = Eo.Text2) { Text(t, color = c, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)) }
