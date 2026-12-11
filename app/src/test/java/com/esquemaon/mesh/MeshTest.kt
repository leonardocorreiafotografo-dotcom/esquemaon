package com.esquemaon.mesh

import com.esquemaon.core.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class Clk(var t: Long = 5_000_000L) : Clock { override fun now() = t }

/** Rede em memória: todo pacote selado por um vai (em bytes, com cifra real) para todos os outros. */
private class Net(val crypto: MeshCrypto) {
    val engines = ArrayList<Engine>()
    val sentTypes = ArrayList<Int>()
    var muted = false
    fun wireFor(self: () -> Engine) = object : Wire {
        override fun send(type: Int, json: JSONObject, blob: ByteArray, ephemeral: Boolean, group: Int) {
            if (muted) return
            val bytes = crypto.seal(type, json, blob, ephemeral = ephemeral).encode()
            sentTypes += type
            for (e in engines) if (e !== self()) {
                val m = crypto.open(Packet.decode(bytes)!!) ?: continue
                e.handle(m, group)
            }
        }
    }
    fun add(me: Me, clk: Clock): Engine {
        lateinit var e: Engine
        e = Engine(me, E2E.newKeyPair(), clk, wireFor { e })
        // todo mundo começa no mesmo ponto com GPS bom (o radar de fora só mostra quem tem posição); o teste pode mudar
        e.myPos = { HERE }; e.blur = { HERE }
        muted = true; e.presence = Presence.VISIVEL; muted = false     // entra visível, mas só anuncia quando o teste mandar
        engines += e; return e
    }
}

private val HERE = -27.5954 to -48.5480

private fun me(p: String, g: Gender, want: Set<Interest>, kind: Kind = Kind.INDIVIDUAL, cid: String = "", m: Int = 1) =
    Me(p, kind, g, AgeBand.A26_35, Intent.BEBER, "oi $p", want, ByteArray(10) { 1 }, listOf(ByteArray(20) { 2 }, ByteArray(30) { 3 }), cid, m)

class MeshTest {
    @Test fun pacoteCifradoSoAbreComAChaveDoLugar() {
        val a = MeshCrypto("lugar-A"); val b = MeshCrypto("lugar-B")
        val p = a.seal(30, JSONObject().put("x", 1))
        val back = Packet.decode(p.encode())!!
        assertEquals(1, a.open(back)!!.json.getInt("x"))
        assertNull(b.open(back))
    }

    @Test fun pacoteRepetidoSoETratadoUmaVez() {
        val c = MeshCrypto("k"); val p = c.seal(30, JSONObject())
        val s = Seen()
        assertTrue(s.first(p.idHex)); assertFalse(s.first(p.idHex))
        assertTrue(s.plausible(p))
    }

    @Test fun celulasDoGpsQuemEstaPertoOuveOCanalDoOutro() {
        val day = 20_000L
        val a = -27.5954 to -48.5480
        val ouco = Cells.around(day, a.first, a.second)
        assertEquals(4, ouco.size); assertEquals(4, ouco.toSet().size)     // 4 canais: sobra espaço para lugar e galeras
        assertEquals(Cells.mine(day, a.first, a.second), ouco[0])
        // em qualquer lugar do mapa, quem está a até 350 m (qualquer direção) fala num canal que eu ouço
        val rnd = java.util.Random(3)
        repeat(3000) {
            val me = (-33.0 + rnd.nextDouble() * 30) to (-73.0 + rnd.nextDouble() * 40)
            val ang = rnd.nextDouble() * 2 * Math.PI; val d = rnd.nextDouble() * 350.0
            val other = Geo.move(me.first, me.second, d * Math.cos(ang), d * Math.sin(ang))
            assertTrue(Cells.mine(day, other.first, other.second) in Cells.around(day, me.first, me.second))
        }
        // a 3 km: não ouço
        val longe = Geo.move(a.first, a.second, 3000.0, 0.0)
        assertFalse(Cells.mine(day, longe.first, longe.second) in ouco)
        // o canal muda a cada noite e o do lugar não revela a chave
        assertTrue(Cells.mine(day + 1, a.first, a.second) != ouco[0])
        assertEquals(16, Cells.place("chave-do-qr").length); assertFalse(Cells.place("chave-do-qr").contains("chave"))
        assertTrue(Cells.place("a") != Cells.place("b"))
    }

    @Test fun corAbreNosDoisEEsquemaFeitoEncerraParaOsDois() {
        val clk = Clk(); val net = Net(MeshCrypto("noite"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        val eventos = ArrayList<String>(); ana.onEvent = { eventos += "ana:$it" }; leo.onEvent = { eventos += "leo:$it" }
        leo.sendInterest(leo.peers["ana"]!!, 5)
        val id = ana.inbox.visible()[0].id; ana.accept(id); leo.wantToMeet(id)
        assertNotNull(ana.role); assertNotNull(leo.role)
        assertTrue(ana.sendMsg(MsgKind.ICE, "Bora dançar essa?"))
        assertTrue(leo.sendMsg(MsgKind.TEXT, "Bora!"))
        assertTrue(ana.sendMsg(MsgKind.TEXT, "Onde você está?"))
        assertTrue(ana.sendMsg(MsgKind.ASK)); assertTrue(leo.sendMsg(MsgKind.YES))
        assertEquals(Stage.POINT, ana.role!!.stage)
        ana.setColor(true)
        assertTrue(ana.role!!.colorOpen && leo.role!!.colorOpen)          // abre nos dois
        leo.setColor(false)
        assertFalse(ana.role!!.colorOpen || leo.role!!.colorOpen)         // fecha nos dois
        assertTrue(leo.finishRole())
        assertNull(ana.role); assertNull(leo.role)                        // esquema feito encerra para os dois
        assertTrue("ana:done" in eventos && "leo:done" in eventos)       // e os dois celulares são avisados para voltar invisíveis
    }

    @Test fun pontoNaoMostraFotoNemTrocaEsquema() {
        val clk = Clk(); val net = Net(MeshCrypto("noite"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        leo.presence = Presence.DISCRETO
        ana.sendPresence(); leo.sendPresence()
        val ponto = ana.peers["leo"]!!
        assertFalse(ponto.vis); assertNull(ponto.thumb); assertEquals("", ponto.nick)    // ana só vê um ponto
        assertFalse(ana.canReach(ponto)); assertFalse(ana.sendInterest(ponto, 5))
        assertNull(leo.peers["ana"]!!.thumb)                                             // quem é ponto também só vê pontos
        assertFalse(leo.canReach(leo.peers["ana"]!!)); assertFalse(leo.sendInterest(leo.peers["ana"]!!, 5))
        // virando visível, os dois passam a se ver e dá para chamar
        leo.presence = Presence.VISIVEL; ana.sendPresence(); leo.sendPresence()
        assertTrue(leo.peers["ana"]!!.vis && ana.peers["leo"]!!.vis)
        assertNotNull(leo.peers["ana"]!!.thumb)
        assertTrue(leo.sendInterest(leo.peers["ana"]!!, 10))
        assertEquals(1, ana.inbox.visible().size)
    }

    @Test fun foraDeUmLugarOsDoisSoSeVeemDentroDoMenorAlcance() {
        val clk = Clk(); val net = Net(MeshCrypto("noite"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        val real = -27.5954 to -48.5480
        leo.myPos = { real }
        ana.blur = { real.first + 0.0007 to real.second }              // ~78 m ao norte
        ana.viewR = 100; leo.viewR = 100
        ana.sendPresence(); leo.sendPresence()
        assertEquals(1, leo.grid(GridFilter()).size)                    // 78 m: dentro de 100
        leo.viewR = 50
        assertTrue(leo.grid(GridFilter()).isEmpty())                    // leo só aceita 50 m
        leo.viewR = 100; ana.viewR = 50; ana.sendPresence()
        assertTrue(leo.grid(GridFilter()).isEmpty())                    // ana só aceita 50 m: vale o menor
    }

    @Test fun alemDoRaioViraPontoEContaComoSolto() {
        val clk = Clk(); val net = Net(MeshCrypto("noite"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        val real = -27.5954 to -48.5480
        leo.myPos = { real }
        ana.blur = { real.first + 0.0015 to real.second }              // ~167 m ao norte
        ana.viewR = 100; leo.viewR = 50
        ana.sendPresence(); leo.sendPresence()
        assertTrue(leo.present().isEmpty())                              // fora do raio: não é balão
        assertEquals(1, leo.far(300.0).size)                             // mas aparece como ponto
        assertTrue(leo.far(100.0).isEmpty())                             // e não passa do limite de 300 m
        assertEquals(0, leo.looseWithin(100.0)); assertEquals(1, leo.looseWithin(200.0))
        ana.blur = { real.first + 0.0004 to real.second }              // ~44 m: entra no raio de 50 m
        ana.sendPresence()
        assertEquals(1, leo.present().size); assertTrue(leo.far(300.0).isEmpty())   // virou balão
        assertEquals(1, leo.looseWithin(100.0))
    }

    @Test fun fluxoCompletoInteresseAceiteRole() {
        val clk = Clk(); val net = Net(MeshCrypto("noite"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val bia = net.add(me("bia", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        listOf(ana, bia, leo).forEach { it.sendPresence() }
        // grade: leo vê as duas; ana não vê bia (não tem interesse em mulheres)
        assertEquals(2, leo.grid(GridFilter()).size)
        assertEquals(1, ana.grid(GridFilter()).size)
        // fotos sob demanda chegaram
        assertNotNull(leo.peers["ana"]!!.thumb)
        leo.askPhotos(leo.peers["ana"]!!, true)
        assertEquals(2, leo.peers["ana"]!!.photos.size)

        // leo manda para ana e bia
        assertTrue(leo.sendInterest(leo.peers["ana"]!!, 10))
        assertTrue(leo.sendInterest(leo.peers["bia"]!!, 5))
        assertEquals(1, ana.inbox.visible().size)
        // ana (interessada só em homem) recebe de leo: ok. Recusa não manda nada.
        val antes = net.sentTypes.size
        bia.decline(bia.inbox.visible()[0].id)
        assertEquals(antes, net.sentTypes.size)

        // ana aceita: o rolê abre direto para os dois, sem segundo toque
        val id = ana.inbox.visible()[0].id
        assertTrue(ana.accept(id))
        assertEquals(OutState.ROLE, leo.sender.get(id)!!.state)
        assertNotNull(ana.role); assertNotNull(leo.role)
        assertTrue(ana.role!!.iAccepted); assertFalse(leo.role!!.iAccepted)
        // o outro interesse (bia) foi retirado
        assertTrue(bia.inbox.visible().isEmpty())

        // ana escolhe local, tom e como se reconhecer
        ana.updateRole(zone = 2, tone = Tone.BRINCALHAO, recog = "camisa vermelha")
        assertEquals(2, leo.role!!.zone)
        assertEquals(Tone.BRINCALHAO, leo.role!!.tone)
        assertEquals("camisa vermelha", leo.role!!.peerRecog)

        // conversa guiada: ana (quem aceitou) abre com o quebra-gelo padrão
        assertFalse(ana.sendMsg(MsgKind.TEXT, "oi"))
        assertTrue(ana.sendMsg(MsgKind.ICE, "Bora dançar essa?"))
        assertEquals(Stage.REPLY, leo.role!!.stage)
        assertFalse(ana.sendMsg(MsgKind.TEXT, "e aí"))             // espera a resposta
        assertTrue(leo.sendMsg(MsgKind.TEXT, "Bora! Onde você tá?"))
        assertTrue(ana.sendMsg(MsgKind.TEXT, "perto do palco"))
        assertTrue(leo.sendMsg(MsgKind.TEXT, "já vou"))
        assertTrue(ana.sendMsg(MsgKind.ASK))
        // enviada -> recebida -> lida
        val m = ana.role!!.msgs.first()
        assertEquals(2, m.status)
        leo.markRead()
        assertEquals(3, m.status)
        assertFalse(ana.endRole())                                  // sem ponto combinado não encerra
        assertTrue(leo.sendMsg(MsgKind.YES))
        assertEquals(Stage.POINT, ana.role!!.stage)
        assertTrue(leo.sendMsg(MsgKind.TEXT, "x".repeat(140)))
        assertFalse(leo.sendMsg(MsgKind.TEXT, "x".repeat(141)))
        assertTrue(ana.endRole())
        assertNull(ana.role); assertNull(leo.role)                  // os dois voltam ao radar
    }

    @Test fun naoDeuCertoFechaParaOsDoisEAvisa() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        val ev = ArrayList<String>(); ana.onEvent = { ev += "ana:$it" }; leo.onEvent = { ev += "leo:$it" }
        leo.sendInterest(leo.peers["ana"]!!, 5)
        val id = ana.inbox.visible()[0].id; ana.accept(id); leo.wantToMeet(id)
        ana.sendMsg(MsgKind.ICE, "oi"); leo.sendMsg(MsgKind.TEXT, "oi"); ana.sendMsg(MsgKind.TEXT, "e aí"); leo.sendMsg(MsgKind.TEXT, "tudo")
        ana.sendMsg(MsgKind.ASK)
        assertTrue(leo.sendMsg(MsgKind.NO))                         // "agora não": acaba para os dois
        assertNull(ana.role); assertNull(leo.role)
        assertTrue("ana:nok" in ev && "leo:nok" in ev)
        // os dois somem da vista um do outro, mas o radar continua com os outros
        assertTrue(ana.present().none { it.pseudo == "leo" }); assertTrue(leo.present().none { it.pseudo == "ana" })
        ana.sendPresence(); leo.sendPresence()
        assertTrue(ana.present().none { it.pseudo == "leo" }); assertTrue(leo.present().none { it.pseudo == "ana" })
        val bia = net.add(me("bia", Gender.MULHER, setOf(Interest.HOMEM)), clk); bia.sendPresence(); leo.sendPresence()
        assertTrue(leo.present().any { it.pseudo == "bia" })
    }

    @Test fun desistirEmQualquerMomentoTambemEscondeOsDois() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        leo.sendInterest(leo.peers["ana"]!!, 5)
        val id = ana.inbox.visible()[0].id; ana.accept(id); leo.wantToMeet(id)
        ana.giveUp()
        assertNull(leo.role); assertNull(ana.role)
        assertTrue(leo.present().none { it.pseudo == "ana" }); assertTrue(ana.present().none { it.pseudo == "leo" })
    }

    @Test fun mensagemRepetidaOuForaDeOrdemEIgnorada() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        leo.sendInterest(leo.peers["ana"]!!, 5)
        val id = ana.inbox.visible()[0].id; ana.accept(id); leo.wantToMeet(id)
        ana.sendMsg(MsgKind.ICE, "oi")
        assertEquals(1, leo.role!!.msgs.size)
        ana.role!!.stage = Stage.ICE                                // força reenvio do ICE (fora de ordem para o leo)
        ana.sendMsg(MsgKind.ICE, "oi de novo")
        assertEquals(1, leo.role!!.msgs.size)
    }

    @Test fun fotoGrandeChegaEmPedacos() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val big = ByteArray(95_000) { (it % 251).toByte() }
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)).also { it.photos = listOf(big, ByteArray(30_000) { 7 }) }, clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        leo.askPhotos(leo.peers["ana"]!!, true)
        assertEquals(2, leo.peers["ana"]!!.photos.size)
        assertTrue(leo.peers["ana"]!!.photos[0].contentEquals(big))
        assertEquals(30_000, leo.peers["ana"]!!.photos[1].size)
    }

    @Test fun interesseForaDoInteresseDoRemetenteNaoApareceNemRespondeNada() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.MULHER)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        assertTrue(leo.sendInterest(leo.peers["ana"]!!, 5))
        assertTrue(ana.inbox.visible().isEmpty())       // ana só se interessa por mulheres: some sem aviso
    }

    @Test fun casalValeOPrimeiroQueResponder() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val c1 = net.add(me("c1", Gender.MULHER, setOf(Interest.HOMEM), Kind.CASAL, "cc", 1), clk)
        val c2 = net.add(me("c2", Gender.HOMEM, setOf(Interest.HOMEM), Kind.CASAL, "cc", 2), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.CASAIS)), clk)
        listOf(c1, c2, leo).forEach { it.sendPresence() }
        assertEquals(1, leo.grid(GridFilter()).size)    // casal aparece uma vez
        assertEquals(listOf(Couple.BOTH, Couple.SHE, Couple.HE), Couple.options(listOf(Gender.MULHER, Gender.HOMEM)))
        assertTrue(leo.sendInterest(leo.grid(GridFilter())[0], 10, mode = Couple.BOTH))
        val id = c1.inbox.visible()[0].id
        assertEquals(1, c2.inbox.visible().size)
        c2.accept(id)                                   // o par aceitou primeiro
        assertEquals(OutState.ROLE, leo.sender.get(id)!!.state)
        assertEquals("c2", leo.sender.get(id)!!.acceptedBy)
        assertTrue(c1.inbox.visible().isEmpty())        // o outro vê que o par já respondeu
        assertNotNull(c1.coupleNotice)
        assertEquals(AcceptResult.IGNORED, leo.sender.onAccept(id, 1))   // resposta repetida é ignorada
        assertNotNull(c1.role); assertNotNull(c2.role)  // um único encontro, os dois no mesmo
        assertEquals("c2", c1.role!!.acceptedBy)
        assertEquals("c2", leo.role!!.acceptedBy)
    }

    @Test fun casalDescarteDoPrimeiroTambemValeParaOPar() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val c1 = net.add(me("c1", Gender.MULHER, setOf(Interest.HOMEM), Kind.CASAL, "cc", 1), clk)
        val c2 = net.add(me("c2", Gender.HOMEM, setOf(Interest.HOMEM), Kind.CASAL, "cc", 2), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.CASAIS)), clk)
        listOf(c1, c2, leo).forEach { it.sendPresence() }
        leo.sendInterest(leo.grid(GridFilter())[0], 10)
        val id = c1.inbox.visible()[0].id
        val antes = net.sentTypes.size
        c1.decline(id)
        assertTrue(c2.inbox.visible().isEmpty())
        assertEquals(OutState.ENVIADO, leo.sender.get(id)!!.state)       // quem enviou não fica sabendo
        assertEquals(antes + 1, net.sentTypes.size)                      // só o aviso ao par, nada para quem enviou
    }

    @Test fun soComElaSoChegaParaElaEOEncontroNaoVaiParaOOutro() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ela = net.add(me("ela", Gender.MULHER, setOf(Interest.HOMEM), Kind.CASAL, "cc", 1), clk)
        val ele = net.add(me("ele", Gender.HOMEM, setOf(Interest.HOMEM), Kind.CASAL, "cc", 2), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.CASAIS)), clk)
        listOf(ela, ele, leo).forEach { it.sendPresence() }
        assertTrue(leo.sendInterest(leo.grid(GridFilter())[0], 10, mode = Couple.SHE))
        assertEquals(1, ela.inbox.visible().size)
        assertEquals(0, ele.inbox.visible().size)
        assertEquals(Couple.SHE, ela.inbox.visible()[0].mode)
        val id = ela.inbox.visible()[0].id
        ela.accept(id); leo.wantToMeet(id)
        assertNotNull(ela.role); assertNull(ele.role)
    }

    @Test fun excluirInteresseSomeDoRadarNoDia() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        assertTrue(leo.sendInterest(leo.peers["ana"]!!, 10))
        val id = ana.inbox.visible()[0].id
        assertTrue(leo.cancelInterest(id))
        assertTrue(ana.inbox.visible().isEmpty())            // o cartão some do outro lado
        assertNull(leo.sender.get(id))
        assertTrue(leo.grid(GridFilter()).isEmpty())         // ana saiu do radar de leo
        ana.sendPresence()
        assertTrue(leo.grid(GridFilter()).isEmpty())         // e não volta no mesmo dia
        assertEquals(1, leo.sender.sentTonight)              // o limite da noite não é devolvido
        assertFalse(leo.cancelInterest(id))
    }

    @Test fun naoDeuCertoEscondeOsDoisMasORadarSegueComOsOutros() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val bia = net.add(me("bia", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        listOf(ana, bia, leo).forEach { it.sendPresence() }
        leo.sendInterest(leo.peers["ana"]!!, 5)
        val id = ana.inbox.visible()[0].id; ana.accept(id)
        assertNotNull(leo.role)
        leo.giveUp()
        assertNull(ana.role); assertNull(leo.role)
        listOf(ana, bia, leo).forEach { it.sendPresence() }
        assertEquals(listOf("bia"), leo.grid(GridFilter()).map { it.pseudo })   // leo não vê ana, vê bia
        assertTrue(ana.grid(GridFilter()).isEmpty())                            // ana não vê leo
        leo.refreshPeers()
        assertTrue(leo.sendInterest(leo.peers["bia"]!!, 5))                     // novos interesses seguem funcionando
    }

    @Test fun naoDeuCertoNaoVoltaReinstalandoNemTrocandoDeNome() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.me.dv = "aparelhoana"; leo.me.dv = "aparelholeo"
        ana.sendPresence(); leo.sendPresence()
        leo.sendInterest(leo.peers["ana"]!!, 5)
        ana.accept(ana.inbox.visible()[0].id)
        leo.giveUp()
        // ana reinstala: apelido interno novo, mas o mesmo aparelho
        val ana2 = net.add(me("ana2", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        ana2.me.dv = "aparelhoana"; ana2.me.nick = "Outro nome"
        ana2.sendPresence(); leo.sendPresence()
        assertTrue(leo.grid(GridFilter()).isEmpty())
        assertTrue(leo.peers["ana2"] == null)
    }

    @Test fun noLugarPrivadoSoQuemEstaDentroMeVe() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)     // dentro, privada
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)     // dentro
        val rui = net.add(me("rui", Gender.HOMEM, setOf(Interest.MULHER)), clk)     // do lado de fora
        ana.presence = Presence.DISCRETO; leo.presence = Presence.DISCRETO         // discreto: com foto só lá dentro
        ana.enterPlace(); leo.enterPlace()
        listOf(ana, leo, rui).forEach { it.sendPresence() }
        assertEquals(listOf("ana"), leo.grid(GridFilter()).map { it.pseudo })     // leo (dentro) vê ana
        assertFalse(rui.peers["ana"]!!.vis); assertNull(rui.peers["ana"]!!.thumb)  // rui (fora) vê ana só como ponto, sem foto
        assertNotNull(ana.peers["rui"])                                           // quem está dentro vê quem está fora
        assertTrue(ana.isInside(ana.peers["leo"]!!)); assertFalse(ana.isInside(ana.peers["rui"]!!))
        assertFalse(ana.canReach(ana.peers["rui"]!!))                             // mas não chama: se revelaria
        assertTrue(leo.sendInterest(leo.peers["ana"]!!, 5))                       // entre quem está dentro, normal
        assertEquals(1, ana.inbox.visible().size)
        // rui pede as fotos de ana pelo grupo de fora: ela não responde
        rui.peers["ana"] = Peer("ana", leo.peers["ana"]!!.card, "", "", "", 1, clk.now())
        rui.askPhotos(rui.peers["ana"]!!, false)
        assertNull(rui.peers["ana"]!!.thumb)
    }

    @Test fun invisivelDentroDoLugarSomeParaTodosENaoVeFotos() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.presence = Presence.DISCRETO; leo.presence = Presence.DISCRETO
        ana.enterPlace(); leo.enterPlace()
        ana.sendPresence(); leo.sendPresence()
        assertTrue(ana.seesPhoto(ana.peers["leo"]!!) && leo.seesPhoto(leo.peers["ana"]!!))      // dentro, todos se veem
        ana.presence = Presence.INVISIVEL
        assertFalse(ana.seesPhoto(ana.peers["leo"]!!)); assertNull(ana.peers["leo"]!!.thumb)  // quem some também não vê foto de ninguém
        assertFalse(ana.sendInterest(ana.peers["leo"]!!, 5))                                   // e não chama ninguém
        clk.t += Engine.PRESENT_MS + 1; leo.sendPresence()
        assertTrue(leo.present().isEmpty())                                                   // para leo, ana sumiu
        ana.presence = Presence.DISCRETO; leo.sendPresence()
        assertTrue(leo.seesPhoto(leo.peers["ana"]!!) && ana.seesPhoto(ana.peers["leo"]!!))
    }

    @Test fun presencaDiscretaForaDoLugarEPontoEDentroEFoto() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.presence = Presence.DISCRETO
        ana.sendPresence(); leo.sendPresence()
        assertFalse(leo.peers["ana"]!!.vis); assertNull(leo.peers["ana"]!!.thumb)              // fora: ponto
        ana.enterPlace(); leo.enterPlace(); ana.sendPresence(); leo.sendPresence()
        assertTrue(leo.seesPhoto(leo.peers["ana"]!!)); assertNotNull(leo.peers["ana"]!!.thumb)  // dentro do mesmo lugar: foto
        assertFalse(ana.showOutside)                                                          // e quem está fora não vê
    }

    @Test fun noLugarAbertoQuemEstaForaTambemVe() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val rui = net.add(me("rui", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.presence = Presence.VISIVEL; ana.enterPlace()                        // visível: dentro e fora
        ana.sendPresence(); rui.sendPresence()
        val vista = rui.grid(GridFilter()).single()
        assertEquals("ana", vista.pseudo); assertTrue(vista.inside)                // aparece, marcada como "dentro"
        assertNotNull(vista.thumb)                                                // com foto
        assertTrue(ana.canReach(ana.peers["rui"]!!))
        assertTrue(rui.sendInterest(vista, 5))                                    // e dá para chamar
        assertEquals(1, ana.inbox.visible().size)
        ana.presence = Presence.DISCRETO                                          // mudou de ideia: some para quem está fora
        clk.t += Engine.PRESENT_MS + 1
        ana.sendPresence(); rui.sendPresence()
        assertFalse(rui.peers["ana"]!!.vis); assertNull(rui.peers["ana"]!!.thumb)   // virou ponto para quem está fora
        assertFalse(rui.canReach(rui.peers["ana"]!!))
    }

    @Test fun posicaoBorradaChegaAoOutroCelularEPontoAndaACadaEnvio() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        val real = -27.5954 to -48.5480
        val blur = com.esquemaon.core.Blur(java.util.Random(7))
        ana.blur = { blur.at(real.first, real.second) }
        ana.sendPresence(); leo.sendPresence()
        val p1 = leo.peers["ana"]!!; val a = p1.lat to p1.lng
        assertFalse(a.first.isNaN())
        assertTrue(com.esquemaon.core.Geo.km(real.first, real.second, a.first, a.second) * 1000 < 75)   // perto, mas nunca o ponto exato
        ana.sendPresence()
        assertTrue((leo.peers["ana"]!!.lat to leo.peers["ana"]!!.lng) != a)                          // outro ponto no envio seguinte
        // sem GPS bom, nada de posição: fora de um lugar, quem não tem posição não aparece no radar
        assertTrue(leo.peers["leo"] == null)
        val bia = net.add(me("bia", Gender.MULHER, setOf(Interest.HOMEM)), clk); bia.blur = { null }; bia.sendPresence(); leo.sendPresence()
        assertTrue(leo.peers["bia"]!!.lat.isNaN())
        assertTrue(leo.present().none { it.pseudo == "bia" })
        // dentro do mesmo lugar, posição não importa: aparece
        bia.enterPlace(); leo.enterPlace(); bia.sendPresence()
        assertTrue(leo.present().any { it.pseudo == "bia" })
    }

    @Test fun sairDoLugarEsqueceQuemSoEstavaDentro() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        val rui = net.add(me("rui", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.presence = Presence.DISCRETO; leo.presence = Presence.DISCRETO
        ana.enterPlace(); leo.enterPlace()
        listOf(ana, leo, rui).forEach { it.sendPresence() }
        assertEquals(setOf("leo", "rui"), ana.peers.keys)
        ana.leavePlace()
        assertFalse(ana.isInside(ana.peers["leo"]!!))                              // leo só estava dentro
        leo.sendPresence()                                                        // de fora, leo só aparece como ponto
        assertFalse(ana.peers["leo"]!!.vis); assertNull(ana.peers["leo"]!!.thumb)
    }

    @Test fun goDeEstranhoNaoAbreEncontro() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        leo.sendInterest(leo.peers["ana"]!!, 5)
        val id = ana.inbox.visible()[0].id
        // ana ainda não aceitou: um "go" forjado não deve abrir encontro
        leo.sender.onAccept(id, 1)
        leo.wantToMeet(id)
        assertNull(ana.role)
    }

    @Test fun esquemaDeAmigoPrecisaDaAutorizacaoDeB() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val amiga = net.add(me("amiga", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val bia = net.add(me("bia", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        listOf(amiga, bia, leo).forEach { it.sendPresence() }
        amiga.proposeIntro(amiga.peers["bia"]!!, amiga.peers["leo"]!!, 1)
        assertEquals(0, leo.inbox.visible().size)
        assertEquals(1, bia.intros.pending().size)
        assertEquals(0, bia.sender.activeCount())          // nada foi enviado ainda
        assertTrue(bia.authorizeIntro(bia.intros.pending()[0].id, 10))
        assertEquals(1, bia.sender.activeCount())          // conta nos limites de B
        val inc = leo.inbox.visible()[0]
        assertEquals("amiga", inc.viaFriend)
        assertEquals(1, inc.introFicha)
    }

    @Test fun quemEstaLongeNaoPodeChamar() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        ana.sendPresence(); leo.sendPresence()
        clk.t += 4 * 60_000L                            // ninguém se vê há 4 min
        assertFalse(leo.sendInterest(leo.peers["ana"]!!, 5))
        // e mesmo que alguém force: ana ignora quem ela não vê há mais de 3 min
        ana.peers["leo"]!!.seenAt = clk.t - 4 * 60_000L
        leo.peers["ana"]!!.seenAt = clk.t
        assertTrue(leo.sendInterest(leo.peers["ana"]!!, 5))
        assertTrue(ana.inbox.visible().isEmpty())
    }

    @Test fun radarAbertoEscutaSemAparecerELugarViraPonto() {
        val clk = Clk(); val net = Net(MeshCrypto(Mesh.radarKey(20_000)))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        val casa = net.add(me("casa", Gender.OUTRO, emptySet()), clk)
        leo.presence = Presence.INVISIVEL      // leo só escuta: ainda não escolheu aparecer
        casa.presence = Presence.INVISIVEL
        casa.hosting = Place("k".repeat(16), "Bar do Zé", listOf("Palco"), 1)
        ana.sendPresence(); leo.sendPresence(); casa.sendPresence()
        assertEquals(1, leo.present().size)                 // vê o ponto da ana
        assertEquals(0, ana.present().size)                 // ninguém viu o leo
        assertNull(leo.peers["ana"]!!.thumb)                // sem ON, sem foto
        assertEquals("Bar do Zé", leo.nearbyPlaces()[0].name)
        leo.presence = Presence.VISIVEL
        assertEquals(1, ana.present().size)
    }

    @Test fun semBolinhasFantasmas() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)).also { it.dv = "A" }, clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)).also { it.dv = "L" }, clk)
        // presença antiga do leo (outro apelido interno, mesmo aparelho) chega de volta pela malha
        val velho = net.add(me("leo-velho", Gender.HOMEM, setOf(Interest.MULHER)).also { it.dv = "L" }, clk)
        velho.sendPresence(); ana.sendPresence(); leo.sendPresence()
        assertEquals(1, leo.present().size)                  // leo não vê a si mesmo
        assertEquals(1, ana.present().size)                  // ana vê um leo só (o mais novo)
        assertEquals("leo", ana.present()[0].pseudo)
    }

    @Test fun chaveDoRadarMudaACadaNoite() {
        val hoje = MeshCrypto(Mesh.radarKey(20_001)); val ontem = MeshCrypto(Mesh.radarKey(20_000))
        val p = Packet.decode(hoje.seal(Mesh.T_PRES, JSONObject().put("x", 1)).encode())!!
        assertNotNull(hoje.open(p)); assertNull(ontem.open(p))
    }

    @Test fun apresentarAmigoDaGaleraMesmoForaDoRadar() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val amiga = net.add(me("amiga", Gender.MULHER, setOf(Interest.HOMEM)).also { it.nick = "Amiga" }, clk)
        val bia = net.add(me("bia", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        bia.presence = Presence.INVISIVEL                                           // bia não aparece no radar de ninguém
        amiga.sendPresence(); leo.sendPresence()
        assertNull(amiga.peers["bia"])
        // as duas estão na mesma galera: cada uma conhece o apelido da noite e a chave pública da outra
        amiga.setFriends(listOf(Friend("bia", pkOf(bia), "Bia", true)))
        bia.setFriends(listOf(Friend("amiga", pkOf(amiga), "Amiga", true)))
        assertTrue(amiga.proposeIntro(amiga.friends["bia"]!!, amiga.peers["leo"]!!, 0))
        assertEquals(1, bia.intros.pending().size)
        assertEquals("Amiga", bia.known("amiga")!!.nick)
        assertFalse(bia.authorizeIntro(bia.intros.pending()[0].id, 10))              // invisível, bia não chama ninguém
        bia.presence = Presence.VISIVEL; leo.sendPresence(); bia.sendPresence()
        amiga.proposeIntro(amiga.friends["bia"]!!, amiga.peers["leo"]!!, 0)
        assertTrue(bia.authorizeIntro(bia.intros.pending().last().id, 10))
        val inc = leo.inbox.visible().single()
        assertEquals("amiga", inc.viaFriend); assertEquals("Amiga", inc.viaNick)     // leo sabe quem apresentou, mesmo sem ver a amiga
    }

    @Test fun naoApresentaCasalNemASiMesmo() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)), clk)
        val c1 = net.add(me("c1", Gender.HOMEM, setOf(Interest.MULHER), Kind.CASAL, "casal1", 1), clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)), clk)
        listOf(ana, c1, leo).forEach { it.sendPresence() }
        assertFalse(ana.proposeIntro(ana.peers["c1"]!!, ana.peers["leo"]!!, 0))
        assertFalse(ana.proposeIntro(ana.peers["leo"]!!, ana.peers["leo"]!!, 0))
    }

    @Test fun esquemaFeitoGuardaQuemFoiOEncontro() {
        val clk = Clk(); val net = Net(MeshCrypto("n"))
        val ana = net.add(me("ana", Gender.MULHER, setOf(Interest.HOMEM)).also { it.nick = "Ana" }, clk)
        val leo = net.add(me("leo", Gender.HOMEM, setOf(Interest.MULHER)).also { it.nick = "Leo" }, clk)
        ana.sendPresence(); leo.sendPresence()
        leo.sendInterest(leo.peers["ana"]!!, 5)
        val id = ana.inbox.visible()[0].id; ana.accept(id); leo.wantToMeet(id)
        assertTrue(leo.finishRole())
        assertEquals("ana" to "Ana", leo.lastEnded); assertEquals("leo" to "Leo", ana.lastEnded)
    }
}

private fun pkOf(e: Engine): String = e.publicKey
