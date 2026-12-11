package com.esquemaon.core

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Galera: o grupo fechado da turma (ou do casal) para a noite. Quem entra lê um QR (ou cola o código) que traz a chave da
 * galera. Tudo o que a galera troca vai cifrado com essa chave; o servidor só vê um "canal" (resumo de mão única da chave)
 * e repassa bytes que não consegue ler.
 */
data class Crew(val id: String, val key: String, val name: String, val createdAt: Long) {
    /** Canal no servidor de repasse: 16 hex, de mão única (não dá para voltar à chave). */
    val topic: String get() = sha("EOG-TOPIC|$key").take(16)

    companion object {
        private val rnd = SecureRandom()
        fun hex(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        fun create(name: String, now: Long) = Crew(hex(6), hex(16), name.trim().take(Rules.CREW_NAME_MAX).ifBlank { "Galera" }, now)
        fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** Convite da galera em texto (vai no QR ou numa mensagem): "EOG1:" + base64 de {i, k, n}. */
object CrewCode {
    private const val PREFIX = "EOG1:"

    fun encode(c: Crew): String {
        val j = JSONObject().put("i", c.id).put("k", c.key).put("n", c.name.take(Rules.CREW_NAME_MAX))
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(j.toString().toByteArray(Charsets.UTF_8))
    }

    fun decode(text: String, now: Long): Crew? = try {
        val s = text.trim()
        if (!s.startsWith(PREFIX)) null else {
            val j = JSONObject(String(Base64.getUrlDecoder().decode(s.substring(PREFIX.length)), Charsets.UTF_8))
            val id = j.optString("i"); val key = j.optString("k")
            if (!id.matches(Regex("[0-9a-f]{12}")) || !key.matches(Regex("[0-9a-f]{32}"))) null
            else Crew(id, key, j.optString("n").take(Rules.CREW_NAME_MAX).ifBlank { "Galera" }, now)
        }
    } catch (_: Exception) { null }
}

/** Onde a pessoa da galera está agora (ela mesma escolhe compartilhar entrando na galera). */
enum class CrewStatus(val code: Int) {
    LONGE(0), INDO(1), NO_LUGAR(2);
    companion object { fun of(c: Int): CrewStatus = entries.firstOrNull { it.code == c } ?: LONGE }
}

/** Ponto de encontro da galera: texto curto ("Bar 2, perto do palco") e o lugar, se houver. Vale o mais recente. */
data class MeetPoint(val text: String, val place: String, val by: String, val at: Long)

/** Alguém da galera, como os outros o veem. Só na memória: some quando o app fecha. */
class CrewMate(val pseudo: String) {
    var nick: String = ""
    var thumb: ByteArray? = null
    var status: CrewStatus = CrewStatus.LONGE
    var place: String = ""
    var pk: String = ""
    var seenAt: Long = 0L
    var single: Boolean = true          // pode ser apresentado (individual, não casal)
}

/** Uma conexão feita: esquema que deu certo. Fica só neste aparelho e dá para apagar. */
data class Connection(val nick: String, val place: String, val day: Long, val at: Long)
