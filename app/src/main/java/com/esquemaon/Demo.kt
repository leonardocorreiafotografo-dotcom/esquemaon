package com.esquemaon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.esquemaon.core.*
import com.esquemaon.mesh.E2E
import com.esquemaon.mesh.Engine
import com.esquemaon.mesh.Me
import com.esquemaon.mesh.MeshHub
import com.esquemaon.mesh.Packet
import com.esquemaon.mesh.Wire
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Modo demonstração: pessoas de mentira dentro do seu radar e lugares de mentira no mapa, para testar interesse, aceite,
 * chat e "indo/lá" sem precisar de outro celular. Os robôs usam o mesmo motor e a mesma cifra do app de verdade.
 * Nada disso sai do celular: nenhum pacote vai para o Bluetooth nem para o servidor.
 */
object Demo {
    var on by mutableStateOf(false)
        private set
    private val main = Handler(Looper.getMainLooper())

    private enum class Policy { ACCEPT, IGNORE, REFUSE_MEET }

    private class Spec(
        val nick: String, val gender: Gender, val age: AgeBand, val intent: Intent, val policy: Policy, val color: Int,
        val kind: Kind = Kind.INDIVIDUAL, val cid: String = "", val member: Int = 1,
    )

    private class Bot(val spec: Spec, val e: Engine) {
        val done = HashSet<String>()
        var lastAct = 0L
        var texts = 0
        var sent = false
        var seenRoleAt = 0L
    }

    private val specs = listOf(
        Spec("Ana (demo)", Gender.MULHER, AgeBand.A26_35, Intent.BEBER, Policy.ACCEPT, 0xFFE91E63.toInt()),
        Spec("Bia (demo)", Gender.MULHER, AgeBand.A18_25, Intent.DANCAR, Policy.ACCEPT, 0xFF9C27B0.toInt()),
        Spec("Carla (demo)", Gender.MULHER, AgeBand.A36_45, Intent.CONVERSAR, Policy.IGNORE, 0xFFFF9800.toInt()),
        Spec("Duda (demo)", Gender.MULHER, AgeBand.A26_35, Intent.AMIZADE, Policy.REFUSE_MEET, 0xFF009688.toInt()),
        Spec("Leo (demo)", Gender.HOMEM, AgeBand.A26_35, Intent.BEBER, Policy.ACCEPT, 0xFF2196F3.toInt()),
        Spec("Rafa (demo)", Gender.HOMEM, AgeBand.A18_25, Intent.DANCAR, Policy.IGNORE, 0xFF4CAF50.toInt()),
        Spec("Alex (demo)", Gender.OUTRO, AgeBand.A26_35, Intent.CONVERSAR, Policy.ACCEPT, 0xFF795548.toInt()),
        Spec("Lu (demo casal)", Gender.MULHER, AgeBand.A26_35, Intent.DANCAR, Policy.ACCEPT, 0xFFF44336.toInt(), Kind.CASAL, "d3m0c0up1e0", 1),
        Spec("Edu (demo casal)", Gender.HOMEM, AgeBand.A26_35, Intent.DANCAR, Policy.ACCEPT, 0xFF3F51B5.toInt(), Kind.CASAL, "d3m0c0up1e0", 2),
    )

    private val bots = ArrayList<Bot>()
    private var loop: Runnable? = null
    private var beatAt = 0L
    private val replies = listOf("Oi! Tô aqui perto do bar 😄", "Boa! Tô de camisa colorida", "Show, também tô curtindo a noite")

    private fun avatar(letter: String, color: Int, px: Int): ByteArray {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), color, Color.BLACK, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, px.toFloat(), px.toFloat(), p)
        p.shader = null; p.color = Color.WHITE; p.textSize = px * 0.5f; p.textAlign = Paint.Align.CENTER
        c.drawText(letter, px / 2f, px / 2f + px * 0.18f, p)
        val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 70, o); b.recycle()
        return o.toByteArray()
    }

    /** Liga a demonstração. Precisa do radar aberto (Bluetooth permitido). Devolve false se não deu. */
    fun start(): Boolean {
        if (on) return true
        if (!Session.started || MeshHub.crypto() == null) return false
        bots.clear()
        specs.forEachIndexed { i, s ->
            val letter = s.nick.take(1)
            val me = Me(
                "d3m0%04x".format(i + 1), s.kind, s.gender, s.age, s.intent, "Frase de ${s.nick.substringBefore(' ')}",
                setOf(Interest.HOMEM, Interest.MULHER, Interest.OUTRO, Interest.CASAIS),
                avatar(letter, s.color, 128), listOf(avatar(letter, s.color, 500), avatar("♥", s.color, 500)),
                s.cid, s.member, "camisa colorida perto do bar", s.nick, "demo$i",
            )
            lateinit var bot: Bot
            val wire = object : Wire {
                override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean) { main.post { fromBot(bot, type, json, blob, ephemeral) } }
            }
            bot = Bot(s, Engine(me, E2E.newKeyPair(), Clock { System.currentTimeMillis() }, wire).also { it.visible = true })
            bots += bot
        }
        on = true
        bots.forEach { it.e.sendPresence() }
        val r = object : Runnable {
            override fun run() { if (!on) return; step(); main.postDelayed(this, 2000) }
        }
        loop = r; main.postDelayed(r, 1500)
        return true
    }

    fun stop() {
        on = false; loop?.let { main.removeCallbacks(it) }; loop = null
        bots.clear()
        Session.engine?.let { e -> e.peers.keys.removeAll { it.startsWith("d3m0") }; e.onChange() }
        Session.tick++
    }

    private fun fromBot(from: Bot, type: Int, json: JSONObject, blob: ByteArray, eph: Boolean) {
        if (!on) return
        val c = MeshHub.crypto() ?: return
        val bytes = c.seal(type, json, blob, ephemeral = eph).encode()
        val pkt = Packet.decode(bytes) ?: return
        c.open(pkt)?.let { Session.engine?.handle(it) }
        for (b in bots) if (b !== from) c.open(pkt)?.let { m -> b.e.handle(m) }
    }

    /** O que o seu aparelho envia chega também aos robôs (como se fossem vizinhos). */
    fun fromUser(bytes: ByteArray) {
        if (!on) return
        main.post {
            val c = MeshHub.crypto() ?: return@post
            val pkt = Packet.decode(bytes) ?: return@post
            for (b in bots) c.open(pkt)?.let { m -> b.e.handle(m) }
        }
    }

    /** Um robô demonstra interesse em você (precisa estar ON). Devolve o apelido, ou null se ninguém pôde. */
    fun simulateInterest(): String? {
        val me = Session.engine?.me?.pseudo ?: return null
        for (b in bots.filter { !it.sent && it.spec.kind == Kind.INDIVIDUAL }) {
            val up = b.e.peers[me] ?: continue
            if (b.e.sendInterest(up, 10)) { b.sent = true; return b.spec.nick }
        }
        return null
    }

    private fun step() {
        val now = System.currentTimeMillis()
        if (now - beatAt > 25_000) { beatAt = now; bots.forEach { it.e.sendPresence() } }
        for (b in bots) {
            val e = b.e
            e.tick()
            // interesse recebido: aceita depois de alguns segundos (ou ignora, e ele expira)
            if (b.spec.policy != Policy.IGNORE) {
                e.inbox.visible().firstOrNull { it.id !in b.done && now - it.receivedAt > 5000 }?.let { b.done += it.id; e.accept(it.id) }
            }
            // você aceitou o interesse dele: ele toca em "quero conhecer"
            e.sender.list().firstOrNull { it.state == OutState.ACEITO && now - it.acceptedAt > 3000 }?.let { e.wantToMeet(it.id) }
            val r = e.role
            if (r == null) { b.texts = 0; b.seenRoleAt = 0; continue }
            if (b.seenRoleAt == 0L) b.seenRoleAt = now
            e.markRead()
            if (now - b.lastAct < 3500) continue
            val last = r.msgs.lastOrNull()
            val acted = when (r.stage) {
                Stage.ICE -> if (r.iAccepted) e.sendMsg(MsgKind.ICE, Fichas.quebraGelo(e.me.intent)[0]) else false
                Stage.REPLY -> if (!r.iAccepted) e.sendMsg(MsgKind.TEXT, replies[0]).also { b.texts++ } else false
                Stage.TALK -> when {
                    last != null && !last.mine && r.canSend(MsgKind.ASK) -> e.sendMsg(MsgKind.ASK)
                    last != null && !last.mine && b.texts < replies.size -> e.sendMsg(MsgKind.TEXT, replies[b.texts]).also { b.texts++ }
                    last != null && last.mine && r.canSend(MsgKind.ASK) && now - last.ts > 8000 -> e.sendMsg(MsgKind.ASK)
                    else -> false
                }
                Stage.ASKED -> if (!r.iAccepted) e.sendMsg(if (b.spec.policy == Policy.REFUSE_MEET) MsgKind.NO else MsgKind.YES) else false
                Stage.POINT -> if (r.iAccepted && r.zone < 0) { e.updateRole(zone = 0); true } else false
                else -> false
            }
            if (acted) b.lastAct = now
        }
    }

    // ------------------------------------------------------------ mapa de mentira

    /** Lugares de mentira ao redor de [lat],[lng], com números que mudam um pouco a cada minuto. */
    fun places(lat: Double, lng: Double, goingId: String, dest: Pair<Double, Double>?): List<NearPlace> {
        val j = (System.currentTimeMillis() / 60_000 % 5).toInt() - 2
        val base = listOf(
            NearPlace("d3m0aa000001", "Bar do Zé", lat + 0.004, lng + 0.003, 23 + j, 9),
            NearPlace("d3m0aa000002", "Neon Club", lat - 0.012, lng + 0.008, 15, 8 + j),
            NearPlace("d3m0aa000003", "Pub Centro", lat + 0.020, lng - 0.010, 6, 3),
            NearPlace("d3m0aa000004", "Praça da Música", lat - 0.006, lng - 0.015, 3, 1),
        ).map { if (it.id == goingId) it.copy(going = it.going + 1) else it }
        return if (goingId.isNotEmpty() && dest != null && base.none { it.id == goingId })
            base + NearPlace(goingId, "Ponto", dest.first, dest.second, 0, 1) else base
    }
}
