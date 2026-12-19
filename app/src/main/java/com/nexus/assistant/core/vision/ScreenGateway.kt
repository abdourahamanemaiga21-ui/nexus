package com.nexus.assistant.core.vision

/**
 * Vision écran — contrat pur (Phase Accessibilité).
 *
 * L'implémentation Android (AccessibilityService) décrit COMMENT lire et
 * toucher l'écran des autres applications ; le cerveau ne dépend que de
 * cette interface. Null/empty = information honnêtement indisponible
 * (service désactivé, écran verrouillé…), jamais d'exception.
 */
interface ScreenGateway {

    /** true si l'accessibilité Nexus est active (l'utilisateur l'a activée). */
    fun isAvailable(): Boolean

    /** Nom de l'application affichée à l'écran, ou null. */
    fun currentAppName(): String?

    /**
     * Identifiant (package) de l'application affichée à l'écran, ou null.
     *
     * Sert à NE JAMAIS injecter l'écran de Nexus lui-même dans le contexte
     * envoyé à l'IA : sinon Nexus relit sa propre conversation, y retrouve un
     * ancien message (par exemple sur l'accès au calendrier) et le répète à
     * chaque question — la boucle « il n'a pas accès à l'agenda ».
     */
    fun currentPackageName(): String? = null

    /** Texte visible à l'écran (tronqué à [maxChars]), ou null. */
    fun readScreenText(maxChars: Int = 1500): String?

    /** Touche l'élément visible dont le texte correspond à [label]. */
    fun tapOn(label: String): Boolean

    /** Défilement de l'écran courant. */
    fun scroll(forward: Boolean = true): Boolean

    /** Action globale : retour, accueil, apps récentes. */
    fun globalAction(kind: ScreenAction): Boolean
}

enum class ScreenAction { BACK, HOME, RECENTS, /** Verrouillage de l'écran (Android 9+, accessibilité uniquement). */ LOCK }
