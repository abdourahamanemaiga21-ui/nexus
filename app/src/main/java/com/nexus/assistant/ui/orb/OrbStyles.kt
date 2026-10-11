package com.nexus.assistant.ui.orb

import kotlin.math.cos
import kotlin.math.sin

/**
 * Registre de styles d'orbe (Phase 2) : chaque style est une fonction pure
 * [OrbEnv] → primitives géométriques. L'index du style est la valeur
 * persistée `settings.orbStyle` (restaurée au démarrage par NexusStore).
 *
 * Phase 4 alimente ce registre avec les styles 1→11.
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

            primitives
        },
    )

    /** Styles disponibles, indexés de 0 à [lastIndex] (bornent settings.orbStyle). */
    val all: List<OrbStyle> = listOf(halo)

    val lastIndex: Int get() = all.lastIndex

    /** Style à l'[index] ; hors bornes → premier style (jamais de crash). */
    fun at(index: Int): OrbStyle = all.getOrElse(index) { all.first() }

    fun indexOf(style: OrbStyle): Int = style.id
}
