package com.nexus.assistant.core

import com.nexus.assistant.core.local.LocalIntent
import com.nexus.assistant.core.local.LocalIntentEngine
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.tools.AiTaskKind
import com.nexus.assistant.core.tools.CaptureMode
import com.nexus.assistant.core.tools.ListAction
import com.nexus.assistant.core.tools.ListKind
import com.nexus.assistant.core.tools.QuickCommand
import com.nexus.assistant.core.tools.QuickCommandEngine
import com.nexus.assistant.core.tools.SilenceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Partie 6 — audit des quarante commandes demandées.
 *
 * Chaque commande est vérifiée par un exemple réel : soit le moteur de
 * commandes rapides ([QuickCommandEngine]) la reconnaît, soit le moteur
 * d'intents locaux ([LocalIntentEngine]) la traite. Aucune ne doit « tomber »
 * silencieusement dans le cloud ou dans le vide.
 *
 * Ce test est aussi la preuve opposable du tableau de bilan : si une ligne du
 * tableau est verte, elle l'est parce que ce test est vert.
 */
class Partie6CommandsAuditTest {

    private fun quick(text: String): QuickCommand? = QuickCommandEngine.match(text)

    private fun local(text: String): LocalIntent? = LocalIntentEngine.match(text, Locale.FR)

    /** La commande est comprise par au moins un des deux moteurs. */
    private fun assertUnderstood(label: String, text: String) {
        val q = quick(text)
        val l = local(text)
        assertTrue(
            "$label (« $text ») n'est reconnue par aucun moteur : quick=$q local=$l",
            q != null || l != null,
        )
    }

    /**
     * Anti-crash du parseur : une expression régulière mal indexée faisait
     * planter « envoie un message vocal à Maman » (No group 2). Aucune phrase
     * ne doit lever d'exception, quelle que soit sa forme.
     */
    @Test
    fun `aucune phrase ne fait planter les parseurs`() {
        val phrases = listOf(
            "envoie un message vocal à Maman",
            "envoie un vocal whatsapp à Maman",
            "send a voice message to Maman",
            "lis mes notifications WhatsApp",
            "lis mes notifications",
            "crée une routine du matin : ouvre WhatsApp puis mets un minuteur de 5 minutes",
            "apprends que quand je dis « musique » fais ouvrir Spotify",
            "crée une routine du matin :",
            "compare les prix de",
            "traduis",
            "convertis",
            "définis",
            "résume",
            "note",
            "rappelle-moi",
            "",
            "   ",
        )
        phrases.forEach { phrase ->
            val failure = runCatching {
                QuickCommandEngine.match(phrase)
                LocalIntentEngine.match(phrase, Locale.FR)
                LocalIntentEngine.match(phrase, Locale.EN)
            }.exceptionOrNull()
            assertTrue("« $phrase » a planté : ${failure?.message}", failure == null)
        }
    }

    @Test
    fun `premiere serie - controle et productivite`() {
        // 1. Volume (sonnerie, média, alarme).
        assertTrue(local("baisse le volume") is LocalIntent.AdjustVolume)
        // 2-4. Wi-Fi, Bluetooth, données mobiles.
        assertTrue(quick("désactive le wifi") is QuickCommand.ToggleRadio)
        assertTrue(quick("active le bluetooth") is QuickCommand.ToggleRadio)
        assertTrue(quick("coupe les données mobiles") is QuickCommand.ToggleRadio)
        // 5. Luminosité.
        assertTrue(local("luminosité à 40 %") is LocalIntent.SetBrightness)
        // 6-8. Avion, silencieux, ne pas déranger.
        assertTrue(quick("active le mode avion") is QuickCommand.ToggleRadio)
        assertEquals(QuickCommand.Silence(SilenceMode.SILENT), quick("mets le téléphone en silencieux"))
        assertEquals(QuickCommand.Silence(SilenceMode.DO_NOT_DISTURB), quick("ne pas déranger"))
        // 9-10. Batterie et stockage.
        assertTrue(local("niveau de batterie") is LocalIntent.BatteryStatus)
        assertUnderstood("stockage disponible", "stockage disponible")
        // 11-12. Média sans ouvrir l'application.
        assertTrue(local("mets la musique en pause") is LocalIntent.MediaControl)
        assertTrue(local("piste suivante") is LocalIntent.MediaControl)
        // 13-15. Photo, vidéo, audio.
        assertEquals(QuickCommand.Camera(CaptureMode.PHOTO), quick("prends une photo"))
        assertEquals(QuickCommand.Camera(CaptureMode.VIDEO), quick("enregistre une vidéo"))
        assertEquals(QuickCommand.Camera(CaptureMode.AUDIO), quick("enregistre un audio"))
        // 16. Lire une page / un document à voix haute.
        assertTrue(quick("lis cette page à voix haute") is QuickCommand.ReadAloud)
        // 17. Note dictée.
        assertUnderstood("note dictée", "Note : acheter du riz")
        // 18. Calcul, conversion, pourcentage.
        assertTrue(local("combien font 15 % de 200") is LocalIntent.Quick)
        assertTrue(quick("convertis 10 km en miles") is QuickCommand.LocalAnswer)
        assertTrue(quick("combien font 20 % de 80") is QuickCommand.LocalAnswer)
        // 19-20. Traduction, définition.
        assertTrue(quick("traduis bonjour en anglais") is QuickCommand.AiTask)
        assertTrue(quick("définis photosynthèse") is QuickCommand.AiTask)
        // 21. Listes de courses / tâches.
        val list = quick("ajoute du riz à la liste de courses")
        assertEquals(QuickCommand.ListOp(ListKind.SHOPPING, ListAction.ADD, "du riz"), list)
        // 22. Notifications par application.
        assertTrue(quick("lis mes notifications") is QuickCommand.Notifications)
        // 23. Message vocal WhatsApp.
        assertTrue(quick("envoie un message vocal à Maman") is QuickCommand.WhatsAppVoice)
        // 24. Envoi différé d'un SMS.
        assertTrue(quick("envoie un SMS à Maman dans 10 minutes") is QuickCommand.ScheduledMessage)
        // 25. Chercher un fichier / une photo.
        assertTrue(quick("cherche le fichier facture") is QuickCommand.FindFile)
        // 26. Libérer de l'espace.
        assertTrue(quick("libère de l'espace") is QuickCommand.FreeSpace)
        // 27-28. Verrouiller / mode sécurisé.
        assertTrue(quick("verrouille l'écran") is QuickCommand.LockScreen)
        assertTrue(quick("mode sécurisé") is QuickCommand.LockScreen)
        // 29. Résumé du jour.
        assertTrue(quick("résumé du jour") is QuickCommand.DailySummary)
    }

    @Test
    fun `deuxieme serie - programmation et fonctions avancees`() {
        // 30. Erreur / code expliqué.
        assertEquals(
            AiTaskKind.EXPLAIN_ERROR,
            (quick("explique cette erreur") as? QuickCommand.AiTask)?.kind,
        )
        // 31. Écrire une fonction ou un script.
        assertEquals(
            AiTaskKind.WRITE_CODE,
            (quick("écris une fonction qui trie une liste") as? QuickCommand.AiTask)?.kind,
        )
        // 32. Expliquer un code (ligne par ligne si demandé).
        assertEquals(
            AiTaskKind.EXPLAIN_CODE,
            (quick("explique ce code ligne par ligne") as? QuickCommand.AiTask)?.kind,
        )
        // 33. Revoir un fichier de code.
        assertEquals(
            AiTaskKind.REVIEW_CODE,
            (quick("revois ce fichier") as? QuickCommand.AiTask)?.kind,
        )
        // 34. Convertir un algorithme d'un langage à un autre.
        assertEquals(
            AiTaskKind.CONVERT_ALGORITHM,
            (quick("convertis cet algorithme de python vers kotlin") as? QuickCommand.AiTask)?.kind,
        )
        // 35. Commande Git / Gradle / Termux.
        assertEquals(
            AiTaskKind.EXPLAIN_COMMAND,
            (quick("explique la commande git rebase") as? QuickCommand.AiTask)?.kind,
        )
        assertEquals(
            AiTaskKind.EXPLAIN_COMMAND,
            (quick("génère une commande git pour annuler un commit") as? QuickCommand.AiTask)?.kind,
        )
        // 36. Revue de sécurité.
        assertEquals(
            AiTaskKind.SECURITY_REVIEW,
            (quick("revue de sécurité de ce code") as? QuickCommand.AiTask)?.kind,
        )
        // 37. Chaîne d'actions en une phrase.
        assertTrue(
            local("ouvre WhatsApp puis cherche un contact") is LocalIntent.AgentRun,
        )
        // 38-39. Scanner un document, reconnaître un objet / code-barres.
        assertEquals(
            AiTaskKind.SCAN_DOCUMENT,
            (quick("scanne ce document") as? QuickCommand.AiTask)?.kind,
        )
        assertEquals(
            AiTaskKind.RECOGNIZE_OBJECT,
            (quick("reconnais cet objet") as? QuickCommand.AiTask)?.kind,
        )
        // 40. Traduction en direct de l'écran.
        assertEquals(
            AiTaskKind.LIVE_TRANSLATE,
            (quick("traduis en direct") as? QuickCommand.AiTask)?.kind,
        )
        // 41. Arnaque / lien suspect.
        assertNotNull(quick("ce lien suspect est-il une arnaque ?"))
        // 42. Comparer des prix.
        assertEquals(
            AiTaskKind.PRICE_COMPARE,
            (quick("compare les prix de l'iPhone 15") as? QuickCommand.AiTask)?.kind,
        )
        // 43. Résumer un article / une page.
        assertEquals(
            AiTaskKind.SUMMARIZE,
            (quick("résume cet article") as? QuickCommand.AiTask)?.kind,
        )
        // 44. Conversion de devise.
        assertTrue(quick("convertis 100 dollars en euros") is QuickCommand.Currency)
        // 45. Événement de calendrier depuis une description.
        assertTrue(local("ajoute un rendez-vous médecin demain à 15h") is LocalIntent.CalendarEvent)
        // 46. Surveillance de la batterie.
        assertTrue(quick("préviens-moi quand la batterie descend sous 20 %") is QuickCommand.BatteryGuard)
        // 47. Historique des commandes.
        assertEquals(QuickCommand.CommandHistory, quick("historique des commandes"))
        // 48. Commande différée.
        assertTrue(quick("fais ça dans 10 minutes") is QuickCommand.Deferred)
        // 49. Commande personnalisée apprise.
        assertTrue(
            quick("apprends que quand je dis « musique » fais ouvrir Spotify") is QuickCommand.LearnCommand,
        )
        // 50. Minuteur et alarme natifs (Horloge).
        assertTrue(local("minuteur 5 minutes") is LocalIntent.Reply)
        assertTrue(local("mets une alarme à 6h30") is LocalIntent.Alarm)
    }
}
