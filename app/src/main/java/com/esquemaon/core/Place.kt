package com.esquemaon.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64

/** Lugar da noite: o QR carrega a chave da noite, o nome e os pontos (zonas) escolhidos pela casa. */
data class Place(
    val key: String, val name: String, val zones: List<String>, val day: Long,
    val lat: Double = Double.NaN, val lng: Double = Double.NaN,
    val vid: String = "",              // id fixo no mapa (casa credenciada ou ponto avulso); vazio = muda a cada noite
) {
    val hasGps get() = !lat.isNaN() && !lng.isNaN()
    /** Identificação do lugar no mapa: o id fixo, ou um resumo de mão única da chave (o servidor nunca vê a chave). */
    val mapId: String get() = vid.ifEmpty { Geo.placeId(key) }
    /** Ponto avulso: a "chave" é pública (qualquer um perto entra direto, sem QR). */
    val isSpot get() = key.startsWith(SPOT_PREFIX)

    companion object {
        const val SPOT_PREFIX = "EOSPOT|"
        fun spot(id: String, name: String, lat: Double, lng: Double, day: Long) = Place(SPOT_PREFIX + id, name, emptyList(), day, lat, lng, id)
    }
    fun withZonesOrDefault(): List<String> = zones.ifEmpty { Fichas.zonasPadrao }
}

object PlaceCode {
    private const val PREFIX = "EO1:"
    private val rnd = SecureRandom()

    fun newKey(): String = ByteArray(16).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun encode(p: Place): String {
        val j = JSONObject().put("k", p.key).put("n", p.name.take(40)).put("d", p.day)
            .put("z", JSONArray(p.zones.map { it.take(24) }.take(10)))
        if (p.hasGps) { j.put("la", p.lat); j.put("lo", p.lng) }
        if (p.vid.isNotEmpty()) j.put("v", p.vid)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(j.toString().toByteArray(Charsets.UTF_8))
    }

    fun decode(text: String): Place? = try {
        val s = text.trim()
        if (!s.startsWith(PREFIX)) null else {
            val j = JSONObject(String(Base64.getUrlDecoder().decode(s.substring(PREFIX.length)), Charsets.UTF_8))
            val zs = j.optJSONArray("z")
            val zones = if (zs == null) emptyList() else (0 until zs.length()).map { zs.getString(it) }
            val key = j.optString("k")
            if (key.length < 16) null else Place(key, j.optString("n"), zones, j.optInt("d").toLong(),
                if (j.has("la")) j.optDouble("la") else Double.NaN, if (j.has("lo")) j.optDouble("lo") else Double.NaN,
                j.optString("v").takeIf { it.matches(Regex("[0-9a-f]{12}")) } ?: "")
        }
    } catch (_: Exception) { null }

    /** O QR vale na noite em que foi gerado. */
    fun validTonight(p: Place, today: Long): Boolean = p.day == today
}

/** Código de par do casal: "EOC:<id>:<membro que convida>". Quem lê vira o membro 2. */
object CoupleCode {
    fun make(id: String) = "EOC:$id"
    fun parse(s: String): String? = s.trim().takeIf { it.startsWith("EOC:") && it.length in 12..40 }?.substring(4)
    fun newId(): String = PlaceCode.newKey().take(16)
    /** O que vai na presença: muda a cada noite, para ninguém rastrear o casal de uma noite para outra. */
    fun nightly(id: String, day: Long): String {
        val d = java.security.MessageDigest.getInstance("SHA-256").digest("EOC|$id|$day".toByteArray())
        return d.take(6).joinToString("") { "%02x".format(it) }
    }
}
