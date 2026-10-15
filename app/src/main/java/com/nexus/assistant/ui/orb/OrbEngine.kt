package com.nexus.assistant.ui.orb

import com.nexus.assistant.core.local.CoreState
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/* -------------------------------------------------------------------------- */
/* Projection 3D maison (aucune dépendance : math pur, testable en JVM)        */
/* -------------------------------------------------------------------------- */

/** Point 3D sur la sphère unité de l'orbe. */
data class OrbPoint3(val x: Float, val y: Float, val z: Float)

/** Point 2D projeté : coordonnées normalisées (-1..1) + profondeur 0..1 (1 = devant). */
data class OrbPoint2(val x: Float, val y: Float, val depth: Float)

object OrbProjection {

    /** Rotation autour de Y (yaw) puis X (pitch), en radians. */
    fun rotate(p: OrbPoint3, yaw: Float, pitch: Float): OrbPoint3 {
        val cy = cos(yaw)
        val sy = sin(yaw)
        val x1 = p.x * cy + p.z * sy
        val z1 = -p.x * sy + p.z * cy
        val cx = cos(pitch)
        val sx = sin(pitch)
        return OrbPoint3(x1, p.y * cx - z1 * sx, p.y * sx + z1 * cx)
    }

    /**
     * Projection perspective : caméra sur l'axe Z à [distance] de l'origine.
     * Un point proche (z grand) est agrandi ; la profondeur normalisée sert à
     * moduler taille/opacité des points arrière.
     */
    fun project(p: OrbPoint3, distance: Float = 3f): OrbPoint2 {
        val scale = distance / (distance - p.z)
        return OrbPoint2(p.x * scale, p.y * scale, (p.z + 1f) / 2f)
    }

    /** Répartition homogène de [count] points sur la sphère (suites de Fibonacci). */
    fun sphere(count: Int): List<OrbPoint3> {
        if (count <= 0) return emptyList()
        val golden = (1f + sqrt(5f)) / 2f
        return (0 until count).map { i ->
            val theta = (2f * Math.PI.toFloat() * i) / golden
            val phi = acos(1f - 2f * (i + 0.5f) / count)
            OrbPoint3(sin(phi) * cos(theta), sin(phi) * sin(theta), cos(phi))
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Entrées / scène du moteur                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Frame d'entrée du moteur : horloge monotone, état du Core et niveau micro.
 * Le renderer est une fonction pure de ces trois valeurs (aucun état caché),
 * ce qui le rend déterministe et testable sans Android.
 */
data class OrbFrame(
    val timeMs: Long,
    val state: CoreState,
    val audioLevel: Float = 0f,
)

/** Couche colorée d'une primitive (la palette reste côté Compose). */
enum class OrbLayer { ACCENT, SALMON, INK, WHITE, DANGER }

/**
 * Géométrie normalisée : unité = rayon de l'orbe (le dessinateur multiplie
 * par le rayon en pixels et recentre).
 */
sealed interface OrbPrimitive {
    val alpha: Float

    /** Dégradé radial (halo, nébuleuse…). */
    data class Glow(
        val x: Float,
        val y: Float,
        val r: Float,
        val layer: OrbLayer,
        override val alpha: Float,
    ) : OrbPrimitive

    /** Disque plein (cœur, points, taches). */
    data class Disc(
        val x: Float,
        val y: Float,
        val r: Float,
        val layer: OrbLayer,
        override val alpha: Float,
    ) : OrbPrimitive

    /** Anneau / arc (démarrage en degrés, sweep en degrés). */
    data class Arc(
        val x: Float,
        val y: Float,
        val r: Float,
        val width: Float,
        val layer: OrbLayer,
        override val alpha: Float,
        val startAngle: Float,
        val sweep: Float,
    ) : OrbPrimitive

    /** Segment (constellations, cristaux). */
    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val width: Float,
        val layer: OrbLayer,
        override val alpha: Float,
    ) : OrbPrimitive
}

/**
 * Contexte animé transmis à chaque style : temps, rotation, intensité d'état,
 * respiration et niveau micro — les styles ne calculent que la géométrie.
 */
data class OrbEnv(
    /** Secondes écoulées (horloge monotone). */
    val t: Float,
    /** Angle de rotation courant en radians (vitesse pilotée par l'état). */
    val spin: Float,
    /** Intensité de l'état 0..1 (halo plus vif en réflexion/exécution). */
    val glow: Float,
    /** Facteur de respiration ~0.94..1.10 (micro + battement). */
    val breathe: Float,
    /** Niveau micro borné 0..1. */
    val level: Float,
    val state: CoreState,
    val active: Boolean,
) {
    /** Onde sinusoïdale : [cycles] par seconde, décalée de [phase] radians. */
    fun wave(cycles: Float = 1f, phase: Float = 0f): Float =
        sin(t * cycles * TWO_PI + phase)
}

private const val TWO_PI = 6.2831853f

/** Deux pi (les styles raisonnent en tours comme en radians). */
private const val DEG = 0.017453292f

/** Conversion radians → degrés (les styles émettent des arcs en degrés). */
fun Float.toDeg(): Float = (this * 57.2957795f)

/** Conversion degrés → radians (calculs de positions polaires). */
fun Float.toRad(): Float = this * DEG

/* -------------------------------------------------------------------------- */
/* Renderer                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * Moteur d'orbes (Phase 2) : transforme une [OrbFrame] en scène de primitives
 * via le style sélectionné dans [OrbStyles]. Vitesse de rotation, halo et
 * respiration suivent l'état du Core et le niveau micro.
 */
object OrbRenderer {

    fun render(frame: OrbFrame, style: Int = 0): List<OrbPrimitive> {
        val t = frame.timeMs / 1000f
        val measured = frame.audioLevel.coerceIn(0f, 1f)
        val state = frame.state
        val active = state != CoreState.IDLE && state != CoreState.ERROR

        // Plafonné à 1 : plusieurs styles somment glow et niveau dans leurs
        // alphas (0.60 + glow * 0.40), donc dépasser 1 saturerait le rendu.
        val glow = when (state) {
            CoreState.IDLE -> 0.62f
            CoreState.LISTENING -> 0.95f
            CoreState.THINKING -> 1f
            CoreState.SPEAKING -> 0.95f
            CoreState.EXECUTING -> 1f
            CoreState.ERROR -> 0.5f
        }

        // Rotation franche : l'orbe ne doit jamais sembler posé. La voix et le
        // micro accélèrent encore le mouvement.
        val baseSpeed = when (state) {
            CoreState.THINKING, CoreState.EXECUTING -> 4.2f
            CoreState.LISTENING -> 2.8f
            CoreState.SPEAKING -> 2.1f
            else -> 1.2f
        }
        val speed = baseSpeed * (1f + measured * 0.9f)

        // Respiration : plus ample, et portée par le micro pendant l'écoute.
        val beat = if (active) 6.2f else 3.4f
        val breathe = 1f + 0.075f * sin(t * beat) + measured * 0.20f

        // Vivacité : l'orbe ne doit jamais sembler figé. Quand aucune mesure
        // micro n'est disponible (au repos, en réflexion, ou pendant la
        // synthèse, qui n'expose pas d'amplitude), une pulsation VISUELLE prend
        // le relais. Ce n'est pas une mesure audio, seulement une animation.
        // Pendant l'écoute en revanche, seul le niveau réel compte : silence
        // de l'utilisateur = orbe calme.
        val lifePulse = when (state) {
            CoreState.SPEAKING -> 0.48f + 0.52f * abs(sin(t * 7.6f)) * (0.60f + 0.40f * abs(sin(t * 2.1f)))
            CoreState.THINKING, CoreState.EXECUTING -> 0.28f + 0.34f * (0.5f + 0.5f * sin(t * 2.8f))
            CoreState.IDLE -> 0.16f + 0.24f * (0.5f + 0.5f * sin(t * 1.7f))
            CoreState.ERROR -> 0.12f
            CoreState.LISTENING -> measured
        }
        val level = maxOf(measured, lifePulse).coerceIn(0f, 1f)

        val env = OrbEnv(
            t = t,
            spin = t * speed,
            glow = glow,
            breathe = breathe,
            level = level,
            state = state,
            active = active,
        )
        // Le style donne la forme, l'état réel donne la signature : la même
        // scène d'état est ajoutée à tous les styles, donc l'orbe dit toujours
        // ce que Nexus fait en ce moment, quel que soit le style choisi.
        return OrbStyles.at(style).draw(env) + stateOverlay(env)
    }

    /**
     * Primitives propres à l'état réel, ajoutées par-dessus le style.
     * [OrbEnv.state] est l'état du Core, [OrbEnv.spin] / [OrbEnv.t] animent le
     * motif et [OrbEnv.level] module son intensité.
     */
    internal fun stateOverlay(e: OrbEnv): List<OrbPrimitive> {
        val p = ArrayList<OrbPrimitive>(12)
        when (e.state) {
            // Écoute : trois ondes concentriques qui partent du cœur ; la plus
            // lumineuse suit la voix réelle, un silence laisse l'orbe calme.
            CoreState.LISTENING -> repeat(3) { i ->
                val phase = (e.t * (0.85f + 0.25f * i) + i * 0.33f) % 1f
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f,
                    r = 0.34f + 0.72f * phase,
                    width = 0.010f + 0.006f * (1f - phase),
                    layer = OrbLayer.ACCENT,
                    alpha = (0.30f + 0.45f * e.level) * (1f - phase),
                    startAngle = 0f, sweep = 360f,
                )
            }

            // Réflexion : huit secteurs qui tournent, avec une tête vive :
            // l'utilisateur voit que Nexus cherche au lieu de deviner.
            CoreState.THINKING -> {
                val head = (e.t * 6f).toInt().mod(8)
                repeat(8) { i ->
                    val lead = i == head
                    p += OrbPrimitive.Arc(
                        x = 0f, y = 0f, r = 0.90f,
                        width = if (lead) 0.022f else 0.013f,
                        layer = OrbLayer.ACCENT,
                        alpha = if (lead) 0.85f else 0.28f + 0.22f * e.glow,
                        startAngle = e.spin.toDeg() * 1.6f + i * 45f, sweep = 26f,
                    )
                }
            }

            // Exécution : deux arcs contrarotatifs au bord, l'action est lancée.
            CoreState.EXECUTING -> {
                val spinDeg = e.spin.toDeg()
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = 0.88f, width = 0.020f,
                    layer = OrbLayer.ACCENT, alpha = 0.50f + 0.35f * e.level,
                    startAngle = spinDeg * 1.5f, sweep = 110f,
                )
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = 0.88f, width = 0.020f,
                    layer = OrbLayer.SALMON, alpha = 0.50f + 0.35f * e.level,
                    startAngle = -spinDeg * 1.5f + 180f, sweep = 110f,
                )
            }

            // Parole : couronne de douze points qui ondule comme une voix.
            CoreState.SPEAKING -> repeat(12) { i ->
                val ang = (i * 30f + e.spin.toDeg() * 0.8f).toRad()
                val wobble = 0.5f + 0.5f * sin(e.t * 5.2f + i * 0.7f)
                val r = 0.72f + 0.10f * wobble
                p += OrbPrimitive.Disc(
                    x = cos(ang) * r, y = sin(ang) * r,
                    r = 0.016f + 0.012f * wobble,
                    layer = if (i % 3 == 0) OrbLayer.SALMON else OrbLayer.ACCENT,
                    alpha = 0.25f + 0.60f * wobble * e.level.coerceAtLeast(0.45f),
                )
            }

            // Panne : deux anneaux rouges et un halo qui bat, impossible à rater.
            CoreState.ERROR -> {
                val beat = abs(sin(e.t * 2.2f))
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = 0.92f, width = 0.016f,
                    layer = OrbLayer.DANGER, alpha = 0.55f,
                    startAngle = 0f, sweep = 360f,
                )
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = 0.70f, width = 0.030f,
                    layer = OrbLayer.DANGER, alpha = 0.30f + 0.40f * beat,
                    startAngle = 0f, sweep = 360f,
                )
                p += OrbPrimitive.Glow(
                    x = 0f, y = 0f, r = 0.55f,
                    layer = OrbLayer.DANGER, alpha = 0.10f + 0.12f * beat,
                )
            }

            // Repos : aucun décor d'état, le style choisi parle seul.
            CoreState.IDLE -> Unit
        }
        return p
    }
}
