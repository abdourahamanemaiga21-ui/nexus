package com.nexus.assistant.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase « recherche d'applications » : tests JVM purs du nettoyage de requête
 * et de la correspondance approximative (zéro Android, zéro réseau).
 */
class AppSearchTest {

    // --- Nettoyage -------------------------------------------------------------

    @Test
    fun `les mots de remplissage sont retires`() {
        assertEquals("whatsapp", AppSearch.cleanQuery("ouvre l'application WhatsApp"))
        assertEquals("whatsapp", AppSearch.cleanQuery("Ouvre l'application WhatsApp"))
        assertEquals("youtube", AppSearch.cleanQuery("lance l'appli YouTube"))
        assertEquals("galerie", AppSearch.cleanQuery("ouvre mon app Galerie"))
        assertEquals("maps", AppSearch.cleanQuery("ouvre la maps"))
        assertEquals("facebook", AppSearch.cleanQuery("ouvre les applications mon facebook"))
    }

    @Test
    fun `casse et accents sont ignores`() {
        assertEquals("telegram", AppSearch.cleanQuery("TÉLÉGRAM"))
        assertEquals("appareil photo", AppSearch.cleanQuery("OUVRE l'APPAREIL PHOTO"))
        assertEquals("parametres", AppSearch.cleanQuery("ouvre les Paramètres"))
    }

    @Test
    fun `une requete vide de sens ne matche rien`() {
        assertEquals("", AppSearch.cleanQuery(""))
        assertEquals("", AppSearch.cleanQuery("ouvre l'application"))
        val (query, resolution) = AppSearch.resolve("ouvre l'appli", listOf("WhatsApp", "YouTube"))
        assertEquals("", query)
        assertIs<AppSearch.Resolution.None>(resolution)
    }

    // --- Correspondance approximative -------------------------------------------

    @Test
    fun `nom exact trouve`() {
        val (query, resolution) = AppSearch.resolve("ouvre l'application WhatsApp", listOf("WhatsApp", "Chrome"))
        assertEquals("whatsapp", query)
        assertIs<AppSearch.Resolution.Best>(resolution)
        assertEquals("WhatsApp", resolution.appName)
    }

    @Test
    fun `fautes de frappe courantes retrouvent l app`() {
        val installed = listOf("WhatsApp", "WhatsApp Business", "Chrome", "YouTube", "Telegram", "Maps")
        listOf("wassapp", "wathapp", "uatsapp").forEach { typo ->
            val (_, resolution) = AppSearch.resolve("ouvre $typo", installed)
            assertIs<AppSearch.Resolution.Best>(resolution, "« $typo » devrait trouver WhatsApp")
            assertEquals("WhatsApp", resolution.appName)
        }
        assertEquals(
            "Chrome",
            (AppSearch.resolve("ouvre crome", installed).second as AppSearch.Resolution.Best).appName,
        )
        assertEquals(
            "YouTube",
            (AppSearch.resolve("ouvre yutub", installed).second as AppSearch.Resolution.Best).appName,
        )
    }

    @Test
    fun `une faute ne matche jamais une app sans rapport`() {
        val installed = listOf("WhatsApp", "Chrome", "YouTube", "Telegram", "Maps", "Gmail")
        val ranked = AppSearch.rank("wassapp", installed)
        assertEquals(listOf("WhatsApp"), ranked.map { it.appName })
    }

    @Test
    fun `plusieurs apps proches demandent une precision`() {
        val installed = listOf("Google Photos", "Galerie photos", "Chrome")
        val (_, resolution) = AppSearch.resolve("ouvre photos", installed)
        assertIs<AppSearch.Resolution.Ambiguous>(resolution)
        assertTrue(resolution.candidates.containsAll(listOf("Google Photos", "Galerie photos")))
        val message = AppSearch.clarificationMessage(resolution.candidates)
        assertTrue(message.contains("Google Photos"))
        assertTrue(message.contains("laquelle", ignoreCase = true))
    }

    @Test
    fun `un match exact gagne sur les autres candidats proches`() {
        val installed = listOf("WhatsApp", "WhatsApp Business")
        val (_, resolution) = AppSearch.resolve("ouvre whatsapp", installed)
        assertIs<AppSearch.Resolution.Best>(resolution)
        assertEquals("WhatsApp", resolution.appName)
    }

    @Test
    fun `aucune app installee ne ressemble a la requete`() {
        val (_, resolution) = AppSearch.resolve("ouvre Blender", listOf("WhatsApp", "Chrome", "YouTube"))
        assertIs<AppSearch.Resolution.None>(resolution)
    }

    @Test
    fun `l ordre du classement est decroissant`() {
        val ranked = AppSearch.rank("whatsapp", listOf("WhatsApp Business", "WhatsApp", "Telegram"))
        assertEquals(listOf("WhatsApp", "WhatsApp Business"), ranked.map { it.appName })
        assertTrue(ranked[0].score > ranked[1].score)
    }
}
