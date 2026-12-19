package com.nexus.assistant.core.tools

import com.nexus.assistant.core.local.CommandRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chaque signal du détecteur doit être réellement observable : une règle qui ne
 * se déclenche jamais donnerait une fausse impression de protection.
 */
class NexusGuardsTest {

    @Test
    fun `une adresse ip brute est signalee meme suivie d un chemin`() {
        val verdict = ScamDetector.analyze("Va sur http://192.168.10.7/verifier pour confirmer")

        assertTrue(
            "l'adresse IP doit être signalée : ${verdict.reasons}",
            verdict.reasons.any { it.contains("IP") },
        )
    }

    @Test
    fun `une adresse ip avec port est signalee`() {
        val verdict = ScamDetector.analyze("http://10.0.0.12:8080/paiement")

        assertTrue(verdict.reasons.any { it.contains("IP") })
    }

    @Test
    fun `un quadruplet hors bornes n est pas une adresse ip`() {
        val verdict = ScamDetector.analyze("Va sur https://999.1.1.1/verifier")

        assertFalse(
            "999.1.1.1 n'est pas une adresse IP valide : ${verdict.reasons}",
            verdict.reasons.any { it.contains("IP") },
        )
        assertEquals(ScamDetector.Risk.LOW, verdict.risk)
    }

    @Test
    fun `une adresse ip valide reste signalee`() {
        val verdict = ScamDetector.analyze("Va sur http://192.168.10.7/verifier")

        assertTrue(verdict.reasons.any { it.contains("IP") })
    }

    @Test
    fun `crypto dans cryptographie ne declenche pas`() {
        val verdict = ScamDetector.analyze("La cryptographie est un sujet sérieux.")

        assertTrue("${verdict.reasons}", verdict.reasons.none { it.contains("cryptomonnaie") })
        assertEquals(ScamDetector.Risk.LOW, verdict.risk)
    }

    @Test
    fun `urgentiste n est pas une urgence`() {
        val verdict = ScamDetector.analyze("L'urgentiste a examiné le patient.")

        assertTrue("${verdict.reasons}", verdict.reasons.isEmpty())
        assertEquals(ScamDetector.Risk.LOW, verdict.risk)
    }

    @Test
    fun `colis en mot entier declenche`() {
        val verdict = ScamDetector.analyze("un colis arrive demain")

        assertTrue("${verdict.reasons}", verdict.reasons.contains("faux avis de livraison"))
    }

    @Test
    fun `un message ordinaire sans signal reste bas`() {
        val verdict = ScamDetector.analyze("Je viens d'acheter un vélo rouge et vert.")

        assertEquals(ScamDetector.Risk.LOW, verdict.risk)
        assertTrue("${verdict.reasons}", verdict.reasons.isEmpty())
    }

    @Test
    fun `un domaine a tirets multiples est signale`() {
        val verdict = ScamDetector.analyze("https://secure-login-bank-verify.com/")

        assertTrue(verdict.reasons.any { it.contains("tirets") })
    }

    @Test
    fun `une extension trompeuse est signalee`() {
        val verdict = ScamDetector.analyze("https://facture.zip/telecharger")

        assertTrue(verdict.reasons.any { it.contains("trompeuse") })
    }

    @Test
    fun `un raccourcisseur en sous domaine est signale`() {
        val verdict = ScamDetector.analyze("https://go.bit.ly/xyz")

        assertTrue(verdict.reasons.any { it.contains("raccourci") })
    }

    @Test
    fun `trois signaux suffisent pour un risque eleve sans doublon`() {
        val verdict = ScamDetector.analyze(
            "URGENT : votre compte est suspendu, cliquez ici https://bit.ly/abc",
        )

        assertEquals(ScamDetector.Risk.HIGH, verdict.risk)
        assertEquals(verdict.reasons.size, verdict.reasons.distinct().size)
        assertTrue(verdict.suspicious)
    }

    @Test
    fun `un message ordinaire ne declenche rien`() {
        val verdict = ScamDetector.analyze("Réunion demain à 9 h dans la salle 2.")

        assertEquals(ScamDetector.Risk.LOW, verdict.risk)
        assertTrue(verdict.reasons.isEmpty())
        assertFalse(verdict.suspicious)
    }

    @Test
    fun `le rapport anglais reste prudent`() {
        val verdict = ScamDetector.analyze("click here https://bit.ly/abc", french = false)
        val report = ScamDetector.report(verdict, french = false)

        assertTrue(report.contains("not an antivirus"))
        assertTrue(report.contains("shortened link"))
    }

    @Test
    fun `l historique vide est dit clairement`() {
        assertTrue(HistoryReport.format(emptyList(), french = true).contains("Aucune commande"))
        assertTrue(HistoryReport.format(emptyList(), french = false).contains("No command"))
    }

    @Test
    fun `l historique garde le texte et le resultat`() {
        val text = HistoryReport.format(
            listOf(CommandRecord("ouvre WhatsApp", 0L, "réussite")),
            french = true,
        )

        assertTrue(text.contains("ouvre WhatsApp"))
        assertTrue(text.contains("réussite"))
    }
}
