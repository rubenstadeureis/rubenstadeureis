package com.rubens.corrida

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Serviço em primeiro plano que mede os km rodados pelo GPS durante o turno.
 * Filtra leituras imprecisas e saltos impossíveis pra não inflar a quilometragem.
 */
class TrackingService : Service(), LocationListener {

    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        private const val CHANNEL = "turno"
        private const val NOTIF_ID = 1

        private val _km = MutableStateFlow(0.0)
        val km: StateFlow<Double> = _km
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        fun start(ctx: Context) {
            val i = Intent(ctx, TrackingService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, TrackingService::class.java).setAction(ACTION_STOP))
        }
    }

    private lateinit var db: Db
    private lateinit var settings: Settings
    private var shiftId = -1L
    private var last: Location? = null
    private var lastNotifKm = -1.0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        db = Db.get(this)
        settings = Settings(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Turno em andamento", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finishShift()
            return START_NOT_STICKY
        }
        // ACTION_START, ou reinício pelo sistema (intent nulo): retoma o turno ativo se houver
        val existing = settings.activeShiftId.takeIf { it > 0 }?.let { db.shift(it) }?.takeIf { it.end == null }
        if (existing != null) {
            shiftId = existing.id
            _km.value = existing.km
        } else if (intent?.action == ACTION_START) {
            shiftId = db.startShift(System.currentTimeMillis())
            settings.activeShiftId = shiftId
            _km.value = 0.0
        } else {
            stopSelf()
            return START_NOT_STICKY
        }
        _running.value = true
        goForeground()
        requestLocation()
        return START_STICKY
    }

    private fun goForeground() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Turno rodando")
            .setContentText("${num(_km.value)} km medidos pelo GPS")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun requestLocation() {
        val lm = getSystemService(LocationManager::class.java)
        try {
            lm.removeUpdates(this)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 5f, this, Looper.getMainLooper())
        } catch (e: SecurityException) {
            stopSelf()
        }
    }

    override fun onLocationChanged(loc: Location) {
        if (loc.hasAccuracy() && loc.accuracy > 25f) return
        val prev = last
        if (prev == null) { last = loc; return }
        val d = prev.distanceTo(loc).toDouble()
        val dt = (loc.time - prev.time) / 1000.0
        if (dt <= 0) return
        val speed = d / dt
        when {
            speed > 45.0 -> { last = loc; return }       // > 160 km/h: salto de GPS, descarta
            d < 8.0 -> return                            // parado / ruído: espera acumular
        }
        last = loc
        _km.value += d / 1000.0
        db.updateShiftKm(shiftId, _km.value)
        if (_km.value - lastNotifKm >= 0.1) {
            lastNotifKm = _km.value
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        }
    }

    @Deprecated("API antiga")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun finishShift() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        val id = if (shiftId > 0) shiftId else settings.activeShiftId
        if (id > 0) {
            db.updateShiftKm(id, _km.value.takeIf { shiftId > 0 } ?: (db.shift(id)?.km ?: 0.0))
            db.endShift(id, System.currentTimeMillis())
        }
        settings.activeShiftId = -1L
        shiftId = -1L
        last = null
        _running.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        super.onDestroy()
    }
}
