package com.nexus.assistant.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.NexusStore

/**
 * Partie 6 — surveillance de la batterie.
 *
 * Android diffuse ACTION_BATTERY_LOW/OK et ACTION_BATTERY_CHANGED. Nexus ne
 * sonde rien en continu : il écoute ces diffusions système et alerte une seule
 * fois par décharge, au seuil choisi par l'utilisateur. Si le seuil n'est pas
 * atteint, aucun bruit n'est produit.
 */
class NexusBatteryGuardReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val store = try {
            NexusStore(PrefsKeyValueStore(context))
        } catch (_: Exception) {
            return
        }
        val threshold = store.snapshot.settings.batteryGuard ?: return
        val french = store.snapshot.settings.locale == Locale.FR

        val level = when (intent.action) {
            Intent.ACTION_BATTERY_LOW -> 15
            else -> {
                val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?: return
                val raw = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (raw < 0 || scale <= 0) return
                raw * 100 / scale
            }
        }
        if (level > threshold) return

        NotificationHelper.notifyReminder(
            context,
            id = BATTERY_ID,
            title = if (french) "Batterie à $level %" else "Battery at $level%",
            body = if (french) {
                "Seuil de $threshold % atteint. Pense à activer l'économie d'énergie " +
                    "(Réglages → Batterie → Économiseur) et à fermer les applications lourdes."
            } else {
                "Threshold of $threshold% reached. Consider battery saver " +
                    "(Settings → Battery → Saver) and closing heavy apps."
            },
        )
    }

    private companion object {
        const val BATTERY_ID = 7700
    }
}
