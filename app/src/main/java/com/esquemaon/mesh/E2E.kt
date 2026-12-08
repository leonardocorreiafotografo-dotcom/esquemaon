package com.esquemaon.mesh

import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val rnd = SecureRandom()
private val b64e = Base64.getEncoder()
private val b64d = Base64.getDecoder()

/** Conversa privada de ponta a ponta. */
object E2E {
    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    fun pubToString(k: PublicKey): String = b64e.encodeToString(k.encoded)
    fun privToBytes(k: PrivateKey): ByteArray = k.encoded
    fun pubFromString(s: String): PublicKey? = try {
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64d.decode(s)))
    } catch (_: Exception) { null }
    fun privFromBytes(b: ByteArray): PrivateKey? = try {
        KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(b))
    } catch (_: Exception) { null }

    /** Chave da conversa entre dois aparelhos: igual dos dois lados, presa aos dois ids. */
    fun pairKey(mine: PrivateKey, theirs: PublicKey, idA: String, idB: String): SecretKeySpec {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(mine)
        ka.doPhase(theirs, true)
        val secret = ka.generateSecret()
        val ids = listOf(idA, idB).sorted().joinToString("|")
        val md = MessageDigest.getInstance("SHA-256")
        md.update("EOE2E1|".toByteArray()); md.update(secret); md.update(ids.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(md.digest(), "AES")
    }

    /** Envelope em texto (base64) que pode passar pela Base ou pela malha sem ser lido. */
    fun seal(key: SecretKeySpec, from: String, to: String, body: JSONObject): String {
        val nonce = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        c.updateAAD("$from>$to".toByteArray(Charsets.UTF_8))
        return "e1:" + b64e.encodeToString(nonce + c.doFinal(body.toString().toByteArray(Charsets.UTF_8)))
    }

    fun open(key: SecretKeySpec, from: String, to: String, env: String): JSONObject? = try {
        if (!env.startsWith("e1:")) null else {
            val d = b64d.decode(env.substring(3))
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, d.copyOfRange(0, 12)))
            c.updateAAD("$from>$to".toByteArray(Charsets.UTF_8))
            JSONObject(String(c.doFinal(d, 12, d.size - 12), Charsets.UTF_8))
        }
    } catch (_: Exception) { null }
}

