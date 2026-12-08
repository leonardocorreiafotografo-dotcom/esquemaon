package com.esquemaon.core

import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/** Lugar visto de longe: só contagem anônima, nunca quem está lá. */
data class NearPlace(val id: String, val name: String, val lat: Double, val lng: Double, val inside: Int, val going: Int) {
    val total get() = inside + going
}

/** Posição na tela (px) de um lugar. */
data class Spot(val place: NearPlace, val x: Double, val y: Double)

/** Vários lugares próximos na tela viram um grupo. */
data class Group(val x: Double, val y: Double, val members: List<NearPlace>) {
    val inside get() = members.sumOf { it.inside }
    val going get() = members.sumOf { it.going }
    val total get() = inside + going
}

object Geo {
    const val HOT_MIN = 10            // a partir daqui o ponto é destacado como aglomeração
    const val ROUTE_MIN = 20          // a partir daqui o ponto mostra o atalho de GPS
    const val NAME_ZOOM = 16.0        // só de perto aparece o nome do lugar
    const val GOING_TTL_MIN = 60

    fun placeId(key: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("EOPID|$key".toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    /** Célula de ~110 m: o mapa nunca mostra a posição exata de ninguém. Devolve (id, lat, lng) com 3 casas. */
    fun cell(lat: Double, lng: Double): Triple<String, String, String> {
        val la = String.format(java.util.Locale.US, "%.3f", lat); val lo = String.format(java.util.Locale.US, "%.3f", lng)
        val id = java.security.MessageDigest.getInstance("SHA-256").digest("EOCELL|$la|$lo".toByteArray()).take(6).joinToString("") { "%02x".format(it) }
        return Triple(id, la, lo)
    }

    fun km(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val r = PI / 180
        val x = (bLat - aLat) * r
        val y = (bLng - aLng) * r * cos((aLat + bLat) / 2 * r)
        return sqrt(x * x + y * y) * 6371.0
    }

    /** Projeção do mapa (Web Mercator): coordenadas do mundo em pixels de 256 px por bloco no zoom dado. */
    fun worldX(lng: Double, zoom: Double) = (lng + 180.0) / 360.0 * 256.0 * 2.0.pow(zoom)
    fun worldY(lat: Double, zoom: Double): Double {
        val s = kotlin.math.sin(lat * PI / 180).coerceIn(-0.9999, 0.9999)
        return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * 256.0 * 2.0.pow(zoom)
    }
    fun lngAt(x: Double, zoom: Double) = x / (256.0 * 2.0.pow(zoom)) * 360.0 - 180.0
    fun latAt(y: Double, zoom: Double): Double {
        val n = PI - 2 * PI * y / (256.0 * 2.0.pow(zoom))
        return atan(sinh(n)) * 180 / PI
    }

    fun parse(json: String): List<NearPlace> = try {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull {
            val o = a.getJSONObject(it)
            val id = o.optString("id")
            if (id.isEmpty()) null else NearPlace(id, o.optString("n"), o.optDouble("lat"), o.optDouble("lng"), o.optInt("in"), o.optInt("go"))
        }
    } catch (_: Exception) { emptyList() }

    /** Junta os lugares que ficariam a menos de [minPx] um do outro na tela. */
    fun group(spots: List<Spot>, minPx: Double): List<Group> {
        val out = ArrayList<MutableList<Spot>>()
        for (s in spots.sortedByDescending { it.place.total }) {
            val g = out.firstOrNull { l -> val c = l[0]; sqrt((c.x - s.x).pow(2) + (c.y - s.y).pow(2)) < minPx }
            if (g != null) g += s else out += mutableListOf(s)
        }
        return out.map { l -> Group(l.sumOf { it.x } / l.size, l.sumOf { it.y } / l.size, l.map { it.place }) }
    }

    /** Posições fixas (círculo unitário) para desenhar um ponto por pessoa em volta do centro do lugar. */
    fun ring(n: Int): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        var k = 0; var layer = 1
        while (k < n) {
            val cap = if (layer == 1) 1 else 6 * (layer - 1)
            for (i in 0 until minOf(cap, n - k)) {
                if (layer == 1) out += 0.0 to 0.0
                else { val a = 2 * PI * i / cap + layer; out += (layer - 1) * cos(a) to (layer - 1) * kotlin.math.sin(a) }
            }
            k += cap; layer++
        }
        return out
    }

    /** Aglomerações perto de mim, da maior para a menor (até [max] lugares dentro de [radiusKm]). */
    fun hot(places: List<NearPlace>, lat: Double, lng: Double, radiusKm: Double = 15.0, max: Int = 4): List<NearPlace> =
        places.filter { it.total >= HOT_MIN && km(lat, lng, it.lat, it.lng) <= radiusKm }.sortedByDescending { it.total }.take(max)

    fun routeUri(lat: Double, lng: Double): String = "geo:0,0?q=${"%.6f".format(java.util.Locale.US, lat)},${"%.6f".format(java.util.Locale.US, lng)}"

    fun distLabel(km: Double): String = if (km < 1) "${(km * 10).toInt() * 100} m" else "%.1f km".format(java.util.Locale.US, km)
}
