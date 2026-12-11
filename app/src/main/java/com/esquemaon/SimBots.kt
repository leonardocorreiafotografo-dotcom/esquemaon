package com.esquemaon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import com.esquemaon.core.*
import com.esquemaon.mesh.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Random

/** Liga o motor de verdade (MeshHub) e, com o simulador ligado, também as pessoas fictícias. */
object SimWire : Wire {
    override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean, group: Int) {
        MeshHub.send(type, json, blob, ephemeral, group)
        SimBots.fromReal(type, json, blob, group)
    }
}

/**
 * Pessoas fictícias do simulador: cada uma é um motor completo (o mesmo código do app), com perfil, fotos desenhadas na hora
 * e comportamento próprio. Dá para mandar esquema para elas, elas aceitam, recusam ou ignoram, abrem o chat do encontro,
 * respondem, propõem o ponto e também mandam esquema para você. Nada disso sai do celular.
 */
object SimBots {
    private class P(
        val name: String, val gender: Gender, val age: AgeBand, val intent: Intent, val phrase: String,
        val ax: Double, val ay: Double, val place: String, val recog: String,
    )

    // Oito na rua (até 45 m de você) e seis dentro dos lugares do simulador.
    private val personas = listOf(
        P("Camila", Gender.MULHER, AgeBand.A26_35, Intent.DANCAR, "Vim dançar até o pé doer", 22.0, 14.0, "", "vestido vermelho"),
        P("Rafael", Gender.HOMEM, AgeBand.A26_35, Intent.CONVERSAR, "Bom papo e uma cerveja gelada", -18.0, 30.0, "", "camisa azul"),
        P("Bianca", Gender.MULHER, AgeBand.A18_25, Intent.CURTIR, "Aqui pra curtir sem pressa", 35.0, -22.0, "", "jaqueta jeans"),
        P("Lucas", Gender.HOMEM, AgeBand.A18_25, Intent.DANCAR, "Se tocar funk eu tô lá", -30.0, -20.0, "", "boné preto"),
        P("Marina", Gender.MULHER, AgeBand.A36_45, Intent.BEBER, "Companhia pra um drink bom", 8.0, 38.0, "", "blusa verde"),
        P("Thiago", Gender.HOMEM, AgeBand.A36_45, Intent.AMIZADE, "Gosto de gente nova", -38.0, 5.0, "", "camiseta branca"),
        P("Júlia", Gender.MULHER, AgeBand.A18_25, Intent.CONVERSAR, "Trouxe o carregador e boas histórias", 40.0, 10.0, "", "saia florida"),
        P("Diego", Gender.HOMEM, AgeBand.A26_35, Intent.CURTIR, "Noite longa, sem plano", -5.0, -40.0, "", "camisa listrada"),
        P("Larissa", Gender.MULHER, AgeBand.A26_35, Intent.DANCAR, "Pista é meu lugar", 55.0, 22.0, "sim-neon", "top prata"),
        P("Pedro", Gender.HOMEM, AgeBand.A26_35, Intent.BEBER, "Cerveja e conversa", 66.0, 14.0, "sim-neon", "camisa preta"),
        P("Amanda", Gender.MULHER, AgeBand.A26_35, Intent.CONVERSAR, "Mesa do fundo, vem", 58.0, -18.0, "sim-bar", "óculos redondos"),
        P("Felipe", Gender.HOMEM, AgeBand.A36_45, Intent.BEBER, "Chope em dia", 64.0, -16.0, "sim-bar", "camisa xadrez"),
        P("Isabela", Gender.MULHER, AgeBand.A18_25, Intent.AMIZADE, "Passeando e conhecendo", -25.0, 2.0, "sim-praca", "tênis amarelo"),
        P("Gustavo", Gender.HOMEM, AgeBand.A26_35, Intent.CONVERSAR, "Café e papo", -68.0, -58.0, "sim-mercado", "mochila verde"),
    )

    private class Bot(val id: Int, val p: P, val engine: Engine) {
        val done = HashSet<String>()                         // interesses recebidos que já respondi (ou ignorei)
        val due = HashMap<String, Long>()                    // quando decido cada um
        var roleId = ""; var nextAt = 0L; var replied = 0; var asked = false; var pointSaid = false
        var greeted = false; var answered = false
        val lines = ArrayList<String>()
    }

    private val main = Handler(Looper.getMainLooper())
    private val clock = Clock { System.currentTimeMillis() }
    private var bots: List<Bot> = emptyList()
    private var active = false
    private var ticks = 0
    private var sentToMe = 0
    private val rnd = Random()

    internal fun center(): Pair<Double, Double> = Places.loc ?: (-27.5954 to -48.5480)

    private class BotWire(val owner: () -> Bot?) : Wire {
        override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean, group: Int) {
            val b = owner() ?: return
            val copy = JSONObject(json.toString())
            main.postDelayed({
                if (!active) return@postDelayed
                if (group == Mesh.G_IN && b.p.place != Session.currentPlace()?.mapId) return@postDelayed
                Session.simEngine()?.handle(Msg(type, copy, blob), group)
            }, 120)
        }
    }

    fun start() {
        if (active) return
        active = true; sentToMe = 0; ticks = 0; invited.clear()
        bots = personas.mapIndexed { i, p ->
            lateinit var bot: Bot
            val me = Me(
                "5111%04x".format(i), Kind.INDIVIDUAL, p.gender, p.age, p.intent, p.phrase, Interest.entries.toSet(),
                avatar(p, i, 0, 96), (1..3).map { avatar(p, i, it, 360) }, nick = p.name, dv = "sim$i", clothing = p.recog,
            )
            val e = Engine(me, E2E.newKeyPair(), clock, BotWire { bot })
            e.presence = com.esquemaon.core.Presence.VISIVEL; e.viewR = com.esquemaon.core.Reach.MAX
            e.myPos = { center() }
            e.blur = { val (e2, n2) = Sim.where(Sim.Person(i, p.ax, p.ay, true, 0.0), System.currentTimeMillis()); val c = center(); Geo.move(c.first, c.second, n2, e2) }
            bot = Bot(i, p, e)
            bot
        }
        // quem está dentro de um lugar do simulador fica aberto: dentro e fora
        bots.filter { it.p.place.isNotEmpty() }.forEach { it.engine.enterPlace() }
        bots.filter { it.p.place.isEmpty() }.forEach { it.engine.sendPresence() }
        crewStart()
        main.postDelayed(loop, 1000)
    }

    fun stop() {
        if (!active) return
        active = false
        main.removeCallbacks(loop)
        Session.simCrewEnd()
        val ps = bots.map { it.engine.me.pseudo }.toSet()
        val e = Session.simEngine()
        if (e != null) {
            if (e.role?.peer?.let { it in ps } == true) e.giveUp()
            e.peers.keys.removeAll(ps)
            e.hidden.removeAll(ps)
            Session.changed()
        }
        bots = emptyList()
    }

    /** Tudo o que o motor de verdade manda vai também para as pessoas fictícias (só as do mesmo lugar, se for de dentro). */
    fun fromReal(type: Int, json: JSONObject, blob: ByteArray, group: Int) {
        if (!active) return
        val copy = JSONObject(json.toString())
        main.postDelayed({
            if (!active) return@postDelayed
            for (b in bots) {
                if (group == Mesh.G_IN && b.p.place != Session.currentPlace()?.mapId) continue
                b.engine.handle(Msg(type, JSONObject(copy.toString()), blob), group)
            }
        }, 80)
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!active) return
            ticks++
            val now = System.currentTimeMillis()
            for (b in bots) {
                b.engine.tick()
                if ((ticks + b.id) % 5 == 0) b.engine.sendPresence()      // anda: ponto novo a cada envio
                try { act(b, now) } catch (_: Exception) { }
            }
            inviteMe(now)
            try { crewTick(now) } catch (_: Exception) { }
            main.postDelayed(this, 1000)
        }
    }

    // ---------------------------------------------------------------- galera do simulador

    /** Id fixo da galera de teste: nunca é salva nem vai para a internet (o que ela manda volta só para cá). */
    const val CREW_ID = MeshHub.SIM_CREW
    val crew = Crew(CREW_ID, "51".repeat(16), "Galera do simulador", 0L)

    private class Mate(val bot: Int, var status: CrewStatus, var place: String, val single: Boolean)
    // Rafael já está lá, Marina está a caminho, Gustavo ainda está longe; com o tempo todos chegam.
    private val mates = listOf(Mate(1, CrewStatus.NO_LUGAR, "Balada Neon", true), Mate(4, CrewStatus.INDO, "", true), Mate(13, CrewStatus.LONGE, "", false))
    private var crewAt = 0L
    private var crewBeat = 0L
    private var pointSaid = false
    private var answerPointAt = 0L

    private fun crewStart() {
        mates[0].status = CrewStatus.NO_LUGAR; mates[0].place = "Balada Neon"
        mates[1].status = CrewStatus.INDO; mates[1].place = ""
        mates[2].status = CrewStatus.LONGE; mates[2].place = ""
        crewAt = System.currentTimeMillis(); crewBeat = 0L; pointSaid = false; answerPointAt = 0L
        Session.simCrewStart(crew)
    }

    private fun mateJson(m: Mate, thumb: Boolean): JSONObject {
        val b = bots[m.bot]
        val j = JSONObject().put("k", "pr").put("mid", "5ec0%08x".format(m.bot)).put("p", b.engine.me.pseudo).put("nk", b.p.name)
            .put("pk", b.engine.publicKey).put("st", m.status.code).put("pl", m.place).put("sg", if (m.single) 1 else 0)
        if (thumb) j.put("th", java.util.Base64.getEncoder().encodeToString(avatar(b.p, b.id, 0, 96)))
        return j
    }

    private fun crewTick(now: Long) {
        val t = now - crewAt
        if (t > 25_000 && mates[1].status == CrewStatus.INDO) { mates[1].status = CrewStatus.NO_LUGAR; mates[1].place = "Balada Neon"; crewBeat = 0L }
        if (t > 45_000 && mates[2].status == CrewStatus.LONGE) { mates[2].status = CrewStatus.INDO; crewBeat = 0L }
        if (t > 90_000 && mates[2].status == CrewStatus.INDO) { mates[2].status = CrewStatus.NO_LUGAR; mates[2].place = "Balada Neon"; crewBeat = 0L }
        if (t > 12_000 && !pointSaid) {
            pointSaid = true
            Session.simCrewIn(JSONObject().put("k", "pt").put("t", "Na entrada, do lado do caixa").put("pl", "Balada Neon").put("by", bots[mates[0].bot].p.name).put("at", now))
        }
        if (answerPointAt in 1..now) {        // alguém respondeu ao ponto que você marcou: Gustavo (ou quem estiver longe) sai a caminho
            answerPointAt = 0L
            mates.firstOrNull { it.status == CrewStatus.LONGE }?.let { it.status = CrewStatus.INDO; crewBeat = 0L }
        }
        if (now - crewBeat > 20_000) {
            val first = crewBeat == 0L && t < 3_000
            crewBeat = now
            for (m in mates) Session.simCrewIn(mateJson(m, thumb = first || rnd.nextInt(6) == 0))
        }
    }

    /** O que eu mando para a galera de teste (minha presença, ponto, saída) chega aqui em vez de ir para a internet. */
    fun fromCrew(j: JSONObject) {
        if (!active) return
        when (j.optString("k")) {
            "pt" -> if (j.optString("t").isNotBlank()) answerPointAt = System.currentTimeMillis() + 4_000
            "pr" -> if (crewBeat != 0L && System.currentTimeMillis() - crewBeat > 5_000) crewBeat = 1L   // vê alguém novo: respondem logo
        }
    }

    // ---------------------------------------------------------------- comportamento

    private fun act(b: Bot, now: Long) {
        val e = b.engine
        // 1) esquemas que recebi: a maioria aceita, uns recusam, uns ignoram (e o cartão expira)
        for (inc in e.inbox.visible()) {
            if (inc.id in b.done) continue
            val at = b.due.getOrPut(inc.id) { now + 4_000 + rnd.nextInt(6_000) }
            if (now < at) continue
            b.done += inc.id
            when {
                b.id % 4 == 3 -> e.decline(inc.id)                                  // recusa
                b.id % 5 == 4 -> { }                                                  // ignora: expira sozinho
                else -> e.accept(inc.id)                                              // aceita
            }
        }
        // 2) os esquemas que eu mandei e foram aceitos: quero conhecer
        e.sender.list().firstOrNull { it.state == OutState.ACEITO }?.let { e.wantToMeet(it.id) }
        // 3) encontro aberto: converso
        val r = e.role ?: return
        if (b.roleId != r.id) { b.roleId = r.id; b.nextAt = now + 2_500; b.replied = 0; b.asked = false; b.pointSaid = false; b.answered = false; b.greeted = false }
        if (now < b.nextAt) return
        val mine = { m: ChatMsg -> m.mine }
        val incomingText = r.msgs.filter { !mine(it) && it.kind == MsgKind.TEXT }
        when {
            r.iAccepted && r.stage == Stage.ICE -> {                                  // eu aceitei: escolho local e tom e abro a conversa
                e.updateRole(zone = 0, tone = Tone.BRINCALHAO, recog = b.p.recog)
                e.sendMsg(MsgKind.ICE, Fichas.quebraGelo(b.p.intent).firstOrNull() ?: "Oi!")
                b.nextAt = now + 3_000
            }
            r.stage == Stage.REPLY && !r.iAccepted && !b.greeted -> {                // você abriu: respondo
                b.greeted = true; e.sendMsg(MsgKind.TEXT, "Oi! Gostei de você ter chamado 😊"); b.nextAt = now + 3_000
            }
            r.stage == Stage.ASKED && !r.iAccepted && !b.answered -> {                // você propôs o ponto: respondo
                b.answered = true; e.sendMsg(if (b.id % 6 == 5) MsgKind.NO else MsgKind.YES); b.nextAt = now + 3_000
            }
            r.stage == Stage.POINT && !b.pointSaid -> {
                b.pointSaid = true; e.sendMsg(MsgKind.TEXT, "Combinado! Me procura: estou de ${b.p.recog} 😉"); b.nextAt = now + 4_000
            }
            incomingText.size > b.replied -> {
                val txt = answerFor(b, b.replied)
                if (r.canSend(MsgKind.TEXT, txt)) { e.sendMsg(MsgKind.TEXT, txt); b.replied++; b.nextAt = now + 2_500 + rnd.nextInt(2_500) }
            }
            r.iAccepted && r.stage == Stage.TALK && !b.asked && b.replied >= 2 && r.canSend(MsgKind.ASK) -> {
                b.asked = true; e.sendMsg(MsgKind.ASK); b.nextAt = now + 3_000
            }
        }
    }

    private fun answerFor(b: Bot, i: Int): String {
        val pool = when (b.p.intent) {
            Intent.DANCAR -> listOf("Adoro dançar! Qual música você pede?", "Tô na pista daqui a pouco. Vem?", "Bora ver se você acompanha 😄", "Só não vale pisar no meu pé!")
            Intent.BEBER -> listOf("Uma bebida cai bem. O que você curte?", "Eu pago a primeira, você paga a segunda.", "Tem um lugar bom aqui perto.", "Brinde marcado então!")
            Intent.CURTIR -> listOf("Sem pressão, a gente vê onde a noite vai dar.", "Tô a fim de aproveitar sem pensar muito.", "Gosto de quem é leve. Você é?", "Noite boa pede companhia boa.")
            Intent.AMIZADE -> listOf("Gosto de conhecer gente nova!", "Tô com uma turma, quer chegar?", "Conta mais de você.", "Amizade é o começo de tudo 😄")
            else -> listOf("Que bom papo! Conta mais.", "Haha, concordo totalmente.", "E você vem sempre aqui?", "Gostei do seu jeito.")
        }
        return pool[i % pool.size]
    }

    /** De tempos em tempos, alguém fictício manda esquema para você (se você está ON e visível). */
    private fun inviteMe(now: Long) {
        val real = Session.simEngine() ?: return
        if (!real.visible || real.role != null || sentToMe >= 4) return
        if (ticks < 15 || ticks % 40 != 15) return
        val mePs = real.me.pseudo
        val b = bots.firstOrNull { x -> x.id !in invited && x.engine.peers[mePs] != null && x.engine.canReach(x.engine.peers[mePs]!!) } ?: return
        val target = b.engine.peers[mePs] ?: return
        if (b.engine.sendInterest(target, 10)) { invited += b.id; sentToMe++ }
    }
    private val invited = HashSet<Int>()

    // ---------------------------------------------------------------- fotos fictícias (desenhadas, nenhuma é de gente de verdade)

    private val skins = intArrayOf(0xFFF1C27D.toInt(), 0xFFE0AC69.toInt(), 0xFFC68642.toInt(), 0xFF8D5524.toInt(), 0xFFFFDBAC.toInt())
    private val hairs = intArrayOf(0xFF2B1B12.toInt(), 0xFF5A3825.toInt(), 0xFFB5651D.toInt(), 0xFF111111.toInt(), 0xFFD9B26F.toInt())

    private fun avatar(p: P, i: Int, variant: Int, size: Int): ByteArray {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val s = size.toFloat()
        val hue = ((i * 47 + variant * 31) % 360).toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, s, s, Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.75f)), Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.65f, 0.35f)), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, paint); paint.shader = null
        val shift = (variant - 1) * s * 0.04f
        // ombros e camisa
        paint.color = Color.HSVToColor(floatArrayOf((hue + 180) % 360, 0.6f, 0.8f))
        c.drawOval(RectF(s * 0.12f + shift, s * 0.68f, s * 0.88f + shift, s * 1.25f), paint)
        // pescoço e cabeça
        paint.color = skins[(i * 3 + 1) % skins.size]
        c.drawRect(s * 0.44f + shift, s * 0.55f, s * 0.56f + shift, s * 0.72f, paint)
        val head = RectF(s * 0.30f + shift, s * 0.20f, s * 0.70f + shift, s * 0.62f)
        // cabelo atrás
        paint.color = hairs[(i * 2 + variant) % hairs.size]
        if (p.gender == Gender.MULHER) c.drawOval(RectF(head.left - s * 0.05f, head.top - s * 0.05f, head.right + s * 0.05f, head.bottom + s * 0.22f), paint)
        paint.color = skins[(i * 3 + 1) % skins.size]; c.drawOval(head, paint)
        // franja
        paint.color = hairs[(i * 2 + variant) % hairs.size]
        c.drawArc(RectF(head.left - s * 0.02f, head.top - s * 0.04f, head.right + s * 0.02f, head.top + s * 0.28f), 180f, 180f, true, paint)
        // olhos e sorriso
        paint.color = Color.rgb(40, 30, 30)
        val ey = head.top + head.height() * 0.50f
        c.drawCircle(head.left + head.width() * 0.32f, ey, s * 0.018f, paint); c.drawCircle(head.left + head.width() * 0.68f, ey, s * 0.018f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = s * 0.012f
        c.drawArc(RectF(head.left + head.width() * 0.30f, head.top + head.height() * 0.55f, head.left + head.width() * 0.70f, head.top + head.height() * 0.82f), 20f, 140f, false, paint)
        paint.style = Paint.Style.FILL
        if (size >= 300) {                                                           // as fotos grandes avisam que são de mentira
            paint.color = Color.argb(170, 0, 0, 0); c.drawRect(0f, s * 0.90f, s, s, paint)
            paint.color = Color.WHITE; paint.textSize = s * 0.055f; paint.textAlign = Paint.Align.CENTER
            c.drawText("${p.name} · foto fictícia do simulador", s / 2, s * 0.96f, paint)
        }
        val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 78, out); bmp.recycle()
        return out.toByteArray()
    }
}
