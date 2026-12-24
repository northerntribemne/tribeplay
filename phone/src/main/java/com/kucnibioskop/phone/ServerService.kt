package com.kucnibioskop.phone

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kb.core.Net
import kotlinx.coroutines.*

/**
 * Server u prvom planu: radi i kad je ekran ugašen.
 * Drži Wi-Fi budnim, prima multicast (DLNA / otkrivanje) i periodično skenira foldere.
 */
class ServerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var multicast: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Engine.prefs(this).edit().putBoolean("enabled", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        Engine.prefs(this).edit().putBoolean("enabled", true).apply()
        val core = Engine.get(this)
        ServiceCompat.startForeground(
            this, 1, notification(core.settings.port),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        core.onActivity = { n -> onActivity(n) }
        if (saver) { releaseLocks(); acquireLocks(false); scheduleIdle() }   // kratko budan po pokretanju, pa spava
        else acquireLocks(true)
        if (!core.running) scope.launch {
            core.start()
            // skeniranje odmah, pa svakih sat vremena (u štedljivom režimu svakih 6 sati)
            while (isActive) {
                Engine.syncVolumes(this@ServerService, core)
                if (core.repo.folders().isNotEmpty()) core.library.scan()
                delay(if (saver) 6 * 60 * 60_000L else 60 * 60_000L)
            }
        }
        return START_STICKY
    }

    private fun notification(port: Int): Notification {
        val ip = Net.lanAddresses().firstOrNull() ?: "—"
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ServerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, App.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Tribe Play server radi")
            .setContentText("http://$ip:$port — televizori ga vide na mreži")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Zaustavi", stop)
            .build()
    }

    /** Štedljivi režim (podrazumijevano uključen): procesor i Wi-Fi budni samo dok neko nešto gleda/šalje. */
    private val saver get() = Engine.prefs(this).getBoolean("saver", true)
    private var idleJob: Job? = null

    /** Server javlja broj zahtjeva u toku: >0 → budi se; 0 → za 3 minuta mira pusti telefon da zaspi. */
    private fun onActivity(active: Int) {
        if (!saver) return
        if (active > 0) { idleJob?.cancel(); acquireLocks(false) } else scheduleIdle()
    }

    @Synchronized
    private fun scheduleIdle() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(3 * 60_000L)
            val n = Engine.get(this@ServerService).activeRequests.get()
            if (n == 0) releaseLocks()
        }
    }

    /** multicast = prijem DLNA/otkrivanja čak i u snu (troši bateriju) — samo kad štedljivi režim nije uključen. */
    @Synchronized
    private fun acquireLocks(multicastToo: Boolean) {
        if (wake?.isHeld != true) wake = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kb:server").apply { setReferenceCounted(false); acquire() }
        val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        if (wifi?.isHeld != true) wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "kb:wifi").apply { setReferenceCounted(false); acquire() }
        if (multicastToo && multicast?.isHeld != true) multicast = wm.createMulticastLock("kb:mc").apply { setReferenceCounted(false); acquire() }
    }

    @Synchronized
    private fun releaseLocks() {
        runCatching { if (wake?.isHeld == true) wake?.release() }; wake = null
        runCatching { if (wifi?.isHeld == true) wifi?.release() }; wifi = null
        runCatching { if (multicast?.isHeld == true) multicast?.release() }; multicast = null
    }

    override fun onDestroy() {
        scope.cancel()
        Engine.get(this).stopServices()
        releaseLocks()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "kb.stop"

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, ServerService::class.java))
        fun stop(ctx: Context) {
            Engine.prefs(ctx).edit().putBoolean("enabled", false).apply()
            ctx.stopService(Intent(ctx, ServerService::class.java))
        }
    }
}

/** Poslije paljenja telefona (ili ažuriranja aplikacije) — upali server ako je bio upaljen. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (Engine.prefs(ctx).getBoolean("enabled", false)) runCatching { ServerService.start(ctx) }
    }
}
