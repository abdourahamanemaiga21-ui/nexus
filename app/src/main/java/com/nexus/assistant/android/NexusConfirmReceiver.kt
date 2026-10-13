package com.nexus.assistant.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Boutons « Confirmer » / « Annuler » de la notification de confirmation :
 * la demande arrive donc aussi quand Nexus est en arrière-plan, et elle est
 * résolue depuis la notification sans rouvrir l'application.
 *
 * Si aucune confirmation n'est en attente (agent terminé), la réponse n'est
 * pas inventée : [ConfirmationRelay.answer] retourne false et la notification
 * est simplement retirée.
 */
class NexusConfirmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val accepted = intent.getBooleanExtra(EXTRA_ACCEPT, false)
        ConfirmationRelay.answer(accepted)
        NotificationHelper.cancelConfirmation(context)
    }

    companion object {
        const val EXTRA_ACCEPT = "extra_accept"

        /** Intent d'un bouton de confirmation (id distinct pour ne pas s'écraser). */
        fun answerIntent(context: Context, accepted: Boolean): PendingIntent {
            val intent = Intent(context, NexusConfirmReceiver::class.java).apply {
                putExtra(EXTRA_ACCEPT, accepted)
                // Deux actions distinctes (accepter/refuser) : deux id de PendingIntent.
                action = "${context.packageName}.CONFIRM_${if (accepted) "YES" else "NO"}"
            }
            return PendingIntent.getBroadcast(
                context,
                if (accepted) REQUEST_YES else REQUEST_NO,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private const val REQUEST_YES = 2001
        private const val REQUEST_NO = 2002
    }
}
