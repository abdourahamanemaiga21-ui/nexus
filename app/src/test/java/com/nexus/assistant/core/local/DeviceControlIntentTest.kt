package com.nexus.assistant.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Analyse des commandes de contrôle RÉEL du téléphone : volume (média,
 * sonnerie, alarmes), luminosité, batterie, stockage.
 *
 * Deux exigences sont testées en priorité :
 *  - une phrase exécutable donne la bonne commande, avec la bonne valeur ;
 *  - une phrase NON exécutable ne produit rien (elle repart vers l'IA) plutôt
 *    que de régler un volume au hasard — et « ouvre les paramètres son » doit
 *    rester une ouverture de réglages, pas un réglage de volume.
 */
class DeviceControlIntentTest {

    private fun match(text: String, fr: Boolean = true) =
        LocalIntentEngine.match(text, if (fr) Locale.FR else Locale.EN)

    // --- Volume : valeur explicite -------------------------------------------

    @Test
    fun volumeWithExplicitPercent() {
        assertEquals(LocalIntent.SetVolume(VolumeStream.MEDIA, 60), match("mets le volume à 60"))
        assertEquals(LocalIntent.SetVolume(VolumeStream.MEDIA, 40), match("volume à 40 %"))
        assertEquals(LocalIntent.SetVolume(VolumeStream.MEDIA, 25), match("règle le volume sur 25 pour cent"))
    }

    @Test
    fun volumeWithMaxWords() {
        assertEquals(LocalIntent.SetVolume(VolumeStream.MEDIA, 100), match("mets le volume à fond"))
        assertEquals(LocalIntent.SetVolume(VolumeStream.MEDIA, 100), match("volume maximum"))
    }

    @Test
    fun volumeStepsUpAndDown() {
        assertEquals(LocalIntent.AdjustVolume(VolumeStream.MEDIA, VolumeStep.UP), match("monte le volume"))
        assertEquals(LocalIntent.AdjustVolume(VolumeStream.MEDIA, VolumeStep.UP), match("augmente le son"))
        assertEquals(LocalIntent.AdjustVolume(VolumeStream.MEDIA, VolumeStep.DOWN), match("baisse le volume"))
        assertEquals(LocalIntent.AdjustVolume(VolumeStream.MEDIA, VolumeStep.DOWN), match("baisse le son"))
    }

    @Test
    fun volumeStepsCountClicks() {
        assertEquals(
            LocalIntent.AdjustVolume(VolumeStream.MEDIA, VolumeStep.DOWN, clicks = 3),
            match("baisse le volume de 3 crans"),
        )
    }

    @Test
    fun volumeIsTargetedPerStream() {
        assertEquals(LocalIntent.SetVolume(VolumeStream.RING, 80), match("mets la sonnerie à 80"))
        // « monte le volume des alarmes » est un ajustement par cran, pas un
        // plafond à 100 % : même lecture que « monte le volume » (médias).
        assertEquals(
            LocalIntent.AdjustVolume(VolumeStream.ALARM, VolumeStep.UP),
            match("monte le volume des alarmes"),
        )
        assertEquals(LocalIntent.SetVolume(VolumeStream.MEDIA, 50), match("volume des médias à 50 %"))
    }

    @Test
    fun muteAndRestoreAreDistinguished() {
        assertEquals(LocalIntent.MuteVolume(VolumeStream.MEDIA, muted = true), match("coupe le son"))
        assertEquals(LocalIntent.MuteVolume(VolumeStream.MEDIA, muted = false), match("remets le son"))
        assertEquals(LocalIntent.MuteVolume(VolumeStream.RING, muted = true), match("coupe la sonnerie"))
    }

    // --- Volume : ce qui ne doit PAS être accepté ----------------------------

    /** Un pourcentage impossible n'est pas appliqué en silence après bornage. */
    @Test
    fun anImpossiblePercentIsNotApplied() {
        val intent = match("mets le volume à 150")
        assertNull("150 % ne doit pas devenir 100 % en silence : $intent", intent)
    }

    /** « ouvre les paramètres son » reste une ouverture de réglages. */
    @Test
    fun openingSettingsIsNotAVolumeChange() {
        assertEquals(LocalIntent.DeviceSettings("sound"), match("ouvre les paramètres son"))
        assertTrue(match("ouvre les paramètres wifi") is LocalIntent.DeviceSettings)
    }

    /** Une remarque n'est pas une commande : elle repart vers l'IA. */
    @Test
    fun aRemarkIsNotACommand() {
        assertNull(match("le son est bizarre"))
        assertNull(match("j'aime cette chanson"))
    }

    @Test
    fun mediaControlIsNotStolenByVolume() {
        assertEquals(LocalIntent.MediaControl(MediaCommand.PAUSE), match("mets en pause"))
        assertEquals(LocalIntent.MediaControl(MediaCommand.NEXT), match("piste suivante"))
    }

    // --- Luminosité ----------------------------------------------------------

    @Test
    fun brightnessValueAndSteps() {
        assertEquals(LocalIntent.SetBrightness(30), match("luminosité à 30 %"))
        assertEquals(LocalIntent.SetBrightness(70), match("règle la luminosité à 70"))
        assertEquals(LocalIntent.AdjustBrightness(VolumeStep.DOWN), match("baisse la luminosité"))
        assertEquals(LocalIntent.AdjustBrightness(VolumeStep.UP), match("augmente la luminosité"))
    }

    // --- Batterie et stockage ------------------------------------------------

    @Test
    fun batteryAndStorageAreReadOnlyRequests() {
        assertEquals(LocalIntent.BatteryStatus, match("quelle est ma batterie"))
        assertEquals(LocalIntent.BatteryStatus, match("niveau de batterie"))
        assertEquals(LocalIntent.StorageStatus, match("combien d'espace de stockage"))
        assertEquals(LocalIntent.StorageStatus, match("il me reste combien d'espace libre"))
    }

    // --- Anglais -------------------------------------------------------------

    @Test
    fun englishCommandsAreRecognised() {
        assertEquals(LocalIntent.SetVolume(VolumeStream.MEDIA, 50), match("set volume to 50", fr = false))
        assertEquals(LocalIntent.AdjustVolume(VolumeStream.MEDIA, VolumeStep.UP), match("turn up the volume", fr = false))
        assertEquals(LocalIntent.MuteVolume(VolumeStream.MEDIA, muted = true), match("mute the sound", fr = false))
        assertEquals(LocalIntent.SetBrightness(20), match("brightness 20 percent", fr = false))
        assertEquals(LocalIntent.BatteryStatus, match("battery level", fr = false))
    }
}
