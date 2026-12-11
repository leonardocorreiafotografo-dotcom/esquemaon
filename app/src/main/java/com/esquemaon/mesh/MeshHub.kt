package com.esquemaon.mesh

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.esquemaon.core.Crew
import com.esquemaon.core.Night
import org.json.JSONObject
import java.util.TimeZone

/**
 * Liga o Engine e as galeras à internet (servidor de repasse em [Relay.DEFAULT_URL]). Tudo sai já cifrado:
 *  - presença e lugar anunciado: no canal da minha célula de GPS (quem está na região ouve) ou no canal do lugar (QR);
 *  - pedidos de foto, fotos, esquemas e conversa: direto para o apelido da noite de quem recebe;
 *  - galera: no canal da galera.
 * Sem internet, nada sai: o que é direto fica numa fila curta e é reenviado quando a conexão volta.
 * Tudo do Engine e do CrewBook roda na thread principal.
 */
object MeshHub : Wire, CrewWire {
    private val main = Handler(Looper.getMainLooper())
    /** Radar aberto: chave da noite de hoje (sela) e de ontem/amanhã (abre), por causa da virada às 06:00 e de relógios diferentes. */
    private var radarDay = Long.MIN_VALUE
    private var radar: MeshCrypto? = null
    private var radarAlt: List<MeshCrypto> = emptyList()
    private var inCrypto: MeshCrypto? = null        // grupo de dentro do lugar (QR), quando entro
    private var inTopic: String? = null
    private val crewCrypto = LinkedHashMap<String, Pair<Crew, MeshCrypto>>()
    private var engine: Engine? = null
    private var crews: CrewBook? = null
    private val seen = Seen()
    private var relay: Relay? = null
    private var running = false
    private var lastPresence = 0L
    private var lastCrew = 0L
    /** Minha posição de verdade (só para escolher a célula; nunca sai do aparelho). */
    var where: () -> Pair<Double, Double>? = { null }

    /** Mensagens diretas que não saíram (sem internet): tentam de novo por até 2 minutos. */
    private class Out(val to: String, val bytes: ByteArray, val at: Long)
    private val outbox = ArrayList<Out>()
    private const val OUTBOX_MS = 2 * 60_000L
    private const val OUTBOX_MAX = 60

    private fun today(): Long { val now = System.currentTimeMillis(); return Night.day(now, TimeZone.getDefault().getOffset(now).toLong()) }

    private fun rollRadar() {
        val d = today()
        if (d == radarDay) return
        radarDay = d
        radar = MeshCrypto(Mesh.radarKey(d))
        radarAlt = listOf(MeshCrypto(Mesh.radarKey(d - 1)), MeshCrypto(Mesh.radarKey(d + 1)))
    }

    /** Canais que ouço agora: as 4 células em volta de mim, o lugar e as galeras (nessa ordem: se algum servidor cortar canais, as galeras é que ficam de fora). */
    private fun topics(): List<String> {
        val out = ArrayList<String>()
        where()?.let { (la, lo) -> out += Cells.around(radarDay, la, lo) }
        inTopic?.let { out += it }
        out += crewCrypto.values.map { it.first.topic }
        return out.distinct()
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val e = engine ?: return
            rollRadar()
            relay?.setTopics(topics())                                  // mudei de célula: passa a ouvir a região nova
            e.tick()
            crews?.tick()
            val now = System.currentTimeMillis()
            if (now - lastPresence > 25_000L) { lastPresence = now; e.sendPresence() }
            if (now - lastCrew > com.esquemaon.core.Rules.CREW_BEAT_MS) { lastCrew = now; crews?.announce() }
            flushOutbox(now)
            main.postDelayed(this, 1000)
        }
    }

    fun start(placeKey: String?, e: Engine, cb: CrewBook) {
        stop()
        rollRadar()
        setPlaceKeys(placeKey)
        engine = e; crews = cb
        running = true
        setCrews(cb.crews())
        relay = Relay(Relay.baseUrl(), e.me.pseudo, Relay.token(), topics(), onUp = { main.post { onOnline() } }) { onFrame(it) }.also { it.start() }
        main.postDelayed(loop, 1000)
    }

    /** Conectou (ou reconectou): anuncia na hora e manda o que ficou na fila. */
    private fun onOnline() {
        if (!running) return
        lastPresence = System.currentTimeMillis(); engine?.sendPresence()
        lastCrew = System.currentTimeMillis(); crews?.announce(withThumb = true)
        flushOutbox(System.currentTimeMillis())
    }

    private fun setPlaceKeys(key: String?) {
        inCrypto = key?.let { MeshCrypto(it) }
        inTopic = key?.let { Cells.place(it) }
    }

    /** Entrar (chave do lugar) ou sair (null) de um lugar, sem desligar o radar de fora. */
    fun setPlace(key: String?) {
        setPlaceKeys(key)
        relay?.setTopics(topics(), urgent = true)
        main.post { lastPresence = System.currentTimeMillis(); engine?.sendPresence() }
    }

    /** As galeras mudaram: novas chaves para abrir pacotes e novos canais no repasse. */
    fun setCrews(list: List<Crew>) {
        crewCrypto.clear()
        for (c in list) crewCrypto[c.id] = c to MeshCrypto(c.key)
        relay?.setTopics(topics(), urgent = true)
    }

    fun stop() {
        running = false
        main.removeCallbacks(loop)
        relay?.stop(); relay = null
        engine = null; crews = null; inCrypto = null; inTopic = null
        synchronized(outbox) { outbox.clear() }
    }

    fun isRunning() = running
    fun relayOnline() = relay?.connected == true

    // ----- chamados pelo Engine (thread principal)
    override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean, group: Int) {
        val c = (if (group == Mesh.G_IN) inCrypto else radar) ?: return
        val p = try { c.seal(type, json, blob, ephemeral = ephemeral) } catch (_: Exception) { return }
        seen.first(p.idHex)
        val r = relay ?: return
        val to = json.optString("to")
        if (to.isNotEmpty()) {
            // pedido de foto, fotos, esquemas e conversa: direto a quem recebe
            val bytes = p.encode()
            if (r.connected) r.send(to, bytes) { queue(to, bytes) } else queue(to, bytes)
            return
        }
        // presença e lugar anunciado: no canal do lugar ou da minha célula (sem posição, fora de lugar, não sai)
        val topic = if (group == Mesh.G_IN) inTopic else where()?.let { (la, lo) -> Cells.mine(radarDay, la, lo) }
        if (topic != null && r.connected) r.sendTopic(topic, p.encode()) { }
    }

    private fun queue(to: String, bytes: ByteArray) {
        synchronized(outbox) {
            outbox += Out(to, bytes, System.currentTimeMillis())
            while (outbox.size > OUTBOX_MAX) outbox.removeAt(0)
        }
    }

    private fun flushOutbox(now: Long) {
        val r = relay ?: return
        if (!r.connected) return
        val list = synchronized(outbox) { outbox.removeAll { now - it.at > OUTBOX_MS }; outbox.toList().also { outbox.clear() } }
        for (o in list) r.send(o.to, o.bytes) { synchronized(outbox) { if (now - o.at < OUTBOX_MS) outbox += o } }
    }

    // ----- chamado pelo CrewBook (thread principal)
    override fun sendCrew(crew: Crew, json: JSONObject) {
        val c = crewCrypto[crew.id]?.second ?: MeshCrypto(crew.key)
        val p = try { c.seal(Mesh.T_CREW, json, ephemeral = true) } catch (_: Exception) { return }
        seen.first(p.idHex)
        relay?.takeIf { it.connected }?.sendTopic(crew.topic, p.encode()) { }
    }

    // ----- chamado pelo repasse (thread da internet)
    fun onFrame(bytes: ByteArray) {
        val p = Packet.decode(bytes) ?: return
        if (!seen.first(p.idHex)) return
        if (!seen.plausible(p)) return
        // primeiro o grupo de dentro do lugar, depois o radar aberto, depois as galeras; se não abrir, descarta
        val inside = inCrypto?.open(p)
        if (inside != null) { main.post { engine?.handle(inside, Mesh.G_IN) }; return }
        val out = radar?.open(p) ?: radarAlt.firstNotNullOfOrNull { it.open(p) }
        if (out != null) { main.post { engine?.handle(out, Mesh.G_OUT) }; return }
        for ((id, pair) in crewCrypto.entries.toList()) {
            val m = pair.second.open(p) ?: continue
            if (m.type != Mesh.T_CREW) return
            main.post { crews?.handle(id, m.json) }; return
        }
    }

    /** Atualizar o radar: confere os canais da região e anuncia na hora. */
    fun refreshRadar() {
        relay?.setTopics(topics(), urgent = true)
        main.post { lastPresence = System.currentTimeMillis(); engine?.sendPresence() }
    }
}
