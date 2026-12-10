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

/**
 * Lugar visto de longe: só faixas anônimas, nunca quem está lá.
 * kind: v casa · s ponto avulso · a área sem lugar definido. lvl: 0 sem número (até 3) · 1 poucas pessoas (4 a 9) · 2 com número (10+).
 * [inside] e [going] só vêm preenchidos no nível 2.
 */
data class NearPlace(
    val id: String, val name: String, val lat: Double, val lng: Double, val inside: Int, val going: Int,
    val kind: String = "v", val lvl: Int = Geo.level(inside + going), val fixed: Boolean = true, val cred: Boolean = false,
    /** Percentual (0 a 100) de quem está dentro e aparece também para fora (público); o resto é privado. */
    val pg: Int = 100,
    /** Tamanho do retângulo do lugar, em metros. */
    val w: Double = Geo.defaultW("v"), val h: Double = Geo.defaultH("v"),
    /** Giro do retângulo, em graus, anti-horário a partir do leste (0 = alinhado ao norte). */
    val a: Double = 0.0,
) {
    val total get() = inside + going
    /** O que o mapa escreve ao lado do ponto. */
    val label: String get() = when (lvl) { 2 -> "$total pessoas"; 1 -> Geo.FEW_LABEL; else -> "" }
    /** Quantos pontinhos desenhar: o número de verdade só a partir de 10; "poucas pessoas" vira um punhado fixo. */
    val dots: Int get() = when (lvl) { 2 -> total; 1 -> Geo.FEW_DOTS; else -> 0 }
    /** Quantos dos pontinhos são públicos (verdes); o resto é privado (vermelho). */
    val greenDots: Int get() = Math.round(dots * pg / 100.0).toInt().coerceIn(0, dots)
    /** Ponto avulso: entra direto, sem QR. */
    val openEntry: Boolean get() = kind == "s"
}

/** Posição na tela (px) de um lugar. */
data class Spot(val place: NearPlace, val x: Double, val y: Double)

/** Vários lugares próximos na tela viram um grupo. */
data class Group(val x: Double, val y: Double, val members: List<NearPlace>, val maxR: Double = Double.MAX_VALUE) {
    val inside get() = members.sumOf { it.inside }
    val going get() = members.sumOf { it.going }
    val total get() = inside + going
    val lvl get() = members.maxOfOrNull { it.lvl } ?: 0
    val dots get() = members.sumOf { it.dots }
    val label: String get() = when (lvl) {
        2 -> "${members.filter { it.lvl == 2 }.sumOf { it.total }}+ pessoas".let { if (members.all { it.lvl == 2 }) "$total pessoas" else it }
        1 -> Geo.FEW_LABEL
        else -> ""
    }
}

object Geo {
    const val HOT_MIN = 10            // a partir daqui o ponto é destacado como aglomeração
    const val ROUTE_MIN = 20          // a partir daqui o ponto mostra o atalho de GPS
    const val NAME_ZOOM = 16.0        // só de perto aparece o nome do lugar
    const val GOING_TTL_MIN = 60
    const val FEW_MIN = 4             // de 4 a 9: "Poucas pessoas ainda", sem número
    const val NUM_MIN = 10            // a partir de 10 aparece o número
    const val FEW_LABEL = "Poucas pessoas ainda"
    const val FEW_DOTS = 5
    const val RADIUS_M = 100.0        // raio de presença a partir do centro do lugar
    const val LEAVE_M = 150.0         // passou disso, saiu do lugar
    const val MAX_ACCURACY_M = 60f    // GPS pior que isso não conta presença
    const val CREATE_M = 50.0         // só dá para criar um lugar estando a até 50 m do ponto central dele
    const val VIEW_M = 100.0          // o Radar local mostra pessoas até 100 m de mim
    const val BLUR_HOP_M = 20.0       // cada ponto salta de um lugar a outro dentro de 20 m, ao acaso
    const val BLUR_FIXED_M = 35.0     // e ainda carrega um desvio fixo da sessão, para a média nunca revelar o ponto real
    const val PHOTO_ZOOM = 18.7       // de perto o suficiente, os pontos verdes viram fotos

    fun defaultW(kind: String) = if (kind == "s") 24.0 else 40.0
    fun defaultH(kind: String) = if (kind == "s") 16.0 else 28.0

    /** Anda [northM] metros para o norte e [eastM] para o leste. */
    fun move(lat: Double, lng: Double, northM: Double, eastM: Double): Pair<Double, Double> =
        (lat + northM / 111_320.0) to (lng + eastM / (111_320.0 * cos(lat * PI / 180)))

    /** Metros (leste, norte) de [b] em relação a [a]. */
    fun offsetM(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Pair<Double, Double> =
        ((bLng - aLng) * 111_320.0 * cos((aLat + bLat) / 2 * PI / 180)) to ((bLat - aLat) * 111_320.0)

    /** Pixels por metro na tela, no zoom [zoom] do mapa, em [lat]. */
    fun pxPerM(zoom: Double, lat: Double, density: Double): Double = density * 2.0.pow(zoom) / (156_543.03 * cos(lat * PI / 180))

    fun level(total: Int) = if (total >= NUM_MIN) 2 else if (total >= FEW_MIN) 1 else 0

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
            if (id.isEmpty()) null else {
                val inn = o.optInt("in"); val go = o.optInt("go")
                val k = o.optString("k", "v")
                NearPlace(id, o.optString("n"), o.optDouble("lat"), o.optDouble("lng"), inn, go,
                    k, if (o.has("lvl")) o.optInt("lvl") else level(inn + go), o.optBoolean("fx", true), o.optBoolean("cred", false),
                    o.optInt("pg", 100).coerceIn(0, 100), o.optDouble("w", defaultW(k)).coerceIn(8.0, 200.0), o.optDouble("h", defaultH(k)).coerceIn(8.0, 200.0), o.optDouble("a", 0.0).coerceIn(-180.0, 180.0))
            }
        }
    } catch (_: Exception) { emptyList() }

    /**
     * Junta só o que ficaria praticamente em cima (menos de [minPx]); os outros ficam separados, e cada grupo recebe
     * [Group.maxR]: metade da distância até o vizinho mais perto, para um lugar não invadir o outro.
     */
    fun group(spots: List<Spot>, minPx: Double): List<Group> {
        val out = ArrayList<MutableList<Spot>>()
        for (s in spots.sortedByDescending { it.place.dots }) {
            val g = out.firstOrNull { l -> val c = l[0]; sqrt((c.x - s.x).pow(2) + (c.y - s.y).pow(2)) < minPx }
            if (g != null) g += s else out += mutableListOf(s)
        }
        val gs = out.map { l -> Group(l.sumOf { it.x } / l.size, l.sumOf { it.y } / l.size, l.map { it.place }) }
        return gs.map { g ->
            val d = gs.filter { it !== g }.minOfOrNull { sqrt((it.x - g.x).pow(2) + (it.y - g.y).pow(2)) }
            if (d == null) g else g.copy(maxR = d / 2 - 2)
        }
    }

    /** Raio do ponto na tela: cresce com a quantidade, mas nunca passa de [Group.maxR] nem fica menor que [minR]. */
    fun radius(g: Group, step: Double, pad: Double, minR: Double): Double {
        val ring = ring(minOf(g.dots, 60))
        val want = (ring.maxOfOrNull { sqrt(it.first * it.first + it.second * it.second) } ?: 0.0) * step + pad
        return want.coerceAtMost(g.maxR).coerceAtLeast(minR)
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
        places.filter { it.lvl == 2 && it.total >= HOT_MIN && km(lat, lng, it.lat, it.lng) <= radiusKm }.sortedByDescending { it.total }.take(max)

    fun routeUri(lat: Double, lng: Double): String = "geo:0,0?q=${"%.6f".format(java.util.Locale.US, lat)},${"%.6f".format(java.util.Locale.US, lng)}"

    fun distLabel(km: Double): String = if (km < 1) "${(km * 10).toInt() * 100} m" else "%.1f km".format(java.util.Locale.US, km)
}

/**
 * Posição borrada que vai para os outros celulares: ninguém recebe o ponto exato. Cada sessão tem um desvio fixo
 * (até 35 m) e, a cada envio, um salto novo ao acaso (até 20 m), então o ponto "anda" de um lugar a outro por perto.
 */
class Blur(private val rnd: java.util.Random = java.util.Random()) {
    private val north = (rnd.nextDouble() * 2 - 1) * Geo.BLUR_FIXED_M
    private val east = (rnd.nextDouble() * 2 - 1) * Geo.BLUR_FIXED_M

    fun at(lat: Double, lng: Double): Pair<Double, Double> {
        val a = rnd.nextDouble() * 2 * PI
        val r = sqrt(rnd.nextDouble()) * Geo.BLUR_HOP_M
        return Geo.move(lat, lng, north + r * cos(a), east + r * kotlin.math.sin(a))
    }
}
