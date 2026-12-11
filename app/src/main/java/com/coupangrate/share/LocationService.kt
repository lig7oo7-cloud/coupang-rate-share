package com.coupangrate.share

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
import android.os.IBinder
import android.os.Looper

/**
 * 배달 중에만 켜지는 GPS 기록 서비스. 알림이 떠 있는 동안 7초 간격으로 위치를 받는다.
 * 진행 중 배달이 없거나 [앱 종료]를 누르면 스스로 꺼진다.
 */
class LocationService : Service(), LocationListener {
    private var lm: LocationManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService 로 불렸으면 바로 startForeground 해야 하므로 먼저 알림부터 띄운다.
        try {
            startAsForeground()
        } catch (e: Exception) {
            // 위치 권한이 없거나 안드로이드가 막으면 여기로 온다.
            lastError = "GPS를 시작하지 못했어요: 위치 권한을 확인해 주세요"
            stopEverything()
            return START_NOT_STICKY
        }
        if (Store(this).paused || TripRepo.openTrips(this).isEmpty()) {
            stopEverything()
            return START_NOT_STICKY
        }
        if (lm == null) startUpdates()
        return START_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "배달 거리 기록", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, TripsActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("배달 거리 기록 중")
            .setContentText("실제로 달린 거리를 재고 있어요")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        if (!hasLocation(this)) { lastError = "위치 권한이 없어요"; stopEverything(); return }
        val m = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm = m
        lastError = null
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            runCatching {
                if (m.isProviderEnabled(p)) m.requestLocationUpdates(p, INTERVAL_MS, 0f, this, Looper.getMainLooper())
            }
        }
    }

    override fun onLocationChanged(loc: Location) {
        // 네트워크 위치는 GPS가 안 잡힐 때만 쓴다 (정확도가 낮다).
        if (loc.provider == LocationManager.NETWORK_PROVIDER &&
            System.currentTimeMillis() - lastGpsMs < INTERVAL_MS * 3) return
        if (loc.provider == LocationManager.GPS_PROVIDER) lastGpsMs = System.currentTimeMillis()
        if (Store(this).paused) { stopEverything(); return }
        TripRepo.addPoint(this, GeoPoint(loc.latitude, loc.longitude, loc.accuracy, loc.time))
        if (TripRepo.openTrips(this).isEmpty()) stopEverything()
    }

    @Deprecated("old API")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private var lastGpsMs = 0L

    private fun stopEverything() {
        lm?.removeUpdates(this)
        lm = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        lm?.removeUpdates(this)
        lm = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "trip"
        private const val NOTIF_ID = 7
        private const val INTERVAL_MS = 7000L
        @Volatile var lastError: String? = null

        fun hasLocation(ctx: Context) =
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun hasBackground(ctx: Context) = Build.VERSION.SDK_INT < 29 ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** 진행 중 배달이 있으면 켠다. */
        fun sync(ctx: Context) {
            val want = !Store(ctx).paused && TripRepo.openTrips(ctx).isNotEmpty()
            val i = Intent(ctx, LocationService::class.java)
            try {
                if (want) ctx.startForegroundService(i) else ctx.stopService(i)
            } catch (e: Exception) {
                lastError = "GPS를 시작하지 못했어요: 앱을 한 번 열어 주세요"
            }
        }
    }
}
