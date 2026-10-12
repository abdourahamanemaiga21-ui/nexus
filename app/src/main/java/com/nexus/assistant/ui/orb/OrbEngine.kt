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

/** Conversion radians → degrés (les styles émettent des arcs en degrés). */
fun Float.toDeg(): Float = (this * 57.2957795f)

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

        // Rotation nettement plus franche ; la voix accélère encore le mouvement.
        val baseSpeed = when (state) {
            CoreState.THINKING, CoreState.EXECUTING -> 2.6f
            CoreState.LISTENING -> 1.7f
            CoreState.SPEAKING -> 1.3f
            else -> 0.6f
        }
        val speed = baseSpeed * (1f + measured * 0.7f)

        // Respiration : plus ample, et portée par le micro pendant l'écoute.
        val beat = if (active) 4.8f else 2.6f
        val breathe = 1f + 0.055f * sin(t * beat) + measured * 0.16f

        // Vivacité : l'orbe ne doit jamais sembler figé. Quand aucune mesure
        // micro n'est disponible (au repos, en réflexion, ou pendant la
        // synthèse, qui n'expose pas d'amplitude), une pulsation VISUELLE prend
        // le relais. Ce n'est pas une mesure audio, seulement une animation.
        // Pendant l'écoute en revanche, seul le niveau réel compte : silence
        // de l'utilisateur = orbe calme.
        val lifePulse = when (state) {
            CoreState.SPEAKING -> 0.42f + 0.50f * abs(sin(t * 6.3f)) * (0.65f + 0.35f * abs(sin(t * 1.7f)))
            CoreState.THINKING, CoreState.EXECUTING -> 0.22f + 0.30f * (0.5f + 0.5f * sin(t * 2.4f))
            CoreState.IDLE -> 0.12f + 0.20f * (0.5f + 0.5f * sin(t * 1.4f))
            CoreState.ERROR -> 0.08f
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
        return OrbStyles.at(style).draw(env)
    }
}
