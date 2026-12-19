package com.nexus.assistant.ui.vocal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.ui.modern.NexusDesign
import com.nexus.assistant.core.local.MemoryFact
import com.nexus.assistant.core.tools.PermissionMessages
import com.nexus.assistant.ui.modern.CommandsPanel
import com.nexus.assistant.ui.modern.MemoryPanel
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.modern.Panel
import com.nexus.assistant.ui.modern.copy

/**
 * Demande de confirmation d'une action sensible (appel, SMS, action d'écran).
 *
 * Affichée par-dessus TOUS les onglets : la bannière du Chat ne suffisait pas,
 * un utilisateur sur l'écran Voix ne voyait jamais la demande. La même
 * demande existe en notification (Confirmer / Annuler) pour le hors-app, et
 * reste unique : une seule à la fois, retirée dès la réponse.
 */
@Composable
fun ConfirmationOverlay(
    text: String,
    french: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    /** Notifications refusées : le hors-app est impossible, on le dit. */
    notificationsBlocked: Boolean = false,
    onAllowNotifications: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .background(NexusDesign.Panel, NexusDesign.ShapePanel)
                .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapePanel)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (french) "CONFIRMATION" else "CONFIRMATION",
                style = NexusDesign.SectionStyle,
                color = NexusDesign.NexusBright,
            )
            Text(text, fontSize = 14.sp, color = NexusDesign.Fg)
            Text(
                when {
                    notificationsBlocked && french ->
                        "Notifications désactivées : cette fenêtre est le seul endroit où répondre. Autorise-les pour me répondre aussi hors de l'application."
                    notificationsBlocked ->
                        "Notifications are off: this window is the only place to answer. Allow them so you can also answer outside the app."
                    french ->
                        "Réponds ici, à la voix (« oui » / « non ») ou depuis la notification. Sans réponse, l'action est annulée."
                    else ->
                        "Answer here, by voice (“yes” / “no”) or from the notification. Without an answer, the action is cancelled."
                },
                fontSize = 11.sp,
                color = NexusDesign.Dim,
            )
            if (notificationsBlocked && onAllowNotifications != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NexusDesign.Raised, NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapeSmall)
                        .clickable(onClick = onAllowNotifications)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Autoriser les notifications" else "Allow notifications",
                        fontSize = 13.sp,
                        color = NexusDesign.NexusBright,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Nexus.copy(alpha = 0.22f), NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapeSmall)
                        .clickable(onClick = onConfirm)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Confirmer" else "Confirm",
                        fontSize = 14.sp,
                        color = NexusDesign.NexusBright,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Raised, NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeSmall)
                        .clickable(onClick = onCancel)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Annuler" else "Cancel",
                        fontSize = 14.sp,
                        color = NexusDesign.Fog,
                    )
                }
            }
        }
    }
}

/**
 * Bannière d'autorisation Android manquante (par exemple les contacts pour
 * « appelle Maman »). Affichée par-dessus tous les onglets : elle explique
 * pourquoi, déclenche le vrai dialogue système, et laisse toujours une porte
 * de sortie (« Plus tard »). Un refus n'est pas une impasse silencieuse.
 */
@Composable
fun PermissionOverlay(
    permission: String,
    french: Boolean,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexusDesign.Panel, NexusDesign.ShapePanel)
                .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapePanel)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (french) "AUTORISATION" else "PERMISSION",
                style = NexusDesign.SectionStyle,
                color = NexusDesign.NexusBright,
            )
            Text(
                PermissionMessages.explain(permission, french),
                fontSize = 13.sp,
                color = NexusDesign.Fg,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Nexus.copy(alpha = 0.22f), NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapeSmall)
                        .clickable(onClick = onAllow)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        PermissionMessages.allowLabel(permission, french),
                        fontSize = 13.sp,
                        color = NexusDesign.NexusBright,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Raised, NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeSmall)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Plus tard" else "Later",
                        fontSize = 13.sp,
                        color = NexusDesign.Fog,
                    )
                }
            }
        }
    }
}

/**
 * Rend les panneaux (réglages / mémoire / commandes) au niveau de la racine,
 * par-dessus n'importe quel onglet. Réutilise les panneaux existants du module
 * `ui.modern` : aucune logique dupliquée, seul le point d'affichage change.
 */
@Composable
fun NexusOverlayHost(
    viewModel: NexusViewModel,
    ui: NexusViewModel.UiState,
) {
    if (ui.panel == Panel.NONE) return

    val strings = copy(ui.settings.locale)
    when (ui.panel) {
        Panel.SETTINGS -> SettingsScreen(viewModel) { viewModel.setPanel(Panel.NONE) }

        Panel.MEMORY -> MemoryPanel(
            strings = strings,
            memories = ui.memories.mapIndexed { i, f -> MemoryFact(id = i.toString(), fact = f) },
            notes = ui.notes,
            reminders = ui.reminders,
            onDeleteMemory = { viewModel.deleteMemory(it) },
            onDeleteNote = { viewModel.deleteNote(it) },
            onDeleteReminder = { viewModel.deleteReminder(it) },
            onClose = { viewModel.setPanel(Panel.NONE) },
        )

        Panel.COMMANDS -> CommandsPanel(
            strings = strings,
            onUse = { viewModel.send(it) },
            onClose = { viewModel.setPanel(Panel.NONE) },
        )

        Panel.NONE -> Unit
    }
}
