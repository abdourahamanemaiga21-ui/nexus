package com.nexus.assistant.ui.orb

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.ui.modern.NexusDesign

/** Titre du sélecteur (FR/EN), pure fonction → testable en JVM. */
fun orbPickerTitle(french: Boolean): String =
    if (french) "STYLE DE L'ORBE" else "ORB STYLE"

/**
 * Sélecteur « STYLE DE L'ORBE » (Phase 3) : panneau superposé atteint par
 * appui long sur l'orbe ou depuis les réglages. Chaque case affiche un aperçu
 * vivant du style via [OrbStage] ; un appui sélectionne, sauvegarde (le
 * réglage est persisté par NexusStore) et referme. La sélection courante
 * affichée est restaurée depuis settings.orbStyle.
 */
@Composable
fun OrbStylePicker(
    selected: Int,
    french: Boolean,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NexusDesign.Ink.copy(alpha = 0.78f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .background(NexusDesign.CardDeep, NexusDesign.ShapePanel)
                .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapePanel)
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .clickable(enabled = false) {}, // le panneau avale les clics
        ) {
            // En-tête : titre + fermeture.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = orbPickerTitle(french),
                    color = NexusDesign.Fg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 3.sp,
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", color = NexusDesign.Fog, fontSize = 16.sp)
                }
            }

            Spacer(Modifier.height(14.dp))

            // Grille : 3 colonnes d'aperçus vivants.
            OrbStyles.all.chunked(3).forEach { rowStyles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowStyles.forEach { style ->
                        StyleCell(
                            style = style,
                            selected = style.id == selected,
                            french = french,
                            onClick = { onSelect(style.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Remplissage de la dernière ligne incomplète.
                    repeat(3 - rowStyles.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            Text(
                text = if (french) "Appuie sur un style pour l'appliquer."
                else "Tap a style to apply it.",
                color = NexusDesign.Dim,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StyleCell(
    style: OrbStyle,
    selected: Boolean,
    french: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(
                if (selected) NexusDesign.AccentSoft else NexusDesign.Raised,
                RoundedCornerShape(14.dp),
            )
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) NexusDesign.Accent else NexusDesign.Hairline,
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(top = 8.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Aperçu vivant : même moteur que l'écran vocal, en veille.
        OrbStage(
            state = CoreState.IDLE,
            audioLevel = 0f,
            style = style.id,
            onTap = onClick,
            onLongPress = onClick,
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = style.name(french),
            color = if (selected) NexusDesign.Accent else NexusDesign.Fog,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** Pastille résumée du style courant (ligne des réglages). */
@Composable
fun OrbStyleSummary(styleIndex: Int, french: Boolean, modifier: Modifier = Modifier) {
    val style = OrbStyles.at(styleIndex)
    Box(
        modifier = modifier
            .background(NexusDesign.Ink, RoundedCornerShape(8.dp))
            .border(1.dp, NexusDesign.HairlineStrong, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = style.name(french),
            color = Color(0xFF3B9AE8),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
