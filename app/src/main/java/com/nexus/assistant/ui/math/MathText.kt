package com.nexus.assistant.ui.math

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Affichage d'un texte pouvant contenir des formules.
 *
 * - une ligne sans formule est rendue par un [Text] normal (retour à la ligne
 *   naturel) ;
 * - une ligne contenant fraction, racine, exposant ou indice est rendue
 *   élément par élément, avec de vraies fractions empilées (barre au milieu),
 *   des exposants remontés et des racines surmontées d'une barre.
 *
 * Le rendu ne dépend d'aucune bibliothèque : c'est la contrepartie graphique
 * de [MathParser], testable séparément.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MathRichText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val base = style.fontSize.takeIf { it != TextUnit.Unspecified } ?: 14.sp
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        text.split('\n').forEach { line ->
            if (line.isBlank()) {
                Spacer(Modifier.height((base.value * 0.5f).dp))
                return@forEach
            }
            val node = MathParser.parse(line)
            if (node.requiresLayout()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    flatten(node).forEach { atom ->
                        MathAtom(node = atom, base = base, color = color, scale = 1f)
                    }
                }
            } else {
                // Aucune formule : texte normal, mise en page d'origine.
                Text(line, style = style, color = color)
            }
        }
    }
}

/** true si l'arbre contient un élément qui a besoin d'une mise en page dédiée. */
private fun MathNode.requiresLayout(): Boolean = when (this) {
    is MathNode.Fraction, is MathNode.Root, is MathNode.Power, is MathNode.Subscript -> true
    is MathNode.Row -> children.any { it.requiresLayout() }
    else -> false
}

/** Éclate une ligne en atomes affichables (mots et formules). */
private fun flatten(node: MathNode): List<MathNode> = when (node) {
    is MathNode.Row -> node.children.flatMap { flatten(it) }
    is MathNode.Text -> splitWords(node.value)
    else -> listOf(node)
}

/**
 * Découpe un texte en mots affichables : les espaces deviennent l'espacement
 * entre atomes, et la ponctuation se recolle au mot précédent (pas d'espace
 * parasite avant une virgule).
 */
private fun splitWords(text: String): List<MathNode> {
    val out = mutableListOf<String>()
    text.split(' ').filter { it.isNotEmpty() }.forEach { word ->
        val last = out.lastOrNull()
        if (last != null && word.first() in ",;:!?.)]}%") out[out.lastIndex] = last + word
        else out += word
    }
    return out.map { MathNode.Text(it) }
}

/** Un atome : texte, symbole, fraction, racine, exposant ou indice. */
@Composable
private fun MathAtom(
    node: MathNode,
    base: TextUnit,
    color: Color,
    scale: Float,
) {
    when (node) {
        is MathNode.Text -> MathPlain(node.value, base, color, scale)
        is MathNode.Symbol -> MathPlain(node.value, base, color, scale)
        is MathNode.Row -> Row(verticalAlignment = Alignment.CenterVertically) {
            node.children.forEach { MathAtom(it, base, color, scale) }
        }
        is MathNode.Fraction -> MathFraction(node, base, color, scale)
        is MathNode.Power -> MathPower(node, base, color, scale)
        is MathNode.Subscript -> MathSubscript(node, base, color, scale)
        is MathNode.Root -> MathRoot(node, base, color, scale)
    }
}

@Composable
private fun MathPlain(text: String, base: TextUnit, color: Color, scale: Float) {
    Text(text = text, color = color, fontSize = base * scale)
}

/**
 * Vraie fraction : numérateur, barre horizontale de la largeur du plus large
 * des deux, dénominateur. Le trait est dessiné, pas simulé par des caractères.
 */
@Composable
private fun MathFraction(node: MathNode.Fraction, base: TextUnit, color: Color, scale: Float) {
    Column(
        modifier = Modifier.width(IntrinsicSize.Max),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MathAtom(node.numerator, base, color, scale * 0.92f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp),
        ) {
            drawRect(color = color, size = size)
        }
        MathAtom(node.denominator, base, color, scale * 0.92f)
    }
}

/** Exposant remonté et réduit, comme dans un vrai ouvrage. */
@Composable
private fun MathPower(node: MathNode.Power, base: TextUnit, color: Color, scale: Float) {
    val density = LocalDensity.current
    val raise = with(density) { (base * 0.34f * scale).toDp() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        MathAtom(node.base, base, color, scale)
        Column(modifier = Modifier.offset(y = -raise)) {
            MathAtom(node.exponent, base, color, scale * 0.72f)
        }
    }
}

/** Indice descendu (H₂O, a₁...). */
@Composable
private fun MathSubscript(node: MathNode.Subscript, base: TextUnit, color: Color, scale: Float) {
    val density = LocalDensity.current
    val drop = with(density) { (base * 0.22f * scale).toDp() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        MathAtom(node.base, base, color, scale)
        Column(modifier = Modifier.offset(y = drop)) {
            MathAtom(node.index, base, color, scale * 0.72f)
        }
    }
}

/**
 * Racine : signe radical, puis radicande surmonté d'une barre de la même
 * largeur (le trait supérieur fait partie du dessin, pas du texte).
 */
@Composable
private fun MathRoot(node: MathNode.Root, base: TextUnit, color: Color, scale: Float) {
    Row(verticalAlignment = Alignment.Bottom) {
        node.degree?.let { degree ->
            Column(modifier = Modifier.offset(y = (-6).dp)) {
                MathAtom(degree, base, color, scale * 0.6f)
            }
        }
        Text("√", color = color, fontSize = base * 1.25f * scale)
        Column(
            modifier = Modifier.width(IntrinsicSize.Max),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp),
            ) {
                drawRect(color = color, size = size)
            }
            MathAtom(node.radicand, base, color, scale)
        }
    }
}
