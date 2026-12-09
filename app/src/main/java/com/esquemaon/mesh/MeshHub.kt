package com.esquemaon.mesh

import android.content.Context
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import com.esquemaon.Prefs
import org.json.JSONObject

/** Liga o Engine ao Bluetooth: sela, repassa, deduplica. Tudo do Engine roda na thread principal. */
object MeshHub : Wire {
    private val main = Handler(Looper.getMainLooper())
    private var crypto: MeshCrypto? = null          // grupo de fora (radar aberto): sempre ligado
    private var inCrypto: MeshCrypto? = null        // grupo de dentro do lugar (QR), quando entro
    private var transport: MeshTransport? = null
    private var engine: Engine? = null
    private var ctx: Context? = null
    private var store = PacketStore()
    private var relay: Relay? = null
    private var running = false
    private var bytesToday = 0L
    private var dayStamp = 0L
    private var lastPresence = 0L

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val e = engine ?: return
            e.tick()
            val now = System.currentTimeMillis()
            if (now - lastPresence > 25_000L) { lastPresence = now; e.sendPresence() }
            main.postDelayed(this, 1000)
        }
    }

    fun start(c: Context, placeKey: String?, e: Engine) {
        stop()
        ctx = c.applicationContext
        crypto = MeshCrypto(Mesh.RADAR_KEY)
        inCrypto = placeKey?.let { MeshCrypto(it) }
        engine = e
        running = true
        transport = MeshTransport(c.applicationContext).also { it.start() }
        val tok = Relay.token()
        relay = Relay(Relay.baseUrl(), e.me.pseudo, tok) { onFrame(it) }.also { it.start() }
        main.post { lastPresence = System.currentTimeMillis(); e.sendPresence() }
        main.postDelayed(loop, 1000)
    }

    /** Entrar (chave do lugar) ou sair (null) de um lugar, sem desligar o Bluetooth nem o radar de fora. */
    fun setPlace(key: String?) {
        inCrypto = key?.let { MeshCrypto(it) }
        main.post { lastPresence = System.currentTimeMillis(); engine?.sendPresence() }
    }

    fun stop() {
        running = false
        main.removeCallbacks(loop)
        transport?.stop(); transport = null
        relay?.stop(); relay = null
        engine = null; crypto = null; inCrypto = null
    }

    fun isRunning() = running
    fun crypto(): MeshCrypto? = crypto
    fun relayOnline() = relay?.connected == true

    // ----- chamados pelo Engine (thread principal)
    override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean, group: Int) {
        val c = (if (group == Mesh.G_IN) inCrypto else crypto) ?: return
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

    // ----- chamados pelo transporte (thread do Bluetooth)
    fun onFrame(bytes: ByteArray) {
        val out = crypto ?: return
        val p = Packet.decode(bytes) ?: return
        if (!store.markSeen(p.idHex)) return
        if (!store.plausible(p)) return
        // primeiro o grupo de dentro do lugar, depois o de fora; se não abrir em nenhum, não leio nem repasso
        val inside = inCrypto?.open(p)
        val m = inside ?: out.open(p) ?: return
        val group = if (inside != null) Mesh.G_IN else Mesh.G_OUT
        p.nextHop()?.let { store.keep(it, false) }
        main.post { engine?.handle(m, group) }
    }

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
