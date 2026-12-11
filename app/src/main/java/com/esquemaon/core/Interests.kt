package com.esquemaon.core

/** Relógio injetado, para testar sem esperar. */
fun interface Clock { fun now(): Long }

object Rules {
    const val MAX_ACTIVE = 3                       // interesses ativos ao mesmo tempo
    const val MAX_PER_NIGHT = 12                   // teto de envios por noite (a confirmar)
    val WAITS_MIN = listOf(5, 10, 15)              // tempos de espera possíveis
    const val ACCEPT_TAP_MS = 5 * 60_000L          // quem enviou tem 5 min para tocar em "Quero conhecer"
    const val RECEIVER_MARGIN_MS = 10_000L         // quem recebe expira 10 s antes de quem enviou
    const val MIN_ROLE_MS = 10 * 60_000L           // só dá para encerrar o rolê 10 min depois de abrir
    const val AUTO_END_MS = 3 * 3600_000L          // encerramento automático
    const val MAX_TEXT = 140                       // texto do chat do rolê
    const val INTRO_TTL_MS = 5 * 60_000L           // pedido de apresentação vale 5 min
    const val CREW_MAX = 4                         // galeras por pessoa
    const val CREW_NAME_MAX = 30
    const val CREW_POINT_MAX = 60                  // texto do ponto de encontro da galera
    const val CREW_BEAT_MS = 60_000L               // presença da galera reenviada a cada minuto
    const val CREW_STALE_MS = 5 * 60_000L          // sem notícia há 5 min: aparece como "sem sinal"
    const val CREW_FORGET_MS = 6 * 3600_000L       // some da lista depois de 6 h sem notícia
}

enum class OutState { ENVIADO, ACEITO, ROLE, EXPIRADO }

/** Um interesse enviado por mim. */
class Outgoing(
    val id: String,
    val target: String,
    var waitMs: Long,
    val sentAt: Long,
    val required: Int,                 // 1 = pessoa, 2 = casal (os dois precisam aceitar)
    val viaFriend: String? = null,     // pseudônimo de quem fez o esquema, se houver
) {
    var state: OutState = OutState.ENVIADO
    val accepted: MutableSet<Int> = HashSet()
    var acceptedAt: Long = 0L
    var acceptedBy: String = ""          // quem, do casal, respondeu primeiro
    var recipients: List<String> = emptyList()
    var mode: Int = 0
    var roleAt: Long = 0L
}

enum class AcceptResult { IGNORED, WAITING_PARTNER, COMPLETE }

/** Lado de quem envia: limites, expiração e aceite. */
class SenderBook(private val clock: Clock) {
    private val items = LinkedHashMap<String, Outgoing>()
    var sentTonight: Int = 0
        private set

    fun list(): List<Outgoing> = items.values.toList()
    fun get(id: String): Outgoing? = items[id]
    fun activeCount(): Int = items.values.count { it.state == OutState.ENVIADO || it.state == OutState.ACEITO }
    fun inRole(): Outgoing? = items.values.firstOrNull { it.state == OutState.ROLE }

    fun canSend(): Boolean = inRole() == null && activeCount() < Rules.MAX_ACTIVE && sentTonight < Rules.MAX_PER_NIGHT

    /** null se não pode (limite, já há interesse ativo para esta pessoa, tempo inválido). */
    fun send(id: String, target: String, waitMin: Int, required: Int = 1, viaFriend: String? = null): Outgoing? {
        if (!canSend()) return null
        if (waitMin !in Rules.WAITS_MIN) return null
        if (items.values.any { it.target == target && (it.state == OutState.ENVIADO || it.state == OutState.ACEITO) }) return null
        if (items.containsKey(id)) return null
        val o = Outgoing(id, target, waitMin * 60_000L, clock.now(), required.coerceIn(1, 2), viaFriend)
        items[id] = o
        sentTonight++
        return o
    }

    /** Muda o tempo de espera enquanto o interesse está pendente. */
    fun changeWait(id: String, waitMin: Int): Boolean {
        val o = items[id] ?: return false
        if (o.state != OutState.ENVIADO || waitMin !in Rules.WAITS_MIN) return false
        o.waitMs = waitMin * 60_000L
        return true
    }

    /** Chegou um aceite. Só vale se o interesse ainda está pendente (quem envia manda no prazo). */
    fun onAccept(id: String, member: Int): AcceptResult {
        val o = items[id] ?: return AcceptResult.IGNORED
        if (o.state != OutState.ENVIADO) return AcceptResult.IGNORED
        if (clock.now() - o.sentAt >= o.waitMs) { o.state = OutState.EXPIRADO; return AcceptResult.IGNORED }
        o.accepted += if (o.required == 1) 1 else member.coerceIn(1, 2)
        if (o.accepted.size < o.required) return AcceptResult.WAITING_PARTNER
        o.state = OutState.ACEITO
        o.acceptedAt = clock.now()
        return AcceptResult.COMPLETE
    }

    /** Roda a cada segundo. Devolve o que acabou de expirar. */
    fun tick(): List<Outgoing> {
        val now = clock.now()
        val out = ArrayList<Outgoing>()
        for (o in items.values) {
            val dead = (o.state == OutState.ENVIADO && now - o.sentAt >= o.waitMs) ||
                (o.state == OutState.ACEITO && now - o.acceptedAt >= Rules.ACCEPT_TAP_MS)
            if (dead) { o.state = OutState.EXPIRADO; out += o }
        }
        return out
    }

    /** Toquei em "Quero conhecer": entra no rolê e retira os outros interesses pendentes (devolvidos para avisar). */
    fun enterRole(id: String): List<Outgoing>? {
        val o = items[id] ?: return null
        if (o.state != OutState.ACEITO) return null
        o.state = OutState.ROLE
        o.roleAt = clock.now()
        val withdrawn = ArrayList<Outgoing>()
        for (x in items.values) {
            if (x !== o && (x.state == OutState.ENVIADO || x.state == OutState.ACEITO)) { x.state = OutState.EXPIRADO; withdrawn += x }
        }
        return withdrawn
    }

    fun endRole() { items.values.removeAll { it.state == OutState.ROLE } }

    /** Excluí um interesse pendente antes do prazo. Devolve o interesse (para avisar o outro lado); o limite da noite não é devolvido. */
    fun cancel(id: String): Outgoing? {
        val o = items[id] ?: return null
        if (o.state != OutState.ENVIADO && o.state != OutState.ACEITO) return null
        items.remove(id)
        return o
    }

    /** Só os expirados antigos saem da lista, para ela não crescer. */
    fun prune() { items.values.removeAll { it.state == OutState.EXPIRADO } }

    fun resetNight() { items.clear(); sentTonight = 0 }
}

/** Um interesse que chegou para mim. */
class Incoming(
    val id: String,
    val from: String,
    val receivedAt: Long,
    val waitMs: Long,
    val member: Int,                 // qual cópia (1 ou 2) se eu sou parte de um casal
    val viaFriend: String? = null,
    val introFicha: Int = -1,
    val mode: Int = 0,               // Couple.BOTH / SHE / HE (só vale se eu sou de um casal)
    val viaNick: String = "",        // apelido de quem apresentou (pode não estar no meu radar)
)

/** Lado de quem recebe: cartões que expiram sozinhos, sem resposta. Recusar = apagar o cartão. */
class Inbox(private val clock: Clock) {
    private val items = LinkedHashMap<String, Incoming>()
    private val blocked = HashSet<String>()
    var accepted: Incoming? = null
        private set

    /** false se descartou em silêncio (bloqueado, em rolê, repetido ou fora do meu interesse). */
    fun onInterest(inc: Incoming, mine: Set<Interest>, sender: CardInfo): Boolean {
        if (accepted != null) return false
        if (inc.from in blocked) return false
        if (items.containsKey(inc.id)) return false
        if (!Filters.acceptsInterestFrom(mine, sender)) return false
        items[inc.id] = inc
        return true
    }

    /** Cartões ainda válidos. O relógio de quem recebe termina um pouco antes do de quem enviou. */
    fun visible(): List<Incoming> {
        val now = clock.now()
        return items.values.filter { now - it.receivedAt < it.waitMs - Rules.RECEIVER_MARGIN_MS }
    }

    /** Aceita: some todo o resto da tela e o aceite vai para quem enviou. */
    fun accept(id: String): Incoming? {
        val inc = visible().firstOrNull { it.id == id } ?: return null
        accepted = inc
        items.clear()
        return inc
    }

    /** Recusar é só apagar o cartão deste aparelho. Nada é enviado. */
    fun decline(id: String) { items.remove(id) }

    /** O remetente desistiu (ele entrou em outro rolê): o cartão some. */
    fun withdraw(id: String) { items.remove(id) }

    fun block(pseudo: String) {
        blocked += pseudo
        items.values.removeAll { it.from == pseudo }
    }

    fun tick() {
        val now = clock.now()
        items.values.removeAll { now - it.receivedAt >= it.waitMs - Rules.RECEIVER_MARGIN_MS }
    }

    fun endRole() { accepted = null }
    fun resetNight() { items.clear(); accepted = null }
}

/** Encontro combinado (Rolê). Quem aceitou escolhe local e tom. */
class RoleSession(
    val id: String,
    val peer: String,
    val startedAt: Long,
    val iAccepted: Boolean,
) {
    var zone: Int = -1
    var tone: Tone? = null
    var acceptedBy: String = ""
    var ice: Int = -1
    var peerIce: Int = -1
    var myRecog: String = ""
    var peerRecog: String = ""
    var ended: Boolean = false
    /** A Cor do encontro está aberta em tela cheia (abre e fecha nos dois celulares ao mesmo tempo). */
    var colorOpen: Boolean = false

    // ---- conversa guiada (estilo WhatsApp): ICE -> REPLY -> TALK -> ASKED -> POINT
    var stage: Stage = Stage.ICE
    val msgs = ArrayList<ChatMsg>()

    private fun byAcceptor(m: ChatMsg) = m.mine == iAccepted

    /** A mensagem é permitida agora? [senderAcceptor] = quem manda é quem aceitou. */
    fun allowed(kind: MsgKind, text: String, senderAcceptor: Boolean): Boolean = when (kind) {
        MsgKind.ICE -> stage == Stage.ICE && senderAcceptor
        MsgKind.TEXT -> text.isNotBlank() && text.length <= Rules.MAX_TEXT &&
            ((stage == Stage.REPLY && !senderAcceptor) || stage == Stage.TALK || stage == Stage.POINT)
        MsgKind.ASK -> stage == Stage.TALK && senderAcceptor &&
            msgs.any { byAcceptor(it) && it.kind == MsgKind.TEXT } && msgs.any { !byAcceptor(it) && it.kind == MsgKind.TEXT }
        MsgKind.YES, MsgKind.NO -> stage == Stage.ASKED && !senderAcceptor
    }

    fun canSend(kind: MsgKind, text: String = ""): Boolean = allowed(kind, text, iAccepted)

    fun record(m: ChatMsg) {
        msgs += m
        stage = when {
            m.kind == MsgKind.ICE -> Stage.REPLY
            m.kind == MsgKind.TEXT && stage == Stage.REPLY -> Stage.TALK
            m.kind == MsgKind.ASK -> Stage.ASKED
            m.kind == MsgKind.YES -> Stage.POINT
            m.kind == MsgKind.NO -> Stage.DEAD
            else -> stage
        }
    }

    /** Só dá para encerrar com o ponto combinado; "não deu certo" é outro botão. */
    fun canEnd(now: Long = 0L): Boolean = stage == Stage.POINT
    fun shouldAutoEnd(now: Long): Boolean = now - startedAt >= Rules.AUTO_END_MS
}

/** Pedido de apresentação (Esquema de Amigo) que chegou ao amigo B e espera a autorização dele. */
class Intro(
    val id: String,
    val friend: String,       // quem quer apresentar (A)
    val target: String,       // pseudônimo do alvo
    val ficha: Int,           // índice da ficha de apresentação
    val createdAt: Long,
)

class IntroBook(private val clock: Clock) {
    private val items = LinkedHashMap<String, Intro>()

    fun add(i: Intro): Boolean {
        if (items.containsKey(i.id)) return false
        items[i.id] = i
        return true
    }

    fun pending(): List<Intro> {
        val now = clock.now()
        return items.values.filter { now - it.createdAt < Rules.INTRO_TTL_MS }
    }

    /** B autoriza: o aparelho de B é quem envia o interesse. */
    fun authorize(id: String): Intro? = pending().firstOrNull { it.id == id }?.also { items.remove(id) }

    fun decline(id: String) { items.remove(id) }
    fun tick() { val now = clock.now(); items.values.removeAll { now - it.createdAt >= Rules.INTRO_TTL_MS } }
}

enum class MsgKind(val code: Int) {
    ICE(1), TEXT(2), ASK(3), YES(4), NO(5);
    companion object { fun of(c: Int): MsgKind? = entries.firstOrNull { it.code == c } }
}

enum class Stage { ICE, REPLY, TALK, ASKED, POINT, DEAD }

/** Mensagem do rolê. status: 1 enviada, 2 recebida, 3 lida. */
class ChatMsg(val mid: String, val mine: Boolean, val kind: MsgKind, val text: String, val ts: Long) {
    var status: Int = if (mine) 1 else 2
}
