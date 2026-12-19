package com.nexus.assistant.voice

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.nexus.assistant.android.NotificationHelper

/**
 * Service premier plan du **mode appel continu** : il ne fait pas de
 * reconnaissance lui-même (elle appartient à [VoiceSession], dans le
 * processus de l'application), il garantit la chose qui manquait :
 *
 *  - le micro reste déclaré **ouvert et en usage** pendant toute la
 *    conversation, y compris pendant que Nexus parle, grâce au type de
 *    premier plan `microphone` — Android ne peut donc pas geler ni suspendre
 *    le processus, et la consommation est celle, assumée, d'un appel ;
 *  - une notification claire et persistante dit ce qui se passe
 *    (« Nexus écoute en continu ») et propose **Terminer**, geste unique pour
 *    arrêter la conversation — puisque rien d'autre ne l'arrête.
 *
 * Aucun démarrage caché : le service n'est lancé que par une action de
 * l'utilisateur (bouton micro / bascule « appel continu ») et s'arrête dès
 * que la conversation se termine, même depuis la notification.
 */
class VoiceCallService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // « Terminer » depuis la notification : même chemin que le bouton
            // STOP de l'écran, puis arrêt du service.
            onStopRequested?.invoke()
            stopFromSelf()
            return START_NOT_STICKY
        }

        // Un échec de mise au premier plan (type restreint par la surcouche,
        // notification refusée) ne doit jamais faire tomber l'application :
        // la conversation continue, seule la notification manque.
        return try {
            NotificationHelper.ensureChannels(this)
            val notification = NotificationHelper.callNotification(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(ID, notification)
            }
            START_NOT_STICKY
        } catch (_: Exception) {
            running = false
            stopSelf()
            START_NOT_STICKY
        }
    }

    /** Met à jour le texte de la notification (tour en cours, mode). */
    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun stopFromSelf() {
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    companion object {
        /** Identifiant de notification du mode appel (jamais réutilisé ailleurs). */
        const val ID = 4

        const val ACTION_STOP = "com.nexus.assistant.action.STOP_CALL"

        /** Notification « Terminer » : pilote l'arrêt réel dans l'application. */
        @Volatile
        var onStopRequested: (() -> Unit)? = null

        @Volatile
        var running: Boolean = false
            private set

        /** Démarre (ou rafraîchit) le premier plan micro. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, VoiceCallService::class.java),
                )
            } catch (_: Exception) {
                // Android 14+ peut refuser le démarrage hors premier plan :
                // la conversation se poursuit dans l'application.
            }
        }

        /** Arrête le premier plan (fin de conversation, STOP, libération). */
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, VoiceCallService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
