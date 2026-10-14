package com.nexus.assistant.core.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Une demande de confirmation doit pouvoir être réglée par une phrase courte,
 * à l'écrit comme à la voix — une seule fois, sans relancer une demande
 * supplémentaire. Une réponse ambiguë renvoie null : jamais une action
 * sensible ne part sur du flou.
 */
class ConfirmationAnswerTest {

    @Test
    fun `accords explicites`() {
        listOf(
            "oui", "Oui", "yes", "ok", "OK", "d'accord", "vas-y", "confirme",
            "go", "je confirme", "ça marche", "oui !", "Ok pour moi",
        ).forEach { text ->
            assertEquals(true, ConfirmationAnswer.parse(text), "« $text » devrait valider")
        }
    }

    @Test
    fun `refus explicites`() {
        listOf(
            "non", "Non !", "no", "annule", "annuler", "cancel", "stop",
            "non merci", "non, ne l'appelle pas", "pas maintenant", "laisse tomber",
        ).forEach { text ->
            assertEquals(false, ConfirmationAnswer.parse(text), "« $text » devrait refuser")
        }
    }

    @Test
    fun `une negation au debut est toujours un refus`() {
        // « Non, vas-y » ne doit jamais basculer en oui à cause de « vas-y ».
        assertEquals(false, ConfirmationAnswer.parse("non vas-y"))
        assertEquals(false, ConfirmationAnswer.parse("no go"))
    }

    @Test
    fun `un message qui n est pas une reponse renvoie null`() {
        assertNull(ConfirmationAnswer.parse(""))
        assertNull(ConfirmationAnswer.parse("   "))
        assertNull(ConfirmationAnswer.parse("peut-être"))
        assertNull(ConfirmationAnswer.parse("je veux une pizza avec des frites ce soir"))
        // Trop long pour être une réponse à une confirmation, même avec « oui » dedans.
        assertNull(ConfirmationAnswer.parse("oui je crois que je devrais y réfléchir encore un peu"))
        assertNull(ConfirmationAnswer.parse("appelle maman demain s'il te plaît"))
    }

    @Test
    fun `un oui leger ne devient pas un refus par erreur`() {
        assertTrue(ConfirmationAnswer.parse("ouais") == true)
        assertEquals(true, ConfirmationAnswer.parse("yeah"))
    }
}
