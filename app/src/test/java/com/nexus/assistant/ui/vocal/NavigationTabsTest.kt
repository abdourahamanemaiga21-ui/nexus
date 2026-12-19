package com.nexus.assistant.ui.vocal

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Anti-régression de la barre du bas : trois onglets, pas cinq.
 *
 * « Voix » a été fusionné dans Accueil (qui EST l'écran vocal), « Vision » et
 * « Web » ont été retirés, et Paramètres a pris la troisième place. Ce test
 * échoue si un ancien onglet revient ou si l'ordre change.
 */
class NavigationTabsTest {

    @Test
    fun `la barre du bas contient exactement trois onglets`() {
        assertEquals(
            listOf("Accueil", "Chat", "Paramètres"),
            RootTab.entries.map { it.labelFr },
        )
    }

    @Test
    fun `les libelles anglais correspondent aux memes onglets`() {
        assertEquals(
            listOf("Home", "Chat", "Settings"),
            RootTab.entries.map { it.labelEn },
        )
    }
}
