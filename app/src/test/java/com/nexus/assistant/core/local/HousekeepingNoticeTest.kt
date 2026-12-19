package com.nexus.assistant.core.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Anti-régression de la boucle « il n'a pas accès à l'agenda ».
 *
 * Les avis de service (autorisation manquante, agenda indisponible, clé à
 * configurer, connexion interrompue) ne doivent JAMAIS partir dans l'historique
 * de l'IA : recopiés d'un tour à l'autre, ils faisaient répondre l'IA sur
 * l'agenda quelle que soit la question posée.
 */
class HousekeepingNoticeTest {

    private val notices = listOf(
        // Calendrier — lecture et écriture, FR et EN.
        "Pour lire ton agenda, autorise l'accès au calendrier.",
        "Pour ajouter un événement, autorise l'accès au calendrier.",
        "Autorise l'accès au calendrier pour voir tes rendez-vous.",
        "To read your calendar, allow calendar access.",
        "Je n'ai pas accès à ton agenda.",
        "Je n'ai pas accès à ton agenda, veux-tu que j'ouvre l'application Agenda ?",
        "Bien sûr ! Je n'ai pas accès à ton agenda.",
        "Je n'ai pas accès à tes contacts.",
        "Je n'ai pas pu lire ton agenda.",
        "La lecture du calendrier n'est pas disponible sur cet appareil.",
        "Aucun agenda inscriptible n'est configuré sur ce téléphone : ajoute un compte.",
        "Aucun calendrier inscriptible n'est disponible.",
        "I don't have access to your calendar.",
        "No writable calendar is configured on this phone.",
        "Calendar access is not available on this device.",
        // IA / connexion.
        "Mode local : je réponds sans Internet.",
        "Cette demande a besoin de l'IA en ligne.",
        "This request needs online AI.",
        "Connexion à l'IA interrompue : je réessaie.",
        "AI connection dropped, retrying.",
        "Ajoute ta clé API pour utiliser Nexus.",
        "Add your API key to use Nexus.",
        // Autorisation refusée.
        "Sans cette autorisation, je ne peux pas faire cette action.",
        "Without this permission, I can't do this action.",
    )

    private val realAnswers = listOf(
        "Ton agenda demain (2 événements) :\n9h00 — Réunion\n15h30 — Dentiste",
        "Rien de prévu demain : ton agenda est libre.",
        "« Cours de maths » est ajouté à ton calendrier pour demain à 15h.",
        "C'est autorisé. Redemande l'action et je la fais tout de suite.",
        "La capitale de la France est Paris.",
        "Ton rendez-vous de 15h est dans l'agenda « Personnel ».",
        "Le calendrier grégorien est utilisé depuis 1582.",
    )

    @Test
    fun `chaque avis de service est reconnu`() {
        notices.forEach { text ->
            assertTrue("« $text » doit être filtré de l'historique", HousekeepingNotice.isNotice(text))
        }
    }

    @Test
    fun `une vraie reponse n'est jamais filtree`() {
        realAnswers.forEach { text ->
            assertFalse("« $text » est une réponse et doit rester", HousekeepingNotice.isNotice(text))
        }
    }

    @Test
    fun `l'historique ecarte les avis mais garde la conversation`() {
        val lines = listOf(
            ChatLine(id = "1", fromUser = true, text = "qu'est-ce que j'ai demain ?"),
            ChatLine(id = "2", fromUser = false, text = "Pour lire ton agenda, autorise l'accès au calendrier."),
            ChatLine(id = "3", fromUser = true, text = "et la météo ?"),
            ChatLine(id = "4", fromUser = false, text = "Il fait beau à Dakar aujourd'hui."),
        )
        val kept = HousekeepingNotice.history(lines)
        assertTrue("La question de l'utilisateur reste", kept.any { it.id == "1" })
        assertTrue("La vraie réponse reste", kept.any { it.id == "4" })
        assertFalse("L'avis d'autorisation ne part pas à l'IA", kept.any { it.id == "2" })
    }

    @Test
    fun `un ancien digest ne reinjecte pas l'avis agenda`() {
        // Le digest persisté par une version précédente peut contenir la
        // phrase qui bouclait, même quand les messages récents sont filtrés.
        val digest = listOf(
            "Utilisateur : salut",
            "Nexus : Pour lire ton agenda, autorise l'accès au calendrier.",
            "Nexus : Je n'ai pas accès à ton agenda.",
            "Utilisateur : ouvre WhatsApp",
            "Nexus : WhatsApp est ouvert.",
        ).joinToString("\n")

        val cleaned = HousekeepingNotice.digest(digest)

        assertFalse(cleaned.contains("autorise l'accès au calendrier", ignoreCase = true))
        assertFalse(cleaned.contains("je n'ai pas accès à ton agenda", ignoreCase = true))
        assertTrue(cleaned.contains("WhatsApp est ouvert"))
        assertTrue(cleaned.contains("salut"))
    }

    @Test
    fun `le plafond de l'historique est respecte`() {
        val lines = (1..40).map { i ->
            ChatLine(id = i.toString(), fromUser = true, text = "message $i")
        }
        assertTrue(HousekeepingNotice.history(lines, limit = 8).size == 8)
    }
}
