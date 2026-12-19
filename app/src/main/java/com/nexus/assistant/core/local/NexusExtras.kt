package com.nexus.assistant.core.local

import kotlinx.serialization.Serializable

/**
 * Partie 6/7 — modèles persistés des nouvelles fonctions.
 *
 * Tout est sérialisable et sans dépendance Android : les mêmes objets
 * alimentent les tests JVM, les réglages et l'exécution sur le téléphone.
 */

/** Une commande apprise : « quand je dis X, fais Y ». */
@Serializable
data class CustomCommand(
    val id: String,
    /** Phrase déclencheuse, comparée sans casse ni ponctuation finale. */
    val phrase: String,
    /** Action à exécuter (une phrase Nexus existante : « ouvre WhatsApp »). */
    val action: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Une routine nommée par l'utilisateur : plusieurs actions d'un coup. */
@Serializable
data class Routine(
    val name: String,
    /** Étapes dans l'ordre ; chacune est une phrase Nexus exécutable. */
    val steps: List<String>,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Une commande réellement exécutée, pour l'historique. */
@Serializable
data class CommandRecord(
    val text: String,
    val atMillis: Long = System.currentTimeMillis(),
    /** Résumé honnête du résultat (« réussite », « indisponible »…). */
    val outcome: String = "",
)

/** Une entrée de liste de courses ou de tâches. */
@Serializable
data class ListEntry(
    val id: String,
    val text: String,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Ton des réponses. [AUTO] suit le contexte (travail = formel, détente =
 * décontracté) ; les deux autres forcent le ton.
 */
@Serializable
enum class ResponseTone { AUTO, FORMAL, CASUAL }

/**
 * Signature vocale simplifiée (Partie 7). Ce n'est PAS une biométrie
 * certifiée : deux valeurs brutes suffisent à distinguer grossièrement la
 * voix de l'utilisateur d'une voix très différente (hauteur + énergie), avec
 * les limites documentées dans [com.nexus.assistant.voice.VoiceGate].
 */
@Serializable
data class VoiceProfile(
    /** Hauteur moyenne normalisée 0..1 (0 = grave, 1 = aigu) — affichage. */
    val pitch: Float = 0f,
    /** Énergie moyenne normalisée 0..1. */
    val energy: Float = 0f,
    val samples: Int = 0,
    val enrolledAt: Long = System.currentTimeMillis(),
    /** Hauteur médiane réelle en hertz (empreinte, 0 = profil d'une version antérieure). */
    val pitchHz: Float = 0f,
    /** Écart-type de la hauteur en hertz (voix plate ou mélodique). */
    val pitchSpreadHz: Float = 0f,
    /** Centroïde spectral approché en hertz (timbre). */
    val centroidHz: Float = 0f,
)
