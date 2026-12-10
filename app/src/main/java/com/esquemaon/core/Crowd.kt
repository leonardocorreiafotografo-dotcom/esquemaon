package com.esquemaon.core

/** Metros (leste, norte) → sistema do retângulo do lugar (girado [NearPlace.a] graus anti-horário), e de volta. */
fun toLocal(pl: NearPlace, de: Double, dn: Double): Pair<Double, Double> {
    val r = Math.toRadians(pl.a); val c = kotlin.math.cos(r); val s = kotlin.math.sin(r)
    return (de * c + dn * s) to (-de * s + dn * c)
}
fun fromLocal(pl: NearPlace, le: Double, ln0: Double): Pair<Double, Double> {
    val r = Math.toRadians(pl.a); val c = kotlin.math.cos(r); val s = kotlin.math.sin(r)
    return (le * c - ln0 * s) to (le * s + ln0 * c)
}


/**
 * Um passo da simulação de quem está dentro do lugar: cada pessoa vai (devagar) para o seu ponto aproximado, mas as pessoas
 * se afastam quando chegam perto demais (passam umas pelas outras sem ficar em cima) e ninguém sai do retângulo.
 * Tudo em metros, a partir do centro do lugar ([geo]: leste, norte, largura, altura, giro, diâmetro, distância até mim).
 */
fun stepCrowd(cur: HashMap<String, DoubleArray>, tgt: Map<String, DoubleArray>, geo: DoubleArray, dt: Double) {
    cur.keys.retainAll(tgt.keys)
    val pe = geo[0]; val pn = geo[1]; val dia = geo[5]; val meR = geo[6]
    val k = (dt * 1.4).coerceAtMost(1.0)
    for ((id, t) in tgt) { val c = cur.getOrPut(id) { doubleArrayOf(t[0], t[1]) }; c[0] += (t[0] - c[0]) * k; c[1] += (t[1] - c[1]) * k }
    val list = cur.values.toList()
    repeat(3) {
        for (i in list.indices) {
            val ci = list[i]
            var dx = ci[0] - pe; var dy = ci[1] - pn; var dd = kotlin.math.hypot(dx, dy)
            if (dd < meR) { if (dd < 1e-6) { dx = 1.0; dy = 0.0; dd = 1.0 }; val push = meR - dd; ci[0] += dx / dd * push; ci[1] += dy / dd * push }
            for (j in i + 1 until list.size) {
                val cj = list[j]
                dx = cj[0] - ci[0]; dy = cj[1] - ci[1]; dd = kotlin.math.hypot(dx, dy)
                if (dd < dia) {
                    if (dd < 1e-6) { dx = 1.0; dy = 0.0; dd = 1.0 }
                    val push = (dia - dd) / 2
                    ci[0] -= dx / dd * push; ci[1] -= dy / dd * push; cj[0] += dx / dd * push; cj[1] += dy / dd * push
                }
            }
        }
    }
    // ninguém sai do retângulo (que pode estar girado)
    val r = Math.toRadians(geo[4]); val cs = kotlin.math.cos(r); val sn = kotlin.math.sin(r)
    val hw = maxOf(0.5, geo[2] / 2 - dia / 2); val hh = maxOf(0.5, geo[3] / 2 - dia / 2)
    for (c in list) {
        val de = c[0] - pe; val dn = c[1] - pn
        val le = (de * cs + dn * sn).coerceIn(-hw, hw); val ln0 = (-de * sn + dn * cs).coerceIn(-hh, hh)
        c[0] = pe + le * cs - ln0 * sn; c[1] = pn + le * sn + ln0 * cs
    }
}
