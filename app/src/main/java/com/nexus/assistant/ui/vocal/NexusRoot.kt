package com.nexus.assistant.ui.vocal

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
import androidx.compose.ui.unit.dp
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.ui.modern.NexusDesign
import com.nexus.assistant.ui.modern.NexusScreen
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.modern.Onboarding
import com.nexus.assistant.ui.modern.copy
import com.nexus.assistant.ui.orb.OrbStylePicker

/**
 * Racine de l'application : héberge les trois onglets (Accueil, Chat,
 * Paramètres) et la barre de navigation flottante, et rend les panneaux
 * restants (mémoire, commandes) par-dessus via [NexusOverlayHost].
 *
 * Accueil est l'écran vocal complet : l'ancien onglet « Voix » y a été
 * fusionné (même orbe, mêmes contrôles, même mode appel continu).
 */
@Composable
fun NexusRoot(viewModel: NexusViewModel) {
    val ui by viewModel.ui.collectAsState()
    val strings = copy(ui.settings.locale)

    var tabName by rememberSaveable { mutableStateOf(RootTab.HOME.name) }

    // Les trois onglets sont toujours présents. L'ancienne réduction
    // automatique en conduite (bandeau « interface simplifiée », Paramètres
    // masqués) a été retirée : elle se déclenchait sur une estimation de
    // capteurs, sans que l'utilisateur puisse la comprendre ni la refuser.
    val tab = RootTab.entries.firstOrNull { it.name == tabName } ?: RootTab.HOME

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
                // La barre de navigation est flottante : on réserve son espace
                // sous le contenu pour qu'elle ne masque plus la barre de saisie
                // du Chat ni les contrôles de l'écran vocal.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = NexusNavSpace),
                ) {
                    when (tab) {
                        // L'accueil est l'écran vocal : orbe, micro, mode appel
                        // continu et caméra. Rien de l'ancien onglet « Voix »
                        // n'est perdu, il n'y avait que cet écran.
                        RootTab.HOME -> VocalScreen(
                            viewModel = viewModel,
                            onOpenOrbPicker = { viewModel.setOrbPicker(true) },
                        )

                        RootTab.CHAT -> NexusScreen(viewModel, hostPanels = false)

                        // Paramètres est un vrai onglet : le même écran que
                        // l'ancien panneau, sans bouton de fermeture.
                        RootTab.SETTINGS -> SettingsScreen(viewModel)
                    }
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

        // Confirmation d'action sensible : par-dessus tous les onglets.
        ui.pendingConfirmation?.let { pending ->
            ConfirmationOverlay(
                text = pending,
                french = ui.settings.locale == Locale.FR,
                onConfirm = { viewModel.confirmPending(true) },
                onCancel = { viewModel.confirmPending(false) },
                notificationsBlocked = ui.notificationsBlocked,
                onAllowNotifications = { viewModel.requestNotifications() },
            )
        }

        // Autorisation Android manquante (contacts par nom…) : proposée
        // par-dessus tous les onglets, jamais une impasse silencieuse.
        ui.pendingPermission?.let { permission ->
            PermissionOverlay(
                permission = permission,
                french = ui.settings.locale == Locale.FR,
                onAllow = { viewModel.requestPermission() },
                onDismiss = { viewModel.dismissPermission() },
            )
        }

        // Sélecteur « STYLE DE L'ORBE » : au-dessus de tout (appui long
        // sur l'orbe ou réglages), refermé par sélection ou ✕.
        if (ui.orbPicker) {
            OrbStylePicker(
                selected = ui.settings.orbStyle,
                theme = ui.settings.orbTheme,
                dynamic = ui.settings.orbDynamic,
                french = ui.settings.locale == Locale.FR,
                // Le style et la couleur s'appliquent tout de suite, le panneau
                // reste ouvert : on voit le résultat sur l'aperçu vivant.
                onSelect = { viewModel.setOrbStyle(it) },
                onTheme = { viewModel.setOrbTheme(it) },
                onToggleDynamic = { viewModel.setOrbDynamic(!ui.settings.orbDynamic) },
                onClose = { viewModel.setOrbPicker(false) },
                logo = ui.settings.orbLogo,
                onToggleLogo = { viewModel.setOrbLogo(!ui.settings.orbLogo) },
            )
        }
    }
}
