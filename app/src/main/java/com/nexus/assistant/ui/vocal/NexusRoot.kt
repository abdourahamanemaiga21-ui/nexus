package com.nexus.assistant.ui.vocal

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.ui.modern.NexusDesign
import com.nexus.assistant.ui.modern.NexusScreen
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.modern.Onboarding
import com.nexus.assistant.ui.modern.Panel
import com.nexus.assistant.ui.modern.copy

/**
 * Racine de l'application : héberge les cinq onglets et la barre de navigation
 * flottante, et rend les panneaux par-dessus via [NexusOverlayHost].
 *
 * Onglet par défaut : « Voix » (l'écran vocal est devenu l'écran principal).
 * « Accueil » et « Voix » affichent pour l'instant le même écran — ils
 * divergeront lors d'une phase ultérieure.
 */
@Composable
fun NexusRoot(viewModel: NexusViewModel) {
    val ui by viewModel.ui.collectAsState()
    val strings = copy(ui.settings.locale)
    val context = LocalContext.current

    var tabName by rememberSaveable { mutableStateOf(RootTab.VOICE.name) }
    val tab = RootTab.entries.firstOrNull { it.name == tabName } ?: RootTab.VOICE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusDesign.Ink)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        if (!ui.settings.onboarded) {
            Onboarding(strings = strings, onEnter = { viewModel.completeOnboarding(it) })
        } else {
            Box(Modifier.fillMaxSize()) {
                when (tab) {
                    RootTab.HOME, RootTab.VOICE -> VocalScreen(
                        viewModel = viewModel,
                        onOpenSettings = { viewModel.setPanel(Panel.SETTINGS) },
                        onOpenOrbPicker = {
                            // Sélecteur de style d'orbe : livré en Phase 3.
                            Toast.makeText(
                                context,
                                "Sélecteur de style de l'orbe — bientôt",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )

                    RootTab.CHAT -> NexusScreen(viewModel, hostPanels = false)

                    RootTab.VISION -> VisionTab(viewModel)

                    RootTab.WEB -> WebTab(viewModel)
                }

                NexusBottomNav(
                    selected = tab,
                    french = ui.settings.locale == Locale.FR,
                    onSelect = { tabName = it.name },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp),
                )
            }
        }

        NexusOverlayHost(viewModel, ui)
    }
}
