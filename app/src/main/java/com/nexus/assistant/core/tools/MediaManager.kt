package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult

/**
 * Phase H — contrôle du média courant (pause, reprise, suivant, précédent)
 * via les sessions média Android (MediaController côté implémentation).
 * Pas de lecteur propriétaire : Nexus pilote ce que les apps exposent.
 * Gateway null = indisponible en JVM. Si aucune session contrôlable
 * n'existe, le résultat le dit honnêtement, sans crash.
 */
class MediaManager(
    private val gateway: MediaControllerGateway? = null,
) : NexusTool {

    override val name: String = "MediaManager"
    override val supportedIntents: Set<NexusIntent> = setOf(
        NexusIntent.MEDIA,
        NexusIntent.MEDIA_PLAY,
        NexusIntent.MEDIA_PAUSE,
        NexusIntent.MEDIA_NEXT,
        NexusIntent.MEDIA_PREVIOUS,
    )
    override val isAvailable: Boolean get() = gateway != null

    override suspend fun execute(action: NexusAction): ToolResult {
        val gw = gateway ?: return ToolResult.Unavailable(
            "$name n'est pas encore branché sur Android : action non exécutée.",
        )
        return try {
            val command = commandFor(action.intent)
                ?: return ToolResult.Failure("Je ne sais pas faire cette action média.")
            val session = gw.activeSession()
            if (session == null) {
                if (!gw.canControlWithoutSession()) {
                    return ToolResult.NotFound("Nexus ne trouve aucune session média contrôlable.")
                }
                // Contrôle best-effort via touches média système : honnête.
                return if (gw.sendCommand(null, command)) {
                    ToolResult.Success(mediaDoneText(action.intent))
                } else {
                    ToolResult.NotFound("Nexus ne trouve aucune session média contrôlable.")
                }
            }
            if (gw.sendCommand(session, command)) {
                ToolResult.Success(mediaDoneText(action.intent))
            } else {
                ToolResult.Failure("La session média a refusé cette commande.")
            }
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired("Android refuse ce contrôle média : permission nécessaire.", "android.permission.INTERNET")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu contrôler le média.", e.message)
        }
    }

    private fun commandFor(intent: NexusIntent): String? = when (intent) {
        NexusIntent.MEDIA_PLAY, NexusIntent.MEDIA -> "play"
        NexusIntent.MEDIA_PAUSE -> "pause"
        NexusIntent.MEDIA_NEXT -> "skipToNext"
        NexusIntent.MEDIA_PREVIOUS -> "skipToPrevious"
        else -> null
    }

    private fun mediaDoneText(intent: NexusIntent): String = when (intent) {
        NexusIntent.MEDIA_PAUSE -> "J'ai mis la musique en pause."
        NexusIntent.MEDIA_PLAY, NexusIntent.MEDIA -> "Je reprends la lecture."
        NexusIntent.MEDIA_NEXT -> "Piste suivante."
        NexusIntent.MEDIA_PREVIOUS -> "Piste précédente."
        else -> "C'est fait."
    }
}
