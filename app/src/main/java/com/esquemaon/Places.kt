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
        val p = pseudo(); if (p.length != 8) return
        call("POST", "/v1/here?p=$p&t=${Relay.token()}&id=$id&s=$s$extra", onFail = { if (s == "going") error = "Não consegui avisar que você está indo." })
    }

    /** Lista os lugares perto de [loc] (até 40 km). */
    fun refresh(c: Context) {
        loading = true; error = ""
        locate(c) { l ->
            val (lat, lng) = l ?: loc ?: (-27.5954 to -48.5480)
            call("GET", "/v1/places?lat=$lat&lng=$lng&r=40", onBody = { b -> nearby = Geo.parse(b); loading = false },
                onFail = { loading = false; error = "Sem conexão com o servidor." })
        }
    }

    fun setGoing(p: NearPlace) { goingId = p.id; Prefs.putString("going_id", p.id); here(p.id, "going"); bump() }
    fun cancelGoing() { val id = goingId; if (id.isEmpty()) return; goingId = ""; Prefs.putString("going_id", ""); here(id, "out"); bump() }

    /** Quem está no lugar (ON e dentro do grupo) é contado como "lá"; a casa renova o lugar no mapa. */
    fun beat() {
        val pl: Place? = Session.place
        if (pl != null && Session.on && pl.hasGps) here(pl.mapId, "in")
        else if (goingId.isNotEmpty()) here(goingId, "going")
        val h = Session.engine?.hosting
        if (h != null && h.hasGps) register(h)
    }

    fun register(h: Place) {
        if (!h.hasGps) return
        here(h.mapId, "reg", "&lat=${h.lat}&lng=${h.lng}&n=" + java.net.URLEncoder.encode(h.name.take(40), "UTF-8"))
    }

    fun left(p: Place?) { if (p != null && p.hasGps) here(p.mapId, "out") }

    private fun bump() { Session.tick++ }
}
