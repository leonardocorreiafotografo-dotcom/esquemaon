package com.esquemaon.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeClock(var t: Long = 1_000_000L) : Clock {
    override fun now(): Long = t
    fun min(m: Int) { t += m * 60_000L }
    fun sec(s: Int) { t += s * 1_000L }
}

private fun card(p: String, kind: Kind = Kind.INDIVIDUAL, g: Gender = Gender.MULHER, a: AgeBand = AgeBand.A26_35, i: Intent = Intent.BEBER) =
    CardInfo(p, kind, g, a, i)

class FiltersTest {
    @Test fun gentePassaUmaPelaOutraMasNaoFicaEmCimaENaoSaiDoRetangulo() {
        val cur = HashMap<String, DoubleArray>(); val tgt = HashMap<String, DoubleArray>()
        for (i in 0 until 12) tgt["p$i"] = doubleArrayOf(0.5 * (i % 3), 0.3 * (i / 3))      // todos quase no mesmo ponto, em cima de mim
        val geo = doubleArrayOf(0.0, 0.0, 30.0, 20.0, 25.0, 2.0, 2.5)                       // lugar 30x20 m girado 25°, bolinha de 2 m
        repeat(600) { stepCrowd(cur, tgt, geo, 0.016) }
        val pts = cur.values.toList()
        for (i in pts.indices) {
            assertTrue("em cima de mim", Math.hypot(pts[i][0], pts[i][1]) >= 2.3)
            for (j in i + 1 until pts.size) assertTrue("bolinhas sobrepostas", Math.hypot(pts[i][0] - pts[j][0], pts[i][1] - pts[j][1]) >= 1.7)
            val pl = NearPlace("x", "x", 0.0, 0.0, 12, 0, w = 30.0, h = 20.0, a = 25.0)
            val (le, ln0) = toLocal(pl, pts[i][0], pts[i][1])
            assertTrue("saiu do retângulo", Math.abs(le) <= 15.0 && Math.abs(ln0) <= 10.0)
        }
    }

    @Test fun giroDoLugarVaiEVolta() {
        val pl = NearPlace("x", "x", 0.0, 0.0, 0, 0, w = 40.0, h = 28.0, a = 37.0)
        val (le, ln0) = toLocal(pl, 10.0, -4.0); val (e, n) = fromLocal(pl, le, ln0)
        assertEquals(10.0, e, 1e-9); assertEquals(-4.0, n, 1e-9)
        val parsed = Geo.parse("""[{"id":"a1","n":"Bar","lat":-27.5,"lng":-48.5,"in":0,"go":0,"k":"v","w":50,"h":20,"a":-30}]""")
        assertEquals(-30.0, parsed[0].a, 1e-9); assertEquals(0.0, Geo.parse("""[{"id":"a2","lat":0,"lng":0}]""")[0].a, 1e-9)
    }

    @Test fun alcanceTemDoisNiveis() {
        assertEquals(listOf(50, 100), Reach.LEVELS)
        assertEquals(100, Reach.DEF); assertEquals(100, Reach.MAX)      // o radar do servidor vai até 100 m
    }

    @Test fun casalSoApareceParaQuemMarcouCasais() {
        val casal = card("c", kind = Kind.CASAL, g = Gender.HOMEM)
        assertFalse(Filters.matchesInterest(setOf(Interest.HOMEM, Interest.MULHER), casal))
        assertTrue(Filters.matchesInterest(setOf(Interest.CASAIS), casal))
    }

    @Test fun generoSegueOInteresse() {
        assertTrue(Filters.matchesInterest(setOf(Interest.MULHER), card("a", g = Gender.MULHER)))
        assertFalse(Filters.matchesInterest(setOf(Interest.HOMEM), card("a", g = Gender.MULHER)))
        assertTrue(Filters.matchesInterest(setOf(Interest.OUTRO), card("a", g = Gender.OUTRO)))
    }

    @Test fun filtrosDaGradeSomamSeAoInteresse() {
        val mine = setOf(Interest.MULHER)
        val c = card("a", g = Gender.MULHER, a = AgeBand.A26_35, i = Intent.DANCAR)
        assertTrue(Filters.visibleInGrid(mine, GridFilter(), c))
        assertTrue(Filters.visibleInGrid(mine, GridFilter(ages = setOf(AgeBand.A26_35), intents = setOf(Intent.DANCAR)), c))
        assertFalse(Filters.visibleInGrid(mine, GridFilter(ages = setOf(AgeBand.A18_25)), c))
        assertFalse(Filters.visibleInGrid(mine, GridFilter(intents = setOf(Intent.BEBER)), c))
    }

    @Test fun diaDaNoiteViraAsSeisHoras() {
        val tz = -3 * 3600_000L
        val dia = 20_000L * 86_400_000L
        val noite = Night.day(dia + 23 * 3600_000L - tz, tz)          // 23h
        val madrugada = Night.day(dia + 86_400_000L + 3 * 3600_000L - tz, tz) // 3h do dia seguinte
        val manha = Night.day(dia + 86_400_000L + 7 * 3600_000L - tz, tz)     // 7h do dia seguinte
        assertEquals(noite, madrugada)
        assertEquals(noite + 1, manha)
    }

    @Test fun portaoExigeFotoDoDiaEInteresse() {
        assertTrue(Gate.canEnter(5, 5, setOf(Interest.HOMEM), true))
        assertFalse(Gate.canEnter(4, 5, setOf(Interest.HOMEM), true))
        assertFalse(Gate.canEnter(5, 5, emptySet(), true))
        assertFalse(Gate.canEnter(5, 5, setOf(Interest.HOMEM), false))
    }
}

class SenderBookTest {
    @Test fun excluirPendenteLiberaVagaMasNaoDevolveLimiteDaNoite() {
        val s = SenderBook(FakeClock())
        s.send("a1", "p1", 5)
        assertNotNull(s.cancel("a1"))
        assertEquals(0, s.activeCount())
        assertEquals(1, s.sentTonight)
        assertNull(s.cancel("a1"))
    }

    @Test fun limiteDeTresAtivos() {
        val c = FakeClock(); val s = SenderBook(c)
        assertNotNull(s.send("a1", "p1", 5))
        assertNotNull(s.send("a2", "p2", 5))
        assertNotNull(s.send("a3", "p3", 5))
        assertNull(s.send("a4", "p4", 5))
        assertEquals(3, s.activeCount())
    }

    @Test fun expirarLiberaVaga() {
        val c = FakeClock(); val s = SenderBook(c)
        s.send("a1", "p1", 5); s.send("a2", "p2", 10); s.send("a3", "p3", 15)
        c.min(5)
        val dead = s.tick()
        assertEquals(1, dead.size)
        assertEquals("a1", dead[0].id)
        assertNotNull(s.send("a4", "p4", 5))
    }

    @Test fun tempoDeEsperaSoAceitaCincoDezQuinze() {
        val s = SenderBook(FakeClock())
        assertNull(s.send("a1", "p1", 7))
        assertNotNull(s.send("a1", "p1", 10))
    }

    @Test fun naoEnviaDoisParaAMesmaPessoa() {
        val s = SenderBook(FakeClock())
        assertNotNull(s.send("a1", "p1", 5))
        assertNull(s.send("a2", "p1", 5))
    }

    @Test fun tetoPorNoite() {
        val c = FakeClock(); val s = SenderBook(c)
        for (i in 0 until Rules.MAX_PER_NIGHT) {
            assertNotNull(s.send("id$i", "p$i", 5))
            c.min(5); s.tick()
        }
        assertFalse(s.canSend())
        assertNull(s.send("extra", "pz", 5))
    }

    @Test fun aceiteDentroDoPrazoAbreAVezDeTocar() {
        val c = FakeClock(); val s = SenderBook(c)
        s.send("a1", "p1", 5)
        c.min(2)
        assertEquals(AcceptResult.COMPLETE, s.onAccept("a1", 1))
        assertEquals(OutState.ACEITO, s.get("a1")!!.state)
    }

    @Test fun aceiteDepoisDoPrazoEIgnorado() {
        val c = FakeClock(); val s = SenderBook(c)
        s.send("a1", "p1", 5)
        c.min(6)
        assertEquals(AcceptResult.IGNORED, s.onAccept("a1", 1))
        assertEquals(OutState.EXPIRADO, s.get("a1")!!.state)
    }

    @Test fun casalPrecisaDosDoisAceites() {
        val c = FakeClock(); val s = SenderBook(c)
        s.send("a1", "p1", 10, required = 2)
        assertEquals(AcceptResult.WAITING_PARTNER, s.onAccept("a1", 1))
        assertEquals(OutState.ENVIADO, s.get("a1")!!.state)
        assertEquals(AcceptResult.WAITING_PARTNER, s.onAccept("a1", 1)) // o mesmo membro de novo não conta
        assertEquals(AcceptResult.COMPLETE, s.onAccept("a1", 2))
    }

    @Test fun naoTocarEmCincoMinutosExpira() {
        val c = FakeClock(); val s = SenderBook(c)
        s.send("a1", "p1", 15)
        s.onAccept("a1", 1)
        c.min(6)
        assertEquals(1, s.tick().size)
        assertNull(s.enterRole("a1"))
    }

    @Test fun entrarNoRoleRetiraOsOutrosEBloqueiaNovosEnvios() {
        val c = FakeClock(); val s = SenderBook(c)
        s.send("a1", "p1", 15); s.send("a2", "p2", 15); s.send("a3", "p3", 15)
        s.onAccept("a2", 1)
        val retirados = s.enterRole("a2")!!
        assertEquals(setOf("a1", "a3"), retirados.map { it.id }.toSet())
        assertFalse(s.canSend())
        s.endRole()
        s.prune()
        assertTrue(s.canSend())
    }

    @Test fun mudarOTempoSoEnquantoPendente() {
        val c = FakeClock(); val s = SenderBook(c)
        s.send("a1", "p1", 5)
        assertTrue(s.changeWait("a1", 15))
        assertFalse(s.changeWait("a1", 9))
        c.min(6)
        assertTrue(s.tick().isEmpty())     // continua válido por causa dos 15 min
    }
}

class InboxTest {
    private fun inc(id: String, from: String, c: FakeClock, waitMin: Int = 5) = Incoming(id, from, c.t, waitMin * 60_000L, 1)

    @Test fun recusarSoApagaOCartao() {
        val c = FakeClock(); val ib = Inbox(c)
        assertTrue(ib.onInterest(inc("i1", "p1", c), setOf(Interest.MULHER), card("p1")))
        assertEquals(1, ib.visible().size)
        ib.decline("i1")
        assertTrue(ib.visible().isEmpty())
    }

    @Test fun cartaoExpiraDezSegundosAntesDoRemetente() {
        val c = FakeClock(); val ib = Inbox(c)
        ib.onInterest(inc("i1", "p1", c, 5), setOf(Interest.MULHER), card("p1"))
        c.sec(289)
        assertEquals(1, ib.visible().size)
        c.sec(2)
        assertTrue(ib.visible().isEmpty())
    }

    @Test fun foraDoMeuInteresseDescartaEmSilencio() {
        val c = FakeClock(); val ib = Inbox(c)
        assertFalse(ib.onInterest(inc("i1", "p1", c), setOf(Interest.HOMEM), card("p1", g = Gender.MULHER)))
        assertTrue(ib.visible().isEmpty())
    }

    @Test fun repetidoEBloqueadoNaoEntram() {
        val c = FakeClock(); val ib = Inbox(c)
        val mine = setOf(Interest.MULHER)
        assertTrue(ib.onInterest(inc("i1", "p1", c), mine, card("p1")))
        assertFalse(ib.onInterest(inc("i1", "p1", c), mine, card("p1")))
        ib.block("p1")
        assertTrue(ib.visible().isEmpty())
        assertFalse(ib.onInterest(inc("i2", "p1", c), mine, card("p1")))
    }

    @Test fun aceitarLimpaAsOutrasEBarraNovas() {
        val c = FakeClock(); val ib = Inbox(c)
        val mine = setOf(Interest.MULHER)
        ib.onInterest(inc("i1", "p1", c), mine, card("p1"))
        ib.onInterest(inc("i2", "p2", c), mine, card("p2"))
        assertNotNull(ib.accept("i2"))
        assertTrue(ib.visible().isEmpty())
        assertFalse(ib.onInterest(inc("i3", "p3", c), mine, card("p3")))
        ib.endRole()
        assertTrue(ib.onInterest(inc("i4", "p4", c), mine, card("p4")))
    }

    @Test fun naoAceitaCartaoVencido() {
        val c = FakeClock(); val ib = Inbox(c)
        ib.onInterest(inc("i1", "p1", c), setOf(Interest.MULHER), card("p1"))
        c.min(5)
        assertNull(ib.accept("i1"))
    }

    @Test fun retiradaDoRemetenteApagaOCartao() {
        val c = FakeClock(); val ib = Inbox(c)
        ib.onInterest(inc("i1", "p1", c), setOf(Interest.MULHER), card("p1"))
        ib.withdraw("i1")
        assertTrue(ib.visible().isEmpty())
    }
}

class RoleAndIntroTest {
    @Test fun chatSegueAsEtapasEOLimiteDe140() {
        val a = RoleSession("r", "p", 0L, true)       // quem aceitou
        val s = RoleSession("r", "q", 0L, false)      // quem enviou o interesse
        assertTrue(a.canSend(MsgKind.ICE)); assertFalse(s.canSend(MsgKind.ICE))
        assertFalse(a.canSend(MsgKind.TEXT, "oi"))     // antes do quebra-gelo ninguém escreve
        a.record(ChatMsg("1", true, MsgKind.ICE, "Oi!", 1)); s.record(ChatMsg("1", false, MsgKind.ICE, "Oi!", 1))
        assertEquals(Stage.REPLY, a.stage)
        assertFalse(a.canSend(MsgKind.TEXT, "oi"))     // quem aceitou espera a resposta
        assertFalse(s.canSend(MsgKind.TEXT, "x".repeat(141)))
        assertFalse(s.canSend(MsgKind.TEXT, "   "))
        assertTrue(s.canSend(MsgKind.TEXT, "x".repeat(140)))
        a.record(ChatMsg("2", false, MsgKind.TEXT, "oi", 2)); s.record(ChatMsg("2", true, MsgKind.TEXT, "oi", 2))
        assertEquals(Stage.TALK, a.stage)
        assertFalse(a.canSend(MsgKind.ASK))            // precisa escrever também
        a.record(ChatMsg("3", true, MsgKind.TEXT, "tudo bem?", 3)); s.record(ChatMsg("3", false, MsgKind.TEXT, "tudo bem?", 3))
        assertTrue(a.canSend(MsgKind.ASK)); assertFalse(s.canSend(MsgKind.ASK))
        assertFalse(a.canEnd())
        a.record(ChatMsg("4", true, MsgKind.ASK, "", 4)); s.record(ChatMsg("4", false, MsgKind.ASK, "", 4))
        assertTrue(s.canSend(MsgKind.YES)); assertFalse(a.canSend(MsgKind.YES))
        a.record(ChatMsg("5", false, MsgKind.YES, "", 5)); assertEquals(Stage.POINT, a.stage)
        assertTrue(a.canEnd())
        val n = RoleSession("r", "p", 0L, true); n.stage = Stage.ASKED
        n.record(ChatMsg("6", false, MsgKind.NO, "", 6)); assertEquals(Stage.DEAD, n.stage)
    }

    @Test fun apresentacaoPrecisaDaAutorizacaoEExpira() {
        val c = FakeClock(); val b = IntroBook(c)
        assertTrue(b.add(Intro("x1", "amigoA", "alvo", 0, c.t)))
        assertFalse(b.add(Intro("x1", "amigoA", "alvo", 0, c.t)))
        assertNotNull(b.authorize("x1"))
        assertNull(b.authorize("x1"))            // já usado
        b.add(Intro("x2", "amigoA", "alvo", 1, c.t))
        c.min(6)
        assertNull(b.authorize("x2"))            // venceu
    }

    @Test fun fichasExistemParaTodaIntencaoESemTextoFora() {
        for (i in Intent.entries) assertTrue(Fichas.quebraGelo(i).size >= 3)
        for (t in Tone.entries) assertTrue(Fichas.tom(t).isNotEmpty())
        assertTrue(Fichas.EXPIRADO.startsWith("Sem resposta é normal"))
    }
}

class PlaceTest {
    @Test fun qrDoLugarVaiEVolta() {
        val p = Place(PlaceCode.newKey(), "Bar do Zé", listOf("Palco", "Bar 1", "Banheiro"), 20_000L)
        val q = PlaceCode.decode(PlaceCode.encode(p))!!
        assertEquals(p, q)
        assertTrue(PlaceCode.validTonight(q, 20_000L))
        assertFalse(PlaceCode.validTonight(q, 20_001L))
    }

    @Test fun lixoNaoViraLugar() {
        assertNull(PlaceCode.decode("oi"))
        assertNull(PlaceCode.decode("EO1:@@@@"))
    }

    @Test fun codigoDeCasal() {
        val id = CoupleCode.newId()
        assertEquals(id, CoupleCode.parse(CoupleCode.make(id)))
        assertNull(CoupleCode.parse("EOC:x"))
        assertFalse(CoupleCode.nightly(id, 1) == CoupleCode.nightly(id, 2))
        assertEquals(CoupleCode.nightly(id, 1), CoupleCode.nightly(id, 1))
    }

    @Test fun lugarSemZonasUsaPadrao() {
        assertEquals(Fichas.zonasPadrao, Place("k".repeat(16), "x", emptyList(), 1).withZonesOrDefault())
    }
}

class CoupleModeTest {
    @Test fun opcoesDependemDosGeneros() {
        assertEquals(listOf(0, 1, 2), Couple.options(listOf(Gender.MULHER, Gender.HOMEM)))
        assertEquals(listOf(0), Couple.options(listOf(Gender.MULHER, Gender.MULHER)))
        assertEquals(listOf(0, 2), Couple.options(listOf(Gender.OUTRO, Gender.HOMEM)))
    }
    @Test fun escolheOMembroCerto() {
        val g = listOf(Gender.HOMEM, Gender.MULHER)
        assertEquals(listOf(1), Couple.pick(g, Couple.SHE))
        assertEquals(listOf(0), Couple.pick(g, Couple.HE))
        assertEquals(listOf(0, 1), Couple.pick(g, Couple.BOTH))
    }
}

class GeoTest {
    @Test fun distanciaEProjecaoFecham() {
        val d = Geo.km(-27.5954, -48.5480, -27.6000, -48.5400)
        assertTrue(d in 0.8..1.1)
        val x = Geo.worldX(-48.5, 15.0); val y = Geo.worldY(-27.6, 15.0)
        assertTrue(Math.abs(Geo.lngAt(x, 15.0) + 48.5) < 1e-6)
        assertTrue(Math.abs(Geo.latAt(y, 15.0) + 27.6) < 1e-6)
    }

    @Test fun lerListaDoServidorEAgrupaPontosProximos() {
        val l = Geo.parse("""[{"id":"a1","n":"Bar","lat":-27.6,"lng":-48.5,"in":12,"go":9},{"id":"b2","n":"Pub","lat":-27.6001,"lng":-48.5,"in":1,"go":0}]""")
        assertEquals(2, l.size); assertEquals(21, l[0].total)
        assertTrue(l[0].total >= Geo.ROUTE_MIN)
        val spots = listOf(Spot(l[0], 100.0, 100.0), Spot(l[1], 110.0, 105.0))
        assertEquals(1, Geo.group(spots, 40.0).size)
        assertEquals(2, Geo.group(spots, 5.0).size)
        assertEquals(22, Geo.group(spots, 40.0)[0].total)
        assertTrue(Geo.parse("lixo").isEmpty())
    }

    @Test fun cadaPessoaGanhaUmPontoEORotaSaiComoGeo() {
        assertEquals(25, Geo.ring(25).size); assertEquals(0, Geo.ring(0).size)
        assertEquals("geo:0,0?q=-27.600000,-48.500000", Geo.routeUri(-27.6, -48.5))
    }

    @Test fun qrDoLugarLevaOGps() {
        val p = Place("k".repeat(32), "Bar", emptyList(), 5L, -27.6, -48.5)
        val q = PlaceCode.decode(PlaceCode.encode(p))!!
        assertTrue(q.hasGps); assertEquals(-27.6, q.lat, 1e-9)
        assertEquals(p.mapId, q.mapId); assertEquals(12, q.mapId.length)
        assertFalse(PlaceCode.decode(PlaceCode.encode(Place("k".repeat(32), "Bar", emptyList(), 5L)))!!.hasGps)
    }
}

class FaixasTest {
    @Test fun faixasDeContagemSemNumeroAteDez() {
        val l = Geo.parse("""[{"id":"a1","n":"Bar","lat":-27.6,"lng":-48.5,"lvl":1,"k":"v","fx":true},
            {"id":"b2","n":"Praça","lat":-27.61,"lng":-48.5,"lvl":0,"k":"s","fx":false},
            {"id":"c3","n":"Clube","lat":-27.62,"lng":-48.5,"lvl":2,"in":14,"go":3,"k":"v","cred":true}]""")
        assertEquals("Poucas pessoas ainda", l[0].label); assertEquals(0, l[0].total); assertEquals(Geo.FEW_DOTS, l[0].dots)
        assertEquals("", l[1].label); assertEquals(0, l[1].dots); assertTrue(l[1].openEntry); assertFalse(l[1].fixed)
        assertEquals("17 pessoas", l[2].label); assertTrue(l[2].cred); assertFalse(l[0].openEntry)
        assertEquals(0, Geo.level(3)); assertEquals(1, Geo.level(4)); assertEquals(1, Geo.level(9)); assertEquals(2, Geo.level(10))
    }

    @Test fun lugaresVizinhosFicamMenoresParaNaoSeInvadirem() {
        val a = NearPlace("a", "A", 0.0, 0.0, 40, 0); val b = NearPlace("b", "B", 0.0, 0.0, 40, 0)
        val far = Geo.group(listOf(Spot(a, 0.0, 0.0), Spot(b, 400.0, 0.0)), 14.0)
        val close = Geo.group(listOf(Spot(a, 0.0, 0.0), Spot(b, 40.0, 0.0)), 14.0)
        assertEquals(2, close.size)                                      // perto, mas não em cima: ficam separados
        val rFar = Geo.radius(far[0], 7.0, 10.0, 8.0); val rClose = Geo.radius(close[0], 7.0, 10.0, 8.0)
        assertTrue(rClose < rFar)
        assertTrue(rClose * 2 <= 40.0)                                    // os dois círculos não se sobrepõem
    }

    @Test fun pontoAvulsoTemIdFixoEEntradaSemQr() {
        val p = Place.spot("0123456789ab", "Praça", -27.6, -48.5, 7L)
        assertTrue(p.isSpot); assertEquals("0123456789ab", p.mapId)
        val q = PlaceCode.decode(PlaceCode.encode(Place("k".repeat(32), "Casa", emptyList(), 7L, -27.6, -48.5, vid = "a1b2c3d4e5f6")))!!
        assertEquals("a1b2c3d4e5f6", q.mapId)                            // casa credenciada: mesmo id toda noite
    }
}

class HotTest {
    @Test fun aglomeracoesPertoDeMimEmOrdem() {
        val l = listOf(
            NearPlace("a", "A", -27.60, -48.55, 4, 3), NearPlace("b", "B", -27.61, -48.55, 20, 5),
            NearPlace("c", "C", -27.62, -48.55, 9, 3), NearPlace("d", "D", -10.0, -40.0, 50, 0),
        )
        val h = Geo.hot(l, -27.6, -48.55)
        assertEquals(listOf("b", "c"), h.map { it.id })     // A tem 7, D está longe
    }
}

class CellTest {
    @Test fun celulaBateComOServidor() {
        val c = Geo.cell(-27.5003, -48.4001)
        assertEquals("-27.500", c.second); assertEquals("-48.400", c.third)
        assertEquals("dbdc7ed5cee6", c.first)               // mesmo valor calculado pelo servidor (Node)
        assertEquals(c.first, Geo.cell(-27.5004, -48.3996).first)
    }
}

class RadarLocalTest {
    private val la = -27.5954; private val lo = -48.5480

    @Test fun posicaoBorradaNuncaEPrecisaEAnda() {
        val b = Blur(java.util.Random(42))
        val pts = (1..200).map { b.at(la, lo) }
        val dists = pts.map { Geo.km(la, lo, it.first, it.second) * 1000 }
        assertTrue("passou do limite: ${dists.max()}", dists.all { it <= Geo.BLUR_FIXED_M * Math.sqrt(2.0) + Geo.BLUR_HOP_M + 1 })
        // sempre tem desvio: a média de muitos envios também não cai no ponto real (desvio fixo da sessão)
        val mLa = pts.sumOf { it.first } / pts.size; val mLo = pts.sumOf { it.second } / pts.size
        assertTrue(Geo.km(la, lo, mLa, mLo) * 1000 > 1.0)
        // de um envio ao outro o ponto salta, mas no máximo 2 x 20 m
        val hops = pts.zipWithNext().map { (a, c) -> Geo.km(a.first, a.second, c.first, c.second) * 1000 }
        assertTrue(hops.max() <= 2 * Geo.BLUR_HOP_M + 1); assertTrue(hops.count { it > 1.0 } > 150)
    }

    @Test fun metrosEPixelsBatem() {
        val (n, e) = (20.0 to 30.0)
        val (a, b) = Geo.move(la, lo, n, e)
        assertEquals(n, Geo.offsetM(la, lo, a, b).second, 0.01); assertEquals(e, Geo.offsetM(la, lo, a, b).first, 0.01)
        assertEquals(Math.hypot(n, e), Geo.km(la, lo, a, b) * 1000, 0.5)
        // 100 m cabem na tela no zoom do radar (celular de ~1000 px de largura)
        assertTrue(Geo.VIEW_M * Geo.pxPerM(18.3, la, 2.6) < 1000)
        assertTrue(Geo.pxPerM(19.0, la, 2.6) > Geo.pxPerM(18.0, la, 2.6))
    }

    @Test fun lugarTemRetanguloEBolinhasVerdesEVermelhas() {
        val l = Geo.parse("""[{"id":"x1","n":"Balada","lat":-27.6,"lng":-48.5,"lvl":2,"in":20,"go":0,"k":"v","pg":30,"w":50,"h":30},
            {"id":"y2","n":"Praça","lat":-27.61,"lng":-48.5,"lvl":1,"k":"s","pg":100}]""")
        assertEquals(50.0, l[0].w, 0.01); assertEquals(30.0, l[0].h, 0.01)
        assertEquals(20, l[0].dots); assertEquals(6, l[0].greenDots)                          // 30% públicos
        assertEquals(Geo.FEW_DOTS, l[1].greenDots); assertEquals(Geo.defaultW("s"), l[1].w, 0.01)   // faltou tamanho: padrão do ponto avulso
    }

    @Test fun simuladorTemVizinhosColadosPublicosEPrivados() {
        val ps = Sim.places(la, lo)
        assertTrue(ps.size >= 6); assertEquals(ps.size, ps.map { it.id }.toSet().size)
        assertTrue(ps.any { it.pg == 0 && it.lvl == 2 })                                       // casa 100% privada: só bolinhas vermelhas
        assertTrue(ps.any { it.pg == 100 && it.lvl >= 1 }); assertTrue(ps.any { it.pg in 1..99 })
        assertTrue(ps.any { it.lvl == 0 } && ps.any { it.lvl == 1 } && ps.any { it.lvl == 2 })
        assertTrue(ps.any { it.kind == "s" && !it.fixed })
        // lugares colados: dois a menos de 45 m, e o retângulo encolhe para não invadir o vizinho
        val close = ps.flatMap { a -> ps.filter { it !== a }.map { a to it } }.filter { (a, b) -> Geo.km(a.lat, a.lng, b.lat, b.lng) * 1000 < 45 }
        assertTrue(close.isNotEmpty())
        val spots = ps.map { Spot(it, (it.lng - lo) * 111_320 * 3.0, -(it.lat - la) * 111_320 * 3.0) }       // 3 px por metro
        val g = Geo.group(spots, 1.0)
        val byId = g.associateBy { it.members[0].id }
        for ((a, _) in close) assertTrue(byId[a.id]!!.maxR < 3.0 * 25)
    }

    @Test fun simuladorGenteAndaAte20mEFicaPerto() {
        val ppl = Sim.people()
        assertTrue(ppl.size >= 10)
        for (p in ppl) {
            for (t in listOf(0L, 4_000L, 8_000L, 120_000L)) {
                val (e, n) = Sim.where(p, t)
                assertTrue(Math.hypot(e - p.ax, n - p.ay) <= Geo.BLUR_HOP_M + 0.01)
            }
        }
        assertTrue(ppl.all { it.pub })
        assertTrue(Sim.where(ppl[0], 0L) != Sim.where(ppl[0], 4_000L))                         // muda de ponto a cada 4 s
    }

    @Test fun nascimentoValidaDataEMaioridade() {
        assertEquals(18, Birth.age("10/06/2008", 2026, 6, 10))
        assertEquals(17, Birth.age("11/06/2008", 2026, 6, 10))
        assertNull(Birth.age("31/02/2000", 2026, 6, 10))
        assertEquals(26, Birth.age("10/6/2000", 2026, 6, 10))
        assertNull(Birth.age("10/06/2030", 2026, 6, 10))
        assertNull(Birth.age("abc", 2026, 6, 10))
        assertEquals(26, Birth.age("29/02/2000", 2026, 6, 10))
    }

    @Test fun corDoEncontroIgualParaAsDuasPessoas() {
        assertEquals(MeetColor.index("aaaa1111", "bbbb2222", 10), MeetColor.index("bbbb2222", "aaaa1111", 10))
        assertTrue(MeetColor.index("aaaa1111", "bbbb2222", 10) in MeetColor.names.indices)
        assertEquals(MeetColor.names.size, MeetColor.argb.size)
        // nenhuma cor do encontro pode ser igual às cores do app (verde, vermelho, roxo, âmbar, azul)
        val app = setOf(0xFF2ECC71, 0xFF00E676, 0xFFE53935, 0xFF7C4DFF, 0xFFFFB300, 0xFF2979FF)
        assertTrue(MeetColor.argb.none { it in app })
    }

    @Test fun intencaoCurtirTemFichaECodeNovo() {
        assertEquals(Intent.CURTIR, Intent.of(5))
        assertTrue(Fichas.quebraGelo(Intent.CURTIR).isNotEmpty())
        assertEquals(Intent.CONVERSAR, Intent.of(99))
    }
}
