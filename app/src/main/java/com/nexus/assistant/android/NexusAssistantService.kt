package com.nexus.assistant.android

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat

/**
 * Phase Arrière-plan — service premier plan « assistant actif ».
 *
 * Maintient Nexus vivant en arrière-plan (rappels, minuteurs, agent)
 * avec une notification persistante discrète. Activé depuis les réglages
 * (toggle « Assistant actif »), arrêté par le même toggle.
 */
class NexusAssistantService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Un service d'arrière-plan qui échoue (notification refusée, type de
        // service restreint par le système) ne doit JAMAIS faire tomber
        // l'application au premier plan : on s'arrête proprement.
        return try {
            NotificationHelper.ensureChannels(this)
            val notification = NotificationHelper.serviceNotification(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(ID, notification)
            }
            START_STICKY
        } catch (e: Exception) {
            running = false
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        const val ID = 1

        /** État courant (diagnostic UI ; process-local). */
        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, NexusAssistantService::class.java),
                )
            } catch (_: Exception) {
                // Android 15+ peut restreindre les services au démarrage :
                // l'utilisateur est averti via les réglages, jamais de crash.
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, NexusAssistantService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
