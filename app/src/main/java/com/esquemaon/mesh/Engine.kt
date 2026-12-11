package com.esquemaon.mesh

import com.esquemaon.core.*
import org.json.JSONObject
import java.security.KeyPair
import java.security.SecureRandom

/** Saída para a rede (o Hub real sela e manda pela internet; nos testes é um fio em memória). */
interface Wire { fun send(type: Int, json: JSONObject, blob: ByteArray = ByteArray(0), ephemeral: Boolean = false, group: Int = Mesh.G_OUT) }

/** Os dados desta noite deste aparelho. */
class Me(
    val pseudo: String,
    var kind: Kind,
    var gender: Gender,
    var age: AgeBand,
    var intent: Intent,
    var phrase: String,
    var interests: Set<Interest>,
    var thumb: ByteArray,
    var photos: List<ByteArray>,
    var coupleId: String = "",        // vazio = individual
    var member: Int = 1,              // 1 ou 2 dentro do casal
    var clothing: String = "",        // só revelado depois do aceite
    var nick: String = "",
    var dv: String = "",            // marca do aparelho nesta noite: evita bolinhas repetidas/fantasmas
)

/** Alguém da galera, para o Engine poder falar em particular com ele (apresentação). */
data class Friend(val pseudo: String, val pk: String, val nick: String, val single: Boolean)

class Peer(val pseudo: String, var card: CardInfo, var phrase: String, var pk: String, var coupleId: String, var member: Int, var seenAt: Long) {
    var thumb: ByteArray? = null
    var photos: MutableList<ByteArray> = ArrayList()
    var nick: String = ""
    var dv: String = ""
    val parts = HashMap<Int, Array<ByteArray?>>()   // fotos grandes chegam em pedaços
    var photosAsked = 0L
    var thumbAsked = 0L
    var outAt = 0L                 // última vez visto pelo grupo de fora
    var inAt = 0L                  // última vez visto pelo grupo de dentro do lugar
    var inside = false             // avisou que está dentro de um lugar (e liberou ser visto de fora)
    var visIn = false              // aparece com foto para quem está dentro do mesmo lugar (mensagem do grupo de dentro)
    var visOut = true              // aparece com foto para quem está fora (grupo de fora); falso = ponto sem foto
    val vis: Boolean get() = visOut
    var viewR = Reach.MAX          // alcance de visão que a pessoa escolheu (50, 100 ou 200 m)
    var lat = Double.NaN           // posição BORRADA que a pessoa mandou (nunca o ponto exato); NaN = não mandou
    var lng = Double.NaN
}

/**
 * Regras do app em cima da rede, sem Android. Presença, fotos sob demanda, interesses, aceite, rolê e esquema de amigo.
 * Tudo o que é privado vai dentro de envelope de ponta a ponta (só o destinatário abre).
 */
class Engine(
    val me: Me,
    private val keys: KeyPair,
    private val clock: Clock,
    private val wire: Wire,
) {
    companion object {
        const val CHUNK = 12_000
        const val PRESENT_MS = 90_000L
        /** Até onde aparecem pontos de quem está além do meu alcance (cabe nas 9 células ouvidas). */
        const val FAR_M = 350.0
        const val PROXIMITY_MS = 3 * 60_000L
        private val rnd = SecureRandom()
        fun newId(): String = ByteArray(6).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
    }

    val peers = LinkedHashMap<String, Peer>()
    val sender = SenderBook(clock)
    val inbox = Inbox(clock)
    val intros = IntroBook(clock)
    var role: RoleSession? = null
        private set
    var roleTargets: List<String> = emptyList()
        private set
    /** Texto de apresentação do Esquema de Amigo que acompanha um interesse (id do interesse -> (amigo, ficha)). */
    val introNotes = HashMap<String, Pair<String, Int>>()
    /**
     * Minha presença: o único controle de visibilidade (ver [Presence]). Começa invisível: só escuta o radar até a pessoa
     * escolher aparecer. Mudar a presença reanuncia na hora e apaga as fotos que eu deixei de poder ver.
     */
    var presence: Presence = Presence.INVISIVEL
        set(v) {
            if (field == v) return
            field = v
            peers.values.forEach { if (!seesPhoto(it)) { it.thumb = null; it.photos.clear(); it.parts.clear() } }
            sendPresence(); onChange()
        }
    /** Apareço para alguém (discreto ou visível)? Invisível só escuta. */
    val visible: Boolean get() = presence != Presence.INVISIVEL
    /** Meu alcance de visão fora de um lugar, em metros (50, 100 ou 200). */
    var viewR = Reach.MAX
    /** Minha posição de verdade (só para medir distância aqui no aparelho; nunca sai). */
    var myPos: (() -> Pair<Double, Double>?)? = null
    /** Estou dentro de um lugar (entrei pelo QR ou pelo ponto do lugar). */
    var inPlace = false
        private set
    /** Dentro do lugar, quem está do lado de fora também me vê com foto? Só no modo Visível. */
    val showOutside: Boolean get() = presence == Presence.VISIVEL
    /** Se este aparelho é a casa: anuncia o lugar no radar. */
    var hosting: Place? = null
    val places = LinkedHashMap<String, Pair<Place, Long>>()
    var expiredNotice = 0L
    var coupleNotice: Pair<String, Long>? = null
    private val coupleAccepted = HashSet<String>()           // hora do último "Interesse expirado."
    /** Quem encerrou um chamado comigo ('não deu certo'): some da minha vista e eu da dele, só nesta noite. */
    val hidden = HashSet<String>()
    /** Marca do aparelho (muda por dia, mas sobrevive a reinstalar o app): quem foi escondido não volta com outro apelido. */
    val hiddenDv = HashSet<String>()
    var onHide: () -> Unit = {}
    var onChange: () -> Unit = {}
    /** Avisos para a notificação do sistema: "int", "amg", "acc", "go". */
    var onEvent: (String) -> Unit = {}

    private val pub = E2E.pubToString(keys.public)
    /** Minha chave pública desta noite (vai na presença e na galera). */
    val publicKey: String get() = pub

    /**
     * Amigos (gente das minhas galeras): dá para mandar mensagem privada a eles mesmo sem estarem no radar agora, porque a
     * galera já trocou o apelido da noite e a chave pública. Nunca aparecem na grade por causa disso.
     */
    val friends = HashMap<String, Peer>()

    /** A galera mudou: atualiza quem é amigo (apelido da noite, chave pública, apelido e se pode ser apresentado). */
    fun setFriends(list: List<Friend>) {
        friends.clear()
        for (f in list) if (f.pseudo != me.pseudo && f.pk.isNotEmpty()) friends[f.pseudo] = Peer(f.pseudo, CardInfo(f.pseudo, if (f.single) Kind.INDIVIDUAL else Kind.CASAL, Gender.OUTRO, AgeBand.A18_25, Intent.CONVERSAR), "", f.pk, "", 1, 0L).also { it.nick = f.nick }
    }

    /** Alguém pelo apelido da noite: primeiro quem está no radar, depois os amigos da galera. */
    fun known(pseudo: String): Peer? = peers[pseudo] ?: friends[pseudo]

    /** Amigos da galera que estão no radar agora e podem ser apresentados (individuais). */
    fun friendsNearby(): List<Peer> = present().filter { it.pseudo in friends && it.coupleId.isEmpty() }

    /** O último encontro que terminou (apelido da noite e apelido), para guardar a conexão quando deu certo. */
    var lastEnded: Pair<String, String>? = null
        private set

    // ---------------------------------------------------------------- presença e fotos

    fun cardOf(p: Peer) = p.card

    fun present(): List<Peer> = peers.values.filter { alive(it) && inRange(it) }

    private fun alive(p: Peer): Boolean = clock.now() - p.seenAt < PRESENT_MS && p.pseudo !in hidden && (p.dv.isEmpty() || p.dv !in hiddenDv)

    /** Distância de verdade até [p], só para medir aqui no aparelho. Null se um dos dois não tem posição. */
    private fun distM(p: Peer): Double? {
        if (p.lat.isNaN() || p.lng.isNaN()) return null
        val my = myPos?.invoke() ?: return null
        return com.esquemaon.core.Geo.km(my.first, my.second, p.lat, p.lng) * 1000
    }

    /** Gente solta (fora de qualquer lugar) além do meu alcance, até [maxM]: aparece só como ponto, sem nome nem foto. */
    fun far(maxM: Double = FAR_M): List<Peer> =
        peers.values.filter { alive(it) && !isInside(it) && !it.inside && !inRange(it) && (distM(it) ?: Double.MAX_VALUE) <= maxM }

    /** Quantas pessoas soltas (fora de lugares) há até [m] metros de mim. Só conta quem mandou posição. */
    fun looseWithin(m: Double): Int = peers.values.count { alive(it) && !isInside(it) && !it.inside && (distM(it)?.let { d -> d <= m } ?: false) }

    /**
     * Fora de um lugar, duas pessoas só se veem dentro do menor alcance entre as duas, medido pelo GPS (posição borrada).
     * Fora de lugar e sem posição (de um dos dois), não aparece: não há como saber se está perto.
     */
    private fun inRange(p: Peer): Boolean {
        if (isInside(p)) return true
        if (p.lat.isNaN()) return false
        val my = myPos?.invoke() ?: return false
        val d = com.esquemaon.core.Geo.km(my.first, my.second, p.lat, p.lng) * 1000
        return d <= minOf(viewR, p.viewR)
    }

    /** Estou com foto visível para quem está neste grupo? Dentro do lugar, sim para quem está dentro. */
    private fun shownTo(group: Int): Boolean = when {
        presence == Presence.INVISIVEL -> false
        group == Mesh.G_IN -> inPlace
        else -> presence == Presence.VISIVEL
    }

    /** Vejo a foto de [p]? Só se ele aparece com foto e eu também apareço para ele (quem vê é visto). */
    fun seesPhoto(p: Peer): Boolean = visFor(p) && shownTo(groupFor(p))
    private fun visFor(p: Peer): Boolean = if (isInside(p)) p.visIn else p.visOut

    /** Visto agora pelo grupo de dentro do lugar (só quando eu também estou dentro). */
    fun isInside(p: Peer): Boolean = inPlace && clock.now() - p.inAt < PRESENT_MS

    /** Grupo para falar com [p]: dentro, se nós dois estamos no lugar; senão, o de fora. */
    fun groupFor(p: Peer): Int = if (isInside(p)) Mesh.G_IN else Mesh.G_OUT

    /** Dentro do lugar e só visível lá dentro: dá para ver quem está fora, mas não chamar (chamar revelaria você). */
    fun canReach(p: Peer): Boolean = seesPhoto(p)

    /** Entrar no lugar. Quem vê o quê depende só da [presence]. */
    fun enterPlace() { inPlace = true; sendPresence(); onChange() }

    /** Sair do lugar: quem eu só via lá dentro some; o radar de fora continua. */
    fun leavePlace() {
        inPlace = false
        val now = clock.now()
        peers.values.removeAll { now - it.outAt > PRESENT_MS }
        peers.values.forEach { it.inAt = 0L }
        sendPresence(); onChange()
    }

    /** Pessoas que aparecem na minha grade (interesse + filtros); casais aparecem uma vez só. */
    fun grid(f: GridFilter): List<Peer> {
        val seen = HashSet<String>()
        return present().filter { Filters.visibleInGrid(me.interests, f, it.card) }.filter {
            it.coupleId.isEmpty() || seen.add(it.coupleId)
        }
    }

    /** Atualiza quem está perto sem desligar nada: esquece quem sumiu, pede de novo as fotos que faltam e anuncia de novo. */
    fun refreshPeers() {
        val now = clock.now()
        peers.values.removeAll { now - it.seenAt > PRESENT_MS }
        if (visible) present().filter { it.thumb == null }.forEach { it.thumbAsked = 0L; askPhotos(it, false) }
        sendPresence(); onChange()
    }

    fun members(p: Peer): List<Peer> =
        if (p.coupleId.isEmpty()) listOf(p) else present().filter { it.coupleId == p.coupleId }.sortedBy { it.member }


    fun nearbyPlaces(): List<Place> {
        val now = clock.now()
        return places.values.filter { now - it.second < PRESENT_MS }.map { it.first }
    }

    /** Dá a posição já borrada (outro ponto a cada envio) ou null sem GPS bom. Só o Session sabe do GPS. */
    var blur: (() -> Pair<Double, Double>?)? = null

    fun sendPresence() {
        hosting?.let { h ->
            wire.send(Mesh.T_PLACE, JSONObject().put("k", h.key).put("n", h.name).put("d", h.day)
                .put("z", org.json.JSONArray(h.zones)), ephemeral = true)
        }
        if (!visible) return
        val pos = blur?.invoke()
        fun full(inside: Boolean) = JSONObject()
            .put("p", me.pseudo).put("k", me.kind.code).put("g", me.gender.code).put("a", me.age.code)
            .put("i", me.intent.code).put("f", me.phrase.take(60)).put("pk", pub)
            .put("c", me.coupleId).put("m", me.member).put("nk", me.nick.take(20)).put("dv", me.dv)
            .put("in", if (inside) 1 else 0).put("ph", 1).put("vr", viewR).also { putPos(it, pos) }
        /** Ponto: só o necessário para aparecer no mapa e passar nos filtros. Sem nome, frase, chave nem foto. */
        fun dot(inside: Boolean) = JSONObject()
            .put("p", me.pseudo).put("k", me.kind.code).put("g", me.gender.code).put("a", me.age.code)
            .put("dv", me.dv).put("in", if (inside) 1 else 0).put("ph", 0).put("vr", viewR).also { putPos(it, pos) }
        val open = presence == Presence.VISIVEL
        if (inPlace) {
            wire.send(Mesh.T_PRES, full(true), ephemeral = true, group = Mesh.G_IN)
            wire.send(Mesh.T_PRES, if (open) full(true) else dot(true), ephemeral = true, group = Mesh.G_OUT)
        } else wire.send(Mesh.T_PRES, if (open) full(false) else dot(false), ephemeral = true, group = Mesh.G_OUT)
        // mudei como apareço: peço as fotos de quem agora posso ver
        peers.values.filter { it.thumb == null && seesPhoto(it) }.forEach { askPhotos(it, false) }
    }

    private fun putPos(j: JSONObject, pos: Pair<Double, Double>?) {
        if (pos != null) j.put("bx", "%.5f".format(java.util.Locale.US, pos.first)).put("by", "%.5f".format(java.util.Locale.US, pos.second))
    }

    fun askPhotos(p: Peer, full: Boolean) {
        val now = clock.now()
        if (full) { if (now - p.photosAsked < 8_000L) return; p.photosAsked = now } else { if (now - p.thumbAsked < 15_000L) return; p.thumbAsked = now }
        wire.send(Mesh.T_PEDIDO_FOTOS, JSONObject().put("f", me.pseudo).put("to", p.pseudo).put("w", if (full) "f" else "t"), ephemeral = true, group = groupFor(p))
    }

    // ---------------------------------------------------------------- entrada

    fun handle(m: Msg, group: Int = Mesh.G_OUT) {
        if (group == Mesh.G_IN && !inPlace) return                    // sobra de um lugar de onde já saí
        when (m.type) {
            Mesh.T_PRES -> onPres(m.json, group)
            Mesh.T_PLACE -> onPlace(m.json)
            Mesh.T_PEDIDO_FOTOS -> onPedido(m.json, group)
            Mesh.T_FOTOS -> onFotos(m.json, m.blob)
            Mesh.T_DM -> onDm(m.json)
        }
        onChange()
    }

    private fun onPlace(j: JSONObject) {
        val key = j.optString("k"); if (key.length < 16) return
        val zs = j.optJSONArray("z")
        val z = if (zs == null) emptyList() else (0 until zs.length()).map { zs.getString(it) }
        places[key] = Place(key, j.optString("n"), z, j.optInt("d").toLong()) to clock.now()
    }

    private fun onPres(j: JSONObject, group: Int = Mesh.G_OUT) {
        val p = j.optString("p"); if (p.isEmpty() || p == me.pseudo || p in hidden) return
        val dv = j.optString("dv")
        if (dv.isNotEmpty() && dv in hiddenDv) return                  // o mesmo aparelho, mesmo reinstalado ou com outro nome
        if (dv.isNotEmpty()) {
            if (dv == me.dv) return                                     // eu mesmo com apelido interno antigo
            peers.values.removeAll { it.dv == dv && it.pseudo != p }    // o mesmo aparelho que trocou de apelido interno
        }
        val full = j.optInt("ph", 1) == 1
        val pe = peers[p]
        // ponto (sem foto) só traz o básico; não pode apagar a ficha completa que veio pelo outro grupo
        val card = CardInfo(p, Kind.of(j.optInt("k")), Gender.of(j.optInt("g")), AgeBand.of(j.optInt("a")), if (full || pe == null) Intent.of(j.optInt("i")) else pe.card.intent)
        if (pe == null) peers[p] = Peer(p, card, j.optString("f"), j.optString("pk"), j.optString("c"), j.optInt("m", 1), clock.now())
        else if (full) { pe.card = card; pe.phrase = j.optString("f"); pe.pk = j.optString("pk"); pe.coupleId = j.optString("c"); pe.member = j.optInt("m", 1); pe.seenAt = clock.now() }
        else { pe.card = card; pe.seenAt = clock.now() }
        val x = peers[p]!!
        if (group == Mesh.G_IN) x.inAt = clock.now() else x.outAt = clock.now()
        x.inside = j.optInt("in") == 1
        val ph = j.optInt("ph", 1) == 1                                 // versões antigas não mandam: contam como visíveis
        if (group == Mesh.G_IN) x.visIn = ph else x.visOut = ph
        x.viewR = j.optInt("vr", Reach.MAX).coerceIn(Reach.MIN, Reach.MAX)
        if (!visFor(x)) { x.thumb = null; x.photos.clear(); x.nick = "" }          // virou ponto: some a foto que eu tinha
        if (full) x.nick = j.optString("nk")
        x.dv = dv
        if (j.has("bx") && j.has("by")) { x.lat = j.optString("bx").toDoubleOrNull() ?: Double.NaN; x.lng = j.optString("by").toDoubleOrNull() ?: Double.NaN }
        if (visible && x.thumb == null && seesPhoto(x) && Filters.visibleInGrid(me.interests, GridFilter(), card)) askPhotos(x, false)
    }

    private fun onPedido(j: JSONObject, group: Int = Mesh.G_OUT) {
        if (j.optString("to") != me.pseudo) return
        if (!shownTo(group)) return                                        // sou ponto para esse grupo: ninguém recebe minhas fotos
        val to = j.optString("f")
        if (j.optString("w") == "t") {
            wire.send(Mesh.T_FOTOS, JSONObject().put("f", me.pseudo).put("to", to).put("w", "t").put("i", 0).put("n", 1), me.thumb, true, group)
        } else {
            me.photos.forEachIndexed { i, b ->
                val k = (b.size + CHUNK - 1) / CHUNK
                for (c in 0 until k) {
                    wire.send(Mesh.T_FOTOS, JSONObject().put("f", me.pseudo).put("to", to).put("w", "f").put("i", i)
                        .put("n", me.photos.size).put("c", c).put("k", k), b.copyOfRange(c * CHUNK, minOf(b.size, (c + 1) * CHUNK)), true, group)
                }
            }
        }
    }

    private fun onFotos(j: JSONObject, blob: ByteArray) {
        if (j.optString("to") != me.pseudo) return
        val p = peers[j.optString("f")] ?: return
        if (!seesPhoto(p)) return                                       // ponto não vê foto
        if (j.optString("w") == "t") { p.thumb = blob; return }
        val i = j.optInt("i"); val k = j.optInt("k", 1).coerceIn(1, 20); val c = j.optInt("c", 0)
        if (c !in 0 until k || i !in 0..2) return
        val arr = p.parts.getOrPut(i) { arrayOfNulls(k) }
        if (arr.size != k) return
        arr[c] = blob
        if (arr.all { it != null }) {
            val out = java.io.ByteArrayOutputStream(); arr.forEach { out.write(it!!) }
            while (p.photos.size <= i) p.photos.add(ByteArray(0))
            p.photos[i] = out.toByteArray(); p.parts.remove(i)
        }
    }

    // ---------------------------------------------------------------- privado (DM)

    private fun dm(to: Peer, inner: JSONObject) {
        val pk = E2E.pubFromString(to.pk) ?: return
        val k = E2E.pairKey(keys.private, pk, me.pseudo, to.pseudo)
        wire.send(Mesh.T_DM, JSONObject().put("f", me.pseudo).put("to", to.pseudo).put("e", E2E.seal(k, me.pseudo, to.pseudo, inner)), group = groupFor(to))
    }

    private fun onDm(j: JSONObject) {
        if (j.optString("to") != me.pseudo) return
        val from = known(j.optString("f")) ?: return
        val pk = E2E.pubFromString(from.pk) ?: return
        val k = E2E.pairKey(keys.private, pk, me.pseudo, from.pseudo)
        val inner = E2E.open(k, from.pseudo, me.pseudo, j.optString("e")) ?: return
        when (inner.optString("k")) {
            "int" -> onInterest(from, inner)
            "acc" -> {
                // vale o primeiro que responder; respostas repetidas ou atrasadas são ignoradas
                val r = sender.onAccept(inner.optString("id"), 1)
                if (r == AcceptResult.COMPLETE) {
                    sender.get(inner.optString("id"))?.acceptedBy = from.pseudo
                    // aceitou: o chat do rolê abre direto, sem segundo toque
                    if (wantToMeet(inner.optString("id"))) onEvent("go") else onEvent("acc")
                }
            }
            "tkn" -> {
                // meu par já respondeu: o cartão some daqui sem nada ir para quem enviou
                if (me.coupleId.isNotEmpty() && from.coupleId == me.coupleId && inbox.visible().any { it.id == inner.optString("id") }) {
                    inbox.withdraw(inner.optString("id"))
                    if (inner.optInt("d") != 1) coupleAccepted += inner.optString("id")
                    coupleNotice = (if (inner.optInt("d") == 1) "Seu par dispensou." else "Seu par já aceitou.") to clock.now()
                }
            }
            "ret" -> inbox.withdraw(inner.optString("id"))
            "go" -> if (inbox.accepted?.id == inner.optString("id") || inner.optString("id") in coupleAccepted) startRole(inner.optString("id"), from.pseudo, false, null, null, inner.optString("by"))
            "rol" -> onRol(inner)
            "end" -> { if (role?.id == inner.optString("id")) { closeRole(); if (inner.optInt("ok") == 1) onEvent("done") } }
            "col" -> { val r = role; if (r != null && r.id == inner.optString("id")) { r.colorOpen = inner.optInt("o") == 1; onChange() } }
            "msg" -> onMsg(from, inner)
            "ack" -> role?.msgs?.firstOrNull { it.mid == inner.optString("mid") && it.mine }?.let { it.status = maxOf(it.status, inner.optInt("s", 2)) }
            "nok" -> if (role?.id == inner.optString("id")) { hidePeers(); closeRole(); onEvent("nok") }
            "amg" -> {
                if (from.nick.isEmpty()) from.nick = inner.optString("nk").take(20)
                if (intros.add(Intro(inner.optString("id"), from.pseudo, inner.optString("t"), inner.optInt("fi"), clock.now()))) onEvent("amg")
            }
        }
    }

    private fun onInterest(from: Peer, j: JSONObject) {
        if (role != null) return
        if (clock.now() - from.seenAt > PROXIMITY_MS) return        // quem não vejo agora não pode me chamar
        if (!seesPhoto(from)) return            // sem foto, sem esquema (de nenhum dos lados)
        val wait = j.optInt("w", 5)
        if (wait !in Rules.WAITS_MIN) return
        val via = j.optString("via").ifEmpty { null }
        val inc = Incoming(j.optString("id"), from.pseudo, clock.now(), wait * 60_000L, j.optInt("m", 1), via, j.optInt("fi", -1), j.optInt("md", 0), j.optString("vn").take(20))
        if (inbox.onInterest(inc, me.interests, from.card)) onEvent(if (via != null) "amgint" else "int")
    }

    // ---------------------------------------------------------------- ações do usuário

    /** Demonstrar interesse. Num casal, [mode] diz com quem (Couple.BOTH / SHE / HE). Devolve false se não pôde. */
    fun sendInterest(target: Peer, waitMin: Int, viaFriend: String? = null, ficha: Int = -1, mode: Int = Couple.BOTH, viaNick: String = ""): Boolean {
        if (clock.now() - target.seenAt > PRESENT_MS) return false     // só quem está no radar agora
        if (!canReach(target)) return false                             // privado no lugar: não chama quem está fora
        val group = members(target)
        val chosen = Couple.pick(group.map { it.card.gender }, if (group.size > 1) mode else Couple.BOTH).map { group[it] }
        val id = newId()
        val o = sender.send(id, target.pseudo, waitMin, required = 1, viaFriend = viaFriend) ?: return false
        o.recipients = chosen.map { it.pseudo }; o.mode = if (group.size > 1) mode else Couple.BOTH
        chosen.forEach { p ->
            dm(p, JSONObject().put("k", "int").put("id", o.id).put("w", waitMin).put("md", o.mode)
                .apply { if (viaFriend != null) put("via", viaFriend).put("fi", ficha).put("vn", viaNick.take(20)) })
        }
        onChange(); return true
    }

    fun changeWait(id: String, waitMin: Int) = sender.changeWait(id, waitMin)

    /** Excluir um interesse antes do prazo: o cartão some do outro lado e a pessoa sai do meu radar até as 06:00. */
    fun cancelInterest(id: String): Boolean {
        val o = sender.cancel(id) ?: return false
        val ps = (o.recipients + o.target).toSet()
        ps.forEach { p -> peers[p]?.let { dm(it, JSONObject().put("k", "ret").put("id", o.id)) } }
        hidden += ps; ps.forEach { p -> peers[p]?.dv?.takeIf { it.isNotEmpty() }?.let { hiddenDv += it }; peers.remove(p) }
        onHide(); onChange(); return true
    }

    /** Quem recebeu aceita. Some o resto e o aceite vai para quem enviou. */
    fun accept(id: String): Boolean {
        val inc = inbox.accept(id) ?: return false
        val from = peers[inc.from] ?: return false
        tellPartner(id, false)      // antes do aceite: o rolê agora abre na hora e o par precisa saber que ele aceitou
        dm(from, JSONObject().put("k", "acc").put("id", id).put("m", if (me.coupleId.isNotEmpty()) me.member else 1))
        onChange(); return true
    }

    /** Recusar é só apagar o cartão; o par (se houver) também deixa de ver, e a primeira decisão vale. */
    fun decline(id: String) { inbox.decline(id); tellPartner(id, true); onChange() }

    private fun tellPartner(id: String, discard: Boolean) {
        if (me.coupleId.isEmpty()) return
        present().filter { it.coupleId == me.coupleId }.forEach { p ->
            dm(p, JSONObject().put("k", "tkn").put("id", id).put("d", if (discard) 1 else 0))
        }
    }

    /** Quem enviou toca em "Quero conhecer": abre o rolê dos dois lados e retira os outros interesses. */
    fun wantToMeet(id: String): Boolean {
        val o = sender.get(id) ?: return false
        val withdrawn = sender.enterRole(id) ?: return false
        for (w in withdrawn) peers[w.target]?.let { t -> members(t).forEach { dm(it, JSONObject().put("k", "ret").put("id", w.id)) } }
        val targets = o.recipients.mapNotNull { peers[it] }.ifEmpty { members(peers[o.target] ?: return false) }
        targets.forEach { dm(it, JSONObject().put("k", "go").put("id", id).put("by", o.acceptedBy)) }
        startRole(id, o.acceptedBy.ifEmpty { o.target }, true, null, targets.map { it.pseudo }, o.acceptedBy)
        onChange(); return true
    }

    private fun startRole(id: String, peer: String, iStarted: Boolean, others: List<String>?, targets: List<String>? = null, by: String = "") {
        if (role != null) return
        role = RoleSession(id, peer, clock.now(), !iStarted).also { it.acceptedBy = by }
        if (!iStarted) onEvent("go")
        roleTargets = targets ?: (listOf(peer) + (others ?: emptyList())).distinct()
        inbox.resetNight()
    }

    private fun onRol(j: JSONObject) {
        val r = role ?: return
        if (j.optString("id") != r.id) return
        if (j.has("z")) r.zone = j.optInt("z")
        if (j.has("t")) r.tone = Tone.of(j.optInt("t"))
        if (j.has("r")) r.peerRecog = j.optString("r")
        if (j.has("q")) r.peerIce = j.optInt("q")
    }

    /** Quem aceitou escolhe local e tom; os dois podem dizer como se reconhecer (só vai depois do aceite). */
    fun updateRole(zone: Int? = null, tone: Tone? = null, recog: String? = null, ice: Int? = null) {
        val r = role ?: return
        val j = JSONObject().put("k", "rol").put("id", r.id)
        if (zone != null) { r.zone = zone; j.put("z", zone) }
        if (tone != null) { r.tone = tone; j.put("t", tone.code) }
        if (recog != null) { r.myRecog = recog; j.put("r", recog.take(120)) }
        if (ice != null) { r.ice = ice; j.put("q", ice) }
        roleTargets.forEach { t -> peers[t]?.let { dm(it, j) } }
        onChange()
    }

    // ---------------------------------------------------------------- chat do rolê

    private fun sendToRole(inner: JSONObject) { roleTargets.forEach { t -> peers[t]?.let { dm(it, inner) } } }

    /** Manda uma mensagem do chat (respeita as etapas e os 140 caracteres). */
    fun sendMsg(kind: MsgKind, text: String = ""): Boolean {
        val r = role ?: return false
        val tx = if (kind == MsgKind.TEXT || kind == MsgKind.ICE) text.trim() else ""
        if (!r.canSend(kind, tx)) return false
        val m = ChatMsg(newId(), true, kind, tx, clock.now())
        r.record(m)
        sendToRole(JSONObject().put("k", "msg").put("id", r.id).put("mid", m.mid).put("mk", kind.code).put("t", tx))
        if (kind == MsgKind.NO) { hidePeers(); closeRole(); onEvent("nok") }
        onChange(); return true
    }

    private fun onMsg(from: Peer, j: JSONObject) {
        val r = role ?: return
        if (j.optString("id") != r.id) return
        val kind = MsgKind.of(j.optInt("mk")) ?: return
        val mid = j.optString("mid"); val text = j.optString("t")
        if (r.msgs.any { it.mid == mid }) return                         // repetida: ignora
        if (!r.allowed(kind, text, senderAcceptor = !r.iAccepted)) return // fora de ordem: ignora
        r.record(ChatMsg(mid, false, kind, text, clock.now()))
        dm(from, JSONObject().put("k", "ack").put("mid", mid).put("s", 2))   // recebida
        if (kind == MsgKind.NO) { hidePeers(); closeRole(); onEvent("nok") } else onEvent("msg")
    }

    /** A tela do chat está aberta: avisa que as mensagens foram lidas. */
    fun markRead() {
        val r = role ?: return
        val unread = r.msgs.filter { !it.mine && it.status < 3 }
        if (unread.isEmpty()) return
        unread.forEach { it.status = 3; roleTargets.forEach { t -> peers[t]?.let { p -> dm(p, JSONObject().put("k", "ack").put("mid", it.mid).put("s", 3)) } } }
    }

    /** "Não deu certo": o chamado acaba para os dois e os dois saem do radar neste dia. */
    /** Bloquear: some do radar e dos interesses e nunca mais aparece (nem com outro nome, no mesmo aparelho). */
    fun blockPeer(pseudo: String) {
        val dv = peers[pseudo]?.dv.orEmpty()
        inbox.block(pseudo); hidden += pseudo
        if (dv.isNotEmpty()) hiddenDv += dv
        peers.remove(pseudo); onHide(); onChange()
    }

    fun giveUp() {
        val r = role ?: return
        sendToRole(JSONObject().put("k", "nok").put("id", r.id))
        hidePeers(); closeRole(); onEvent("nok")
    }

    /** Só com o ponto combinado. */
    fun endRole(force: Boolean = false): Boolean {
        val r = role ?: return false
        if (!force && !r.canEnd()) return false
        roleTargets.forEach { t -> peers[t]?.let { dm(it, JSONObject().put("k", "end").put("id", r.id)) } }
        closeRole(); return true
    }

    /** Abre ou fecha a Cor do encontro nos dois celulares. */
    fun setColor(open: Boolean) {
        val r = role ?: return
        r.colorOpen = open
        sendToRole(JSONObject().put("k", "col").put("id", r.id).put("o", if (open) 1 else 0))
        onChange()
    }

    /** "Esquema feito": o encontro termina para os dois e o app volta invisível (radar OFF) nos dois celulares. */
    fun finishRole(): Boolean {
        val r = role ?: return false
        roleTargets.forEach { t -> peers[t]?.let { dm(it, JSONObject().put("k", "end").put("id", r.id).put("ok", 1)) } }
        closeRole(); onEvent("done"); return true
    }

    private fun hidePeers() {
        val r = role ?: return
        val ps = (roleTargets + r.peer).toSet()
        hidden += ps; ps.forEach { p -> peers[p]?.dv?.takeIf { it.isNotEmpty() }?.let { hiddenDv += it }; peers.remove(p) }
        onHide()
    }

    private fun closeRole() {
        role?.let { r -> lastEnded = r.peer to (peers[r.peer]?.nick ?: "") }
        role?.ended = true
        role = null; roleTargets = emptyList()
        sender.endRole(); sender.prune(); inbox.endRole()
        onChange()
    }

    fun tick() {
        for (o in sender.tick()) expiredNotice = clock.now()
        inbox.tick(); intros.tick()
        inbox.accepted?.let { if (role == null && clock.now() - it.receivedAt > it.waitMs + 6 * 60_000L) inbox.endRole() }
        role?.let { if (it.shouldAutoEnd(clock.now())) closeRole() }
        val now = clock.now()
        peers.values.removeAll { now - it.seenAt > 15 * 60_000L }
        onChange()
    }

    // ---------------------------------------------------------------- Esquema de Amigo

    /**
     * Apresentar: A pede ao amigo B (da galera, individual) autorização para apresentá-lo a alguém que A está vendo.
     * Nada chega ao alvo antes de B autorizar. Devolve false se B não é conhecido ou não pode ser apresentado.
     */
    fun proposeIntro(friend: Peer, target: Peer, ficha: Int): Boolean {
        if (friend.pseudo == target.pseudo || friend.coupleId.isNotEmpty()) return false
        val f = known(friend.pseudo) ?: return false
        dm(f, JSONObject().put("k", "amg").put("id", newId()).put("t", target.pseudo).put("fi", ficha).put("nk", me.nick.take(20)))
        return true
    }

    /** B autoriza: o aparelho de B envia o interesse (conta nos limites dele). B precisa estar vendo o alvo. */
    fun authorizeIntro(id: String, waitMin: Int): Boolean {
        val i = intros.authorize(id) ?: return false
        val t = peers[i.target] ?: return false
        return sendInterest(t, waitMin, viaFriend = i.friend, ficha = i.ficha, viaNick = known(i.friend)?.nick.orEmpty())
    }
}
