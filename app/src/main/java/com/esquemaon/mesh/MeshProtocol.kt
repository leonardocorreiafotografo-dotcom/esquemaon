package com.esquemaon.mesh

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pacotes do EsquemaOn (sem nada de Android; testado na JVM): cabeçalho aberto de 19 bytes + corpo AES-256-GCM com a
 * chave do grupo (radar da noite, lugar do QR ou galera). Tudo vai pela internet, pelo servidor de repasse, que só vê
 * bytes cifrados e o canal (um resumo de mão única).
 */
object Mesh {
    /**
     * Canal aberto do radar: todo mundo com o app perto (mesma região do GPS) se vê, sem QR. Por definição esta chave NÃO
     * é segredo (qualquer cópia do app a calcula): ela muda a cada noite, para que um tráfego gravado hoje não sirva
     * para ler o de amanhã. O que é privado (interesse, conversa, fotos grandes) vai em
     * envelope de ponta a ponta (E2E), e o que é do lugar ou da galera vai com a chave do QR.
     */
    fun radarKey(day: Long): String = "EO-RADAR|v2|$day"

    /** Grupos: fora (radar aberto da região) e dentro (lugar do QR, só quem entrou). */
    const val G_OUT = 0
    const val G_IN = 1

    const val MAGIC = 0x45
    const val VER = 1
    const val HEADER = 19
    const val MAX_BODY = 16 * 1024
    const val START_TTL = 8

    const val T_PRES = 30      // presença leve (cartão + chave pública)
    const val T_PEDIDO_FOTOS = 33
    const val T_FOTOS = 34
    const val T_PLACE = 36     // lugar que se anuncia no radar (nome, pontos, chave)
    const val T_DM = 35        // tudo que é privado: interesse, aceite, rolê, casal, amigo (envelope de ponta a ponta)
    const val T_CREW = 40      // galera: presença, ponto de encontro (cifrado com a chave da galera)

    const val F_EPHEMERAL = 1
    const val MAX_SKEW_S = 6 * 3600L
}

class Packet(
    val flags: Int,
    val ttl: Int,
    val hops: Int,
    val id: ByteArray,
    val ts: Long,
    val body: ByteArray,
) {
    val idHex: String get() = id.joinToString("") { "%02x".format(it) }
    val ephemeral: Boolean get() = flags and Mesh.F_EPHEMERAL != 0

    fun encode(): ByteArray {
        val o = ByteArray(Mesh.HEADER + body.size)
        o[0] = Mesh.MAGIC.toByte(); o[1] = Mesh.VER.toByte(); o[2] = flags.toByte()
        o[3] = ttl.toByte(); o[4] = hops.toByte()
        System.arraycopy(id, 0, o, 5, 8)
        for (i in 0..3) o[13 + i] = (ts shr (24 - 8 * i)).toByte()
        o[17] = (body.size shr 8).toByte(); o[18] = body.size.toByte()
        System.arraycopy(body, 0, o, Mesh.HEADER, body.size)
        return o
    }

    companion object {
        fun decode(b: ByteArray): Packet? {
            if (b.size < Mesh.HEADER + 28) return null
            if ((b[0].toInt() and 0xff) != Mesh.MAGIC || (b[1].toInt() and 0xff) != Mesh.VER) return null
            val len = ((b[17].toInt() and 0xff) shl 8) or (b[18].toInt() and 0xff)
            if (len != b.size - Mesh.HEADER || len > Mesh.MAX_BODY) return null
            val ttl = b[3].toInt() and 0xff
            if (ttl > Mesh.START_TTL) return null
            var ts = 0L
            for (i in 0..3) ts = (ts shl 8) or (b[13 + i].toLong() and 0xff)
            return Packet(
                b[2].toInt() and 0xff, ttl, b[4].toInt() and 0xff,
                b.copyOfRange(5, 13), ts, b.copyOfRange(Mesh.HEADER, b.size),
            )
        }
    }
}

/** Mensagem já aberta. */
class Msg(val type: Int, val json: JSONObject, val blob: ByteArray = ByteArray(0))

/** Cifra e abre pacotes com a chave do grupo (derivada da chave do QR). */
class MeshCrypto(qrKey: String) {
    private val key = SecretKeySpec(
        MessageDigest.getInstance("SHA-256").digest("EOMESH1|$qrKey".toByteArray(Charsets.UTF_8)), "AES",
    )
    private val rnd = SecureRandom()

    fun newId(): ByteArray = ByteArray(8).also { rnd.nextBytes(it) }

    private fun aad(flags: Int, id: ByteArray, ts: Long): ByteArray {
        val a = ByteArray(2 + 1 + 8 + 4)
        a[0] = Mesh.MAGIC.toByte(); a[1] = Mesh.VER.toByte(); a[2] = flags.toByte()
        System.arraycopy(id, 0, a, 3, 8)
        for (i in 0..3) a[11 + i] = (ts shr (24 - 8 * i)).toByte()
        return a
    }

    fun seal(type: Int, json: JSONObject, blob: ByteArray = ByteArray(0), id: ByteArray = newId(),
             nowMs: Long = System.currentTimeMillis(), ephemeral: Boolean = false): Packet {
        val flags = if (ephemeral) Mesh.F_EPHEMERAL else 0
        val ts = nowMs / 1000
        val j = json.toString().toByteArray(Charsets.UTF_8)
        val plain = ByteArrayOutputStream()
        plain.write(type); plain.write(j.size shr 8); plain.write(j.size and 0xff)
        plain.write(j); plain.write(blob)
        val nonce = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        c.updateAAD(aad(flags, id, ts))
        val ct = c.doFinal(plain.toByteArray())
        require(12 + ct.size <= Mesh.MAX_BODY) { "pacote grande demais" }
        return Packet(flags, Mesh.START_TTL, 0, id, ts, nonce + ct)
    }

    /** Abre o pacote; null se a chave não for a deste grupo ou se ele foi alterado. */
    fun open(p: Packet): Msg? = try {
        if (p.body.size < 12 + 16 + 3) null else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, p.body.copyOfRange(0, 12)))
            c.updateAAD(aad(p.flags, p.id, p.ts))
            val plain = c.doFinal(p.body, 12, p.body.size - 12)
            val jl = ((plain[1].toInt() and 0xff) shl 8) or (plain[2].toInt() and 0xff)
            if (3 + jl > plain.size) null
            else Msg(plain[0].toInt() and 0xff, JSONObject(String(plain, 3, jl, Charsets.UTF_8)), plain.copyOfRange(3 + jl, plain.size))
        }
    } catch (_: Exception) { null }
}

/**
 * Canais do radar por GPS. O mapa é dividido em células de ~890 m × ~790 m; cada aparelho fala só na sua célula e ouve o
 * bloco de 2×2 células mais próximo de onde está, o que cobre pelo menos ~395 m em toda direção (alcance máximo + pontos).
 * São só 4 canais: junto com o lugar e até 4 galeras, cabem com folga no limite de 16 canais do servidor.
 * O canal é um resumo (com o dia) do número da célula: o servidor sabe em que região cada um está, nunca o ponto, e a
 * posição que vai dentro do pacote já sai borrada.
 */
object Cells {
    const val STEP = 0.008                       // graus

    fun index(lat: Double, lng: Double): Pair<Long, Long> = Math.floor(lat / STEP).toLong() to Math.floor(lng / STEP).toLong()

    fun topic(day: Long, ix: Long, iy: Long): String = hex16("EO-CELL|v1|$day|$ix|$iy")

    /** Canal onde eu falo (minha célula). */
    fun mine(day: Long, lat: Double, lng: Double): String = index(lat, lng).let { (x, y) -> topic(day, x, y) }

    /** Canais que eu ouço: o bloco 2×2 em volta de mim (sempre inclui a minha célula, que vem primeiro). */
    fun around(day: Long, lat: Double, lng: Double): List<String> {
        val x0 = Math.floor(lat / STEP - 0.5).toLong(); val y0 = Math.floor(lng / STEP - 0.5).toLong()
        val all = listOf(x0 to y0, x0 + 1 to y0, x0 to y0 + 1, x0 + 1 to y0 + 1).map { (x, y) -> topic(day, x, y) }
        val me = mine(day, lat, lng)
        return listOf(me) + all.filter { it != me }
    }

    /** Canal do lugar: resumo da chave do QR (o servidor não chega na chave). */
    fun place(key: String): String = hex16("EO-PLACE|v1|$key")

    private fun hex16(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
}

/** Pacotes já vistos (o mesmo pode chegar por dois canais): evita tratar duas vezes. */
class Seen(private val now: () -> Long = { System.currentTimeMillis() }) {
    private val seen = object : LinkedHashMap<String, Long>(512, 0.75f, false) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Long>?) = size > 4000
    }

    /** true se é a primeira vez que vê este pacote. */
    @Synchronized
    fun first(idHex: String): Boolean {
        if (seen.containsKey(idHex)) return false
        seen[idHex] = now()
        return true
    }

    /** Hora do pacote plausível (relógios de celulares diferem um pouco). */
    fun plausible(p: Packet): Boolean = Math.abs(now() / 1000 - p.ts) <= Mesh.MAX_SKEW_S
}
