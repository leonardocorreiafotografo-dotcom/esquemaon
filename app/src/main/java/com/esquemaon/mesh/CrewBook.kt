package com.esquemaon.mesh

import com.esquemaon.core.Clock
import com.esquemaon.core.Crew
import com.esquemaon.core.CrewMate
import com.esquemaon.core.CrewStatus
import com.esquemaon.core.MeetPoint
import com.esquemaon.core.Rules
import org.json.JSONObject
import java.util.Base64

/** Saída da galera: o Hub real sela com a chave da galera e manda pela internet, no canal da galera. */
fun interface CrewWire { fun sendCrew(crew: Crew, json: JSONObject) }

/** O que eu conto para uma galera agora. [mid] é fixo nesta galera e diferente em cada uma (ninguém liga uma à outra). */
data class CrewSelf(
    val mid: String, val pseudo: String, val nick: String, val pk: String, val thumb: ByteArray?,
    val status: CrewStatus, val place: String, val single: Boolean,
)

/**
 * Galeras deste aparelho: quem está junto no rolê, onde cada um está e o ponto de encontro. Sem Android (testado na JVM).
 * Tudo trafega cifrado com a chave da galera; ninguém de fora lê. As pessoas ficam só na memória.
 */
class CrewBook(private val clock: Clock, private val wire: CrewWire, private val self: (Crew) -> CrewSelf) {
    class State(val crew: Crew) {
        val mates = LinkedHashMap<String, CrewMate>()       // mid -> pessoa
        var point: MeetPoint? = null
        var thumbAt = 0L
        var replyAt = 0L
    }

    private val states = LinkedHashMap<String, State>()
    var onChange: () -> Unit = {}
    /** Alguém da galera marcou um ponto de encontro novo (para avisar). */
    var onPoint: (Crew, MeetPoint) -> Unit = { _, _ -> }

    fun crews(): List<Crew> = states.values.map { it.crew }
    fun state(id: String): State? = states[id]

    /** Galeras guardadas no aparelho (só id, chave e nome). */
    fun load(list: List<Crew>) { for (c in list.take(Rules.CREW_MAX)) if (c.id !in states) states[c.id] = State(c) }

    fun create(name: String): Crew? {
        if (states.size >= Rules.CREW_MAX) return null
        val c = Crew.create(name, clock.now())
        states[c.id] = State(c); onChange()
        return c
    }

    /** Entrar numa galera pelo convite. false se já está nela ou passou do limite. */
    fun join(c: Crew): Boolean {
        if (c.id in states || states.size >= Rules.CREW_MAX) return false
        states[c.id] = State(c)
        announce(c.id, withThumb = true); onChange()
        return true
    }

    /** Sair: avisa os outros e esquece a chave. */
    fun leave(id: String) {
        val st = states[id] ?: return
        wire.sendCrew(st.crew, JSONObject().put("k", "bye").put("mid", self(st.crew).mid))
        states.remove(id); onChange()
    }

    /** Esquece uma galera sem avisar ninguém (a de teste do simulador). */
    fun forget(id: String) { if (states.remove(id) != null) onChange() }

    /** Pessoas da galera (sem mim), primeiro quem está no lugar, depois a caminho, depois o resto. */
    fun mates(id: String): List<CrewMate> =
        states[id]?.mates?.values?.sortedWith(compareByDescending<CrewMate> { it.status.code }.thenBy { it.nick.lowercase() }).orEmpty()

    /** Está com sinal recente? */
    fun fresh(m: CrewMate): Boolean = clock.now() - m.seenAt < Rules.CREW_STALE_MS

    /** Marca (ou limpa, com texto vazio) o ponto de encontro da galera. Vale o mais recente. */
    fun setPoint(id: String, text: String, place: String): MeetPoint? {
        val st = states[id] ?: return null
        val me = self(st.crew)
        val p = MeetPoint(text.trim().take(Rules.CREW_POINT_MAX), place.take(40), me.nick.take(20), clock.now())
        st.point = p
        wire.sendCrew(st.crew, pointJson(p)); onChange()
        return p
    }

    private fun pointJson(p: MeetPoint) = JSONObject().put("k", "pt").put("t", p.text).put("pl", p.place).put("by", p.by).put("at", p.at)

    /** Conta para a galera onde eu estou. A foto pequena vai no máximo a cada 5 min (ou quando alguém novo aparece). */
    fun announce(id: String? = null, withThumb: Boolean = false) {
        val now = clock.now()
        for (st in if (id == null) states.values.toList() else listOfNotNull(states[id])) {
            val me = self(st.crew)
            val j = JSONObject().put("k", "pr").put("mid", me.mid).put("p", me.pseudo).put("nk", me.nick.take(20)).put("pk", me.pk)
                .put("st", me.status.code).put("pl", me.place.take(40)).put("sg", if (me.single) 1 else 0)
            val thumb = me.thumb
            if (thumb != null && thumb.isNotEmpty() && (withThumb || now - st.thumbAt > 5 * 60_000L)) {
                j.put("th", Base64.getEncoder().encodeToString(thumb)); st.thumbAt = now
            }
            st.point?.let { j.put("pt", pointJson(it)) }      // quem chega depois também fica sabendo do ponto
            wire.sendCrew(st.crew, j)
        }
    }

    fun handle(crewId: String, j: JSONObject) {
        val st = states[crewId] ?: return
        val mine = self(st.crew).mid
        when (j.optString("k")) {
            "pr" -> {
                val mid = j.optString("mid"); if (mid.isEmpty() || mid == mine) return
                val isNew = mid !in st.mates
                val m = st.mates.getOrPut(mid) { CrewMate(j.optString("p")) }
                val fresh = if (m.pseudo != j.optString("p")) CrewMate(j.optString("p")).also { st.mates[mid] = it; it.thumb = m.thumb } else m
                fresh.nick = j.optString("nk").take(20); fresh.pk = j.optString("pk")
                fresh.status = CrewStatus.of(j.optInt("st")); fresh.place = j.optString("pl").take(40)
                fresh.single = j.optInt("sg", 1) == 1; fresh.seenAt = clock.now()
                if (j.has("th")) fresh.thumb = try { Base64.getDecoder().decode(j.optString("th")) } catch (_: Exception) { fresh.thumb }
                j.optJSONObject("pt")?.let { takePoint(st, it) }
                // alguém novo: respondo logo (com foto e o ponto) para ele me ver sem esperar o próximo minuto. Cada pessoa só é
                // "nova" uma vez, então não vira avalanche: cada um da galera responde uma vez a quem chegou.
                if (isNew) { st.replyAt = clock.now(); announce(crewId, withThumb = true) }
                onChange()
            }
            "pt" -> { takePoint(st, j); onChange() }
            "bye" -> { if (st.mates.remove(j.optString("mid")) != null) onChange() }
        }
    }

    private fun takePoint(st: State, j: JSONObject) {
        val at = j.optLong("at"); if (at <= 0L || at > clock.now() + 60_000L) return
        if (at <= (st.point?.at ?: 0L)) return
        val p = MeetPoint(j.optString("t").take(Rules.CREW_POINT_MAX), j.optString("pl").take(40), j.optString("by").take(20), at)
        st.point = p
        if (p.text.isNotBlank()) onPoint(st.crew, p)
    }

    /** Esquece quem está sem notícia há muito tempo. */
    fun tick() {
        val now = clock.now(); var changed = false
        for (st in states.values) if (st.mates.values.removeAll { now - it.seenAt > Rules.CREW_FORGET_MS }) changed = true
        if (changed) onChange()
    }

    /** Todo mundo das minhas galeras que o Engine pode chamar em particular (para apresentar). */
    fun friends(): List<Friend> = states.values.flatMap { it.mates.values }.filter { it.pk.isNotEmpty() && it.pseudo.length == 8 }
        .distinctBy { it.pseudo }.map { Friend(it.pseudo, it.pk, it.nick, it.single) }
}
