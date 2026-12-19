package com.nexus.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
 * **Couleurs (Partie 8)** : chaque primitive n'est plus dessinée d'un seul
 * aplat. Les halos et les cœurs reçoivent un dégradé radial à trois arrêts
 * (accent → cœur → transparent), les anneaux et filaments un dégradé
 * circulaire qui fait tourner les couleurs avec l'angle. La forme de chaque
 * style reste identique — son identité — seule la matière change.
 * * **Performance (Partie 9)**:
 *  - aucune image bitmap ni flou (`BlurEffect`) : uniquement des primitives
 *    vectorielles, donc un rendu net à toutes les tailles ;
 *  - le nombre de primitives est celui des styles (plafonné par style) ;
 *  - l'animation suit la cadence réelle de l'écran (aucun plafond qui
 *    ferait sauter des images) ;
 *  - l'animation s'arrête dès que l'écran n'est plus visible ([active]) ou que
 *    l'application passe en arrière-plan : aucun calcul dans le vide.
 *
 * Le centre de l'orbe reste **vide**, comme dans la référence : la matière et
 * le mouvement du style parlent seuls. Aucun logo, aucune lettre par-dessus.
 *
 * Quand [dynamic] est vrai (réglage « orbe dynamique », activé par défaut),
 * la palette est teintée par l'état RÉEL du Core : cyan en écoute, violet en
 * réflexion, saumon quand Nexus parle, vert à l'exécution, rouge en panne.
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
    /** false = écran non visible : l'animation est mise en pause. */
    active: Boolean = true,
    /**
     * Logo « N » en cristal au centre (petit et translucide). Activé par
     * défaut, désactivable dans le sélecteur d'orbe : l'animation reste
     * toujours visible, le logo ne la remplace jamais.
     */
    showLogo: Boolean = true,
) {
    // Cycle de vie : en arrière-plan, aucun dessin n'est calculé.
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember { mutableLongStateOf(if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) 1L else 0L) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) 1L else 0L
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val playing = active && resumed == 1L

    // Horloge monotone du moteur : aucune allocation par image.
    var timeMs by remember { mutableLongStateOf(0L) }
    // Une image par frame affichée : l'animation garde la fluidité native de
    // l'écran (60/90/120 Hz). Aucun saut d'image artificiel.
    LaunchedEffect(playing, style) {
        if (!playing) return@LaunchedEffect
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
    val accent = Color(colors.accent)
    val heart = Color(colors.heart)
    val spark = Color(colors.spark)
    val deep = Color(colors.deep)

    Box(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures(
                onTap = { onTap() },
                onLongPress = { onLongPress() },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scene = OrbRenderer.render(
                frame = OrbFrame(timeMs = timeMs, state = state, audioLevel = audioLevel),
                style = style,
            )
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Dégradés construits une fois par image (pas par primitive).
            val ringBrush = Brush.sweepGradient(
                0f to accent,
                0.35f to heart,
                0.6f to spark,
                0.85f to deep,
                1f to accent,
                center = center,
            )

            // --- Atmosphère + hologramme (partagés par tous les styles) -------
            // Ces quatre effets ne dépendent pas du style : ils donnent la
            // même matière « futuriste » à chaque orbe — profondeur derrière
            // la sphère, méridiens de fil de fer, ligne de balayage et liseré
            // lumineux sur le bord. Coût fixe (aucune boucle par particule).
            val t = timeMs / 1000f

            // 1. Atmosphère : halo large, respiration lente. Donne du volume
            //    autour de la forme sans flou (aucun BlurEffect).
            val atmosphere = 1.22f + 0.05f * kotlin.math.sin(t * 1.3f)
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.55f to Color.Transparent,
                        0.82f to accent.copy(alpha = 0.10f),
                        1f to Color.Transparent,
                    ),
                    center = center,
                    radius = radius * atmosphere,
                ),
                radius = radius * atmosphere,
                center = center,
            )

            // 2. Méridiens holographiques : trois ellipses qui s'ouvrent et se
            //    referment avec la rotation — la sphère se lit en 3D.
            repeat(3) { i ->
                val phase = t * (0.22f + 0.06f * i) + i * 1.05f
                val squash = kotlin.math.abs(kotlin.math.cos(phase)).coerceIn(0.04f, 1f)
                val tilt = kotlin.math.sin(phase) * radius * 0.06f
                drawOval(
                    color = accent.copy(alpha = 0.085f + 0.05f * squash),
                    topLeft = Offset(center.x - radius, center.y - radius * squash + tilt),
                    size = Size(radius * 2f, radius * 2f * squash),
                    style = Stroke(width = (radius * 0.006f).coerceAtLeast(0.6f)),
                )
            }

            // 3. Ligne de balayage : un fin trait horizontal qui traverse la
            //    sphère de haut en bas, éteint sur les bords (longueur = corde).
            if (radius > 36f) {
                val loop = (t * 0.55f) % 1f
                val y = -1.05f + 2.10f * loop
                val chord = kotlin.math.sqrt((1f - y * y).coerceAtLeast(0f))
                if (chord > 0.05f) {
                    val fade = kotlin.math.sin(loop * Math.PI.toFloat())
                    val yPx = center.y + y * radius * 0.98f
                    val half = radius * 0.98f * chord
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                0.5f to spark.copy(alpha = 0.22f * fade),
                                1f to Color.Transparent,
                            ),
                            startX = center.x - half,
                            endX = center.x + half,
                        ),
                        start = Offset(center.x - half, yPx),
                        end = Offset(center.x + half, yPx),
                        strokeWidth = (radius * 0.010f).coerceAtLeast(0.8f),
                    )
                }
            }

            // 4. Liseré lumineux : un croissant vif sur le bord, qui tourne
            //    lentement — l'orbe paraît éclairé de l'extérieur.
            val rimStart = (t * 18f) % 360f
            drawArc(
                brush = ringBrush,
                alpha = 0.55f,
                startAngle = rimStart,
                sweepAngle = 96f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.985f, center.y - radius * 0.985f),
                size = Size(radius * 1.97f, radius * 1.97f),
                style = Stroke(width = (radius * 0.014f).coerceAtLeast(0.8f)),
            )
            drawArc(
                brush = ringBrush,
                alpha = 0.20f,
                startAngle = rimStart + 180f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.88f, center.y - radius * 0.88f),
                size = Size(radius * 1.76f, radius * 1.76f),
                style = Stroke(width = (radius * 0.005f).coerceAtLeast(0.5f)),
            )

            scene.forEach { primitive ->
                when (primitive) {
                    is OrbPrimitive.Glow -> {
                        val c = Offset(center.x + primitive.x * radius, center.y + primitive.y * radius)
                        val r = primitive.r * radius
                        // Géométrie non finie (NaN / infini) : on saute la
                        // primitive au lieu de laisser le dessin échouer.
                        if (!r.isFinite() || !c.x.isFinite() || !c.y.isFinite()) return@forEach
                        if (r > 0f) {
                            val a = primitive.alpha.coerceIn(0f, 1f)
                            // Dégradé multicolore : accent au centre, cœur à
                            // mi-course, puis transparence.
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colorStops = arrayOf(
                                        0f to primitive.layer.color(colors, accent, heart, spark).copy(alpha = a),
                                        0.55f to heart.copy(alpha = a * 0.55f),
                                        1f to Color.Transparent,
                                    ),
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
                        val r = (primitive.r * radius).coerceAtLeast(0f)
                        if (!r.isFinite() || !c.x.isFinite() || !c.y.isFinite()) return@forEach
                        val a = primitive.alpha.coerceIn(0f, 1f)
                        val base = primitive.layer.color(colors, accent, heart, spark)
                        if (r > radius * 0.06f) {
                            // Gros disques : vraie profondeur de verre.
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colorStops = arrayOf(
                                        0f to base.copy(alpha = a),
                                        0.7f to base.copy(alpha = a * 0.85f),
                                        1f to heart.copy(alpha = a * 0.55f),
                                    ),
                                    center = Offset(c.x - r * 0.25f, c.y - r * 0.30f),
                                    radius = r,
                                ),
                                radius = r,
                                center = c,
                            )
                        } else {
                            drawCircle(color = base.copy(alpha = a), radius = r, center = c)
                        }
                    }

                    is OrbPrimitive.Arc -> {
                        val r = primitive.r * radius
                        if (!r.isFinite() || r <= 0f) return@forEach
                        drawArc(
                            brush = ringBrush,
                            alpha = primitive.alpha.coerceIn(0f, 1f),
                            startAngle = primitive.startAngle,
                            sweepAngle = primitive.sweep,
                            useCenter = false,
                            topLeft = Offset(center.x + primitive.x * radius - r, center.y + primitive.y * radius - r),
                            size = Size(r * 2f, r * 2f),
                            style = Stroke(width = (primitive.width * radius).coerceAtLeast(0.5f)),
                        )
                    }

                    is OrbPrimitive.Line -> {
                        // Couleur unie : un dégradé par segment allouait un
                        // Brush à CHAQUE image (constellations, prismes…).
                        // Le rendu est identique à l'œil, le coût par image ne
                        // l'est pas.
                        val a = primitive.alpha.coerceIn(0f, 1f)
                        drawLine(
                            color = primitive.layer.color(colors, accent, heart, spark).copy(alpha = a),
                            start = Offset(center.x + primitive.x1 * radius, center.y + primitive.y1 * radius),
                            end = Offset(center.x + primitive.x2 * radius, center.y + primitive.y2 * radius),
                            strokeWidth = (primitive.width * radius).coerceAtLeast(0.5f),
                        )
                    }
                }
            }
            // Logo « N » discret au centre : environ un quart du rayon,
            // translucide, posé sur un léger halo de verre. Il ne masque pas
            // l'animation (c'était le défaut de la version précédente : un N
            // géant coupait le mouvement au centre de chaque orbe).
            if (showLogo && radius > 30f) {
                val side = radius * 0.52f
                runCatching {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                heart.copy(alpha = 0.18f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = side * 0.9f,
                        ),
                        radius = side * 0.9f,
                        center = center,
                    )
                    crystalN(center.x - side / 2f, center.y - side / 2f, side, alpha = 0.78f)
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
private fun OrbLayer.color(
    palette: OrbPalette,
    accent: Color,
    heart: Color,
    spark: Color,
): Color = when (this) {
    OrbLayer.ACCENT -> accent
    OrbLayer.SALMON -> heart
    OrbLayer.INK -> NexusDesign.Ink
    OrbLayer.WHITE -> Color.White
    OrbLayer.DANGER -> Color(palette.danger)
}
