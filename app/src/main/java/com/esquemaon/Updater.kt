package com.esquemaon

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Lê o version.json publicado junto do APK: {"code":2,"name":"0.2.0"}. */
object VersionCheck {
    fun parse(json: String?): Pair<Int, String>? = try {
        val o = JSONObject(json ?: "")
        val c = o.optInt("code", -1)
        if (c <= 0) null else c to o.optString("name", c.toString())
    } catch (_: Exception) { null }

    fun isNewer(remoteCode: Int, localCode: Long): Boolean = remoteCode > localCode
}

/**
 * Atualização interna: o botão "Verificar atualização" consulta a versão publicada; se houver uma nova,
 * o app baixa o APK e abre o instalador do Android. Fora da Play Store o Android exige um toque em
 * "Instalar" (não existe instalação silenciosa). Antes de abrir o instalador conferimos se o APK novo
 * tem a mesma assinatura e o mesmo pacote, para a atualização instalar por cima sem apagar nada.
 *
 * Local da atualização: Release "latest" do repositório do projeto no GitHub.
 */
object Updater {
    const val REPO = "leonardocorreiafotografo-dotcom/esquemaon"
    private const val BASE = "https://github.com/$REPO/releases/download/latest/"
    private const val VERSION_URL = BASE + "version.json"
    private const val APK_URL = BASE + "EsquemaOn-release.apk"

    sealed class State {
        object Idle : State()
        object Checking : State()
        object UpToDate : State()
        data class Available(val code: Int, val name: String) : State()
        data class Downloading(val pct: Int) : State()
        data class Ready(val file: File, val name: String) : State()
        data class Failed(val msg: String) : State()
    }

    val state = MutableStateFlow<State>(State.Idle)

    fun localCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (_: Exception) { 0L }

    fun localName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) { "" }

    private fun open(url: String, connectMs: Int, readMs: Int): HttpURLConnection {
        var u = url
        for (i in 0 until 5) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.setRequestProperty("User-Agent", "EsquemaOn-Updater")
            val code = c.responseCode
            if (code in 300..399) {
                val next = c.getHeaderField("Location") ?: throw IllegalStateException("redirecionamento inválido")
                c.disconnect()
                u = next
                continue
            }
            if (code != 200) { c.disconnect(); throw IllegalStateException("HTTP $code") }
            return c
        }
        throw IllegalStateException("redirecionamentos demais")
    }

    private fun getText(url: String, max: Int): String {
        val c = open(url, 8000, 20000)
        try {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            c.inputStream.use { ins ->
                while (out.size() < max) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        } finally { c.disconnect() }
    }

    /** Consulta a versão publicada. Chamar fora da thread principal. */
    fun check(ctx: Context) {
        if (state.value is State.Downloading) return
        state.value = State.Checking
        try {
            val v = VersionCheck.parse(getText(VERSION_URL, 4096)) ?: throw IllegalStateException("version.json inválido")
            state.value = if (VersionCheck.isNewer(v.first, localCode(ctx))) State.Available(v.first, v.second) else State.UpToDate
        } catch (e: Exception) {
            state.value = State.Failed(e.message ?: "erro")
        }
    }

    /** Baixa o APK novo e confere se é nosso (mesma assinatura). Chamar fora da thread principal. */
    fun download(ctx: Context) {
        val av = state.value as? State.Available ?: return
        try {
            state.value = State.Downloading(0)
            val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
            val f = File(dir, "EsquemaOn.apk")
            val c = open(APK_URL, 10000, 30000)
            val total = c.contentLengthLong.takeIf { it > 0 } ?: 8_000_000L
            try {
                c.inputStream.use { ins ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(32 * 1024)
                        var got = 0L
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            got += n
                            if (got > 80_000_000L) throw IllegalStateException("arquivo grande demais")
                            state.value = State.Downloading(((got * 100) / total).toInt().coerceIn(0, 99))
                        }
                    }
                }
            } finally { c.disconnect() }
            if (!sameSigner(ctx, f)) {
                f.delete()
                throw IllegalStateException("o APK baixado não tem a assinatura deste app")
            }
            state.value = State.Ready(f, av.name)
        } catch (e: Exception) {
            state.value = State.Failed(e.message ?: "erro")
        }
    }

    @Suppress("DEPRECATION")
    private fun certs(ctx: Context, pkgFile: File?): Set<String> {
        val pm = ctx.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val pi = if (pkgFile == null) pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            else pm.getPackageArchiveInfo(pkgFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            pi?.signingInfo?.let { si -> if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory }
        } else {
            val pi = if (pkgFile == null) pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES)
            else pm.getPackageArchiveInfo(pkgFile.absolutePath, PackageManager.GET_SIGNATURES)
            pi?.signatures
        } ?: return emptySet()
        return sigs.map { s ->
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        }.toSet()
    }

    private fun sameSigner(ctx: Context, f: File): Boolean = try {
        val mine = certs(ctx, null)
        val theirs = certs(ctx, f)
        mine.isNotEmpty() && theirs.isNotEmpty() && mine.intersect(theirs).isNotEmpty() &&
            ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)?.packageName == ctx.packageName
    } catch (_: Exception) { false }

    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) { }
    }

    fun install(ctx: Context) {
        val r = state.value as? State.Ready ?: return
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", r.file)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }
}
