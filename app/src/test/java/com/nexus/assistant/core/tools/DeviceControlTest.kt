package com.nexus.assistant.core.tools

import com.nexus.assistant.core.local.VolumeStep
import com.nexus.assistant.core.local.VolumeStream
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests de la partie PURE du contrôle du téléphone : conversion des
 * pourcentages vers les unités d'Android et messages annoncés.
 *
 * Ce qui compte ici : les bornes (jamais d'écran éteint, jamais de volume
 * hors 0..100) et l'honnêteté — le message porte la valeur RÉELLEMENT
 * appliquée, pas celle qui a été demandée.
 */
class DeviceControlTest {

    @Test
    fun `le pourcentage est converti vers l index du flux et retour`() {
        // Bornes exactes : 0 % = index 0, 100 % = index maximal.
        assertEquals(0, DeviceControl.toIndex(0, 15))
        assertEquals(15, DeviceControl.toIndex(100, 15))
        assertEquals(0, DeviceControl.toPercent(0, 15))
        assertEquals(100, DeviceControl.toPercent(15, 15))

        // Hors bornes : jamais d'index négatif ni au-delà du maximum.
        assertEquals(0, DeviceControl.toIndex(-20, 15))
        assertEquals(15, DeviceControl.toIndex(180, 15))
        assertEquals(0, DeviceControl.toPercent(-3, 15))
        assertEquals(100, DeviceControl.toPercent(99, 15))

        // Aller-retour : l'écart vient de la quantification (15 crans), et il
        // reste dans la limite théorique de 100 / (2 × max).
        (0..100 step 5).forEach { percent ->
            val back = DeviceControl.toPercent(DeviceControl.toIndex(percent, 15), 15)
            assertTrue(abs(back - percent) <= 4, "$percent % est revenu à $back %")
        }

        // Un appareil sans cran (max = 0) ne provoque pas de division par zéro.
        assertEquals(0, DeviceControl.toIndex(50, 0))
        assertEquals(0, DeviceControl.toPercent(3, 0))
    }

    @Test
    fun `un cran vaut dix pour cent et ne sort jamais de 0 a 100`() {
        assertEquals(60, DeviceControl.applyStep(50, VolumeStep.UP))
        assertEquals(40, DeviceControl.applyStep(50, VolumeStep.DOWN))
        assertEquals(80, DeviceControl.applyStep(50, VolumeStep.UP, clicks = 3))
        // Bornes : ni au-dessus de 100, ni en dessous de 0.
        assertEquals(100, DeviceControl.applyStep(95, VolumeStep.UP, clicks = 2))
        assertEquals(0, DeviceControl.applyStep(5, VolumeStep.DOWN, clicks = 2))
        // Un nombre de crans absurde est ramené à au moins 1.
        assertEquals(60, DeviceControl.applyStep(50, VolumeStep.UP, clicks = 0))
        assertEquals(100, DeviceControl.applyStep(0, VolumeStep.UP, clicks = 50))
    }

    @Test
    fun `la luminosite ne peut jamais eteindre l ecran`() {
        val minimum = DeviceControl.brightnessValue(0)
        assertTrue(minimum > 0, "0 % ne doit pas donner une luminosité nulle")
        assertEquals(DeviceControl.brightnessValue(DeviceControl.BRIGHTNESS_MIN_PERCENT), minimum)
        assertEquals(255, DeviceControl.brightnessValue(100))
        assertEquals(100, DeviceControl.brightnessPercent(255))
        assertEquals(0, DeviceControl.brightnessPercent(0))
        // Valeur absurde hors bornes : ramenée dans 1..255, jamais négative.
        assertTrue(DeviceControl.brightnessValue(-50) in 1..255)
        assertTrue(DeviceControl.brightnessValue(900) in 1..255)
    }

    @Test
    fun `les octets sont donnes avec leur unite exacte`() {
        assertEquals("0 Mo", DeviceControl.bytes(0, french = true))
        assertEquals("1.5 Go", DeviceControl.bytes(1_610_612_736, french = true))
        assertEquals("1.5 GB", DeviceControl.bytes(1_610_612_736, french = false))
        assertEquals("500 Mo", DeviceControl.bytes(524_288_000, french = true))
        // Une valeur négative (impossible) n'affiche pas « -1 Mo ».
        assertEquals("0 Mo", DeviceControl.bytes(-5, french = true))
    }

    @Test
    fun `le message de volume nomme le flux et la valeur appliquee`() {
        assertEquals("Volume du média réglé à 40 %.", DeviceControl.volumeMessage(VolumeStream.MEDIA, 40, true))
        assertEquals("Volume de la sonnerie réglé à 80 %.", DeviceControl.volumeMessage(VolumeStream.RING, 80, true))
        assertEquals("Volume des alarmes réglé à 100 %.", DeviceControl.volumeMessage(VolumeStream.ALARM, 100, true))
        assertEquals("Volume of media set to 40%.", DeviceControl.volumeMessage(VolumeStream.MEDIA, 40, false))
    }

    @Test
    fun `le message de silence distingue coupe et retabli`() {
        assertEquals("Son coupé.", DeviceControl.muteMessage(0, true))
        assertEquals("Sound muted.", DeviceControl.muteMessage(0, false))
        assertTrue(DeviceControl.muteMessage(50, true).contains("50"))
        assertFalse(DeviceControl.muteMessage(50, true).contains("coupé"))
    }

    /**
     * Le cas qui justifie le plancher de luminosité : quand l'appareil ne peut
     * pas appliquer 0 %, le message le dit au lieu de laisser croire à un
     * écran noir.
     */
    @Test
    fun `une luminosite corrigee est avouee dans le message`() {
        val ajuste = DeviceControl.brightnessMessage(asked = 0, applied = DeviceControl.BRIGHTNESS_MIN_PERCENT, french = true)
        assertTrue(ajuste.contains("4 %"), ajuste)
        assertFalse(ajuste.contains("à 0 %"), ajuste)
        assertEquals("Luminosité réglée à 40 %.", DeviceControl.brightnessMessage(40, 40, true))
        assertEquals("Brightness set to 40%.", DeviceControl.brightnessMessage(40, 40, false))
    }

    @Test
    fun `batterie et stockage ne promettent que ce qui est su`() {
        assertEquals("Batterie à 78 %.", DeviceControl.batteryMessage(78, false, true))
        assertEquals("Batterie à 78 %, en charge.", DeviceControl.batteryMessage(78, true, true))
        assertEquals("Battery at 78%, charging.", DeviceControl.batteryMessage(78, true, false))

        val complet = DeviceControl.storageMessage(6_442_450_944, 64_424_509_440, true)
        assertTrue(complet.contains("6.0 Go"), complet)
        assertTrue(complet.contains("90 %"), complet)
        // Total inconnu : la place libre est donnée, sans pourcentage inventé.
        val partiel = DeviceControl.storageMessage(6_442_450_944, 0, true)
        assertTrue(partiel.contains("6.0 Go"), partiel)
        assertFalse(partiel.contains("%"), partiel)
    }
}
