package com.nexus.assistant.core.tools

import com.nexus.assistant.core.local.VolumeStep
import com.nexus.assistant.core.local.VolumeStream

/**
 * Calculs et formulations du contrôle RÉEL du téléphone : conversion des
 * pourcentages vers les unités d'Android, et messages affichés.
 *
 * Tout est pur (aucun import Android) : la partie risquée — l'arithmétique des
 * crans et le texte annoncé — est vérifiable en JVM, sans appareil.
 *
 * Règle d'honnêteté appliquée partout : Nexus annonce la valeur RÉELLEMENT
 * obtenue après l'appel système, jamais celle qu'il a demandée. Un appareil
 * qui plafonne la sonnerie ou refuse un cran ne doit pas être masqué.
 */
object DeviceControl {

    /** Un cran d'ajustement vaut 10 % : « monte le volume » ne saute pas de 3 %. */
    const val STEP_PERCENT = 10

    /**
     * Luminosité minimale appliquée. Android accepte 0, mais cela éteint
     * l'écran : sur une commande vocale, l'utilisateur se retrouverait devant
     * un écran noir qu'il ne peut plus régler. On plancher à ~4 %, et le
     * message annonce le pourcentage réellement appliqué.
     */
    const val BRIGHTNESS_MIN_PERCENT = 4

    /** Valeur maximale de `Settings.System.SCREEN_BRIGHTNESS`. */
    const val BRIGHTNESS_MAX_VALUE = 255

    /** Pourcentage (0..100) → index de flux Android (0..[max]). */
    fun toIndex(percent: Int, max: Int): Int {
        if (max <= 0) return 0
        return (percent.coerceIn(0, 100) * max + 50) / 100
    }

    /** Index de flux Android → pourcentage arrondi (0..100). */
    fun toPercent(index: Int, max: Int): Int {
        if (max <= 0) return 0
        return (index.coerceIn(0, max) * 100 + max / 2) / max
    }

    /** Pourcentage de luminosité → valeur SCREEN_BRIGHTNESS, jamais éteinte. */
    fun brightnessValue(percent: Int): Int {
        val asked = percent.coerceIn(0, 100)
        val safe = if (asked < BRIGHTNESS_MIN_PERCENT) BRIGHTNESS_MIN_PERCENT else asked
        return (safe * BRIGHTNESS_MAX_VALUE + 50) / 100
    }

    /** Valeur SCREEN_BRIGHTNESS → pourcentage (0..100). */
    fun brightnessPercent(value: Int): Int =
        (value.coerceIn(0, BRIGHTNESS_MAX_VALUE) * 100 + BRIGHTNESS_MAX_VALUE / 2) / BRIGHTNESS_MAX_VALUE

    /** Application d'un cran à un volume, borné à 0..100. */
    fun applyStep(percent: Int, step: VolumeStep, clicks: Int = 1): Int {
        val delta = STEP_PERCENT * clicks.coerceAtLeast(1)
        val next = if (step == VolumeStep.UP) percent + delta else percent - delta
        return next.coerceIn(0, 100)
    }

    /** Octets lisibles en Go/Mo, avec l'unité exacte. */
    fun bytes(bytes: Long, french: Boolean): String {
        val safe = bytes.coerceAtLeast(0)
        val go = safe / 1_073_741_824.0
        if (go >= 1.0) {
            return String.format(java.util.Locale.US, "%.1f %s", go, if (french) "Go" else "GB")
        }
        return String.format(java.util.Locale.US, "%.0f %s", safe / 1_048_576.0, if (french) "Mo" else "MB")
    }

    /** Nom du flux réglé, tel qu'il doit apparaître dans la réponse. */
    fun streamLabel(stream: VolumeStream, french: Boolean): String = when (stream) {
        VolumeStream.MEDIA -> if (french) "du média" else "of media"
        VolumeStream.RING -> if (french) "de la sonnerie" else "of the ringtone"
        VolumeStream.ALARM -> if (french) "des alarmes" else "of alarms"
    }

    /** « Volume du média réglé à 40 %. » — pourcentage réellement appliqué. */
    fun volumeMessage(stream: VolumeStream, percent: Int, french: Boolean): String =
        if (french) "Volume ${streamLabel(stream, true)} réglé à $percent %."
        else "Volume ${streamLabel(stream, false)} set to $percent%."

    /** Confirmation d'un silence, en distinguant l'état réellement obtenu. */
    fun muteMessage(percent: Int, french: Boolean): String = when {
        percent == 0 && french -> "Son coupé."
        percent == 0 -> "Sound muted."
        french -> "Son rétabli, volume du média à $percent %."
        else -> "Sound restored, media volume at $percent%."
    }

    /**
     * Luminosité : [asked] est ce qui a été demandé, [applied] ce que
     * l'appareil accepte. Quand le plancher de lisibilité s'applique, le
     * message le dit au lieu de laisser croire à un écran noir.
     */
    fun brightnessMessage(asked: Int, applied: Int, french: Boolean): String = when {
        applied == asked && french -> "Luminosité réglée à $applied %."
        applied == asked -> "Brightness set to $applied%."
        french -> "Luminosité réglée à $applied % (le minimum lisible est $BRIGHTNESS_MIN_PERCENT %, l'écran ne s'éteint pas)."
        else -> "Brightness set to $applied% (the readable minimum is $BRIGHTNESS_MIN_PERCENT%, the screen stays on)."
    }

    /** « Autonomie 78 %, en charge. » */
    fun batteryMessage(percent: Int, charging: Boolean, french: Boolean): String = when {
        charging && french -> "Batterie à $percent %, en charge."
        charging -> "Battery at $percent%, charging."
        french -> "Batterie à $percent %."
        else -> "Battery at $percent%."
    }

    /**
     * Stockage : le pourcentage d'occupation n'est annoncé que si le total est
     * connu ; sinon le message se contente de la place disponible.
     */
    fun storageMessage(freeBytes: Long, totalBytes: Long, french: Boolean): String {
        val free = bytes(freeBytes, french)
        if (totalBytes <= 0L) {
            return if (french) "Il reste $free de libre." else "$free free."
        }
        val usedPercent = (((totalBytes - freeBytes).coerceAtLeast(0) * 100) / totalBytes).toInt()
        return if (french) {
            "Stockage : $free de libre sur ${bytes(totalBytes, true)} ($usedPercent % utilisé)."
        } else {
            "Storage: $free free out of ${bytes(totalBytes, false)} ($usedPercent% used)."
        }
    }
}
