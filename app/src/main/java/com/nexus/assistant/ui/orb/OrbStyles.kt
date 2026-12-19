package com.nexus.assistant.ui.orb

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Registre de styles d'orbes (Phase 2, alimenté en Phase 4) : chaque style
 * est une fonction pure [OrbEnv] → primitives géométriques. L'index du style
 * est la valeur persistée `settings.orbStyle` (restaurée au démarrage par
 * NexusStore) et l'id d'un style est toujours sa position dans [all].
 *
 * Styles 0→14 : Halo (rendu signature), les onze styles de la Phase 4
 * (0→11) puis Éclat, Spirale et Prisme (12→14).
 */
data class OrbStyle(
    val id: Int,
    val nameFr: String,
    val nameEn: String,
    val draw: (OrbEnv) -> List<OrbPrimitive>,
) {
    fun name(french: Boolean): String = if (french) nameFr else nameEn
}

object OrbStyles {

    /** Conversion degrés → radians (les styles travaillent en degrés côté Arc). */
    private const val DEG = 0.017453292f

    /* ---------------------------------------------------------------------- */
    /* Style 0 — Halo : le rendu signature (halo bleu, anneaux, cœur saumon).  */
    /* ---------------------------------------------------------------------- */

    private val halo = OrbStyle(
        id = 0,
        nameFr = "Halo",
        nameEn = "Halo",
        draw = { e ->

            val primitives = ArrayList<OrbPrimitive>(32)

            // 1. Halo radial bleu, intensifié par l'état et le micro.
            primitives += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.15f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.10f + e.glow * 0.22f + e.level * 0.15f,
            )

            // 2. Anneau extérieur fin.
            primitives += OrbPrimitive.Arc(
                x = 0f, y = 0f, r = 0.86f * e.breathe, width = 0.014f,
                layer = OrbLayer.ACCENT,
                alpha = 0.35f + e.glow * 0.3f,
                startAngle = 0f, sweep = 360f,
            )

            // 3. Trois filaments saumon qui tournent.
            val spinDeg = e.spin.toDeg()
            repeat(3) { i ->
                primitives += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = 0.78f * e.breathe, width = 0.024f,
                    layer = OrbLayer.SALMON,
                    alpha = 0.28f + e.glow * 0.22f,
                    startAngle = spinDeg * 1.4f + i * 120f, sweep = 60f,
                )
            }

            // 4. Seize points orbitaux à profondeur variable (projection 3D).
            OrbProjection.sphere(16).forEachIndexed { i, p ->
                val proj = OrbProjection.project(
                    OrbProjection.rotate(p, yaw = e.spin * 0.7f, pitch = 0.35f),
                )
                primitives += OrbPrimitive.Disc(
                    x = proj.x * 0.62f, y = proj.y * 0.62f,
                    r = 0.012f + 0.010f * proj.depth,
                    layer = OrbLayer.ACCENT,
                    alpha = (0.20f + e.glow * 0.4f) * (0.35f + 0.65f * proj.depth),
                )
                if (i % 4 == 0) {
                    // Quelques points saumon en écho.
                    primitives += OrbPrimitive.Disc(
                        x = proj.x * 0.62f, y = proj.y * 0.62f,
                        r = 0.008f,
                        layer = OrbLayer.SALMON,
                        alpha = (0.25f + e.glow * 0.3f) * (0.35f + 0.65f * proj.depth),
                    )
                }
            }

            // 5. Cœur : dégradé bleu → saumon → presque noir (disques empilés).
            primitives += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 0.52f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.9f,
            )
            primitives += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 0.38f * e.breathe,
                layer = OrbLayer.SALMON, alpha = 0.55f + e.level * 0.25f,
            )
            primitives += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.14f * e.breathe,
                layer = OrbLayer.INK, alpha = 1f,
            )

            // 6. Reflet verre (haut gauche).
            primitives += OrbPrimitive.Glow(
                x = -0.16f, y = -0.20f, r = 0.30f,
                layer = OrbLayer.WHITE, alpha = 0.16f * e.glow,
            )

            // 7. Comète : une tête vive qui parcourt un anneau, suivie d'une
            //    traînée qui s'éteint. C'est le détail qui fait lire l'orbe
            //    comme une machine en mouvement plutôt qu'un logo fixe.
            val cometAngle = spinDeg * 1.9f
            val cometRadius = 0.72f * e.breathe
            repeat(4) { i ->
                val trail = cometAngle - i * 16f
                val a = trail * DEG
                primitives += OrbPrimitive.Disc(
                    x = cos(a) * cometRadius, y = sin(a) * cometRadius,
                    r = 0.028f - i * 0.005f,
                    layer = if (i == 0) OrbLayer.WHITE else OrbLayer.SALMON,
                    alpha = (0.90f - i * 0.20f) * (0.55f + 0.45f * e.glow),
                )
            }
            primitives += OrbPrimitive.Glow(
                x = cos(cometAngle * DEG) * cometRadius,
                y = sin(cometAngle * DEG) * cometRadius,
                r = 0.13f,
                layer = OrbLayer.WHITE,
                alpha = 0.28f + 0.25f * e.level,
            )

            // 8. Anneau interne rapide, contrarotatif : l'énergie tourne à
            //    deux vitesses, la profondeur se lit sans texte ni logo.
            primitives += OrbPrimitive.Arc(
                x = 0f, y = 0f, r = 0.40f * e.breathe, width = 0.008f,
                layer = OrbLayer.WHITE,
                alpha = 0.30f + 0.20f * e.level,
                startAngle = -spinDeg * 2.6f, sweep = 210f,
            )
            primitives += OrbPrimitive.Arc(
                x = 0f, y = 0f, r = 0.30f * e.breathe, width = 0.006f,
                layer = OrbLayer.SALMON,
                alpha = 0.26f + 0.22f * e.level,
                startAngle = spinDeg * 3.2f + 90f, sweep = 120f,
            )

            primitives
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 1 — Particules : nuage de points en rotation sur la sphère.       */
    /* ---------------------------------------------------------------------- */

    private val particules = OrbStyle(
        id = 1,
        nameFr = "Particules",
        nameEn = "Particles",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(40)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.10f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.08f + e.glow * 0.12f + e.level * 0.10f,
            )

            OrbProjection.sphere(28).forEach { pt ->
                val proj = OrbProjection.project(
                    OrbProjection.rotate(pt, yaw = e.spin + e.t * 0.15f, pitch = 0.30f),
                )
                // Scintillement propre à chaque point (phase dépendante de x).
                val flicker = 0.6f + 0.4f * e.wave(cycles = 1.3f, phase = proj.x * 3f)
                p += OrbPrimitive.Disc(
                    x = proj.x * 0.72f, y = proj.y * 0.72f,
                    r = 0.010f + 0.011f * proj.depth + e.level * 0.006f,
                    layer = if (proj.depth > 0.6f) OrbLayer.ACCENT else OrbLayer.SALMON,
                    alpha = (0.15f + e.glow * 0.35f) * (0.30f + 0.70f * proj.depth) * flicker,
                )
            }

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 0.44f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.50f + e.level * 0.30f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.11f * e.breathe,
                layer = OrbLayer.INK, alpha = 1f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 2 — Anneau : trois anneaux concentriques contrarotatifs.          */
    /* ---------------------------------------------------------------------- */

    private val anneau = OrbStyle(
        id = 2,
        nameFr = "Anneau",
        nameEn = "Ring",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(12)
            val spinDeg = e.spin.toDeg()

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.05f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.06f + e.glow * 0.10f + e.level * 0.12f,
            )

            repeat(3) { i ->
                val r = 0.52f + i * 0.16f
                val dir = if (i % 2 == 0) 1f else -1f
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = r * e.breathe,
                    width = 0.012f + 0.004f * i,
                    layer = if (i == 1) OrbLayer.SALMON else OrbLayer.ACCENT,
                    alpha = 0.30f + e.glow * 0.30f - i * 0.06f,
                    startAngle = spinDeg * dir * (1f + 0.25f * i),
                    sweep = 300f - i * 40f,
                )
            }

            // Deux points lumineux aux pôles, pulsés par le micro.
            p += OrbPrimitive.Disc(x = 0f, y = -0.62f * e.breathe, r = 0.030f, layer = OrbLayer.WHITE, alpha = 0.25f + e.level * 0.40f)
            p += OrbPrimitive.Disc(x = 0f, y = 0.62f * e.breathe, r = 0.030f, layer = OrbLayer.WHITE, alpha = 0.20f + e.level * 0.40f)

            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.16f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.60f + e.level * 0.35f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 3 — Minimal : un halo, un anneau fin, un cœur. En retrait.        */
    /* ---------------------------------------------------------------------- */

    private val minimal = OrbStyle(
        id = 3,
        nameFr = "Minimal",
        nameEn = "Minimal",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(6)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 0.95f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.10f + e.glow * 0.14f + e.level * 0.10f,
            )
            p += OrbPrimitive.Arc(
                x = 0f, y = 0f, r = 0.70f * e.breathe, width = 0.010f,
                layer = OrbLayer.ACCENT,
                alpha = 0.45f + e.glow * 0.25f,
                startAngle = e.spin.toDeg(), sweep = 360f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.34f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.30f + e.level * 0.45f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.14f * e.breathe,
                layer = OrbLayer.SALMON, alpha = 0.35f + e.glow * 0.25f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 4 — Nébuleuse : trois nappes lumineuses qui dérivent.             */
    /* ---------------------------------------------------------------------- */

    private val nebuleuse = OrbStyle(
        id = 4,
        nameFr = "Nébuleuse",
        nameEn = "Nebula",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(6)
            val dx = 0.22f * e.wave(cycles = 0.35f)
            val dy = 0.18f * e.wave(cycles = 0.27f, phase = 1.2f)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.20f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.10f + e.glow * 0.16f + e.level * 0.12f,
            )
            p += OrbPrimitive.Glow(
                x = dx, y = dy, r = 0.75f,
                layer = OrbLayer.ACCENT, alpha = 0.35f + e.glow * 0.30f,
            )
            p += OrbPrimitive.Glow(
                x = -dx, y = -dy, r = 0.68f,
                layer = OrbLayer.SALMON, alpha = 0.30f + e.level * 0.40f,
            )
            p += OrbPrimitive.Glow(
                x = -dy, y = dx, r = 0.50f,
                layer = OrbLayer.WHITE, alpha = 0.10f + e.glow * 0.12f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.20f * e.breathe,
                layer = OrbLayer.INK, alpha = 0.85f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 5 — Constellation : points reliés par des traits (liens proches). */
    /* ---------------------------------------------------------------------- */

    private val constellation = OrbStyle(
        id = 5,
        nameFr = "Constellation",
        nameEn = "Constellation",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(48)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.00f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.07f + e.glow * 0.12f + e.level * 0.08f,
            )

            val pts = OrbProjection.sphere(14).map {
                val proj = OrbProjection.project(
                    OrbProjection.rotate(it, yaw = e.spin * 0.8f, pitch = 0.42f),
                )
                OrbPoint2(proj.x * 0.68f, proj.y * 0.68f, proj.depth)
            }

            // Traits entre voisins proches seulement (lisible, jamais farci).
            for (i in pts.indices) {
                for (j in i + 1 until pts.size) {
                    val a = pts[i]
                    val b = pts[j]
                    val d = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
                    if (d in 0.05f..0.62f) {
                        val depth = (a.depth + b.depth) / 2f
                        p += OrbPrimitive.Line(
                            x1 = a.x, y1 = a.y, x2 = b.x, y2 = b.y, width = 0.008f,
                            layer = OrbLayer.ACCENT,
                            alpha = (0.06f + e.glow * 0.30f) * depth * (1f - d / 0.62f),
                        )
                    }
                }
            }

            pts.forEach { a ->
                p += OrbPrimitive.Disc(
                    x = a.x, y = a.y,
                    r = 0.014f + 0.012f * a.depth,
                    layer = if (a.depth > 0.5f) OrbLayer.WHITE else OrbLayer.SALMON,
                    alpha = (0.25f + e.glow * 0.40f) * (0.30f + 0.70f * a.depth),
                )
            }

            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.12f * e.breathe,
                layer = OrbLayer.SALMON, alpha = 0.50f + e.level * 0.40f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 6 — Cristal : hexagone + contre-hexagone, facettes et noyau.      */
    /* ---------------------------------------------------------------------- */

    private val cristal = OrbStyle(
        id = 6,
        nameFr = "Cristal",
        nameEn = "Crystal",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(26)
            val spinDeg = e.spin.toDeg() * 1.2f
            val r1 = 0.74f * e.breathe
            val r2 = 0.46f * e.breathe

            val outer = (0 until 6).map { i ->
                val a = (spinDeg + i * 60f) * DEG
                Pair(cos(a) * r1, sin(a) * r1)
            }
            val inner = (0 until 6).map { i ->
                val a = (spinDeg + 30f + i * 60f) * DEG
                Pair(cos(a) * r2, sin(a) * r2)
            }

            outer.forEachIndexed { i, a ->
                val b = outer[(i + 1) % 6]
                p += OrbPrimitive.Line(
                    x1 = a.first, y1 = a.second, x2 = b.first, y2 = b.second,
                    width = 0.010f, layer = OrbLayer.ACCENT,
                    alpha = 0.45f + e.glow * 0.35f,
                )
            }
            inner.forEachIndexed { i, a ->
                val b = inner[(i + 1) % 6]
                p += OrbPrimitive.Line(
                    x1 = a.first, y1 = a.second, x2 = b.first, y2 = b.second,
                    width = 0.006f, layer = OrbLayer.SALMON,
                    alpha = 0.25f + e.glow * 0.25f,
                )
            }
            outer.forEachIndexed { i, a ->
                val b = inner[i]
                p += OrbPrimitive.Line(
                    x1 = a.first, y1 = a.second, x2 = b.first, y2 = b.second,
                    width = 0.005f, layer = OrbLayer.SALMON,
                    alpha = 0.18f + e.glow * 0.22f,
                )
            }

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.00f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.08f + e.glow * 0.14f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.16f * e.breathe,
                layer = OrbLayer.WHITE, alpha = 0.30f + e.level * 0.50f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.09f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.85f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 7 — Vortex : trois bras en spirale qui se resserrent.             */
    /* ---------------------------------------------------------------------- */

    private val vortex = OrbStyle(
        id = 7,
        nameFr = "Vortex",
        nameEn = "Vortex",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(36)
            val spinDeg = e.spin.toDeg()

            repeat(3) { arm ->
                repeat(10) { s ->
                    val frac = s / 10f
                    p += OrbPrimitive.Arc(
                        x = 0f, y = 0f,
                        r = (0.25f + frac * 0.55f) * e.breathe,
                        width = 0.020f * (1f - frac * 0.6f),
                        layer = if (arm == 1) OrbLayer.SALMON else OrbLayer.ACCENT,
                        alpha = (0.15f + e.glow * 0.35f) * (1f - frac * 0.55f),
                        startAngle = spinDeg * (1.2f + arm * 0.2f) + arm * 120f + frac * 260f,
                        sweep = 26f,
                    )
                }
            }

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 0.60f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.25f + e.level * 0.40f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.12f * e.breathe,
                layer = OrbLayer.INK, alpha = 0.90f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 8 — Pulsar : ondes émises du cœur + jets polaires.                */
    /* ---------------------------------------------------------------------- */

    private val pulsar = OrbStyle(
        id = 8,
        nameFr = "Pulsar",
        nameEn = "Pulsar",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(10)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.10f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.08f + e.glow * 0.14f + e.level * 0.10f,
            )

            // Trois ondes en expansion continue (phases décalées d'un tiers).
            repeat(3) { i ->
                val phase = (e.t * 0.55f + i / 3f) % 1f
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f,
                    r = (0.15f + phase * 0.85f) * e.breathe,
                    width = 0.016f * (1f - phase) + 0.004f,
                    layer = if (i == 1) OrbLayer.SALMON else OrbLayer.ACCENT,
                    alpha = (0.55f - phase * 0.45f) * (0.60f + e.glow * 0.40f),
                    startAngle = 0f, sweep = 360f,
                )
            }

            // Jets polaires, plus vifs quand Nexus écoute ou parle.
            p += OrbPrimitive.Line(x1 = 0f, y1 = -0.30f, x2 = 0f, y2 = -0.85f, width = 0.014f, layer = OrbLayer.WHITE, alpha = 0.20f + e.level * 0.50f)
            p += OrbPrimitive.Line(x1 = 0f, y1 = 0.30f, x2 = 0f, y2 = 0.85f, width = 0.014f, layer = OrbLayer.WHITE, alpha = 0.20f + e.level * 0.50f)

            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.18f * e.breathe,
                layer = OrbLayer.ACCENT, alpha = 0.75f + e.level * 0.25f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.09f,
                layer = OrbLayer.WHITE, alpha = 0.60f + e.glow * 0.40f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 9 — Réseau : nœuds reliés au moyeu et entre eux.                  */
    /* ---------------------------------------------------------------------- */

    private val reseau = OrbStyle(
        id = 9,
        nameFr = "Réseau",
        nameEn = "Network",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(40)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 0.95f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.08f + e.glow * 0.12f + e.level * 0.08f,
            )

            val nodes = OrbProjection.sphere(10).map {
                val proj = OrbProjection.project(
                    OrbProjection.rotate(it, yaw = e.spin * 0.6f, pitch = 0.30f),
                )
                OrbPoint2(proj.x * 0.70f, proj.y * 0.70f, proj.depth)
            }

            // Rayons jusqu'au moyeu.
            nodes.forEach { n ->
                p += OrbPrimitive.Line(
                    x1 = 0f, y1 = 0f, x2 = n.x, y2 = n.y, width = 0.006f,
                    layer = OrbLayer.ACCENT,
                    alpha = (0.10f + e.glow * 0.22f) * (0.30f + 0.70f * n.depth),
                )
            }

            // Liens entre nœuds proches (jamais de maillage complet).
            for (i in nodes.indices) {
                for (j in i + 1 until nodes.size) {
                    val a = nodes[i]
                    val b = nodes[j]
                    val d = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
                    if (d in 0.05f..0.90f) {
                        val depth = (a.depth + b.depth) / 2f
                        p += OrbPrimitive.Line(
                            x1 = a.x, y1 = a.y, x2 = b.x, y2 = b.y, width = 0.006f,
                            layer = OrbLayer.SALMON,
                            alpha = (0.08f + e.glow * 0.20f) * depth * (1f - d / 0.90f),
                        )
                    }
                }
            }

            nodes.forEach { n ->
                p += OrbPrimitive.Disc(
                    x = n.x, y = n.y,
                    r = 0.020f + 0.012f * n.depth,
                    layer = if (n.depth > 0.55f) OrbLayer.WHITE else OrbLayer.ACCENT,
                    alpha = (0.30f + e.glow * 0.35f) * (0.35f + 0.65f * n.depth),
                )
            }

            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.14f * e.breathe,
                layer = OrbLayer.SALMON, alpha = 0.60f + e.level * 0.35f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 10 — Aurore : bandes arquées au-dessus du cœur.                   */
    /* ---------------------------------------------------------------------- */

    private val aurore = OrbStyle(
        id = 10,
        nameFr = "Aurore",
        nameEn = "Aurore",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(8)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0.10f, r = 1.15f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.08f + e.glow * 0.14f + e.level * 0.10f,
            )

            repeat(4) { i ->
                val phase = i * 1.1f
                val sweep = 150f + 60f * (0.5f + 0.5f * e.wave(cycles = 0.4f, phase = phase))
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0.28f - i * 0.10f,
                    r = (0.55f + i * 0.14f) * e.breathe,
                    width = 0.030f - i * 0.005f,
                    layer = if (i % 2 == 0) OrbLayer.ACCENT else OrbLayer.SALMON,
                    alpha = (0.18f + e.glow * 0.28f) * (1f - i * 0.15f),
                    startAngle = 180f + i * 12f + 6f * e.wave(cycles = 0.5f, phase = phase),
                    sweep = sweep,
                )
            }

            // Reflet au pôle sud + cœur discret.
            p += OrbPrimitive.Disc(
                x = 0f, y = 0.42f, r = 0.30f,
                layer = OrbLayer.ACCENT, alpha = 0.18f + e.level * 0.30f,
            )
            p += OrbPrimitive.Disc(
                x = 0f, y = -0.10f, r = 0.14f * e.breathe,
                layer = OrbLayer.SALMON, alpha = 0.35f + e.glow * 0.30f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 11 — Satellites : trois corps en orbite avec traînées.            */
    /* ---------------------------------------------------------------------- */

    private val satellites = OrbStyle(
        id = 11,
        nameFr = "Satellites",
        nameEn = "Satellites",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(16)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.05f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.08f + e.glow * 0.12f + e.level * 0.12f,
            )

            // Corps central : bleu → saumon → noir.
            p += OrbPrimitive.Disc(x = 0f, y = 0f, r = 0.34f * e.breathe, layer = OrbLayer.ACCENT, alpha = 0.45f + e.glow * 0.30f)
            p += OrbPrimitive.Disc(x = 0f, y = 0f, r = 0.20f * e.breathe, layer = OrbLayer.SALMON, alpha = 0.55f + e.level * 0.35f)
            p += OrbPrimitive.Disc(x = 0f, y = 0f, r = 0.10f * e.breathe, layer = OrbLayer.INK, alpha = 0.95f)

            repeat(3) { i ->
                val orbit = 0.62f + i * 0.14f
                val ang = e.spin.toDeg() * (1.4f - i * 0.30f) + i * 120f
                val rad = ang * DEG

                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = orbit, width = 0.006f,
                    layer = OrbLayer.ACCENT,
                    alpha = 0.14f + e.glow * 0.14f,
                    startAngle = 0f, sweep = 360f,
                )
                // Traînée derrière le satellite.
                p += OrbPrimitive.Arc(
                    x = 0f, y = 0f, r = orbit, width = 0.014f,
                    layer = OrbLayer.ACCENT,
                    alpha = 0.35f + e.glow * 0.25f,
                    startAngle = ang - 50f, sweep = 50f,
                )
                p += OrbPrimitive.Disc(
                    x = cos(rad) * orbit, y = sin(rad) * orbit,
                    r = 0.035f - i * 0.006f,
                    layer = if (i == 1) OrbLayer.SALMON else OrbLayer.WHITE,
                    alpha = 0.60f + e.level * 0.40f,
                )
            }
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 12 — Éclat : noyau lumineux et huit rayons en rotation.           */
    /* ---------------------------------------------------------------------- */

    private val eclat = OrbStyle(
        id = 12,
        nameFr = "Éclat",
        nameEn = "Flare",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(16)
            val flare = 0.5f + 0.5f * e.wave(cycles = 1.6f)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.30f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.10f + e.glow * 0.20f + e.level * 0.15f,
            )

            // Rayons : leur longueur suit le battement, l'état et le micro.
            val spinDeg = e.spin.toDeg() * 0.9f
            repeat(8) { i ->
                val a = (spinDeg + i * 45f) * DEG
                val outer = 0.60f + 0.36f * flare * (0.6f + 0.4f * e.level)
                p += OrbPrimitive.Line(
                    x1 = cos(a) * 0.30f, y1 = sin(a) * 0.30f,
                    x2 = cos(a) * outer, y2 = sin(a) * outer,
                    width = 0.012f + 0.010f * flare,
                    layer = if (i % 2 == 0) OrbLayer.ACCENT else OrbLayer.SALMON,
                    alpha = 0.18f + e.glow * 0.42f,
                )
            }

            // Noyau blanc : c'est ce style qui brille le plus.
            p += OrbPrimitive.Disc(x = 0f, y = 0f, r = 0.34f * e.breathe, layer = OrbLayer.ACCENT, alpha = 0.55f + e.glow * 0.35f)
            p += OrbPrimitive.Disc(x = 0f, y = 0f, r = 0.20f * e.breathe, layer = OrbLayer.WHITE, alpha = 0.30f + e.level * 0.45f)
            p += OrbPrimitive.Disc(x = 0f, y = 0f, r = 0.09f, layer = OrbLayer.INK, alpha = 0.90f)
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 13 — Spirale : deux bras de points qui s'enroulent.               */
    /* ---------------------------------------------------------------------- */

    private val spirale = OrbStyle(
        id = 13,
        nameFr = "Spirale",
        nameEn = "Spiral",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(36)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.10f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.08f + e.glow * 0.14f + e.level * 0.10f,
            )

            repeat(2) { arm ->
                repeat(16) { i ->
                    val step = i / 15f
                    val ang = (e.spin.toDeg() * 1.3f + arm * 180f + step * 320f) * DEG
                    val r = (0.18f + 0.68f * step) * e.breathe
                    p += OrbPrimitive.Disc(
                        x = cos(ang) * r, y = sin(ang) * r,
                        r = 0.010f + 0.024f * (1f - step),
                        layer = if (i % 4 == 0) OrbLayer.SALMON else OrbLayer.ACCENT,
                        alpha = (0.22f + e.glow * 0.45f) * (1f - 0.5f * step),
                    )
                }
            }

            p += OrbPrimitive.Disc(
                x = 0f, y = 0f, r = 0.14f * e.breathe,
                layer = OrbLayer.SALMON, alpha = 0.55f + e.level * 0.40f,
            )
            p
        },
    )

    /* ---------------------------------------------------------------------- */
    /* Style 14 — Prisme : deux triangles contrarotatifs et leurs sommets.     */
    /* ---------------------------------------------------------------------- */

    private val prisme = OrbStyle(
        id = 14,
        nameFr = "Prisme",
        nameEn = "Prism",
        draw = { e ->
            val p = ArrayList<OrbPrimitive>(20)
            val glow = 0.5f + 0.5f * e.wave(cycles = 0.9f)

            p += OrbPrimitive.Glow(
                x = 0f, y = 0f, r = 1.10f * e.breathe,
                layer = OrbLayer.ACCENT,
                alpha = 0.08f + e.glow * 0.16f + e.level * 0.12f,
            )

            repeat(2) { tri ->
                val dir = if (tri == 0) 1f else -1f
                val r = (0.78f - tri * 0.22f) * e.breathe
                val offset = e.spin.toDeg() * dir * 0.8f + tri * 60f
                val pts = (0 until 3).map { i ->
                    val a = (offset + i * 120f) * DEG
                    Pair(cos(a) * r, sin(a) * r)
                }
                pts.indices.forEach { i ->
                    val a = pts[i]
                    val b = pts[(i + 1) % pts.size]
                    p += OrbPrimitive.Line(
                        x1 = a.first, y1 = a.second, x2 = b.first, y2 = b.second,
                        width = 0.010f + 0.006f * glow,
                        layer = if (tri == 0) OrbLayer.ACCENT else OrbLayer.SALMON,
                        alpha = 0.30f + e.glow * 0.35f,
                    )
                }
                // Sommets lumineux : la géométrie se lit comme un cristal taillé.
                pts.forEach { v ->
                    p += OrbPrimitive.Disc(
                        x = v.first, y = v.second, r = 0.018f,
                        layer = OrbLayer.WHITE, alpha = 0.22f + e.level * 0.35f,
                    )
                }
            }
            p
        },
    )

    /** Styles disponibles, indexés de 0 à [lastIndex] (bornent settings.orbStyle). */
    val all: List<OrbStyle> = listOf(
        halo, particules, anneau, minimal,
        nebuleuse, constellation, cristal,
        vortex, pulsar, reseau,
        aurore, satellites,
        eclat, spirale, prisme,
    )

    val lastIndex: Int get() = all.lastIndex

    /** Style à l'[index] ; hors bornes → premier style (jamais de crash). */
    fun at(index: Int): OrbStyle = all.getOrElse(index) { all.first() }

    fun indexOf(style: OrbStyle): Int = style.id
}
