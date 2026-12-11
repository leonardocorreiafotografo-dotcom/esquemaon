package com.esquemaon.mesh

import android.content.Context
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import com.esquemaon.Prefs
import com.esquemaon.core.Crew
import com.esquemaon.core.Night
import org.json.JSONObject
import java.util.TimeZone

/**
 * Liga o Engine e as galeras ao transporte: sela, repassa, deduplica. Dois caminhos:
 *  - Bluetooth (malha local): presença de quem está perto e reserva quando não há internet;
 *  - internet (servidor de repasse em [Relay.DEFAULT_URL]): ações privadas, fotos, conversa e galera, sempre já cifradas.
 * Tudo do Engine e do CrewBook roda na thread principal.
 */
object MeshHub : Wire, CrewWire {
    private val main = Handler(Looper.getMainLooper())
    /** Radar aberto: chave da noite de hoje (sela) e de ontem/amanhã (abre), por causa da virada às 06:00 e de relógios diferentes. */
    private var radarDay = Long.MIN_VALUE
    private var radar: MeshCrypto? = null
    private var radarAlt: List<MeshCrypto> = emptyList()
    private var inCrypto: MeshCrypto? = null        // grupo de dentro do lugar (QR), quando entro
    private val crewCrypto = LinkedHashMap<String, Pair<Crew, MeshCrypto>>()
    private var transport: MeshTransport? = null
    private var engine: Engine? = null
    private var crews: CrewBook? = null
    private var ctx: Context? = null
    private var store = PacketStore()
    private var relay: Relay? = null
    private var running = false
    private var bytesToday = 0L
    private var dayStamp = 0L
    private var lastPresence = 0L
    private var lastCrew = 0L

    private fun today(): Long { val now = System.currentTimeMillis(); return Night.day(now, TimeZone.getDefault().getOffset(now).toLong()) }

    private fun rollRadar() {
        val d = today()
        if (d == radarDay) return
        radarDay = d
        radar = MeshCrypto(Mesh.radarKey(d))
        radarAlt = listOf(MeshCrypto(Mesh.radarKey(d - 1)), MeshCrypto(Mesh.radarKey(d + 1)))
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val e = engine ?: return
            rollRadar()
            e.tick()
            crews?.tick()
            val now = System.currentTimeMillis()
            if (now - lastPresence > 25_000L) { lastPresence = now; e.sendPresence() }
            if (now - lastCrew > com.esquemaon.core.Rules.CREW_BEAT_MS) { lastCrew = now; crews?.announce() }
            main.postDelayed(this, 1000)
        }
    }

    /** Liga a internet (repasse) sempre e o Bluetooth só se [ble] (permissão dada). */
    fun start(c: Context, placeKey: String?, e: Engine, cb: CrewBook, ble: Boolean) {
        stop()
        ctx = c.applicationContext
        rollRadar()
        inCrypto = placeKey?.let { MeshCrypto(it) }
        engine = e; crews = cb
        running = true
        if (ble) enableBle()
        setCrews(cb.crews())
        relay = Relay(Relay.baseUrl(), e.me.pseudo, Relay.token(), crewCrypto.values.map { it.first.topic }) { onFrame(it) }.also { it.start() }
        main.post { lastPresence = System.currentTimeMillis(); e.sendPresence() }
        main.postDelayed({ lastCrew = System.currentTimeMillis(); crews?.announce(withThumb = true) }, 1500)
        main.postDelayed(loop, 1000)
    }

    /** Permissão de Bluetooth chegou depois: liga a malha local sem reiniciar o resto. */
    fun enableBle() {
        val c = ctx ?: return
        if (!running || transport != null) return
        transport = MeshTransport(c).also { it.start() }
    }

    fun bleOn() = transport != null

    /** Entrar (chave do lugar) ou sair (null) de um lugar, sem desligar o Bluetooth nem o radar de fora. */
    fun setPlace(key: String?) {
        inCrypto = key?.let { MeshCrypto(it) }
        main.post { lastPresence = System.currentTimeMillis(); engine?.sendPresence() }
    }

    /** As galeras mudaram: novas chaves para abrir pacotes e novos canais no repasse. */
    fun setCrews(list: List<Crew>) {
        crewCrypto.clear()
        for (c in list) crewCrypto[c.id] = c to MeshCrypto(c.key)
        relay?.setTopics(list.map { it.topic })
    }

    fun stop() {
        running = false
        main.removeCallbacks(loop)
        transport?.stop(); transport = null
        relay?.stop(); relay = null
        engine = null; crews = null; inCrypto = null
    }

    fun isRunning() = running
    fun relayOnline() = relay?.connected == true

    // ----- chamados pelo Engine (thread principal)
    override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean, group: Int) {
        val c = (if (group == Mesh.G_IN) inCrypto else radar) ?: return
        val p = try { c.seal(type, json, blob, ephemeral = ephemeral) } catch (_: Exception) { return }
        store.markSeen(p.idHex)
        val local = type == Mesh.T_PRES || type == Mesh.T_PLACE           // presença: só Bluetooth, alcance curto
        val to = json.optString("to")
        val r = relay
        if (!local && to.isNotEmpty() && r != null && r.connected) {
            // ações, fotos e conversa: pela internet, direto ao destinatário; se falhar, cai para o Bluetooth
            r.send(to, p.encode()) { main.post { store.keep(p, true); transport?.kick() } }
            return
        }
        // presença sai com ttl 1: só quem está ao alcance do Bluetooth vê, e ninguém repassa
        store.keep(if (local) Packet(p.flags, 1, p.hops, p.id, p.ts, p.body) else p, true)
        transport?.kick()
    }

    // ----- chamado pelo CrewBook (thread principal)
    override fun sendCrew(crew: Crew, json: JSONObject) {
        val c = crewCrypto[crew.id]?.second ?: MeshCrypto(crew.key)
        val p = try { c.seal(Mesh.T_CREW, json, ephemeral = true) } catch (_: Exception) { return }
        store.markSeen(p.idHex)
        relay?.takeIf { it.connected }?.sendTopic(crew.topic, p.encode()) { }
        store.keep(p, true)                                                // e pelo Bluetooth, para quem está perto sem internet
        transport?.kick()
    }

    // ----- chamados pelo transporte (thread do Bluetooth) e pelo repasse (thread da internet)
    fun onFrame(bytes: ByteArray) {
        val p = Packet.decode(bytes) ?: return
        if (!store.markSeen(p.idHex)) return
        if (!store.plausible(p)) return
        // primeiro o grupo de dentro do lugar, depois o radar aberto, depois as galeras; se não abrir, não leio nem repasso
        val inside = inCrypto?.open(p)
        if (inside != null) { relayOn(p); main.post { engine?.handle(inside, Mesh.G_IN) }; return }
        val out = radar?.open(p) ?: radarAlt.firstNotNullOfOrNull { it.open(p) }
        if (out != null) { relayOn(p); main.post { engine?.handle(out, Mesh.G_OUT) }; return }
        for ((id, pair) in crewCrypto.entries.toList()) {
            val m = pair.second.open(p) ?: continue
            if (m.type != Mesh.T_CREW) return
            relayOn(p); main.post { crews?.handle(id, m.json) }; return
        }
    }

    private fun relayOn(p: Packet) { p.nextHop()?.let { store.keep(it, false) } }

    fun pending(sent: Set<String>): List<PacketStore.Entry> = store.pending(sent, allowForeign(), MeshTransport.MAX_SEND)

    fun onSent(list: List<PacketStore.Entry>) {
        val t = System.currentTimeMillis() / 86_400_000L
        if (t != dayStamp) { dayStamp = t; bytesToday = 0 }
        bytesToday += list.filter { !it.mine }.sumOf { it.bytes.size.toLong() }
    }

    fun onLinkUp() { main.post { lastPresence = System.currentTimeMillis(); engine?.sendPresence() } }
    fun presenceNow() = onLinkUp()

    /** Atualizar o radar: reinicia a busca de Bluetooth (se parada há mais de 30 s) e anuncia na hora. */
    fun refreshRadar() { transport?.refresh(); onLinkUp() }

    /** Repassar pacotes de outros: respeita "só carregando" e o limite diário dos Ajustes. */
    private fun allowForeign(): Boolean {
        val c = ctx ?: return true
        if (Prefs.getBool(Prefs.RELAY_ONLY_CHARGING, false)) {
            val bm = c.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            if (bm != null && !bm.isCharging) return false
        }
        val limit = Prefs.getInt(Prefs.RELAY_LIMIT_MB, 20) * 1_000_000L
        return bytesToday < limit
    }
}
