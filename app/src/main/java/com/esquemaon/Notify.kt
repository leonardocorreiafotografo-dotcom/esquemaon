package com.esquemaon

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Avisos discretos: nunca mostram nome nem foto na tela bloqueada. */
object Notify {
    private const val CH = "avisos"

    fun show(c: Context, kind: String) {
        val (title, text) = when (kind) {
            "int" -> "Alguém se interessou por você" to "Abra Recebidos para ver o perfil e responder."
            "amgint" -> "Te fizeram um esquema" to "Um amigo apresentou alguém pra você. Veja em Recebidos."
            "amg" -> "Pedido de esquema de amigo" to "Um amigo quer te apresentar a alguém. Você decide."
            "acc" -> "Aceitaram seu interesse!" to "Abra o app para combinar o encontro."
            "msg" -> { if (Session.foreground) return; "Nova mensagem" to "Abra o app para responder o encontro." }
            "fill" -> "Um lugar que você acompanha encheu" to "Abra o app e veja onde está rolando."
            "go" -> "Encontro confirmado" to "Abra o app para combinar o ponto."
            else -> return
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Interesses e encontros", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(Prefs.getBool(Prefs.VIBRATE, true)); setSound(null, null)
        })
        val tab = if (kind == "go") 0 else 1
        val open = PendingIntent.getActivity(c, kind.hashCode(), Intent(c, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setAutoCancel(true).setContentIntent(open).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setColor(0xFF00E676.toInt()).build()
        try { NotificationManagerCompat.from(c).notify(100 + kind.hashCode() % 50, n) } catch (_: SecurityException) { }
    }
}
