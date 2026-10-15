package com.nexus.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.ui.modern.NexusDesign

/**
 * Zone d'orbe pilotée par le moteur [OrbRenderer] (Phase 2).
 *
 * L'horloge est monotone (frame time de Compose) ; l'état et le niveau micro
 * entrent dans [OrbFrame] à chaque image. Le style vient du registre
 * [OrbStyles] (index persisté dans settings.orbStyle) et les couleurs du
 * registre [OrbPalettes] (index persisté dans settings.orbTheme).
 *
 * Quand [dynamic] est vrai (réglage « orbe dynamique », activé par défaut),
 * la palette est teintée par l'état RÉEL du Core : cyan en écoute, violet en
 * réflexion, saumon quand Nexus parle, vert à l'exécution, rouge en panne. Le
 * style garde la forme, la couleur raconte ce qui se passe.
 */
@Composable
fun OrbStage(
    state: CoreState,
    audioLevel: Float,
    style: Int,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    palette: OrbPalette = OrbPalettes.at(0),
    dynamic: Boolean = true,
) {
    // Horloge monotone du moteur : aucune allocation par image.
    var timeMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var start = -1L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (start < 0) start = now
                timeMs = (now - start) / 1_000_000L
            }
        }
    }

    // Palette réellement affichée : teintée par l'état réel si l'orbe
    // dynamique est activé (même calcul que le moteur, testable en JVM).
    val colors = OrbPalettes.effective(palette, state, dynamic)

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures(
                onTap = { onTap() },
                onLongPress = { onLongPress() },
            )
        },
    ) {
        val scene = OrbRenderer.render(
            frame = OrbFrame(timeMs = timeMs, state = state, audioLevel = audioLevel),
            style = style,
        )
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        scene.forEach { primitive ->
            when (primitive) {
                is OrbPrimitive.Glow -> {
                    val color = primitive.layer.color(colors)
                    val c = Offset(center.x + primitive.x * radius, center.y + primitive.y * radius)
                    val r = primitive.r * radius
                    if (r > 0f) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(color.copy(alpha = primitive.alpha.coerceIn(0f, 1f)), Color.Transparent),
                                center = c,
                                radius = r,
                            ),
                            radius = r,
                            center = c,
                        )
                    }
                }

                is OrbPrimitive.Disc -> {
                    val c = Offset(center.x + primitive.x * radius, center.y + primitive.y * radius)
                    drawCircle(
                        color = primitive.layer.color(colors).copy(alpha = primitive.alpha.coerceIn(0f, 1f)),
                        radius = (primitive.r * radius).coerceAtLeast(0f),
                        center = c,
                    )
                }

                is OrbPrimitive.Arc -> {
                    val r = primitive.r * radius
                    drawArc(
                        color = primitive.layer.color(colors).copy(alpha = primitive.alpha.coerceIn(0f, 1f)),
                        startAngle = primitive.startAngle,
                        sweepAngle = primitive.sweep,
                        useCenter = false,
                        topLeft = Offset(center.x + primitive.x * radius - r, center.y + primitive.y * radius - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = (primitive.width * radius).coerceAtLeast(0.5f)),
                    )
                }

                is OrbPrimitive.Line -> {
                    drawLine(
                        color = primitive.layer.color(colors).copy(alpha = primitive.alpha.coerceIn(0f, 1f)),
                        start = Offset(center.x + primitive.x1 * radius, center.y + primitive.y1 * radius),
                        end = Offset(center.x + primitive.x2 * radius, center.y + primitive.y2 * radius),
                        strokeWidth = (primitive.width * radius).coerceAtLeast(0.5f),
                    )
                }
            }
        }
    }
}

/**
 * Couleur d'une couche : la palette effective (celle du réglage, teintée par
 * l'état réel si l'orbe dynamique est activé) fournit les accents ; le noir et
 * le blanc restent fixes pour garder le contraste du cœur et des reflets.
 */
private fun OrbLayer.color(palette: OrbPalette): Color = when (this) {
    OrbLayer.ACCENT -> Color(palette.accent)
    OrbLayer.SALMON -> Color(palette.heart)
    OrbLayer.INK -> NexusDesign.Ink
    OrbLayer.WHITE -> Color.White
    OrbLayer.DANGER -> Color(palette.danger)
}
