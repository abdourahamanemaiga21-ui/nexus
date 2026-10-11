package com.nexus.assistant.ui.vocal

import com.nexus.assistant.core.local.CoreState

/**
 * Libellé majuscules affiché sous l'orbe (FR) : EN ATTENTE, ÉCOUTE, RÉFLEXION,
 * PAROLE, EXÉCUTION. Pure Kotlin, testable en JVM.
 */
fun vocalStateLabel(state: CoreState, french: Boolean): String = if (french) {
    when (state) {
        CoreState.IDLE -> "EN ATTENTE"
        CoreState.LISTENING -> "ÉCOUTE"
        CoreState.THINKING -> "RÉFLEXION"
        CoreState.SPEAKING -> "PAROLE"
        CoreState.EXECUTING -> "EXÉCUTION"
        CoreState.ERROR -> "ERREUR"
    }
} else {
    when (state) {
        CoreState.IDLE -> "IDLE"
        CoreState.LISTENING -> "LISTENING"
        CoreState.THINKING -> "THINKING"
        CoreState.SPEAKING -> "SPEAKING"
        CoreState.EXECUTING -> "EXECUTING"
        CoreState.ERROR -> "ERROR"
    }
}
