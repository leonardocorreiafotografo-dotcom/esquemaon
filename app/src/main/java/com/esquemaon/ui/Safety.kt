package com.esquemaon.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.*

/** Motivos prontos: a denúncia leva só o apelido da noite e a marca do aparelho, nunca conversa nem foto. */
private val REASONS = listOf(
    "assedio" to R.string.reason_harass,
    "insistente" to R.string.reason_insist,
    "falso" to R.string.reason_fake,
)

/** Denunciar (avisa a equipe e bloqueia) ou só bloquear (vocês somem um para o outro). */
@Composable
fun ReportDialog(pseudo: String, nick: String, dv: String, onDone: () -> Unit) {
    Dialog(onDismissRequest = onDone) {
        EoCard(elevated = true) {
            Text(stringResource(R.string.report_title, nick.ifBlank { stringResource(R.string.this_person) }), color = Eo.Text, fontSize = 18.sp)
            Text(stringResource(R.string.report_hint), color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            REASONS.forEach { (code, label) ->
                EoGhostButton(stringResource(label), { Session.report(pseudo, dv, code); onDone() }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            }
            EoGhostButton(stringResource(R.string.block_only), { Session.block(pseudo); onDone() }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            EoGhostButton(stringResource(R.string.back), onDone, Modifier.fillMaxWidth().padding(vertical = 3.dp))
        }
    }
}

/** Avisa uma pessoa de confiança pelo app que o usuário preferir (WhatsApp, SMS…). Texto pronto, só com o apelido do outro. */
fun shareTrusted(ctx: Context, nick: String, place: String?, hhmm: String) {
    val txt = if (place.isNullOrBlank()) ctx.getString(R.string.trusted_text, nick, hhmm) else ctx.getString(R.string.trusted_text_place, nick, place, hhmm)
    try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt), ctx.getString(R.string.trusted_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

/** Abre o discador já com 190 (a pessoa só confirma a ligação). */
fun dial190(ctx: Context) {
    try { ctx.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:190")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

/** Dois botões de segurança sempre à mão: avisar alguém de confiança e ligar 190. */
@Composable
fun SafetyRow(nick: String?, place: String?, startedAt: Long, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val hhmm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(startedAt))
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EoGhostButton(stringResource(R.string.trusted_share_short), { shareTrusted(ctx, nick ?: ctx.getString(R.string.someone), place, hhmm) }, Modifier.weight(1f), icon = Icons.Outlined.Share)
        EoGhostButton(stringResource(R.string.call_190), { dial190(ctx) }, Modifier.weight(1f), icon = Icons.Outlined.Call)
    }
}

/** "Está tudo bem?": depois de 1 h de encontro, uma pergunta simples com saída rápida. */
@Composable
fun CheckInBanner(startedAt: Long, nick: String, place: String?, now: Long) {
    val ctx = LocalContext.current
    var dismissed by remember(startedAt) { mutableStateOf(false) }
    if (dismissed || now - startedAt < 60 * 60_000L) return
    EoCard(Modifier.padding(8.dp)) {
        Text(stringResource(R.string.checkin_q), color = Eo.Text, fontSize = 16.sp)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EoGhostButton(stringResource(R.string.checkin_ok), { dismissed = true }, Modifier.weight(1f))
            EoButton(stringResource(R.string.checkin_help), {
                shareTrusted(ctx, nick, place, java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(startedAt)))
                dial190(ctx); dismissed = true
            }, Modifier.weight(1f))
        }
    }
}

/** No dia seguinte a um encontro: "Foi tranquilo?". Se não, a denúncia sai com um toque. */
@Composable
fun FollowUp() {
    var rev by remember { mutableIntStateOf(0) }
    rev.let { }
    val day = Prefs.getString("meet_day", "")
    if (day.isEmpty() || day == ProfileStore.today().toString()) return
    val nick = Prefs.getString("meet_nick", "").ifBlank { stringResource(R.string.this_person) }
    fun clear() { Prefs.putString("meet_day", ""); rev++ }
    var bad by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { clear() }) {
        EoCard(elevated = true) {
            if (!bad) {
                Text(stringResource(R.string.followup_q, nick), color = Eo.Text, fontSize = 18.sp)
                Text(stringResource(R.string.followup_private), color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EoButton(stringResource(R.string.followup_ok), { clear() }, Modifier.weight(1f))
                    EoGhostButton(stringResource(R.string.followup_bad), { bad = true }, Modifier.weight(1f))
                }
            } else {
                Text(stringResource(R.string.followup_what), color = Eo.Text, fontSize = 18.sp)
                REASONS.forEach { (code, label) ->
                    EoGhostButton(stringResource(label), {
                        Places.report(Prefs.getString("meet_pseudo", ""), Prefs.getString("meet_dv", ""), code); Session.say(R.string.msg_report_thanks); clear()
                    }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
                }
                EoGhostButton(stringResource(R.string.prefer_not), { clear() }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            }
        }
    }
}
