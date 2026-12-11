package com.esquemaon.mesh

import com.esquemaon.core.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class C(var t: Long = 9_000_000L) : Clock { override fun now() = t }

/** Rede em memória para galeras: sela com a chave da galera (cifra real) e só abre quem tem a mesma chave. */
private class CrewNet(val clk: C) {
    val books = ArrayList<Pair<String, CrewBook>>()
    var sent = 0
    fun add(name: String, status: CrewStatus = CrewStatus.LONGE, place: String = "", thumb: ByteArray? = null): CrewBook {
        lateinit var b: CrewBook
        b = CrewBook(clk, { crew, json ->
            sent++
            val bytes = MeshCrypto(crew.key).seal(Mesh.T_CREW, json).encode()
            for ((_, o) in books) if (o !== b) for (c in o.crews()) {
                val m = MeshCrypto(c.key).open(Packet.decode(bytes)!!) ?: continue
                o.handle(c.id, m.json)
            }
        }) { crew -> CrewSelf("mid-$name-${crew.id}", name.padEnd(8, '0').take(8), name.replaceFirstChar { it.uppercase() }, "pk-$name", thumb, status, place, true) }
        books += name to b
        return b
    }
}

class CrewTest {
    @Test fun conviteIdaEVolta() {
        val c = Crew.create("Turma do Zé", 1L)
        val back = CrewCode.decode(CrewCode.encode(c), 2L)!!
        assertEquals(c.id, back.id); assertEquals(c.key, back.key); assertEquals("Turma do Zé", back.name)
        assertEquals(16, c.topic.length); assertFalse(c.topic.contains(c.key.take(16)))     // canal não revela a chave
        assertNull(CrewCode.decode("EOG1:lixo", 1L)); assertNull(CrewCode.decode("EO1:abc", 1L))
    }

    @Test fun quemEntraVeAGaleraEQuemEstaForaNaoVeNada() {
        val clk = C(); val net = CrewNet(clk)
        val ana = net.add("ana", CrewStatus.NO_LUGAR, "Bar do Zé", ByteArray(5) { 7 })
        val leo = net.add("leo", CrewStatus.INDO, "Bar do Zé")
        val rui = net.add("rui")
        val crew = ana.create("Sexta")!!
        assertTrue(leo.join(CrewCode.decode(CrewCode.encode(crew), clk.t)!!))
        // leo entrou e se anunciou; ana respondeu na hora (com foto), sem esperar o próximo minuto
        val vistoPorLeo = leo.mates(crew.id).single()
        assertEquals("Ana", vistoPorLeo.nick); assertEquals(CrewStatus.NO_LUGAR, vistoPorLeo.status); assertEquals("Bar do Zé", vistoPorLeo.place)
        assertNotNull(vistoPorLeo.thumb)
        assertEquals("Leo", ana.mates(crew.id).single().nick)
        assertTrue(rui.crews().isEmpty())                     // rui não tem a chave: não recebe nada
        rui.create("Outra")
        ana.announce()
        assertTrue(rui.mates(rui.crews()[0].id).isEmpty())
        assertFalse(leo.join(crew))                           // entrar duas vezes não duplica
    }

    @Test fun pontoDeEncontroValeOMaisRecenteEChegaParaQuemEntraDepois() {
        val clk = C(); val net = CrewNet(clk)
        val ana = net.add("ana"); val leo = net.add("leo")
        val crew = ana.create("Sexta")!!
        leo.join(crew)
        val avisos = ArrayList<String>(); leo.onPoint = { _, p -> avisos += p.text }
        clk.t += 1000; ana.setPoint(crew.id, "Bar 2, perto do palco", "Bar do Zé")
        assertEquals("Bar 2, perto do palco", leo.state(crew.id)!!.point!!.text)
        assertEquals(listOf("Bar 2, perto do palco"), avisos)
        // um ponto mais antigo que chega atrasado não apaga o novo
        leo.handle(crew.id, JSONObject().put("k", "pt").put("t", "Velho").put("at", clk.t - 500))
        assertEquals("Bar 2, perto do palco", leo.state(crew.id)!!.point!!.text)
        // quem entra depois recebe o ponto na presença de quem já estava
        val bia = net.add("bia"); bia.join(crew)
        assertEquals("Bar 2, perto do palco", bia.state(crew.id)!!.point!!.text)
        clk.t += 1000; leo.setPoint(crew.id, "", "")                       // limpar também é "o mais recente"
        assertEquals("", ana.state(crew.id)!!.point!!.text)
    }

    @Test fun sairAvisaEEsqueceAChave() {
        val clk = C(); val net = CrewNet(clk)
        val ana = net.add("ana"); val leo = net.add("leo")
        val crew = ana.create("Sexta")!!
        leo.join(crew)
        assertEquals(1, ana.mates(crew.id).size)
        leo.leave(crew.id)
        assertTrue(ana.mates(crew.id).isEmpty()); assertTrue(leo.crews().isEmpty())
    }

    @Test fun semNoticiaFicaSemSinalEDepoisSome() {
        val clk = C(); val net = CrewNet(clk)
        val ana = net.add("ana"); val leo = net.add("leo")
        val crew = ana.create("Sexta")!!; leo.join(crew)
        val m = ana.mates(crew.id).single()
        assertTrue(ana.fresh(m))
        clk.t += Rules.CREW_STALE_MS + 1; assertFalse(ana.fresh(m))
        clk.t += Rules.CREW_FORGET_MS; ana.tick(); assertTrue(ana.mates(crew.id).isEmpty())
    }

    @Test fun limiteDeGalerasEAmigosParaApresentar() {
        val clk = C(); val net = CrewNet(clk)
        val ana = net.add("ana"); val leo = net.add("leo")
        repeat(Rules.CREW_MAX) { assertNotNull(ana.create("G$it")) }
        assertNull(ana.create("Demais"))
        val crew = ana.crews()[0]; leo.join(crew)
        val f = ana.friends().single()
        assertEquals("leo00000", f.pseudo); assertEquals("pk-leo", f.pk); assertTrue(f.single)
    }
}
