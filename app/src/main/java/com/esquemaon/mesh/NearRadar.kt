package com.esquemaon.mesh

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Alguém que o radar do servidor achou perto: apelido da noite e posição aproximada (metros a leste/norte de mim). */
data class NearId(val id: String, val east: Double, val north: Double)

/**
 * Radar por GPS do servidor (o mesmo que o PWA do iPhone usa): eu mando minha posição e ele devolve quem está a até 100 m,
 * com o ponto já borrado. Vai como "ponto" (sem nome e sem foto): perfil e foto seguem só entre os celulares, cifrados.
 * Chamadas bloqueantes e pequenas (~1 KB): rodam fora da thread da tela.
 */
class NearRadar(private val base: String, private val pseudo: String, private val token: String) {

    /** Aparece no radar do servidor (ou renova). false se o servidor recusou (ex.: GPS ruim). */
    fun on(lat: Double, lng: Double, acc: Float): Boolean {
        val body = JSONObject().put("x", lat).put("y", lng).put("acc", acc.toDouble()).put("nick", "EsquemaOn")
            .put("vis", false).put("r", 100).put("adult", true).toString().toByteArray()
        return http("POST", "$base/v1/radar/on?p=$pseudo&t=$token", body)?.first in 200..299
    }

    fun off() { http("POST", "$base/v1/radar/off?p=$pseudo&t=$token", ByteArray(0)) }

    /** Quem está perto de ([lat],[lng]); null se não deu para perguntar (sem internet). */
    fun near(lat: Double, lng: Double): List<NearId>? {
        val r = http("GET", "$base/v1/radar/near?p=$pseudo&t=$token&x=%.6f&y=%.6f".format(java.util.Locale.US, lat, lng), null) ?: return null
        if (r.first !in 200..299) return null
        return parse(r.second)
    }

    private fun http(method: String, url: String, body: ByteArray?): Pair<Int, String>? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 6000; c.readTimeout = 6000
        if (body != null) {
            c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val text = if (code in 200..299 && method == "GET") c.inputStream.bufferedReader().readText() else ""
        c.disconnect()
        code to text
    } catch (e: Exception) { NetLog.log("radar: ${e.message}"); null }

    companion object {
        /** Lê a resposta do radar do servidor (até 40 pessoas, só apelidos válidos). */
        fun parse(json: String): List<NearId> = try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                if (!Regex("^[0-9a-f]{8}$").matches(id)) null else NearId(id, o.optDouble("e", 0.0), o.optDouble("n", 0.0))
            }.take(40)
        } catch (_: Exception) { emptyList() }
    }
}
