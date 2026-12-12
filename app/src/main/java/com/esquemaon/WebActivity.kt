package com.esquemaon

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * O EsquemaOn por link, dentro do app: um atalho para https://srv2189090.hstgr.cloud/app/ (atualiza sozinho, como o navegador),
 * com localização (GPS), câmera (prova de rosto) e avisos do Android. Links de convite abrem aqui dentro.
 */
class WebActivity : Activity() {
    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private var pendingGeo: Pair<String, GeolocationPermissions.Callback>? = null
    private var pendingCam: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        root = FrameLayout(this).apply { setBackgroundColor(0xFF0D0E12.toInt()) }
        setContentView(root)
        val w = WebHolder.get(this)
        (w.context as? MutableContextWrapper)?.baseContext = this
        (w.parent as? ViewGroup)?.removeView(w)
        root.addView(w, FrameLayout.LayoutParams(-1, -1))
        web = w
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.host == Uri.parse(WebHolder.BASE).host) return false          // o próprio app
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) { }   // WhatsApp, links de ingresso, mapas…
                return true
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (!r.isForMainFrame) return
                v.loadData("<body style='background:#0D0E12;color:#F4F4F6;font-family:sans-serif;text-align:center;padding:40px'><h2>Sem internet</h2><p>Tentando de novo…</p></body>", "text/html", "utf-8")
                v.postDelayed({ v.loadUrl(WebHolder.START) }, 5000)
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) {
                if (Places.hasPerm(this@WebActivity)) { cb.invoke(origin, true, false); return }
                pendingGeo = origin to cb; askLocation()
            }
            override fun onPermissionRequest(r: PermissionRequest) {
                if (r.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { r.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)); return }
                    pendingCam = r; requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM)
                } else r.deny()
            }
        }
        handle(intent, first = b == null)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTI)
        if (!Places.hasPerm(this)) askLocation()
    }

    private fun askLocation() = requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOC)

    /** Convite aberto por link (https://…/app/…#grupo=…): recarrega a página aqui dentro com o convite (o hash sozinho não recarregaria). */
    private fun handle(i: Intent?, first: Boolean) {
        val d = i?.data ?: return
        if (d.host != Uri.parse(WebHolder.BASE).host || d.path?.startsWith("/app") != true) return
        val frag = d.fragment?.takeIf { it.matches(Regex("[a-z]+=[0-9a-f]{16,40}")) }
        web?.loadUrl(WebHolder.START + "?o=" + System.currentTimeMillis() + (if (frag != null) "#$frag" else ""))
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handle(i, false) }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, res: IntArray) {
        val ok = res.isNotEmpty() && res.all { it == PackageManager.PERMISSION_GRANTED } || (code == REQ_LOC && Places.hasPerm(this))
        when (code) {
            REQ_LOC -> { pendingGeo?.let { (o, cb) -> cb.invoke(o, ok, false) }; pendingGeo = null }
            REQ_CAM -> { val r = pendingCam; pendingCam = null; if (ok) r?.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else r?.deny() }
        }
    }

    override fun onResume() {
        super.onResume(); WebHolder.visible = true; WebHolder.hiddenSince = 0L
        web?.onResume(); web?.resumeTimers()
    }

    override fun onPause() {
        WebHolder.visible = false; WebHolder.hiddenSince = System.currentTimeMillis()
        // com o serviço ligado o WebView segue rodando (radar com a tela apagada); sem ele, pausa para poupar bateria
        super.onPause()
    }

    override fun onStop() { super.onStop(); WebHolder.visible = false }

    override fun onDestroy() {
        (web?.parent as? ViewGroup)?.removeView(web)
        (web?.context as? MutableContextWrapper)?.baseContext = applicationContext
        super.onDestroy()
    }

    @Deprecated("voltar vai para o início do Android; o app segue vivo")
    override fun onBackPressed() { moveTaskToBack(true) }

    companion object { const val REQ_LOC = 11; const val REQ_CAM = 12; const val REQ_NOTI = 13 }
}
