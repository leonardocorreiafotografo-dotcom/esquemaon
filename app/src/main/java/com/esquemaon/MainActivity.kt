package com.esquemaon

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.esquemaon.ui.AppRoot
import com.esquemaon.ui.EsquemaTheme
import com.esquemaon.ui.btPerms

class MainActivity : ComponentActivity() {
    override fun onResume() { super.onResume(); Session.foreground = true; Session.refreshRadar() }
    override fun onPause() { super.onPause(); Session.foreground = false }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getIntExtra("tab", -1).takeIf { it >= 0 }?.let { Session.openTab(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        // guarda o erro que derrubar o app; aparece nas ferramentas de teste (Eu › Ajustes, depois de liberar)
        val antigo = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, ex ->
            try { Prefs.putStringNow("last_crash", (ex.javaClass.name + ": " + ex.message + "\n" + ex.stackTrace.take(14).joinToString("\n") + (ex.cause?.let { "\nCausa: " + it.javaClass.name + ": " + it.message + "\n" + it.stackTrace.take(8).joinToString("\n") } ?: "")).take(2500)) } catch (_: Throwable) { }
            antigo?.uncaughtException(t, ex)
        }
        Session.init(this)
        // núcleo liga já (internet: galeras, lugares, repasse); o Bluetooth só se a permissão já foi dada
        val bleOk = btPerms().filter { !it.endsWith("POST_NOTIFICATIONS") }.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        Session.start(ble = bleOk)
        intent?.getIntExtra("tab", -1)?.takeIf { it >= 0 }?.let { Session.openTab(it) }
        setContent { EsquemaTheme { AppRoot() } }
    }
}
