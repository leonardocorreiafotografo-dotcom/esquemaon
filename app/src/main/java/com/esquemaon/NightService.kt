package com.esquemaon

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * Mantém o app ligado com a tela apagada (aviso fixo e discreto): o GPS segue atualizando a posição do radar e a conexão
 * com o servidor segue recebendo esquemas e mensagens da galera. Só liga com a permissão de localização dada.
 */
class NightService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !Places.hasPerm(this)) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, getString(R.string.svc_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.svc_text))
            .setOngoing(true).setContentIntent(open).setPriority(NotificationCompat.PRIORITY_LOW).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(1, n)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }     // Android recusou (ex.: app em segundo plano)
        return START_STICKY
    }

    companion object {
        const val CH = "lugar"
        const val ACTION_STOP = "stop"
        fun start(c: Context) {
            val i = Intent(c, NightService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (_: Exception) { }
        }
        fun stop(c: Context) { try { c.startService(Intent(c, NightService::class.java).setAction(ACTION_STOP)) } catch (_: Exception) { } }
    }
}
