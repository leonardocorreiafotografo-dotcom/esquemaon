package com.esquemaon.mesh

import android.os.Handler
import android.os.Looper
import com.esquemaon.core.Crew
import com.esquemaon.core.Night
import org.json.JSONObject
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * Liga o Engine e as galeras à internet (servidor em [Relay.DEFAULT_URL]). Tudo sai já cifrado.
 *  - Quem está perto: o radar por GPS do servidor ([NearRadar]) diz os apelidos a até 100 m; a cada 3 s com o app aberto
 *    e a cada 20 s em segundo plano.
 *  - Minha presença (perfil da noite) vai direto para esses apelidos; dentro de um lugar, também no canal do lugar.
 *  - Pedidos de foto, fotos, esquemas e conversa: direto para quem recebe. Galera: no canal da galera.
 * Toda chamada de rede roda fora da thread da tela; aqui na thread principal só há decisões rápidas.
 */
object MeshHub : Wire, CrewWire {
    private val main = Handler(Looper.getMainLooper())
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
    private var near: NearRadar? = null
    private var running = false
    private var lastPresence = 0L
    private var lastCrew = 0L

    /** Minha posição de verdade (só para o radar do servidor; o ponto que vai nos pacotes sai borrado pelo Engine). */
    var where: () -> Pair<Double, Double>? = { null }
    /** Precisão da leitura do GPS, em metros. */
    var accuracy: () -> Float = { Float.MAX_VALUE }
    /** App aberto na tela: radar rápido. */
    var fast: () -> Boolean = { true }
    /** Quem o radar achou perto mudou (para a tela redesenhar). */
    var onNear: () -> Unit = {}

    // ---------------------------------------------------------------- radar do servidor
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var busy = false
    private var lastRadar = 0L
    private var lastOn = 0L
    private var onAt: Pair<Double, Double>? = null
    private var shown = false
    /** Quem está perto agora (apelido -> posição aproximada em metros a partir de mim). */
    var nearby: Map<String, NearId> = emptyMap()
        private set

    // ---------------------------------------------------------------- presença: guarda a última e manda em lote
    private val lastBcast = LinkedHashMap<String, Pair<Int, ByteArray>>()   // tipo/grupo -> (grupo, pacote)
    private val dirty = HashSet<String>()
    private var lastFlush = 0L
    private const val MAX_TARGETS = 20
    private const val FAST_MS = 3_000L
    private const val SLOW_MS = 20_000L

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

    /** Canais que ouço: o do lugar e os das galeras. */
    private fun topics(): List<String> = (listOfNotNull(inTopic) + crewCrypto.values.map { it.first.topic }).distinct()

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val e = engine ?: return
            rollRadar()
            e.tick()
            crews?.tick()
            val now = System.currentTimeMillis()
            if (now - lastRadar >= (if (fast()) FAST_MS else SLOW_MS)) radarTick(now)
            if (now - lastPresence > 25_000L) { lastPresence = now; e.sendPresence() }
            if (now - lastCrew > com.esquemaon.core.Rules.CREW_BEAT_MS) { lastCrew = now; crews?.announce() }
            if (dirty.isNotEmpty() && now - lastFlush >= 1_500L) flush(now, nearby.keys.toList(), dirty.toList())
            flushOutbox(now)
            main.postDelayed(this, 1000)
        }
    }

    /** Uma volta do radar: aparecer/renovar (se visível e com GPS bom), perguntar quem está perto. Tudo fora da tela. */
    private fun radarTick(now: Long) {
        val n = near ?: return
        if (busy) return
        lastRadar = now
        val pos = where(); val acc = accuracy()
        val visible = engine?.visible == true && pos != null && acc <= com.esquemaon.core.Geo.MAX_ACCURACY_M
        val moved = pos != null && onAt?.let { com.esquemaon.core.Geo.km(it.first, it.second, pos.first, pos.second) * 1000 > 8 } != false
        val doOn = visible && (moved || now - lastOn > 30_000L)
        val doOff = !visible && shown
        if (pos == null && !doOff) { if (nearby.isNotEmpty()) { nearby = emptyMap(); onNear() }; return }
        busy = true
        io.execute {
            var ok: Boolean? = null
            if (doOn && pos != null) ok = n.on(pos.first, pos.second, acc)
            if (doOff) n.off()
            val list = pos?.let { n.near(it.first, it.second) }
            main.post {
                busy = false
                if (doOn && ok == true) { lastOn = now; onAt = pos; shown = true }
                if (doOff) { shown = false; onAt = null }
                if (list != null) applyNear(list)
            }
        }
    }

    private fun applyNear(list: List<NearId>) {
        val e = engine ?: return
        val next = list.filter { it.id != e.me.pseudo }.associateBy { it.id }
        val fresh = next.keys - nearby.keys
        val changed = fresh.isNotEmpty() || next.keys != nearby.keys
        nearby = next
        // quem acabou de aparecer recebe na hora a minha última presença (perfil ou ponto)
        if (fresh.isNotEmpty()) flush(System.currentTimeMillis(), fresh.toList(), lastBcast.keys.toList(), keepDirty = true)
        if (changed) onNear()
    }

    /** Manda as presenças [keys] para [ids] (os mais perto primeiro), e a de dentro do lugar também no canal do lugar. */
    private fun flush(now: Long, ids: List<String>, keys: List<String>, keepDirty: Boolean = false) {
        val r = relay ?: return
        if (!r.connected) return
        if (!keepDirty) { lastFlush = now; dirty.clear() }
        val targets = ids.sortedBy { nearby[it]?.let { n -> n.east * n.east + n.north * n.north } ?: 0.0 }.take(MAX_TARGETS)
        for (k in keys) {
            val (group, bytes) = lastBcast[k] ?: continue
            for (t in targets) r.send(t, bytes) { }
            if (group == Mesh.G_IN && !keepDirty) inTopic?.let { r.sendTopic(it, bytes) { } }
        }
    }

    fun start(placeKey: String?, e: Engine, cb: CrewBook) {
        stop()
        rollRadar()
        setPlaceKeys(placeKey)
        engine = e; crews = cb
        running = true
        setCrews(cb.crews().filter { it.id != SIM_CREW })
        near = NearRadar(Relay.baseUrl(), e.me.pseudo, Relay.token())
        relay = Relay(Relay.baseUrl(), e.me.pseudo, Relay.token(), topics(), onUp = { main.post { onOnline() } }) { onFrame(it) }.also { it.start() }
        main.postDelayed(loop, 1000)
    }

    /** Conectou (ou reconectou): anuncia na hora e manda o que ficou na fila. */
    private fun onOnline() {
        if (!running) return
        lastRadar = 0L
        lastPresence = System.currentTimeMillis(); engine?.sendPresence()
        lastCrew = System.currentTimeMillis(); crews?.announce(withThumb = true)
        flushOutbox(System.currentTimeMillis())
    }

    private fun setPlaceKeys(key: String?) {
        inCrypto = key?.let { MeshCrypto(it) }
        inTopic = key?.let { Topics.place(it) }
        if (key == null) { lastBcast.remove("${Mesh.T_PRES}/${Mesh.G_IN}"); dirty.remove("${Mesh.T_PRES}/${Mesh.G_IN}") }
    }

    /** Entrar (chave do lugar) ou sair (null) de um lugar, sem desligar o radar de fora. */
    fun setPlace(key: String?) {
        setPlaceKeys(key)
        relay?.setTopics(topics(), urgent = true)
        main.post { lastPresence = System.currentTimeMillis(); engine?.sendPresence() }
    }

    /** Galera de teste do simulador: nunca vira canal na internet. */
    const val SIM_CREW = "5100c0ffee00"

    /** As galeras mudaram: novas chaves para abrir pacotes e novos canais no repasse. */
    fun setCrews(list: List<Crew>) {
        crewCrypto.clear()
        for (c in list) if (c.id != SIM_CREW) crewCrypto[c.id] = c to MeshCrypto(c.key)
        relay?.setTopics(topics(), urgent = true)
    }

    fun stop() {
        running = false
        main.removeCallbacks(loop)
        val n = near
        if (n != null && shown) io.execute { n.off() }
        near = null; shown = false; onAt = null; nearby = emptyMap(); busy = false
        relay?.stop(); relay = null
        engine = null; crews = null; inCrypto = null; inTopic = null
        lastBcast.clear(); dirty.clear()
        synchronized(outbox) { outbox.clear() }
    }

    fun isRunning() = running
    fun relayOnline() = relay?.connected == true
    /** O servidor já tem os canais (galera e lugar)? Falso no servidor antigo. */
    fun topicsOk() = relay?.topicsMissing != true

    // ----- chamados pelo Engine (thread principal)
    override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean, group: Int) {
        val c = (if (group == Mesh.G_IN) inCrypto else radar) ?: return
        val p = try { c.seal(type, json, blob, ephemeral = ephemeral) } catch (_: Exception) { return }
        seen.first(p.idHex)
        val r = relay ?: return
        val to = json.optString("to")
        val bytes = p.encode()
        if (to.isNotEmpty()) {
            // pedido de foto, fotos, esquemas e conversa: direto a quem recebe
            if (r.connected) r.send(to, bytes) { queue(to, bytes) } else queue(to, bytes)
            return
        }
        // presença e lugar anunciado: guarda a última de cada tipo e manda em lote para quem está perto
        val k = "$type/$group"
        lastBcast[k] = group to bytes
        dirty += k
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

    /** Atualizar o radar agora: pergunta quem está perto e anuncia na hora. */
    fun refreshRadar() {
        lastRadar = 0L
        main.post { lastPresence = System.currentTimeMillis(); engine?.sendPresence() }
    }
}
