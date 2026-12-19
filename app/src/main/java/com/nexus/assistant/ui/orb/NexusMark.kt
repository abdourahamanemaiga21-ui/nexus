package com.nexus.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Le mark de Nexus : un **N en cristal facetté**, dégradé violet → bleu.
 *
 * Pourquoi ce dessin plutôt qu'un cercle dans un cercle : la lettre dit le nom
 * de l'assistant d'un coup d'œil, et les facettes (quatre plans, une arête
 * claire, un reflet de verre) donnent la matière « cristal » de la référence,
 * sans aucune image bitmap ni flou coûteux : uniquement des [Path] et des
 * dégradés linéaires dessinés par le Canvas de Compose.
 *
 * Les proportions sont normalisées dans un carré : le mark reste net à toutes
 * les tailles (icône d'écran, centre de l'orbe, en-tête).
 */
@Composable
fun NexusCrystalMark(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    alpha: Float = 1f,
    /** Couleur du halo de verre derrière la lettre (null = aucun halo). */
    glow: Color? = null,
) {
    Canvas(modifier = modifier.size(size)) {
        val side = this.size.minDimension
        val ox = (this.size.width - side) / 2f
        val oy = (this.size.height - side) / 2f
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0.01f) return@Canvas

        // Halo de verre : un seul dégradé radial, très léger.
        glow?.let { tint ->
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tint.copy(alpha = 0.30f * a), Color.Transparent),
                    center = Offset(ox + side / 2f, oy + side / 2f),
                    radius = side * 0.62f,
                ),
                radius = side * 0.62f,
                center = Offset(ox + side / 2f, oy + side / 2f),
            )
        }

        crystalN(ox, oy, side, a)
    }
}

/**
 * Trace le N facetté dans le carré ([ox], [oy], [side]).
 *
 * Facettes (de gauche à droite) : jambe gauche violette, diagonale
 * violet → bleu, jambe droite bleu → cyan, puis deux arêtes claires. C'est ce
 * découpage qui donne l'effet « cristal taillé » plutôt qu'un aplat.
 */
internal fun DrawScope.crystalN(ox: Float, oy: Float, side: Float, alpha: Float) {
    fun x(f: Float) = ox + side * f
    fun y(f: Float) = oy + side * f

    val violet = Color(0xFF8B5CF6)
    val violetLight = Color(0xFFC4B5FD)
    val blue = Color(0xFF3B82F6)
    val cyan = Color(0xFF67E8F9)
    val ink = Color(0xFF0B0616)

    // --- Jambe gauche (deux facettes) -----------------------------------
    val leftOuter = Path().apply {
        moveTo(x(0.20f), y(0.78f))
        lineTo(x(0.34f), y(0.78f))
        lineTo(x(0.34f), y(0.22f))
        lineTo(x(0.20f), y(0.22f))
        close()
    }
    drawPath(
        path = leftOuter,
        brush = Brush.linearGradient(
            colors = listOf(violetLight.copy(alpha = 0.95f * alpha), violet.copy(alpha = 0.95f * alpha)),
            start = Offset(x(0.20f), y(0.22f)),
            end = Offset(x(0.34f), y(0.78f)),
        ),
    )
    val leftFacet = Path().apply {
        moveTo(x(0.34f), y(0.22f))
        lineTo(x(0.34f), y(0.78f))
        lineTo(x(0.46f), y(0.78f))
        lineTo(x(0.46f), y(0.22f))
        close()
    }
    drawPath(
        path = leftFacet,
        brush = Brush.linearGradient(
            colors = listOf(violet.copy(alpha = 0.55f * alpha), ink.copy(alpha = 0.85f * alpha)),
            start = Offset(x(0.34f), y(0.22f)),
            end = Offset(x(0.46f), y(0.78f)),
        ),
    )

    // --- Diagonale (le trait qui fait le N) -----------------------------
    val diagonal = Path().apply {
        moveTo(x(0.34f), y(0.22f))
        lineTo(x(0.52f), y(0.22f))
        lineTo(x(0.66f), y(0.78f))
        lineTo(x(0.48f), y(0.78f))
        close()
    }
    drawPath(
        path = diagonal,
        brush = Brush.linearGradient(
            colors = listOf(
                violetLight.copy(alpha = 0.98f * alpha),
                violet.copy(alpha = 0.95f * alpha),
                blue.copy(alpha = 0.95f * alpha),
            ),
            start = Offset(x(0.34f), y(0.22f)),
            end = Offset(x(0.66f), y(0.78f)),
        ),
    )

    // --- Jambe droite (deux facettes) -----------------------------------
    val rightFacet = Path().apply {
        moveTo(x(0.56f), y(0.22f))
        lineTo(x(0.68f), y(0.22f))
        lineTo(x(0.68f), y(0.78f))
        lineTo(x(0.56f), y(0.78f))
        close()
    }
    drawPath(
        path = rightFacet,
        brush = Brush.linearGradient(
            colors = listOf(ink.copy(alpha = 0.80f * alpha), blue.copy(alpha = 0.60f * alpha)),
            start = Offset(x(0.56f), y(0.22f)),
            end = Offset(x(0.68f), y(0.78f)),
        ),
    )
    val rightOuter = Path().apply {
        moveTo(x(0.68f), y(0.22f))
        lineTo(x(0.80f), y(0.22f))
        lineTo(x(0.80f), y(0.78f))
        lineTo(x(0.68f), y(0.78f))
        close()
    }
    drawPath(
        path = rightOuter,
        brush = Brush.linearGradient(
            colors = listOf(blue.copy(alpha = 0.95f * alpha), cyan.copy(alpha = 0.90f * alpha)),
            start = Offset(x(0.68f), y(0.22f)),
            end = Offset(x(0.80f), y(0.78f)),
        ),
    )

    // --- Arêtes claires : l'effet « verre taillé » ----------------------
    val edge = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.55f * alpha),
            Color.White.copy(alpha = 0.05f * alpha),
        ),
        start = Offset(x(0.20f), y(0.22f)),
        end = Offset(x(0.80f), y(0.78f)),
    )
    val edges = Path().apply {
        moveTo(x(0.20f), y(0.22f))
        lineTo(x(0.34f), y(0.22f))
        lineTo(x(0.52f), y(0.22f))
        lineTo(x(0.68f), y(0.22f))
        lineTo(x(0.80f), y(0.22f))
    }
    drawPath(path = edges, brush = edge, style = Stroke(width = side * 0.012f))

    // Reflet : une fine lame de lumière sur la jambe gauche.
    val shine = Path().apply {
        moveTo(x(0.23f), y(0.26f))
        lineTo(x(0.30f), y(0.26f))
        lineTo(x(0.30f), y(0.66f))
        lineTo(x(0.23f), y(0.66f))
        close()
    }
    drawPath(
        path = shine,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.35f * alpha),
                Color.White.copy(alpha = 0f),
            ),
            start = Offset(x(0.23f), y(0.26f)),
            end = Offset(x(0.30f), y(0.66f)),
        ),
    )
}
