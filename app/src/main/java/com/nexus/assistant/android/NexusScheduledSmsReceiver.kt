package com.nexus.assistant.android

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Partie 6 — envoi réel d'un SMS différé.
 *
 * Programmée par AlarmManager depuis [NexusQuickAndroid.scheduleSms], l'alarme
 * réveille ce récepteur qui envoie le message via SmsManager. Si SEND_SMS
 * n'est pas accordé, rien n'est envoyé en silence : une notification explique
 * précisément quoi autoriser et le message reste dans la liste des rappels.
 */
class NexusScheduledSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val to = intent.getStringExtra(EXTRA_TO)?.trim().orEmpty()
        val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
        if (to.isEmpty()) return

        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            NotificationHelper.notifyReminder(
                context,
                id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                title = "SMS non envoyé",
                body = "Autorise les SMS pour Nexus, puis redemande : le message à $to n'est pas parti.",
            )
            return
        }

        try {
            val manager = if (android.os.Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(android.telephony.SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                android.telephony.SmsManager.getDefault()
            }
            if (manager == null) {
                NotificationHelper.notifyReminder(
                    context,
                    id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                    title = "SMS non envoyé",
                    body = "Le service SMS du téléphone n'est pas disponible.",
                )
                return
            }
            // Un SMS long est découpé par Android, jamais tronqué en silence.
            val parts = manager.divideMessage(body.ifBlank { " " })
            manager.sendMultipartTextMessage(to, null, parts, null, null)
            NotificationHelper.notifyReminder(
                context,
                id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                title = "SMS envoyé",
                body = "Message différé envoyé à $to.",
            )
        } catch (e: Exception) {
            NotificationHelper.notifyReminder(
                context,
                id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                title = "SMS non envoyé",
                body = "Android a refusé l'envoi : ${e.javaClass.simpleName}.",
            )
        }
    }

    companion object {
        const val EXTRA_TO = "sms_to"
        const val EXTRA_BODY = "sms_body"
    }
}
