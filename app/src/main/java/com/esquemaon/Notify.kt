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
            "int" -> R.string.n_int_t to R.string.n_int_d
            "amgint" -> R.string.n_amgint_t to R.string.n_amgint_d
            "amg" -> R.string.n_amg_t to R.string.n_amg_d
            "acc" -> R.string.n_acc_t to R.string.n_acc_d
            "msg" -> { if (Session.foreground) return; R.string.n_msg_t to R.string.n_msg_d }
            "fill" -> R.string.n_fill_t to R.string.n_fill_d
            "go" -> R.string.n_go_t to R.string.n_go_d
            "pt" -> { if (Session.foreground) return; R.string.n_pt_t to R.string.n_pt_d }
            else -> return
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, c.getString(R.string.n_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(Prefs.getBool(Prefs.VIBRATE, true)); setSound(null, null)
        })
        val tab = when (kind) { "fill" -> 0; "pt" -> 1; else -> 2 }      // Radar, Galera ou Esquemas
        val open = PendingIntent.getActivity(c, kind.hashCode(), Intent(c, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle(c.getString(title)).setContentText(c.getString(text))
            .setAutoCancel(true).setContentIntent(open).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setColor(0xFF00E676.toInt()).build()
        try { NotificationManagerCompat.from(c).notify(100 + kind.hashCode() % 50, n) } catch (_: SecurityException) { }
    }

    /** Aviso vindo da página (versão por link dentro do app): título e texto já montados, sem nome nem foto. */
    fun web(c: Context, title: String, text: String, tag: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, c.getString(R.string.n_channel), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(c, tag.hashCode(), Intent(c, WebActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setAutoCancel(true).setContentIntent(open).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setColor(0xFF00E676.toInt()).build()
        try { NotificationManagerCompat.from(c).notify(200 + (tag.hashCode() and 0x3f), n) } catch (_: SecurityException) { }
    }
}
