package com.esquemaon

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.esquemaon.core.Geo
import com.esquemaon.core.NearPlace
import com.esquemaon.core.Place
import com.esquemaon.mesh.NetLog
import com.esquemaon.mesh.Relay
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Mapa dos lugares: de longe só se vê quantas pessoas estão lá e quantas estão indo. O servidor guarda só contagens
 * (sem nome de pessoa, sem foto). Foto e perfil só aparecem no radar, para quem está perto (GPS) ou dentro do lugar.
 */
object Places {
    var nearby by mutableStateOf<List<NearPlace>>(emptyList())
    var loc by mutableStateOf<Pair<Double, Double>?>(null)
    /** Precisão da última leitura do GPS, em metros (presença só conta com leitura boa). */
    var acc = Float.MAX_VALUE
        private set
    /** Simulador de aglomeração: mostra lugares e pessoas de mentira ao redor, para ver o app cheio. */
    var sim by mutableStateOf(false)
        private set
    fun toggleSim(on: Boolean) {
        sim = on
        if (on) { SimBots.start(); Session.say(R.string.msg_sim_on) }
        else SimBots.stop()
    }
    /** O que o mapa e o radar desenham: os lugares de verdade, ou os do simulador. */
    val view: List<NearPlace> get() = if (sim) com.esquemaon.core.Sim.places(loc?.first ?: -27.5954, loc?.second ?: -48.5480) else nearby
    private val blurrer = com.esquemaon.core.Blur()
    /** Minha posição já borrada (um ponto novo a cada envio), só com GPS bom. Nunca sai o ponto exato. */
    fun blurred(): Pair<Double, Double>? { val l = loc ?: return null; if (acc > Geo.MAX_ACCURACY_M) return null; return blurrer.at(l.first, l.second) }
    /** O GPS tem leitura boa agora (até 60 m e de no máximo 2 minutos)? */
    fun gpsGood(): Boolean = loc != null && acc <= Geo.MAX_ACCURACY_M && System.currentTimeMillis() - fixAt < 2 * 60_000L
    private var fixAt = 0L
    /** Lugares que quero acompanhar: aviso quando passarem de 10 pessoas (no máximo uma vez por dia cada). */
    var watched by mutableStateOf(Prefs.getString("watch", "").split(",").filter { it.isNotBlank() }.toSet())
        private set
    fun toggleWatch(id: String): Boolean {
        val w = watched.toMutableSet(); val on = if (id in w) { w -= id; false } else { w += id; true }
        Prefs.putString("watch", w.joinToString(",")); watched = w; return on
    }
    private fun notifyWatched(c: Context, list: List<NearPlace>) {
        val day = ProfileStore.today().toString()
        for (p in list) if (p.id in watched && p.lvl == 2 && Prefs.getString("watch_ok_${p.id}", "") != day) {
            Prefs.putString("watch_ok_${p.id}", day); Notify.show(c, "fill")
        }
    }
    var goingId by mutableStateOf(Prefs.getString("going_id", ""))
    var dest by mutableStateOf<Pair<Double, Double>?>(Prefs.getString("dest", "").split(",").let { if (it.size == 2) it[0].toDoubleOrNull()?.let { a -> it[1].toDoubleOrNull()?.let { b -> a to b } } else null })
    private var inId = ""
    var loading by mutableStateOf(false)
    var error by mutableStateOf("")
    private val io = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun hasPerm(c: Context) =
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Posição atual (última conhecida na hora, depois uma leitura nova). */
    @SuppressLint("MissingPermission")
    fun locate(c: Context, done: (Pair<Double, Double>?) -> Unit = {}) {
        if (!hasPerm(c)) { done(null); return }
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: run { done(null); return }
        fun take(l: Location?) {
            if (l != null) use(l)
            done(l?.let { it.latitude to it.longitude })
        }
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        val last = try { providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } } catch (_: Exception) { null }
        if (last != null && System.currentTimeMillis() - last.time < 3 * 60_000) { take(last); return }
        val prov = providers.firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) && it != LocationManager.PASSIVE_PROVIDER }
        if (prov == null) { take(last); return }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(prov, null, c.mainExecutor) { l -> take(l ?: last) }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(prov, { l: Location -> take(l) }, Looper.getMainLooper())
            }
        } catch (_: Exception) { take(last) }
    }

    private fun use(l: Location) {
        // uma leitura pior não apaga uma boa e recente (dentro de casa o GPS oscila)
        val a = if (l.hasAccuracy()) l.accuracy else Float.MAX_VALUE
        if (loc != null && a > acc * 2 && l.time - fixAt < 30_000L) return
        loc = l.latitude to l.longitude; acc = a; fixAt = l.time.coerceAtMost(System.currentTimeMillis())
    }

    private var listener: LocationListener? = null
    private var watchFast: Boolean? = null

    /**
     * GPS contínuo enquanto o app está ligado: é a base do radar de quem está perto. Com o app na tela ([fast]), uma
     * leitura a cada 2 s ou 3 m; fora da tela, a cada 20 s ou 10 m (poupa bateria).
     */
    @SuppressLint("MissingPermission")
    fun watch(c: Context, fast: Boolean = true) {
        if (!hasPerm(c) || (listener != null && watchFast == fast)) return
        unwatch(c)
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val l = LocationListener { x ->
            val before = loc
            use(x)
            // só redesenha se andou de verdade (evita trabalho a cada leitura parada)
            val now = loc
            if (before == null || now == null || Geo.km(before.first, before.second, now.first, now.second) * 1000 > 2) Session.changed()
        }
        listener = l; watchFast = fast
        val (ms, m) = if (fast) 2_000L to 3f else 20_000L to 10f
        for (prov in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try { if (lm.isProviderEnabled(prov)) lm.requestLocationUpdates(prov, ms, m, l, Looper.getMainLooper()) } catch (_: Exception) { }
        }
        locate(c)
    }

    fun unwatch(c: Context) {
        val l = listener ?: return
        listener = null; watchFast = null
        try { (c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.removeUpdates(l) } catch (_: Exception) { }
    }

    private fun pseudo(): String = Prefs.getString("night_pseudo", "")

    private fun call(method: String, path: String, headers: Map<String, String> = emptyMap(), onBody: ((String) -> Unit)? = null, onFail: ((String) -> Unit)? = null, onCode: ((Int) -> Unit)? = null) {
        io.execute {
            try {
                val c = URL(Relay.baseUrl() + path).openConnection() as HttpURLConnection
                c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 8000
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (method == "POST") { c.doOutput = true; c.setFixedLengthStreamingMode(0) }
                val code = c.responseCode
                if (onCode != null) main.post { onCode(code) }
                if (code in 200..299) {
                    val body = if (onBody != null) c.inputStream.bufferedReader().readText() else ""
                    if (onBody != null) main.post { onBody(body) }
                } else main.post { onFail?.invoke("http $code") }
                c.disconnect()
            } catch (e: Exception) {
                NetLog.log("mapa: ${e.message}")
                main.post { onFail?.invoke(e.message ?: "sem internet") }
            }
        }
    }

    /** Posição com GPS bom (g=1 e a precisão): é isso que confirma a presença no servidor. */
    private fun presenceExtra(): String {
        val sb = StringBuilder()
        val l = loc
        if (l != null && acc <= Geo.MAX_ACCURACY_M) sb.append("&x=%.6f&y=%.6f&g=1&acc=%.0f".format(java.util.Locale.US, l.first, l.second, acc))
        // público (v=1) aparece para quem está fora; privado (v=0) só vira bolinha vermelha anônima
        val st = Session.state.value
        sb.append("&v=").append(if (st.presence == com.esquemaon.core.Presence.VISIVEL) "1" else "0")
        return sb.toString()
    }

    private fun here(id: String, s: String, extra: String = "", onCode: ((Int) -> Unit)? = null) {
        val p = pseudo(); if (p.length != 8) return
        if (id.startsWith("sim-")) return                       // lugar do simulador: só existe aqui no celular
        call("POST", "/v1/here?p=$p&t=${Relay.token()}&id=$id&s=$s$extra${presenceExtra()}",
            onFail = { if (s == "going") error = Session.app.getString(R.string.err_going) }, onCode = onCode)
    }

    /** Denúncia: vai só o apelido da noite e a marca do aparelho de quem foi denunciado, nunca conversa nem foto. */
    fun report(who: String, dv: String, why: String) {
        val p = pseudo(); if (p.length != 8 || who.isBlank()) return
        val q = java.net.URLEncoder.encode(who, "UTF-8")
        call("POST", "/v1/report?p=$p&t=${Relay.token()}&w=$q&dv=${java.net.URLEncoder.encode(dv, "UTF-8")}&why=$why&id=$inId")
    }

    /** Cria um ponto avulso no mapa (entrada direta, sem QR). [done] recebe o id, ou null e o motivo. */
    fun createSpot(lat: Double, lng: Double, name: String, done: (String?, String) -> Unit) {
        val p = pseudo(); if (p.length != 8) { done(null, Session.app.getString(R.string.err_open_radar)); return }
        val me = loc
        if (me == null || acc > Geo.MAX_ACCURACY_M) { done(null, Session.app.getString(R.string.err_gps_weak)); return }
        if (Geo.km(me.first, me.second, lat, lng) * 1000 > Geo.CREATE_M) { done(null, Session.app.getString(R.string.err_spot_far)); return }
        val n = java.net.URLEncoder.encode(name.take(40), "UTF-8")
        call("POST", "/v1/spot?p=$p&t=${Relay.token()}&lat=$lat&lng=$lng&x=${me.first}&y=${me.second}&n=$n",
            onBody = { b -> val id = runCatching { org.json.JSONObject(b).optString("id") }.getOrNull(); done(id?.takeIf { it.length == 12 }, "") },
            onFail = { m -> done(null, when { m.contains("409") -> Session.app.getString(R.string.err_spot_exists); m.contains("429") -> Session.app.getString(R.string.err_spot_limit); m.contains("403") -> Session.app.getString(R.string.err_spot_far); else -> Session.app.getString(R.string.err_no_server) }) })
    }

    /** O código do gerente confere com o lugar? */
    fun checkManager(id: String, code: String, done: (Boolean) -> Unit) {
        call("GET", "/v1/gerente/stats?id=$id", mapOf("x-manager-key" to code), onCode = { done(it == 200) }, onFail = { })
    }
    /** Gerente salva tamanho e giro do retângulo do lugar. [done] recebe o código HTTP (204 ok, 409 invade outro lugar). */
    fun saveShape(id: String, code: String, w: Double, h: Double, a: Double, done: (Int) -> Unit) {
        val l = java.util.Locale.US
        call("POST", "/v1/gerente/forma?id=$id&w=${"%.1f".format(l, w)}&h=${"%.1f".format(l, h)}&a=${"%.1f".format(l, a)}", mapOf("x-manager-key" to code), onCode = { done(it) }, onFail = { m -> if (!m.startsWith("http")) done(0) })
    }

    /** Pedido de dono/gerente: o dono do app entra em contato para o credenciamento. */
    fun claim(id: String, who: String, contact: String, done: (Boolean) -> Unit) {
        val p = pseudo(); if (p.length != 8) { done(false); return }
        val e = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        call("POST", "/v1/claim?p=$p&t=${Relay.token()}&id=$id&who=${e(who.take(60))}&c=${e(contact.take(80))}", onCode = { done(it == 204) })
    }

    /** Onda pública de movimento de hoje: 24 valores de 0 a 1, sem quantidades. */
    fun wave(id: String, done: (List<Float>) -> Unit) {
        call("GET", "/v1/wave?id=$id", onBody = { b ->
            val a = runCatching { org.json.JSONObject(b).getJSONArray("w") }.getOrNull()
            done(if (a == null) emptyList() else (0 until a.length()).map { a.optDouble(it).toFloat() })
        }, onFail = { done(emptyList()) })
    }

    /** Lista os lugares perto de [loc] (até 40 km). */
    fun refresh(c: Context) {
        loading = true; error = ""
        locate(c) { l ->
            val (lat, lng) = l ?: loc ?: (-27.5954 to -48.5480)
            call("GET", "/v1/places?lat=$lat&lng=$lng&r=40", onBody = { b -> nearby = Geo.parse(b); loading = false; notifyWatched(c, nearby) },
                onFail = { m -> loading = false; error = if (m.contains("404")) Session.app.getString(R.string.err_server_old) else Session.app.getString(R.string.err_no_server) })
        }
    }

    private fun setDest(lat: Double, lng: Double) { dest = lat to lng; Prefs.putString("dest", "$lat,$lng") }

    /** Marca um lugar já existente como destino. */
    fun setGoing(p: NearPlace) {
        goingId = p.id; Prefs.putString("going_id", p.id); setDest(p.lat, p.lng); here(p.id, "going", cellExtra(p.lat, p.lng)); bump()
        Session.say(R.string.msg_going_place, p.name.ifBlank { Session.app.getString(R.string.place_generic) })
    }

    /** Marca qualquer ponto do mapa como destino (vira uma célula de ~110 m). */
    fun setGoingAt(lat: Double, lng: Double) {
        val c = Geo.cell(lat, lng)
        goingId = c.first; Prefs.putString("going_id", c.first); setDest(c.second.toDouble(), c.third.toDouble())
        here(c.first, "going", "&la=${c.second}&lo=${c.third}"); bump()
        Session.say(R.string.msg_going_point)
    }

    fun cancelGoing() {
        val id = goingId; if (id.isEmpty()) return
        goingId = ""; dest = null; Prefs.putString("going_id", ""); Prefs.putString("dest", ""); here(id, "out"); bump()
        Session.say(R.string.msg_going_cancel)
    }

    private fun cellExtra(lat: Double, lng: Double): String { val c = Geo.cell(lat, lng); return "&la=${c.second}&lo=${c.third}" }

    /** A cada minuto: com ON e GPS, conta você como "lá" na sua célula (ou no lugar da casa); renova o "indo". */
    fun beat() {
        if (hasPerm(Session.app)) locate(Session.app) { beatNow() } else beatNow()
    }

    private fun beatNow() {
        val pl: Place? = Session.currentPlace()
        val on = Session.state.value.presence != com.esquemaon.core.Presence.INVISIVEL
        val l = loc
        // saiu do lugar (GPS bom e longe do centro): sai do grupo de dentro e avisa
        if (pl != null && pl.hasGps && l != null && acc <= Geo.MAX_ACCURACY_M && Geo.km(l.first, l.second, pl.lat, pl.lng) * 1000 > Geo.LEAVE_M) {
            here(pl.mapId, "out")
            Session.leavePlace(quiet = true)
            Session.say(R.string.msg_auto_left, pl.name.ifBlank { Session.app.getString(R.string.place_generic) })
            return
        }
        val d = dest
        val arrived = on && l != null && d != null && Geo.km(l.first, l.second, d.first, d.second) < 0.15
        if (on && pl != null && pl.hasGps) { inId = pl.mapId; here(inId, "in") }
        else if (on && l != null) { val c = Geo.cell(l.first, l.second); inId = c.first; here(c.first, "in", "&la=${c.second}&lo=${c.third}") }
        if (goingId.isNotEmpty()) {
            val extra = d?.let { cellExtra(it.first, it.second) } ?: ""
            if (arrived) here(goingId, "in", extra) else here(goingId, "going", extra)
        }
        val h = Session.state.value.hosting
        if (h != null && h.hasGps) register(h)
    }

    fun register(h: Place) {
        if (!h.hasGps) return
        val k = Prefs.getString("host_code", "").takeIf { h.vid.isNotEmpty() && it.isNotEmpty() }?.let { "&k=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""
        here(h.mapId, "reg", "&lat=${h.lat}&lng=${h.lng}&n=" + java.net.URLEncoder.encode(h.name.take(40), "UTF-8") + k)
    }

    /** Saiu do radar: deixa de contar como "lá". */
    fun leave() { if (inId.isNotEmpty()) { here(inId, "out"); inId = "" } }

    private fun bump() { Session.changed() }
}
