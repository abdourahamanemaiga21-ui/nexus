package com.nexus.assistant.ui.vocal

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.ui.modern.NexusDesign
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zone de l'orbe de l'écran vocal.
 *
 * ⚠️ PROVISOIRE (Phase 1) : ce dessin est un placeholder qui réagit aux états
 * (rotation, halo, pulsation) avec les nouveaux accents bleu/saumon. La Phase 2
 * le remplace par le vrai moteur `ui/orb` (OrbRenderer + projection 3D maison
 * + registre de styles). L'API publique ([state], [audioLevel], [onTap],
 * [onLongPress]) est déjà celle attendue par l'écran principal.
 */
@Composable
fun OrbStage(
    state: CoreState,
    audioLevel: Float,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = state != CoreState.IDLE && state != CoreState.ERROR

    // Transition douce entre les états : l'intensité suit l'état avec un fondu.
    val glow by animateFloatAsState(
        targetValue = when (state) {
            CoreState.IDLE -> 0.45f
            CoreState.LISTENING -> 0.85f
            CoreState.THINKING -> 0.95f
            CoreState.SPEAKING -> 0.9f
            CoreState.EXECUTING -> 1f
            CoreState.ERROR -> 0.4f
        },
        animationSpec = tween(650, easing = LinearEasing),
        label = "orbGlow",
    )

    // Rotation : plus rapide quand Nexus « travaille ».
    val spinDuration = when (state) {
        CoreState.THINKING, CoreState.EXECUTING -> 2600
        CoreState.LISTENING -> 4800
        CoreState.SPEAKING -> 6000
        else -> 14000
    }
    val transition = rememberInfiniteTransition(label = "orbPlaceholder")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(spinDuration, easing = LinearEasing)),
        label = "spin",
    )
    val breathe by transition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            tween(if (active) 1400 else 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )

    // Niveau micro 0..1 → léger gain de luminosité à l'écoute.
    val level = audioLevel.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures(
                onTap = { onTap() },
                onLongPress = { onLongPress() },
            )
        },
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f * breathe

        // 1. Halo radial (bleu accent → transparent), intensifié par le micro.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NexusDesign.Accent.copy(alpha = (0.10f + glow * 0.22f + level * 0.15f)),
                    Color.Transparent,
                ),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )

        // 2. Anneau extérieur fin.
        drawCircle(
            color = NexusDesign.Accent.copy(alpha = 0.35f + glow * 0.3f),
            radius = radius * 0.86f,
            center = center,
            style = Stroke(width = radius * 0.012f),
        )

        // 3. Filaments : arcs partiels saumon qui tournent.
        repeat(3) { i ->
            val startAngle = spin + i * 120f
            drawArc(
                color = NexusDesign.Salmon.copy(alpha = 0.28f + glow * 0.22f),
                startAngle = startAngle,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.78f, center.y - radius * 0.78f),
                size = androidx.compose.ui.geometry.Size(radius * 1.56f, radius * 1.56f),
                style = Stroke(width = radius * 0.02f),
            )
        }

        // 4. Points lumineux précalculés en angle, pas d'allocation par image.
        val dots = 16
        for (i in 0 until dots) {
            val angle = Math.toRadians((spin * 0.7 + i * (360.0 / dots)))
            val orbit = radius * (0.5f + 0.16f * ((i % 3) / 2f))
            val px = center.x + (orbit * cos(angle)).toFloat()
            val py = center.y + (orbit * sin(angle)).toFloat()
            drawCircle(
                color = NexusDesign.Accent.copy(alpha = 0.25f + glow * 0.45f),
                radius = radius * (0.010f + 0.006f * (i % 2)),
                center = Offset(px, py),
            )
        }

        // 5. Cœur : dégradé bleu → saumon → presque noir.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NexusDesign.Accent.copy(alpha = 0.9f),
                    NexusDesign.Salmon.copy(alpha = 0.55f),
                    NexusDesign.Ink,
                ),
                center = center,
                radius = radius * 0.52f,
            ),
            radius = radius * 0.52f,
            center = center,
        )

        // 6. Point central noir (signature Nexus).
        drawCircle(color = NexusDesign.Ink, radius = radius * 0.14f, center = center)

        // 7. Reflet verre.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.16f * glow), Color.Transparent),
                center = Offset(center.x - radius * 0.16f, center.y - radius * 0.2f),
                radius = radius * 0.3f,
            ),
            radius = radius * 0.3f,
            center = Offset(center.x - radius * 0.16f, center.y - radius * 0.2f),
        )
    }
}

