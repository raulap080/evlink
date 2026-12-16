package app.evlink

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
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Servei que manté la connexió amb la moto, també amb l'app tancada. */
class BikeService : Service() {

    companion object {
        const val ACTION_STOP = "app.evlink.STOP"
        private const val CHANNEL = "bike"
        private const val NOTIF_ID = 1

        fun start(ctx: Context) {
            val i = Intent(ctx, BikeService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BikeService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var ble: BleClient? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs(this).keepAlive = false
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        val n = buildNotification("Buscant la moto…")
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ServiceCompat.startForeground(this, NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            BikeRepo.log("No s'ha pogut iniciar el servei: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        val prefs = Prefs(this)
        if (!prefs.isConfigured()) {
            BikeRepo.log("Falta configurar la moto o el VIN")
            stopSelf()
            return START_NOT_STICKY
        }
        if (ble == null) {
            ble = BleClient(applicationContext, scope).also { it.start(prefs.address, prefs.vin) }
            scope.launch {
                BikeRepo.state
                    .map { s -> Triple(s.link, s.message, s.soc) }
                    .distinctUntilChanged()
                    .collect { (link, msg, soc) ->
                        val text = when (link) {
                            Link.CONNECTED -> if (soc != null) "Connectada · bateria $soc %" else "Connectada"
                            else -> msg
                        }
                        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
                    }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ble?.stop()
        ble = null
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Connexió amb la moto", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BikeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("EVLink")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Aturar", stop)
            .build()
    }
}
