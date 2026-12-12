package com.esquemaon

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * A versão por link (PWA) dentro do app: o app é um atalho para o endereço do servidor, então toda atualização do site
 * já vale na próxima abertura, como no navegador. O WebView fica VIVO enquanto o processo existir (o serviço mantém o
 * processo), mesmo sem tela: assim o radar segue por até 30 min com a tela apagada (quem controla esse limite é a própria página).
 */
object WebHolder {
    const val BASE = "https://srv2189090.hstgr.cloud"
    const val START = "$BASE/app/"
    private val main = Handler(Looper.getMainLooper())
    private var view: WebView? = null
    @Volatile var visible = false          // a tela do app está à frente
    @Volatile var hiddenSince = 0L         // desde quando a tela não está à frente (0 = está)

    @SuppressLint("SetJavaScriptEnabled")
    fun get(app: Context): WebView {
        view?.let { return it }
        val w = WebView(MutableContextWrapper(app.applicationContext))
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            setGeolocationEnabled(true)
            userAgentString = userAgentString + " EsquemaOnApp/1"
            allowFileAccess = false
            allowContentAccess = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        w.addJavascriptInterface(Bridge(app.applicationContext), "EsquemaOnAndroid")
        w.loadUrl(START)
        view = w
        return w
    }

    /** Roda um trecho de JavaScript na página (de qualquer thread). */
    fun js(code: String) { main.post { try { view?.evaluateJavascript(code, null) } catch (_: Exception) { } } }

    fun pushLoc(lat: Double, lng: Double, acc: Float) {
        js("window.__nativeLoc&&window.__nativeLoc($lat,$lng,$acc)")
    }

    /** A ponte que a página usa (só existe aqui dentro). */
    class Bridge(private val c: Context) {
        @JavascriptInterface fun version(): String = "1"
        @JavascriptInterface fun keepAlive(on: Boolean) { if (on) WebService.start(c) else WebService.stop(c) }
        @JavascriptInterface fun notify(title: String, text: String, tag: String) {
            if (visible) return                                    // a tela está à frente: a página mesma avisa
            Notify.web(c, title.take(60), text.take(120), tag.take(20))
        }
    }
}
