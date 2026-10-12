package com.nexus.assistant.ui.vocal

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.ui.modern.NexusDesign

/** Libellé d'état sous l'orbe : majuscules, gris, espacement entre lettres. */
@Composable
fun VocalStateLabel(state: CoreState, french: Boolean) {
    Text(
        text = vocalStateLabel(state, french),
        color = NexusDesign.Fog,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 5.sp,
        modifier = Modifier.padding(vertical = 14.dp),
    )
}

/**
 * Rangée des trois contrôles vocaux : STOP (pilule brun-rouge, texte saumon),
 * conversation continue (rond contour bleu + ondes : le micro reste ouvert
 * après chaque réponse, comme un appel) et parler à la demande (rond contour
 * rouge sombre + micro saumon).
 */
@Composable
fun VocalControls(
    continuousActive: Boolean,
    listening: Boolean,
    onStop: () -> Unit,
    onToggleContinuous: () -> Unit,
    onPushToTalk: () -> Unit,
) {
    // Respiration des ondes quand l'écoute continue est active.
    val pulse = rememberInfiniteTransition(label = "controls")
    val waveAlpha by pulse.animateFloat(
        initialValue = if (continuousActive) 0.5f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "waveAlpha",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // STOP — pilule fond brun-rouge très sombre, texte saumon.
        Box(
            modifier = Modifier
                .background(NexusDesign.StopBg, CircleShape)
                .border(1.dp, NexusDesign.StopStroke, CircleShape)
                .clickable(onClick = onStop)
                .padding(horizontal = 26.dp, vertical = 15.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "STOP",
                color = NexusDesign.Salmon,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
            )
        }

        // Écoute continue — rond, contour bleu, icône d'ondes.
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(
                    if (continuousActive) NexusDesign.AccentSoft else Color.Transparent,
                    CircleShape,
                )
                .border(
                    if (continuousActive) 2.dp else 1.dp,
                    if (continuousActive) NexusDesign.Accent else NexusDesign.AccentRing,
                    CircleShape,
                )
                .clickable(onClick = onToggleContinuous),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Waves,
                contentDescription = "Conversation continue",
                tint = NexusDesign.Accent.copy(alpha = waveAlpha),
                modifier = Modifier.size(26.dp),
            )
        }

        // Parler à la demande — rond, contour rouge sombre, micro saumon.
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(if (listening) NexusDesign.SalmonSoft else Color.Transparent, CircleShape)
                .border(
                    if (listening) 2.dp else 1.dp,
                    if (listening) NexusDesign.Salmon else NexusDesign.SalmonRing,
                    CircleShape,
                )
                .clickable(onClick = onPushToTalk),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Mic,
                contentDescription = "Parler",
                tint = NexusDesign.Salmon,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}
