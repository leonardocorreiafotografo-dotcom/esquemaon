package com.esquemaon

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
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
import com.esquemaon.mesh.MeshState
import com.esquemaon.mesh.Relay
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Mapa dos lugares: de longe só se vê quantas pessoas estão lá e quantas estão indo. O servidor guarda só contagens
 * (sem nome de pessoa, sem foto). Foto e perfil só aparecem pelo Bluetooth, quando você chega ao lugar.
 */
object Places {
    var nearby by mutableStateOf<List<NearPlace>>(emptyList())
    var loc by mutableStateOf<Pair<Double, Double>?>(null)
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
        fun take(l: Location?) { if (l != null) { loc = l.latitude to l.longitude }; done(l?.let { it.latitude to it.longitude }) }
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

    private fun pseudo(): String = Session.engine?.me?.pseudo ?: Prefs.getString("night_pseudo", "")

    private fun call(method: String, path: String, onBody: ((String) -> Unit)? = null, onFail: ((String) -> Unit)? = null) {
        io.execute {
            try {
                val c = URL(Relay.baseUrl() + path).openConnection() as HttpURLConnection
                c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 8000
                if (method == "POST") { c.doOutput = true; c.setFixedLengthStreamingMode(0) }
                val code = c.responseCode
                if (code in 200..299) {
                    val body = if (onBody != null) c.inputStream.bufferedReader().readText() else ""
                    if (onBody != null) main.post { onBody(body) }
                } else main.post { onFail?.invoke("http $code") }
                c.disconnect()
            } catch (e: Exception) {
                MeshState.log("mapa: ${e.message}")
                main.post { onFail?.invoke(e.message ?: "sem internet") }
            }
        }
    }

    private fun here(id: String, s: String, extra: String = "") {
        if (Demo.on) return
        val p = pseudo(); if (p.length != 8) return
        call("POST", "/v1/here?p=$p&t=${Relay.token()}&id=$id&s=$s$extra", onFail = { if (s == "going") error = "Não consegui avisar que você está indo." })
    }

    /** Lista os lugares perto de [loc] (até 40 km). */
    fun refresh(c: Context) {
        if (Demo.on) {
            locate(c) { l -> val (la, lo) = l ?: loc ?: (-27.5954 to -48.5480); nearby = Demo.places(la, lo, goingId, dest); loading = false; error = "" }
            return
        }
        loading = true; error = ""
        locate(c) { l ->
            val (lat, lng) = l ?: loc ?: (-27.5954 to -48.5480)
            call("GET", "/v1/places?lat=$lat&lng=$lng&r=40", onBody = { b -> nearby = Geo.parse(b); loading = false },
                onFail = { m -> loading = false; error = if (m.contains("404")) "Servidor desatualizado: atualize o servidor na VPS." else "Sem conexão com o servidor." })
        }
    }

    private fun setDest(lat: Double, lng: Double) { dest = lat to lng; Prefs.putString("dest", "$lat,$lng") }

    /** Marca um lugar já existente como destino. */
    fun setGoing(p: NearPlace) { goingId = p.id; Prefs.putString("going_id", p.id); setDest(p.lat, p.lng); here(p.id, "going", cellExtra(p.lat, p.lng)); bump() }

    /** Marca qualquer ponto do mapa como destino (vira uma célula de ~110 m). */
    fun setGoingAt(lat: Double, lng: Double) {
        val c = Geo.cell(lat, lng)
        goingId = c.first; Prefs.putString("going_id", c.first); setDest(c.second.toDouble(), c.third.toDouble())
        here(c.first, "going", "&la=${c.second}&lo=${c.third}"); bump()
    }

    fun cancelGoing() {
        val id = goingId; if (id.isEmpty()) return
        goingId = ""; dest = null; Prefs.putString("going_id", ""); Prefs.putString("dest", ""); here(id, "out"); bump()
    }

    private fun cellExtra(lat: Double, lng: Double): String { val c = Geo.cell(lat, lng); return "&la=${c.second}&lo=${c.third}" }

    /** A cada minuto: com ON e GPS, conta você como "lá" na sua célula (ou no lugar da casa); renova o "indo". */
    fun beat() {
        if (hasPerm(Session.app)) locate(Session.app) { beatNow() } else beatNow()
    }

    private fun beatNow() {
        val pl: Place? = Session.place
        val l = loc
        val d = dest
        val arrived = Session.on && l != null && d != null && Geo.km(l.first, l.second, d.first, d.second) < 0.15
        if (Session.on && pl != null && pl.hasGps) { inId = pl.mapId; here(inId, "in") }
        else if (Session.on && l != null) { val c = Geo.cell(l.first, l.second); inId = c.first; here(c.first, "in", "&la=${c.second}&lo=${c.third}") }
        if (goingId.isNotEmpty()) {
            val extra = d?.let { cellExtra(it.first, it.second) } ?: ""
            if (arrived) here(goingId, "in", extra) else here(goingId, "going", extra)
        }
        val h = Session.engine?.hosting
        if (h != null && h.hasGps) register(h)
    }

    fun register(h: Place) {
        if (!h.hasGps) return
        here(h.mapId, "reg", "&lat=${h.lat}&lng=${h.lng}&n=" + java.net.URLEncoder.encode(h.name.take(40), "UTF-8"))
    }

    /** Saiu do radar: deixa de contar como "lá". */
    fun leave() { if (inId.isNotEmpty()) { here(inId, "out"); inId = "" } }

    private fun bump() { Session.tick++ }
}
