package com.nexus.assistant.ui.orb

import com.nexus.assistant.core.local.CoreState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 4 — registre complet des styles d'orbe : ids contigus (0→11 livrés en
 * Phase 4, 12→14 ajoutés à la phase « orbes »), scènes non vides pour tous les
 * états, alphas bornés, géométrie finie et déterminisme — 100 % JVM, sans
 * Android.
 */
class OrbStylesPhase4Test {

    private val frames = listOf(
        OrbFrame(0, CoreState.IDLE),
        OrbFrame(1_234, CoreState.LISTENING, audioLevel = 0.7f),
        OrbFrame(9_999, CoreState.THINKING),
        OrbFrame(4_321, CoreState.SPEAKING, audioLevel = 0.4f),
        OrbFrame(7_777, CoreState.EXECUTING, audioLevel = 1f),
        OrbFrame(2_222, CoreState.ERROR),
    )

    // --- Registre -------------------------------------------------------------

    @Test
    fun registryHoldsFifteenStylesWithContiguousIds() {
        assertEquals(15, OrbStyles.all.size)
        OrbStyles.all.forEachIndexed { index, style ->
            assertEquals("l'id doit être la position dans le registre", index, style.id)
        }
        assertEquals(14, OrbStyles.lastIndex)
    }

    @Test
    fun phase4StylesFillIdsOneToEleven() {
        (1..11).forEach { id ->
            assertTrue("style $id manquant", OrbStyles.all.any { it.id == id })
        }
    }

    @Test
    fun newStylesFillIdsTwelveToFourteen() {
        (12..14).forEach { id ->
            assertTrue("style $id manquant", OrbStyles.all.any { it.id == id })
        }
    }

    @Test
    fun setOrbStyleRangeCoversWholeRegistry() {
        // NexusViewModel.setOrbStyle coerce entre 0 et lastIndex.
        (0..OrbStyles.lastIndex).forEach { i ->
            assertEquals(i, OrbStyles.at(i).id)
        }
    }

    // --- Rendu -----------------------------------------------------------------

    @Test
    fun everyStyleRendersANonEmptySceneForEveryState() {
        CoreState.entries.forEach { state ->
            OrbStyles.all.forEach { style ->
                val scene = OrbRenderer.render(OrbFrame(3_300, state, audioLevel = 0.9f), style.id)
                assertTrue("style ${style.id} ($state) doit produire une scène", scene.isNotEmpty())
            }
        }
    }

    @Test
    fun everyStyleKeepsAlphaWithinUnitRange() {
        frames.forEach { frame ->
            OrbStyles.all.forEach { style ->
                OrbRenderer.render(frame, style.id).forEach { primitive ->
                    assertTrue(
                        "style ${style.id} : alpha ${primitive.alpha} < 0",
                        primitive.alpha >= 0f,
                    )
                    assertTrue(
                        "style ${style.id} : alpha ${primitive.alpha} > 1",
                        primitive.alpha <= 1f,
                    )
                }
            }
        }
    }

    @Test
    fun everyStyleProducesFiniteGeometry() {
        frames.forEach { frame ->
            OrbStyles.all.forEach { style ->
                OrbRenderer.render(frame, style.id).forEach { primitive ->
                    val values = when (primitive) {
                        is OrbPrimitive.Glow -> listOf(primitive.x, primitive.y, primitive.r, primitive.alpha)
                        is OrbPrimitive.Disc -> listOf(primitive.x, primitive.y, primitive.r, primitive.alpha)
                        is OrbPrimitive.Arc -> listOf(
                            primitive.x, primitive.y, primitive.r, primitive.width,
                            primitive.startAngle, primitive.sweep, primitive.alpha,
                        )
                        is OrbPrimitive.Line -> listOf(
                            primitive.x1, primitive.y1, primitive.x2, primitive.y2,
                            primitive.width, primitive.alpha,
                        )
                    }
                    values.forEach { v ->
                        assertFalse("style ${style.id} : valeur non finie $v", v.isNaN() || v.isInfinite())
                    }
                    val r = when (primitive) {
                        is OrbPrimitive.Glow -> primitive.r
                        is OrbPrimitive.Disc -> primitive.r
                        is OrbPrimitive.Arc -> primitive.r
                        is OrbPrimitive.Line -> 0f
                    }
                    assertTrue("style ${style.id} : rayon négatif $r", r >= 0f)
                    val sweep = (primitive as? OrbPrimitive.Arc)?.sweep
                    if (sweep != null) {
                        assertTrue("style ${style.id} : sweep négative $sweep", sweep >= 0f)
                    }
                }
            }
        }
    }

    @Test
    fun everyStyleIsDeterministic() {
        val frame = OrbFrame(5_150, CoreState.LISTENING, audioLevel = 0.55f)
        OrbStyles.all.forEach { style ->
            assertEquals(
                "style ${style.id} doit être pur",
                OrbRenderer.render(frame, style.id),
                OrbRenderer.render(frame, style.id),
            )
        }
    }

    @Test
    fun everyStyleAnimatesWithTime() {
        OrbStyles.all.forEach { style ->
            val a = OrbRenderer.render(OrbFrame(0, CoreState.IDLE), style.id)
            val b = OrbRenderer.render(OrbFrame(1_700, CoreState.IDLE), style.id)
            assertTrue("style ${style.id} doit bouger avec le temps", a != b)
        }
    }

    @Test
    fun everyStyleReactsToAudioLevel() {
        OrbStyles.all.forEach { style ->
            val quiet = OrbRenderer.render(OrbFrame(2_500, CoreState.LISTENING, audioLevel = 0f), style.id)
            val loud = OrbRenderer.render(OrbFrame(2_500, CoreState.LISTENING, audioLevel = 1f), style.id)
            assertTrue("style ${style.id} doit réagir au micro", quiet != loud)
        }
    }
}
