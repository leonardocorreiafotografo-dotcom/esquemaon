package com.esquemaon.ui

import com.esquemaon.*
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width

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

/**
 * Perfil da noite, salvo a cada mudança. Em cima, o que falta para poder aparecer; depois fotos, sobre você,
 * Individual ou Casal. O "como me reconhecer" só aparece para a pessoa depois do aceite.
 */
@Composable
fun ProfileEditor(s: Snap) {
    val ctx = LocalContext.current
    val p = s.profile
    var rev by remember { mutableIntStateOf(0) }

    // ----- câmera (só câmera: nada de galeria)
    var shotFile by remember { mutableStateOf<File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = shotFile
        if (ok && f != null) {
            val r = Photos.process(f)
            if (r == null) Session.say(R.string.msg_photo_fail)
            else { Session.editProfile { ProfileStore.addPhoto(ctx, r, this) }; Session.photosChanged() }
            rev++
        } else f?.delete()
    }
    fun launchCamera() {
        val dir = File(ctx.cacheDir, "shots").also { it.mkdirs() }
        val f = File(dir, "s${System.currentTimeMillis()}.jpg")
        shotFile = f
        takePicture.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f))
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) launchCamera() else Session.say(R.string.msg_need_camera) }

    // ----- casal
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val id = r.contents?.let { CoupleCode.parse(it) }
        if (id != null) { Session.editProfile { coupleId = id; member = 2 }; Session.say(R.string.msg_couple_linked) }
        else if (r.contents != null) Session.say(R.string.msg_couple_bad)
    }
    var showCode by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ReadyCard(s)

        EoCard {
            SectionTitle(stringResource(R.string.photos_tonight), Icons.Outlined.CameraAlt)
            val photos = remember(rev, s.myThumb) { ProfileStore.photos(ctx) }
            Text(stringResource(if (s.ready.photo) R.string.photos_ok else R.string.photos_hint, photos.size), color = if (s.ready.photo) Eo.On else Eo.Text2, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                photos.forEachIndexed { i, b -> Avatar(b, "${i + 1}", 72.dp) }
                repeat(3 - photos.size) { Avatar(null, "+", 72.dp, ring = Eo.Border) }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EoButton(stringResource(if (photos.isEmpty()) R.string.take_photo else R.string.take_more), { camPerm.launch(Manifest.permission.CAMERA) }, icon = Icons.Outlined.CameraAlt, enabled = photos.size < 3)
                if (photos.isNotEmpty()) EoGhostButton(stringResource(R.string.delete), { Session.editProfile { ProfileStore.clearPhotos(ctx, this) }; Session.photosChanged(); rev++ }, icon = Icons.Outlined.Delete)
            }
        }

        EoCard {
            SectionTitle(stringResource(R.string.about_you), Icons.Outlined.Person)
            OutlinedTextField(p.nick, { v -> Session.editProfile { nick = v.take(20) } }, label = { Text(stringResource(R.string.nick)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(p.phrase, { v -> Session.editProfile { phrase = v.take(60) } }, label = { Text(stringResource(R.string.phrase)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
            BirthField()
            Label(stringResource(R.string.gender))
            ChipGroup(listOf(Gender.HOMEM, Gender.MULHER, Gender.OUTRO), setOf(p.gender), { it.label }, { v -> Session.editProfile { gender = v } })
            Label(stringResource(R.string.age_band))
            ChipGroup(AgeBand.entries, setOf(p.age), { it.label }, { v -> Session.editProfile { age = v } })
            Label(stringResource(R.string.want_now))
            ChipGroup(Intent.entries, setOf(p.intent), { it.label }, { v -> Session.editProfile { intent = v } })
            Label(stringResource(if (p.interests.isEmpty()) R.string.interested_in_required else R.string.interested_in), if (p.interests.isEmpty()) Eo.Danger else Eo.Text2)
            ChipGroup(Interest.entries, p.interests, { it.label }, { x -> Session.editProfile { interests = if (x in interests) interests - x else interests + x } })
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(p.clothing, { v -> Session.editProfile { clothing = v.take(120) } }, label = { Text(stringResource(R.string.how_recognize)) }, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
        }

        EoCard {
            SectionTitle(stringResource(R.string.single_or_couple), Icons.Outlined.Groups)
            val c0 = LocalContext.current
            ChipGroup(listOf(false, true), setOf(p.isCouple), { c0.getString(if (it) R.string.couple else R.string.single) }, { c ->
                if (c && !p.isCouple) Session.editProfile { coupleId = CoupleCode.newId(); member = 1 } else if (!c) Session.editProfile { coupleId = ""; member = 1 }
            })
            if (p.isCouple) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.couple_hint), color = Eo.Text2, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoGhostButton(stringResource(R.string.couple_show_code), { showCode = true }, Modifier.weight(1f), icon = Icons.Outlined.QrCode2)
                    EoGhostButton(stringResource(R.string.couple_read_code), { scan.launch(scanOptions(c0.getString(R.string.scan_couple))) }, Modifier.weight(1f), icon = Icons.Outlined.QrCodeScanner)
                }
                Label(stringResource(R.string.couple_default))
                var cm by remember { mutableIntStateOf(Prefs.getInt(Prefs.COUPLE_MODE, Couple.BOTH)) }
                ChipGroup(listOf(Couple.BOTH, Couple.SHE, Couple.HE), setOf(cm), { Couple.label(it) }, { cm = it; Prefs.putInt(Prefs.COUPLE_MODE, it) })
            }
        }
    }

    if (showCode) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showCode = false }) {
            EoCard {
                Text(stringResource(R.string.couple_show_title), color = Eo.Text, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                val bmp = remember(p.coupleId) { QrUtils.make(CoupleCode.make(p.coupleId)) }
                androidx.compose.foundation.Image(bmp.asImageBitmap(), stringResource(R.string.cd_couple_qr), Modifier.fillMaxWidth().padding(8.dp))
                EoButton(stringResource(R.string.close), { showCode = false }, Modifier.fillMaxWidth())
            }
        }
    }
}

/** O que falta para poder aparecer (Discreto ou Visível). Some quando está tudo pronto. */
@Composable
fun ReadyCard(s: Snap) {
    val r = s.ready
    if (r.ok) return
    val steps = listOf(R.string.req_adult to r.adult, R.string.req_nick to r.nick, R.string.req_photo to r.photo, R.string.req_interests to r.interests)
    EoCard(elevated = true) {
        Text(stringResource(R.string.ready_title, steps.count { it.second }, steps.size), color = Eo.Text, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        steps.forEach { (label, ok) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Icon(if (ok) Icons.Outlined.Check else Icons.Outlined.Close, stringResource(if (ok) R.string.cd_done else R.string.cd_missing), tint = if (ok) Eo.On else Eo.Danger, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(label), color = if (ok) Eo.Text else Eo.Text2, fontSize = 14.sp)
            }
        }
    }
}

/** Data de nascimento: fica só no aparelho e decide o 18+. */
@Composable
private fun BirthField() {
    var birth by remember { mutableStateOf(Prefs.getString("birth", "")) }
    val cal = java.util.Calendar.getInstance()
    fun ageOf(t: String) = Birth.age(t, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
    val age = ageOf(birth)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        birth, { v -> birth = v.filter { it.isDigit() || it == '/' }.take(10); Prefs.putString("birth", birth); val a = ageOf(birth); Session.editProfile { adult = (a ?: 0) >= 18 } },
        label = { Text(stringResource(R.string.birth)) }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth(),
        isError = (age != null && age < 18) || (birth.length == 10 && age == null),
        supportingText = { Text(stringResource(when { birth.length < 10 -> R.string.birth_hint; age == null -> R.string.birth_invalid; age < 18 -> R.string.birth_minor; else -> R.string.birth_ok })) },
    )
}

@Composable
private fun Label(t: String, c: androidx.compose.ui.graphics.Color = Eo.Text2) { Text(t, color = c, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)) }
