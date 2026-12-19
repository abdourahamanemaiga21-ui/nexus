package com.nexus.assistant.ui.orb

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import com.nexus.assistant.core.local.CoreState
import kotlin.math.cos
import kotlin.math.sin

/**
 * Partie 8 — décor futuriste autour de l'orbe : **cadres hexagonaux**, **socle
 * holographique** et repères d'angle.
 *
 * Contraintes tenues (Partie 9) :
 *  - tout est dessiné en [Canvas] vectoriel : aucun bitmap, aucun flou
 *    (`BlurEffect`), donc léger sur un Redmi ;
 *  - une seule rotation animée (le cadre hexagonal extérieur) : le décor ne
 *    consomme pas une seconde horloge d'animation ;
 *  - `active = false` fige tout (écran non visible / aperçu des réglages) ;
 *  - l'opacité suit l'état réel du Core : discret au repos, plus marqué quand
 *    Nexus travaille — le décor raconte quelque chose au lieu d'être un cadre
 *    décoratif immobile.
 *
 * Le décor est dessiné DERRIÈRE l'orbe : il ne masque jamais la boule, et la
 * lettre « N » reste discrète et centrée ([OrbLogo]).
 */
@Composable
fun OrbDecor(
    state: CoreState,
    accent: Color,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val transition = rememberInfiniteTransition(label = "orbDecor")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (active) 360f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 48_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hexRotation",
    )
    val hologram by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hologram",
    )

    val intensity = when (state) {
        CoreState.IDLE -> 0.35f
        CoreState.LISTENING, CoreState.THINKING, CoreState.EXECUTING -> 0.75f
        CoreState.SPEAKING -> 0.9f
        CoreState.ERROR -> 0.5f
    }

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        val frameAlpha = intensity.coerceIn(0f, 1f)
        val hairline = (radius * 0.006f).coerceAtLeast(0.6f)

        // 1. Socle holographique : ellipse lumineuse SOUS la sphère + deux
        //    lignes de balayage, comme un projecteur.
        val baseCenterY = center.y + radius * 0.92f
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.22f * intensity),
                    accent.copy(alpha = 0.06f * intensity),
                    Color.Transparent,
                ),
                center = Offset(center.x, baseCenterY),
                radius = radius * 0.75f,
            ),
            topLeft = Offset(center.x - radius * 0.62f, baseCenterY - radius * 0.16f),
            size = Size(radius * 1.24f, radius * 0.32f),
        )
        repeat(2) { index ->
            val y = baseCenterY + radius * (0.10f + 0.10f * index)
            drawLine(
                color = accent.copy(alpha = (0.28f - index * 0.10f) * intensity),
                start = Offset(center.x - radius * (0.42f - index * 0.08f), y),
                end = Offset(center.x + radius * (0.42f - index * 0.08f), y),
                strokeWidth = hairline,
            )
        }

        // 2. Cadres hexagonaux : un anneau hexagonal fin qui tourne lentement,
        //    et un second, plus large, contre-rotatif, très discret.
        hexagon(center, radius * 1.02f, rotation, accent, 0.30f * frameAlpha, hairline)
        hexagon(center, radius * 1.14f, -rotation * 0.6f, accent, 0.16f * frameAlpha, hairline)

        // 3. Repères d'angle : quatre équerres qui encadrent l'orbe sans le
        //    toucher (style interface premium).
        val arm = radius * 0.16f
        val inset = radius * 0.98f
        val corners = listOf(
            Offset(center.x - inset, center.y - inset),
            Offset(center.x + inset, center.y - inset),
            Offset(center.x + inset, center.y + inset),
            Offset(center.x - inset, center.y + inset),
        )
        val holo = hologram * frameAlpha
        corners.forEachIndexed { index, corner ->
            val dx = if (index % 2 == 0) arm else -arm
            val dy = if (index < 2) arm else -arm
            drawLine(
                color = accent.copy(alpha = 0.45f * holo),
                start = corner,
                end = Offset(corner.x + dx, corner.y),
                strokeWidth = hairline * 1.4f,
            )
            drawLine(
                color = accent.copy(alpha = 0.45f * holo),
                start = corner,
                end = Offset(corner.x, corner.y + dy),
                strokeWidth = hairline * 1.4f,
            )
        }
    }
}

/** Trace un hexagone régulier de rayon [radius] tourné de [rotationDegrees]. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.hexagon(
    center: Offset,
    radius: Float,
    rotationDegrees: Float,
    color: Color,
    alpha: Float,
    strokeWidth: Float,
) {
    val path = Path()
    repeat(6) { index ->
        val angle = Math.toRadians((rotationDegrees + index * 60.0))
        val point = Offset(
            center.x + (radius * cos(angle)).toFloat(),
            center.y + (radius * sin(angle)).toFloat(),
        )
        if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }
    path.close()
    drawPath(path = path, color = color.copy(alpha = alpha.coerceIn(0f, 1f)), style = Stroke(width = strokeWidth))
}
