package app.evlink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reprèn la connexió automàtica després de reiniciar el mòbil (si estava activada). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs(context)
        if (prefs.keepAlive && prefs.isConfigured()) {
            try {
                BikeService.start(context)
            } catch (_: Exception) {
                // Android pot bloquejar l'inici en segon pla; l'usuari ho pot activar obrint l'app.
            }
        }
    }
}
