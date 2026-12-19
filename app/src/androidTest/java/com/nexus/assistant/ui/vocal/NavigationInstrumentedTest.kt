package com.nexus.assistant.ui.vocal

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Vérification sur appareil de la barre du bas : trois onglets visibles,
 * cliquables, et le clic remonte bien le bon onglet.
 */
class NavigationInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun troisOngletsVisiblesEtCliquables() {
        var selected = RootTab.HOME
        compose.setContent {
            NexusBottomNav(
                selected = selected,
                french = true,
                onSelect = { selected = it },
            )
        }

        compose.onNodeWithText("Accueil").assertIsDisplayed()
        compose.onNodeWithText("Chat").assertIsDisplayed()
        compose.onNodeWithText("Paramètres").assertIsDisplayed()

        compose.onNodeWithText("Paramètres").performClick()
        assertEquals(RootTab.SETTINGS, selected)

        compose.onNodeWithText("Chat").performClick()
        assertEquals(RootTab.CHAT, selected)
    }
}
