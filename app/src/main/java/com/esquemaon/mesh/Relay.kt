package com.esquemaon.mesh

import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Cliente do servidor de repasse: é o único caminho do app. Pacotes JÁ cifrados vão e vêm pela internet; o servidor não
 * consegue ler nada. Recebe por um fluxo SSE (apelido da noite + canais) e envia por POST.
 */
class Relay(
    private val base: String, private val pseudo: String, private val token: String,
    initialTopics: List<String>, private val onUp: () -> Unit = {}, private val onPacket: (ByteArray) -> Unit,
) {
    /** Canais que este aparelho ouve: lugar e galeras (sempre resumos de mão única). */
    @Volatile private var topics: List<String> = initialTopics
    /** Canais da conexão aberta agora e quando ela abriu. */
    @Volatile private var live: List<String> = emptyList()
    @Volatile private var since = 0L
    @Volatile var connected = false
        private set
    /** O servidor ainda não tem canais (versão antiga): galera e canal do lugar esperam a atualização da VPS. */
    @Volatile var topicsMissing = false
        private set
    @Volatile private var running = false
    private var reader: Thread? = null
    private var conn: HttpURLConnection? = null
    private val out = Executors.newSingleThreadExecutor()

    fun start() {
        if (running) return
        running = true
        reader = Thread({ loop() }, "relay-sse").also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false; connected = false
        try { conn?.disconnect() } catch (_: Exception) { }
        out.shutdown()
    }

    private fun loop() {
        var wait = 1000L
        while (running) {
            try {
                val now = topics
                val g = now.joinToString(",")
                val c = URL("$base/v1/stream?p=$pseudo&t=$token" + (if (g.isEmpty()) "" else "&g=$g")).openConnection() as HttpURLConnection
                conn = c
                c.connectTimeout = 10_000; c.readTimeout = 70_000
                c.setRequestProperty("Accept", "text/event-stream")
                if (c.responseCode != 200) throw java.io.IOException("http ${c.responseCode}")
                connected = true; wait = 1000L; live = now; since = System.currentTimeMillis()
                try { onUp() } catch (_: Exception) { }
                BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { r ->
                    while (running) {
                        val line = r.readLine() ?: break
                        if (line.startsWith("data: ")) {
                            try { onPacket(Base64.decode(line.substring(6), Base64.DEFAULT)) } catch (_: Exception) { }
                        }
                    }
                }
            } catch (e: Exception) {
                NetLog.log("repasse: ${e.message}")
            }
            connected = false
            if (!running) break
            try { Thread.sleep(wait) } catch (_: InterruptedException) { }
            wait = minOf(wait * 2, 8000L)
        }
    }

    /**
     * Troca os canais: reconecta o fluxo para o servidor entregar os canais novos. Sem [urgent], espera a conexão ter
     * pelo menos 15 s, para não ficar reconectando.
     */
    fun setTopics(t: List<String>, urgent: Boolean = false) {
        topics = t
        if (!connected || t == live) return
        if (!urgent && System.currentTimeMillis() - since < 15_000L) return
        try { conn?.disconnect() } catch (_: Exception) { }
    }

    /** Envia um pacote para todos que ouvem o canal [topic] agora (lugar ou galera). */
    fun sendTopic(topic: String, bytes: ByteArray, onFail: () -> Unit) = post("$base/v1/crew?g=$topic&p=$pseudo&t=$token", bytes, onFail)   // /v1/crew = mesmo endpoint de /v1/topic

    /** Envia a [to]. Se falhar, chama [onFail] (o Hub guarda e tenta de novo). */
    fun send(to: String, bytes: ByteArray, onFail: () -> Unit) = post("$base/v1/send?to=$to&p=$pseudo&t=$token", bytes, onFail)

    private fun post(url: String, bytes: ByteArray, onFail: () -> Unit) {
        try {
            out.execute {
                var ok = false
                try {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 8000; c.readTimeout = 8000
                    c.setFixedLengthStreamingMode(bytes.size)
                    c.outputStream.use { it.write(bytes) }
                    val code = c.responseCode
                    ok = code in 200..299
                    if (url.contains("/v1/crew?")) { if (code == 404) topicsMissing = true else if (ok) topicsMissing = false }
                    c.disconnect()
                } catch (e: Exception) { NetLog.log("repasse envio: ${e.message}") }
                if (!ok) onFail()
            }
        } catch (_: Exception) { onFail() }
    }

    companion object {
        /** Servidor de repasse (VPS). Só recebe pacotes já cifrados, canais (resumos) e contagens anônimas de lugares. */
        const val DEFAULT_URL = "https://srv2189090.hstgr.cloud"
        fun baseUrl(): String = com.esquemaon.Prefs.getString("relay_url", DEFAULT_URL)
        /** Só o nome do servidor (para mostrar ao usuário onde o app se conecta). */
        fun host(): String = try { java.net.URL(baseUrl()).host } catch (_: Exception) { baseUrl() }
        /** Segredo do aparelho: prova que o apelido da noite é dele. Fica só neste celular. */
        fun token(): String = com.esquemaon.Prefs.getString("relay_token", "").ifEmpty {
            ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { b -> "%02x".format(b) }
                .also { v -> com.esquemaon.Prefs.putString("relay_token", v) }
        }
    }
}
