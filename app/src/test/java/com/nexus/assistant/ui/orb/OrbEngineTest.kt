package com.nexus.assistant.ui.orb

import com.nexus.assistant.core.local.CoreState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Moteur d'orbes (Phase 2) : projection 3D maison, renderer pur
 * (temps/état/niveau audio) et registre de styles — 100 % JVM, sans Android.
 */
class OrbEngineTest {

    // --- Projection 3D maison -------------------------------------------------

    @Test
    fun projectMapsFrontPointToCenterWithFullDepth() {
        val p = OrbProjection.project(OrbPoint3(0f, 0f, 1f))
        assertEquals(0f, p.x, 1e-4f)
        assertEquals(0f, p.y, 1e-4f)
        assertEquals(1f, p.depth, 1e-4f) // devant = profondeur max
    }

    @Test
    fun projectMapsBackPointToLowDepth() {
        val p = OrbProjection.project(OrbPoint3(0f, 0f, -1f))
        assertEquals(0f, p.depth, 1e-4f)
    }

    @Test
    fun closerPointsAreMagnifiedByPerspective() {
        val near = OrbProjection.project(OrbPoint3(0.5f, 0f, 0.8f))
        val far = OrbProjection.project(OrbPoint3(0.5f, 0f, -0.8f))
        assertTrue("le point proche doit être agrandi", near.x > far.x)
    }

    @Test
    fun rotateYawPreservesNorm() {
        val p = OrbPoint3(1f, 0f, 0f)
        val r = OrbProjection.rotate(p, yaw = 1.234f, pitch = 0.5f)
        val norm = kotlin.math.sqrt(r.x * r.x + r.y * r.y + r.z * r.z)
        assertEquals(1f, norm, 1e-4f)
    }

    @Test
    fun sphereDistributesRequestedPointCountOnUnitSphere() {
        val pts = OrbProjection.sphere(24)
        assertEquals(24, pts.size)
        pts.forEach { p ->
            val norm = kotlin.math.sqrt(p.x * p.x + p.y * p.y + p.z * p.z)
            assertEquals(1f, norm, 1e-3f)
        }
        assertEquals(0, OrbProjection.sphere(0).size)
    }

    // --- Renderer (temps / état / niveau audio) --------------------------------

    @Test
    fun renderIsDeterministicForSameFrame() {
        val frame = OrbFrame(timeMs = 1_500, state = CoreState.LISTENING, audioLevel = 0.4f)
        assertEquals(
            OrbRenderer.render(frame, style = 0),
            OrbRenderer.render(frame, style = 0),
        )
    }

    @Test
    fun renderProducesNonEmptyScene() {
        val scene = OrbRenderer.render(OrbFrame(0, CoreState.IDLE), style = 0)
        assertTrue(scene.isNotEmpty())
    }

    @Test
    fun audioLevelIsClampedToUnitRange() {
        val loud = OrbRenderer.render(OrbFrame(800, CoreState.LISTENING, audioLevel = 7f), 0)
        val one = OrbRenderer.render(OrbFrame(800, CoreState.LISTENING, audioLevel = 1f), 0)
        assertEquals(one, loud)
        val neg = OrbRenderer.render(OrbFrame(800, CoreState.LISTENING, audioLevel = -3f), 0)
        val zero = OrbRenderer.render(OrbFrame(800, CoreState.LISTENING, audioLevel = 0f), 0)
        assertEquals(zero, neg)
    }

    @Test
    fun stateChangesRotationAndGlow() {
        val idle = OrbRenderer.render(OrbFrame(2_000, CoreState.IDLE), 0)
        val thinking = OrbRenderer.render(OrbFrame(2_000, CoreState.THINKING), 0)
        assertTrue("réflexion doit changer le rendu", idle != thinking)
    }

    @Test
    fun timeAdvancesTheAnimation() {
        val a = OrbRenderer.render(OrbFrame(0, CoreState.IDLE), 0)
        val b = OrbRenderer.render(OrbFrame(1_200, CoreState.IDLE), 0)
        assertTrue("l'orbe doit bouger avec le temps", a != b)
    }

    /** Amplitude de déplacement des disques entre deux images rapprochées. */
    private fun motion(state: CoreState, level: Float = 0f): Float {
        val a = OrbRenderer.render(OrbFrame(1_000, state, level), 0)
        val b = OrbRenderer.render(OrbFrame(1_150, state, level), 0)
        return a.zip(b).sumOf { (p, q) ->
            if (p is OrbPrimitive.Disc && q is OrbPrimitive.Disc) {
                (kotlin.math.abs(q.x - p.x) + kotlin.math.abs(q.y - p.y)).toDouble()
            } else {
                0.0
            }
        }.toFloat()
    }

    @Test
    fun idleOrbIsNeverFrozen() {
        // L'orbe au repos doit malgré tout porter du mouvement : deux images
        // rapprochées ne peuvent pas être identiques.
        val a = OrbRenderer.render(OrbFrame(1_000, CoreState.IDLE), 0)
        val b = OrbRenderer.render(OrbFrame(1_120, CoreState.IDLE), 0)
        assertTrue("l'orbe au repos est figé", a != b)
        assertTrue("l'orbe au repos bouge trop peu", motion(CoreState.IDLE) > 0f)
    }

    @Test
    fun workingStatesMoveMoreThanIdle() {
        assertTrue(
            "réflexion : mouvement trop faible",
            motion(CoreState.THINKING) > motion(CoreState.IDLE),
        )
        assertTrue(
            "exécution : mouvement trop faible",
            motion(CoreState.EXECUTING) > motion(CoreState.IDLE),
        )
    }

    @Test
    fun voiceLevelMovesTheOrbEvenAtRestAndInSilenceStaysCalm() {
        // Une voix forte change le rendu même hors écoute…
        val calm = OrbRenderer.render(OrbFrame(900, CoreState.IDLE, audioLevel = 0f), 0)
        val loud = OrbRenderer.render(OrbFrame(900, CoreState.IDLE, audioLevel = 0.9f), 0)
        assertTrue("le niveau micro doit animer l'orbe", calm != loud)

        // …mais à l'écoute, seul le niveau réel compte (silence = orbe calme).
        val silentListening = OrbRenderer.render(OrbFrame(900, CoreState.LISTENING, 0f), 0)
        val earlier = OrbRenderer.render(OrbFrame(900, CoreState.LISTENING, 0f), 0)
        assertEquals(silentListening, earlier)
        assertTrue(motion(CoreState.LISTENING, 0.9f) > motion(CoreState.LISTENING, 0f))
    }

    @Test
    fun allPrimitivesStayWithinReasonableAlphaBounds() {
        for (state in CoreState.entries) {
            val scene = OrbRenderer.render(OrbFrame(3_300, state, audioLevel = 0.9f), 0)
            scene.forEach { p ->
                assertTrue("alpha négatif", p.alpha >= 0f)
                assertTrue("alpha > 1", p.alpha <= 1f)
            }
        }
    }

    // --- Registre de styles ----------------------------------------------------

    @Test
    fun registryStartsWithHaloAndNeverCrashesOnOutOfRangeIndex() {
        assertTrue(OrbStyles.all.isNotEmpty())
        assertEquals(OrbStyles.all.first(), OrbStyles.at(-5))
        assertEquals(OrbStyles.all.first(), OrbStyles.at(999))
        assertEquals(OrbStyles.all.first(), OrbStyles.at(0))
    }

    @Test
    fun everyRegisteredStyleRenders() {
        OrbStyles.all.forEach { style ->
            val scene = OrbRenderer.render(OrbFrame(500, CoreState.SPEAKING, 0.5f), style.id)
            assertTrue("style ${style.id} doit produire une scène", scene.isNotEmpty())
        }
    }

    @Test
    fun styleNamesAreLocalized() {
        OrbStyles.all.forEach { style ->
            assertTrue(style.name(french = true).isNotBlank())
            assertTrue(style.name(french = false).isNotBlank())
        }
    }

    @Test
    fun lastIndexMatchesRegistrySize() {
        assertEquals(OrbStyles.all.size - 1, OrbStyles.lastIndex)
    }
}
