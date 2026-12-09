package com.esquemaon

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.mesh.Peer

/** Motivos prontos: a denúncia leva só o apelido da noite e a marca do aparelho, nunca conversa nem foto. */
private val REASONS = listOf(
    "assedio" to "Desrespeito ou assédio",
    "insistente" to "Insistiu depois do não",
    "falso" to "Perfil falso ou parece menor de idade",
)

@Composable
fun ReportDialog(peer: Peer, onDone: () -> Unit) {
    val e = Session.engine ?: return
    Dialog(onDismissRequest = onDone) {
        EoCard(elevated = true) {
            Text("${peer.nick.ifBlank { "Esta pessoa" }}: o que aconteceu?", color = Eo.Text, fontSize = 18.sp)
            Text("Bloquear faz vocês dois sumirem um do outro. Denunciar também avisa a equipe, sem mandar conversa nem foto.", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            REASONS.forEach { (code, label) ->
                EoGhostButton(label, {
                    Places.report(peer.pseudo, peer.dv, code); e.blockPeer(peer.pseudo)
                    Session.say("Denúncia enviada e pessoa bloqueada. Obrigado por cuidar da comunidade."); Session.tick++; onDone()
                }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            }
            EoGhostButton("Só bloquear", { e.blockPeer(peer.pseudo); Session.say("Pessoa bloqueada."); Session.tick++; onDone() }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            EoGhostButton("Voltar", onDone, Modifier.fillMaxWidth().padding(vertical = 3.dp))
        }
    }
}

/** Avisa uma pessoa de confiança pelo app que o usuário preferir (WhatsApp, SMS…). Texto pronto, sem dados do outro além do apelido. */
fun shareTrusted(ctx: Context, nick: String, place: String?, hhmm: String) {
    val onde = if (!place.isNullOrBlank()) " em $place" else ""
    val txt = "Estou me encontrando com $nick$onde às $hhmm. Combinamos pelo EsquemaOn. Se eu não responder, me liga."
    try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt), "Avisar uma pessoa de confiança").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

fun dial190(ctx: Context) {
    try { ctx.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:190")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

/** "Está tudo bem?": depois de 1 h de encontro, uma pergunta simples com saída rápida. */
@Composable
fun CheckInBanner(startedAt: Long, nick: String, place: String?, now: Long) {
    val ctx = LocalContext.current
    var dismissed by remember(startedAt) { mutableStateOf(false) }
    if (dismissed || now - startedAt < 60 * 60_000L) return
    EoCard(Modifier.padding(8.dp)) {
        Text("Está tudo bem por aí?", color = Eo.Text, fontSize = 16.sp)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EoGhostButton("Tudo bem", { dismissed = true }, Modifier.weight(1f))
            EoButton("Preciso de ajuda", {
                shareTrusted(ctx, nick, place, java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(startedAt)))
                dial190(ctx); dismissed = true
            }, Modifier.weight(1f))
        }
    }
}

/** No dia seguinte a um encontro: "Foi tranquilo?". Se não, a denúncia sai com um toque. */
@Composable
fun FollowUp() {
    val day = Prefs.getString("meet_day", "")
    val today = ProfileStore.today().toString()
    var tick by remember { mutableStateOf(0) }
    tick.let { }
    if (day.isEmpty() || day == today) return
    val nick = Prefs.getString("meet_nick", "a pessoa")
    fun clear() { Prefs.putString("meet_day", ""); tick++ }
    var bad by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { clear() }) {
        EoCard(elevated = true) {
            if (!bad) {
                Text("Ontem: foi tranquilo com ${nick.ifBlank { "a pessoa" }}?", color = Eo.Text, fontSize = 18.sp)
                Text("Só você vê esta resposta.", color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EoButton("Foi tranquilo", { clear() }, Modifier.weight(1f))
                    EoGhostButton("Não foi", { bad = true }, Modifier.weight(1f))
                }
            } else {
                Text("O que aconteceu?", color = Eo.Text, fontSize = 18.sp)
                REASONS.forEach { (code, label) ->
                    EoGhostButton(label, { Places.report(Prefs.getString("meet_pseudo", ""), Prefs.getString("meet_dv", ""), code); Session.say("Denúncia enviada. Obrigado."); clear() }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
                }
                EoGhostButton("Prefiro não dizer", { clear() }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            }
        }
    }
}
