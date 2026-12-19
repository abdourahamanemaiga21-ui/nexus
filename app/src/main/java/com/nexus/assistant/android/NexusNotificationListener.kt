package com.nexus.assistant.android

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Partie 6 — lecture des notifications, application par application.
 *
 * Android n'expose les notifications qu'à un service que l'utilisateur
 * autorise explicitement (Réglages → Accès aux notifications). Nexus en garde
 * un tampon court en mémoire (jamais sur disque) et ne lit que sur demande
 * (« lis mes notifications WhatsApp »).
 *
 * Limite honnête : les notifications supprimées avant la lecture ne sont plus
 * disponibles ; les notifications « silencieuses » de certaines surcouches
 * MIUI peuvent ne jamais être transmises au service.
 */
class NexusNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence("android.text")
            ?: extras.getCharSequence("android.bigText"))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        val app = packageLabel(sbn.packageName)
        val entry = NexusNotification(app = app, title = title, text = text)
        synchronized(buffer) {
            // Dédoublonne la même notification repostée (mise à jour de texte).
            buffer.removeAll { it.app == entry.app && it.title == entry.title && it.text == entry.text }
            buffer.add(0, entry)
            while (buffer.size > MAX) buffer.removeAt(buffer.lastIndex)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    private fun packageLabel(pkg: String): String = try {
        val pm = packageManager
        val label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        label.ifBlank { pkg }
    } catch (_: Exception) {
        pkg
    }

    companion object {
        const val MAX = 64
        private val buffer = mutableListOf<NexusNotification>()

        /** Notifications récentes, plus récentes d'abord. */
        fun recent(): List<NexusNotification> = synchronized(buffer) { buffer.toList() }

        fun clear() = synchronized(buffer) { buffer.clear() }

        /**
         * Vrai si Nexus figure dans la liste des écouteurs autorisés par
         * Android. On interroge Settings.Secure : c'est la source de vérité
         * système, pas un drapeau interne.
         */
        fun enabled(context: Context): Boolean = try {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            ).orEmpty()
            val component = ComponentName(context, NexusNotificationListener::class.java)
            flat.contains(component.flattenToString()) || flat.contains(component.flattenToShortString())
        } catch (_: Exception) {
            false
        }
    }
}
