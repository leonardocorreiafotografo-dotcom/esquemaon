package com.esquemaon

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

/**
 * Mantém o processo vivo e o GPS ligado com a tela apagada (aviso fixo e discreto), para o radar, os chamados e as
 * atualizações continuarem. Limite de 30 min com a tela apagada: depois disso o serviço para sozinho e é preciso abrir o app
 * de novo (a página também para antes, e o servidor tira a pessoa do radar). A visibilidade tem limite ainda menor, no servidor.
 */
class WebService : Service() {
    private var lm: LocationManager? = null
    private val h = Handler(Looper.getMainLooper())
    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) { WebHolder.pushLoc(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 30f) }
        @Deprecated("antigo") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }
    private val check = object : Runnable {
        override fun run() {
            val since = WebHolder.hiddenSince
            if (since > 0 && System.currentTimeMillis() - since > LIMIT_MS) { stopSelf(); return }   // passou de 30 min com a tela apagada
            h.postDelayed(this, 30_000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !Places.hasPerm(this)) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, getString(R.string.svc_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, WebActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.svc_text))
            .setOngoing(true).setContentIntent(open).setPriority(NotificationCompat.PRIORITY_LOW).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(1, n)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }     // o Android recusou (app em segundo plano sem permissão)
        startLocation()
        h.removeCallbacks(check); h.postDelayed(check, 30_000)
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (lm != null) return
        val m = getSystemService(Context.LOCATION_SERVICE) as LocationManager; lm = m
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        try {
            if (fine && m.isProviderEnabled(LocationManager.GPS_PROVIDER)) m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5_000L, 5f, listener, Looper.getMainLooper())
            else if (m.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) m.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 10f, listener, Looper.getMainLooper())
        } catch (_: Exception) { }
    }

    override fun onDestroy() {
        h.removeCallbacks(check)
        try { lm?.removeUpdates(listener) } catch (_: Exception) { }
        lm = null
        super.onDestroy()
    }

    companion object {
        const val CH = "lugar"
        const val ACTION_STOP = "stop"
        const val LIMIT_MS = 31 * 60_000L
        fun start(c: Context) {
            val i = Intent(c, WebService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (_: Exception) { }
        }
        fun stop(c: Context) { try { c.startService(Intent(c, WebService::class.java).setAction(ACTION_STOP)) } catch (_: Exception) { } }
    }
}
