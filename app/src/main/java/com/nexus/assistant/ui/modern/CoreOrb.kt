package com.nexus.assistant.ui.modern

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nexus.assistant.core.local.CoreState
import kotlin.math.cos
import kotlin.math.sin

/**
 * Le Core Orb du zip, avancé : halo radial, anneau fin, cœur en dégradé,
 * point central, **particules orbitales**, **anneaux d'énergie** et
 * **scintillement** réactifs à l'état. 4 styles × 4 thèmes (réglages).
 */
@Composable
fun CoreOrb(
    state: CoreState,
    size: Dp,
    onPress: () -> Unit,
    style: Int = 0,
    themeIndex: Int = 0,
) {
    val theme = OrbTheme.list[themeIndex.coerceIn(0, OrbTheme.list.size - 1)]
    val active = state != CoreState.IDLE && state != CoreState.ERROR
    val pulse = rememberInfiniteTransition(label = "orb")

    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = when (state) {
            CoreState.LISTENING, CoreState.SPEAKING -> 1.10f
            CoreState.THINKING, CoreState.EXECUTING -> 1.06f
            else -> 1.03f
        },
        animationSpec = infiniteRepeatable(
            animation = tween(if (active) 900 else 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scale",
    )

    // Scintillement du halo (opacité oscillante).
    val shimmer by pulse.animateFloat(
        initialValue = 0.55f,
        targetValue = if (active) 0.95f else 0.75f,
        animationSpec = infiniteRepeatable(tween(if (active) 700 else 1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "shimmer",
    )

    // Rotation des particules (styles 1 et 2).
    val spin by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (active) 3600 else 9000, easing = LinearEasing)),
        label = "spin",
    )

    val ringColor = when (state) {
        CoreState.IDLE -> theme.ring.copy(alpha = 0.35f)
        CoreState.THINKING, CoreState.EXECUTING -> theme.ring.copy(alpha = 0.65f)
        CoreState.LISTENING -> theme.ring
        CoreState.SPEAKING -> theme.heart.copy(alpha = 0.85f)
        CoreState.ERROR -> NexusDesign.Danger.copy(alpha = 0.5f)
    }

    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .size(size)
            .scale(scale)
            .clickable(interactionSource = interaction, indication = null, onClick = onPress),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = this.size.minDimension / 2f

            // 1. Halo radial extérieur (scintillant).
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.ring.copy(alpha = 0.30f * shimmer), Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )

            // 2. Anneau fin.
            drawCircle(color = ringColor, radius = radius * 0.86f, center = center, style = Stroke(width = radius * 0.035f))

            // 3. Style « anneau pulsé » : doubles anneaux rotatifs.
            if (style == 2) {
                drawCircle(
                    color = theme.ring.copy(alpha = 0.4f),
                    radius = radius * 0.72f,
                    center = center,
                    style = Stroke(width = radius * 0.02f),
                )
                repeat(3) { i ->
                    val angle = Math.toRadians((spin + i * 120).toDouble())
                    val dot = center + Offset(
                        (radius * 0.72f * cos(angle)).toFloat(),
                        (radius * 0.72f * sin(angle)).toFloat(),
                    )
                    drawCircle(color = theme.heart, radius = radius * 0.045f, center = dot)
                }
            }

            // 4. Particules orbitales (style 1 et 2).
            if (style == 1 || style == 2) {
                repeat(7) { i ->
                    val angle = Math.toRadians(spin * (if (i % 2 == 0) 1.0 else -0.6) + i * 51.4)
                    val orbit = radius * (0.55f + 0.28f * (i % 3) / 2f)
                    val p = center + Offset(
                        (orbit * cos(angle)).toFloat(),
                        (orbit * sin(angle)).toFloat(),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(theme.particles.copy(alpha = 0.9f), Color.Transparent),
                            center = p,
                            radius = radius * 0.09f,
                        ),
                        radius = radius * (0.05f + 0.02f * (i % 2)),
                        center = p,
                    )
                }
            }

            // 5. Cœur en dégradé (violet clair → nexus → profond).
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.heart, theme.ring, theme.deep, NexusDesign.Ink),
                    center = center,
                    radius = radius * 0.55f,
                ),
                radius = radius * 0.55f,
                center = center,
            )

            // 6. Point central noir (signature du zip).
            drawCircle(color = NexusDesign.Ink, radius = radius * 0.16f, center = center)

            // 7. Reflet lumineux (effet verre).
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.22f * shimmer), Color.Transparent),
                    center = center - Offset(radius * 0.18f, radius * 0.22f),
                    radius = radius * 0.3f,
                ),
                radius = radius * 0.3f,
                center = center - Offset(radius * 0.18f, radius * 0.22f),
            )
        }

        // Style minimaliste : aucun décor additionnel (le Canvas suffit).
        if (style == 3) {
            Box(
                modifier = Modifier
                    .size(size * 0.16f)
                    .background(Color.Transparent),
            )
        }
    }
}
