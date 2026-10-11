package com.nexus.assistant.ui.orb

import com.nexus.assistant.core.local.CoreState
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
        val level = frame.audioLevel.coerceIn(0f, 1f)
        val state = frame.state
        val active = state != CoreState.IDLE && state != CoreState.ERROR

        val glow = when (state) {
            CoreState.IDLE -> 0.45f
            CoreState.LISTENING -> 0.85f
            CoreState.THINKING -> 0.95f
            CoreState.SPEAKING -> 0.9f
            CoreState.EXECUTING -> 1f
            CoreState.ERROR -> 0.4f
        }

        // Rotation : Nexus « travaille » → plus rapide.
        val speed = when (state) {
            CoreState.THINKING, CoreState.EXECUTING -> 1.6f
            CoreState.LISTENING -> 0.9f
            CoreState.SPEAKING -> 0.7f
            else -> 0.3f
        }

        val breathe = 1f + 0.03f * sin(t * (if (active) 4.5f else 2f)) + level * 0.08f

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
