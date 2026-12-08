package com.esquemaon.mesh

import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Cliente do servidor de repasse: pacotes JÁ cifrados vão e vêm pela internet (rápido), enquanto o Bluetooth fica só para
 * saber quem está perto. O servidor não consegue ler nada.
 */
class Relay(private val base: String, private val pseudo: String, private val token: String, private val onPacket: (ByteArray) -> Unit) {
    @Volatile var connected = false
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
                val c = URL("$base/v1/stream?p=$pseudo&t=$token").openConnection() as HttpURLConnection
                conn = c
                c.connectTimeout = 10_000; c.readTimeout = 70_000
                c.setRequestProperty("Accept", "text/event-stream")
                if (c.responseCode != 200) throw java.io.IOException("http ${c.responseCode}")
                connected = true; wait = 1000L
                BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { r ->
                    while (running) {
                        val line = r.readLine() ?: break
                        if (line.startsWith("data: ")) {
                            try { onPacket(Base64.decode(line.substring(6), Base64.DEFAULT)) } catch (_: Exception) { }
                        }
                    }
                }
            } catch (e: Exception) {
                MeshState.log("repasse: ${e.message}")
            }
            connected = false
            if (!running) break
            try { Thread.sleep(wait) } catch (_: InterruptedException) { }
            wait = minOf(wait * 2, 8000L)
        }
    }

    /** Envia a [to]. Se falhar, chama [onFail] (o Hub tenta pelo Bluetooth). */
    fun send(to: String, bytes: ByteArray, onFail: () -> Unit) {
        try {
            out.execute {
                var ok = false
                try {
                    val c = URL("$base/v1/send?to=$to&p=$pseudo&t=$token").openConnection() as HttpURLConnection
                    c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 8000; c.readTimeout = 8000
                    c.setFixedLengthStreamingMode(bytes.size)
                    c.outputStream.use { it.write(bytes) }
                    ok = c.responseCode in 200..299
                    c.disconnect()
                } catch (e: Exception) { MeshState.log("repasse envio: ${e.message}") }
                if (!ok) onFail()
            }
        } catch (_: Exception) { onFail() }
    }

    companion object {
        const val DEFAULT_URL = "https://srv2189090.hstgr.cloud"
        fun baseUrl(): String = com.esquemaon.Prefs.getString("relay_url", DEFAULT_URL)
        /** Segredo do aparelho: prova que o apelido da noite é dele. Fica só neste celular. */
        fun token(): String = com.esquemaon.Prefs.getString("relay_token", "").ifEmpty {
            ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { b -> "%02x".format(b) }
                .also { v -> com.esquemaon.Prefs.putString("relay_token", v) }
        }
    }
}
