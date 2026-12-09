package com.esquemaon.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Simulador de aglomeração: vários lugares ao redor de [lat],[lng], alguns colados um no outro, públicos e privados,
 * com poucas e muitas pessoas, mais gente andando. Serve para ver o app cheio sem precisar de multidão de verdade.
 */
object Sim {
    /** Uma pessoa simulada: ancorada num ponto (metros a leste e ao norte de mim) e saltando até 20 m ao redor. */
    data class Person(val id: Int, val ax: Double, val ay: Double, val pub: Boolean, val ph: Double)

    private data class Def(val id: String, val name: String, val east: Double, val north: Double, val kind: String, val inn: Int, val go: Int, val pg: Int, val w: Double, val h: Double, val cred: Boolean, val fixed: Boolean)

    // Boate e bar colados (38 m), uma casa 100% privada do outro lado, shopping grande, mercado, praça nova e um café vazio.
    private val defs = listOf(
        Def("sim-neon", "Balada Neon", 60.0, 20.0, "v", 42, 6, 40, 40.0, 28.0, true, true),
        Def("sim-bar", "Bar do Zé", 60.0, -18.0, "v", 14, 3, 80, 26.0, 18.0, false, true),
        Def("sim-prive", "Boate Privê", 100.0, 20.0, "v", 25, 2, 0, 30.0, 22.0, true, true),
        Def("sim-shop", "Shopping Praça", -30.0, 90.0, "v", 130, 12, 90, 80.0, 50.0, true, true),
        Def("sim-mercado", "Mercado Central", -70.0, -60.0, "v", 7, 1, 100, 40.0, 30.0, false, true),
        Def("sim-praca", "Praça (lugar novo)", -25.0, 0.0, "s", 5, 0, 100, 24.0, 16.0, false, false),
        Def("sim-cafe", "Café da Esquina", 20.0, -70.0, "v", 2, 0, 100, 18.0, 14.0, false, true),
    )

    fun places(lat: Double, lng: Double): List<NearPlace> = defs.map { d ->
        val (la, lo) = Geo.move(lat, lng, d.north, d.east)
        NearPlace(d.id, d.name, la, lo, d.inn, d.go, d.kind, Geo.level(d.inn + d.go), d.fixed, d.cred, d.pg, d.w, d.h)
    }

    /** Pessoas simuladas perto de mim (visíveis para fora): as que estão nos lugares públicos e algumas soltas na rua. */
    fun people(): List<Person> {
        val out = ArrayList<Person>()
        var id = 0
        for (d in defs) {
            val n = (minOf(d.inn, 12) * d.pg / 100)
            for (i in 0 until n) {
                val a = 2 * PI * i / maxOf(n, 1) + d.east
                out += Person(id++, d.east + cos(a) * d.w * 0.3, d.north + sin(a) * d.h * 0.3, true, i * 0.9 + d.north)
            }
        }
        for (i in 0 until 6) { val a = i * 1.05; out += Person(id++, cos(a) * 45, sin(a) * 45, true, i * 1.7) }
        return out
    }

    /** Onde a pessoa está agora: o ponto ancorado mais um salto de até 20 m, que muda a cada [stepMs]. */
    fun where(p: Person, nowMs: Long, stepMs: Long = 4_000L): Pair<Double, Double> {
        val k = nowMs / stepMs
        val r = java.util.Random(p.id * 7919L + k)
        val a = r.nextDouble() * 2 * PI; val d = Math.sqrt(r.nextDouble()) * Geo.BLUR_HOP_M
        return (p.ax + cos(a) * d) to (p.ay + sin(a) * d)
    }
}
