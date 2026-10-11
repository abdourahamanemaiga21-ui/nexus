package com.nexus.assistant.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nexus.assistant.core.local.NexusStore

/**
 * Phase Arrière-plan — re-programmation des rappels après redémarrage.
 *
 * AlarmManager ne survit pas au reboot : ce receveur relit les rappels
 * persistés (NexusStore) et re-programme uniquement ceux encore futurs.
 * Permission RECEIVE_BOOT_COMPLETED déclarée dans le manifest.
 */
class NexusBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        try {
            val store = NexusStore(PrefsKeyValueStore(context))
            val scheduler = AndroidGateways.AndroidReminderScheduler(context)
            var nextId = 3000
            val now = System.currentTimeMillis()

            store.snapshot.reminders
                .filter { it.whenMillis > now }
                .forEach { reminder ->
                    scheduler.schedule(
                        id = nextId++,
                        fireAtMillis = reminder.whenMillis,
                        title = "Nexus",
                        body = "Rappel : ${reminder.text}",
                    )
                }
        } catch (_: Exception) {
            // Un échec de re-programmation ne doit jamais faire planter le boot.
        }
    }
}
