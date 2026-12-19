package com.nexus.assistant.voice

import com.nexus.assistant.core.local.VoiceProfile
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Partie 7 — filtrage par la voix de l'utilisateur (« voice gate »).
 *
 * Ce que ce module fait vraiment, et rien d'autre :
 *  - il extrait une **empreinte acoustique grossière** d'un échantillon audio
 *    (hauteur médiane, dispersion de hauteur, centroïde spectral approché,
 *    énergie) — pas d'identité, pas de biométrie certifiée, aucun réseau ;
 *  - il **enrôle** cette empreinte à partir de quelques secondes de parole de
 *    l'utilisateur (bouton « Enrôler ma voix » des réglages) ;
 *  - il **compare** une nouvelle prise de parole à l'empreinte et rend un
 *    score de similarité 0..1 avec un verdict [Result.sameSpeaker].
 *
 * Limites assumées, dites à l'utilisateur dans les réglages :
 *  - la reconnaissance vocale Android ([android.speech.SpeechRecognizer])
 *    possède le micro et ne livre que du TEXTE : Nexus ne peut donc pas
 *    vérifier chaque commande prononcée. Le filtrage s'applique là où Nexus
 *    possède réellement l'audio, c'est-à-dire pendant la surveillance
 *    d'interruption (micro ouvert pendant que Nexus parle) — précisément le
 *    cas où une autre voix coupe la conversation ;
 *  - une voix très proche (même personne enrhumée, frère/sœur) peut passer, et
 *    un changement volontaire de hauteur peut tromper le filtre. C'est un
 *    confort, pas une sécurité ;
 *  - en cas d'empreinte absente ou d'échantillon inexploitable, le verdict est
 *    **favorable** ([Result.failOpen] = true) : Nexus ne se bloque jamais lui-même.
 */
object VoiceGate {

    /** Empreinte acoustique d'une prise de parole. */
    data class Features(
        /** Hauteur médiane en hertz. */
        val pitchHz: Float,
        /** Écart-type de la hauteur (voix « plate » ou mélodique). */
        val pitchSpreadHz: Float,
        /** Centroïde spectral approché en hertz (timbre). */
        val centroidHz: Float,
        /** Énergie RMS moyenne des trames voisées (0..1). */
        val energy: Float,
    )

    /** Verdict de comparaison. */
    data class Result(
        val sameSpeaker: Boolean,
        val score: Float,
        /** true quand Nexus n'a pas pu juger et laisse donc passer. */
        val failOpen: Boolean,
        val reason: String? = null,
    )

    /** Seuil par défaut : en dessous, la voix n'est pas reconnue. */
    const val DEFAULT_THRESHOLD = 0.55f

    /** Trames voisées minimales pour que l'empreinte ait un sens. */
    private const val MIN_VOICED_FRAMES = 5

    /**
     * Empreinte de [samples] (mono, valeurs -1..1) échantillonnés à
     * [sampleRate]. Retourne null quand l'échantillon est trop court, trop
     * silencieux ou sans composante voisée exploitable — jamais une empreinte
     * inventée.
     */
    fun features(samples: FloatArray, sampleRate: Int): Features? {
        if (sampleRate <= 0 || samples.size < FRAME_SAMPLES * MIN_VOICED_FRAMES) return null
        val pitches = ArrayList<Float>(32)
        val centroids = ArrayList<Float>(32)
        var energySum = 0f
        var frames = 0

        var start = 0
        while (start + FRAME_SAMPLES <= samples.size) {
            val frame = samples.copyOfRange(start, start + FRAME_SAMPLES)
            start += HOP_SAMPLES

            val energy = rms(frame)
            if (energy < SILENCE_ENERGY) continue
            val pitch = pitchOf(frame, sampleRate) ?: continue
            if (pitch < MIN_PITCH_HZ || pitch > MAX_PITCH_HZ) continue

            pitches += pitch
            centroids += zeroCrossingCentroid(frame, sampleRate)
            energySum += energy
            frames++
        }

        if (frames < MIN_VOICED_FRAMES || pitches.isEmpty()) return null
        val medianPitch = median(pitches)
        return Features(
            pitchHz = medianPitch,
            pitchSpreadHz = standardDeviation(pitches, medianPitch),
            centroidHz = median(centroids),
            energy = energySum / frames,
        )
    }

    /**
     * Enrôle le profil à partir de plusieurs échantillons (l'utilisateur répète
     * la même phrase). Les échantillons inexploitables sont ignorés ; s'il n'en
     * reste aucun, l'enrôlement échoue au lieu de produire un profil vide.
     */
    fun enroll(samplesList: List<FloatArray>, sampleRate: Int): VoiceProfile? {
        val features = samplesList.mapNotNull { features(it, sampleRate) }
        if (features.isEmpty()) return null
        val pitch = median(features.map { it.pitchHz })
        val spread = median(features.map { it.pitchSpreadHz })
        val centroid = median(features.map { it.centroidHz })
        val energy = features.map { it.energy }.average().toFloat()
        return VoiceProfile(
            pitch = normalizePitch(pitch),
            energy = energy.coerceIn(0f, 1f),
            samples = features.size,
            pitchHz = pitch,
            pitchSpreadHz = spread,
            centroidHz = centroid,
        )
    }

    /**
     * Similarité 0..1 entre un profil et une nouvelle prise de parole.
     * 1 = même voix (très proche), 0 = voix franchement différente. Le profil
     * sans empreinte exploitable (enregistré par une version antérieure) rend
     * un score neutre : mieux vaut ne pas juger que juger faux.
     */
    fun score(profile: VoiceProfile, features: Features): Float {
        if (profile.pitchHz <= 0f || profile.centroidHz <= 0f) return NEUTRAL_SCORE
        val pitchDistance = abs(ln(features.pitchHz / profile.pitchHz)) / PITCH_TOLERANCE_OCTAVES
        val spreadReference = maxOf(profile.pitchSpreadHz, MIN_SPREAD_HZ)
        val spreadDistance = abs(features.pitchSpreadHz - profile.pitchSpreadHz) / spreadReference
        val centroidDistance = abs(features.centroidHz - profile.centroidHz) / profile.centroidHz
        val weighted = PITCH_WEIGHT * pitchDistance +
            CENTROID_WEIGHT * centroidDistance +
            SPREAD_WEIGHT * spreadDistance
        return (1f - weighted).coerceIn(0f, 1f)
    }

    /**
     * Verdict pour la voix qui vient de parler. [profile] null (pas d'enrôlement)
     * ou [features] null (échantillon inexploitable) → passage, signalé comme
     * tel pour que l'appelant puisse le dire franchement.
     */
    fun check(
        profile: VoiceProfile?,
        features: Features?,
        threshold: Float = DEFAULT_THRESHOLD,
    ): Result = when {
        profile == null || profile.pitchHz <= 0f ->
            Result(sameSpeaker = true, score = 0f, failOpen = true, reason = "aucun profil vocal enregistré")
        features == null ->
            Result(sameSpeaker = true, score = 0f, failOpen = true, reason = "échantillon inexploitable")
        else -> {
            val value = score(profile, features)
            Result(sameSpeaker = value >= threshold, score = value, failOpen = false)
        }
    }

    /** Hauteur normalisée 0..1 (0 = grave, 1 = aigu) — champ d'affichage du profil. */
    fun normalizePitch(pitchHz: Float): Float =
        ((pitchHz - MIN_PITCH_HZ) / (MAX_PITCH_HZ - MIN_PITCH_HZ)).coerceIn(0f, 1f)

    // --- Extraction bas niveau --------------------------------------------------

    /** Hauteur par autocorrélation normalisée : robuste sans FFT ni dépendance. */
    private fun pitchOf(frame: FloatArray, sampleRate: Int): Float? {
        val minLag = (sampleRate / MAX_PITCH_HZ).toInt().coerceAtLeast(2)
        val maxLag = (sampleRate / MIN_PITCH_HZ).toInt().coerceAtMost(frame.size - 1)
        if (maxLag <= minLag) return null
        var energy = 0f
        for (v in frame) energy += v * v
        if (energy <= 0f) return null

        var bestLag = -1
        var bestCorrelation = 0f
        for (lag in minLag..maxLag) {
            var sum = 0f
            for (i in 0 until frame.size - lag) sum += frame[i] * frame[i + lag]
            val correlation = sum / energy
            if (correlation > bestCorrelation) {
                bestCorrelation = correlation
                bestLag = lag
            }
        }
        // Corrélation trop faible : pas de composante périodique → non voisé.
        if (bestLag <= 0 || bestCorrelation < MIN_CORRELATION) return null
        return sampleRate.toFloat() / bestLag
    }

    /** Centroïde spectral approché : la fréquence de passage par zéro suit le timbre. */
    private fun zeroCrossingCentroid(frame: FloatArray, sampleRate: Int): Float {
        var crossings = 0
        for (i in 1 until frame.size) {
            if ((frame[i - 1] < 0f && frame[i] >= 0f) || (frame[i - 1] >= 0f && frame[i] < 0f)) crossings++
        }
        val duration = frame.size.toFloat() / sampleRate
        return (crossings / 2f) / duration
    }

    private fun rms(frame: FloatArray): Float {
        var sum = 0.0
        for (v in frame) sum += v.toDouble() * v
        return sqrt(sum / frame.size).toFloat()
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    private fun standardDeviation(values: List<Float>, mean: Float): Float {
        if (values.isEmpty()) return 0f
        var sum = 0.0
        for (v in values) sum += (v - mean).toDouble() * (v - mean)
        return sqrt(sum / values.size).toFloat()
    }

    /** Score neutre : profil sans empreinte exploitable (version antérieure). */
    private const val NEUTRAL_SCORE = 0.7f

    /** Trame d'analyse : 30 ms à 16 kHz. */
    private const val FRAME_SAMPLES = 480

    /** Pas d'avance : 15 ms (recouvrement 50 %). */
    private const val HOP_SAMPLES = 240

    /** Sous ce niveau, la trame est du silence, pas de la parole. */
    private const val SILENCE_ENERGY = 0.008f

    private const val MIN_PITCH_HZ = 70f
    private const val MAX_PITCH_HZ = 400f
    private const val MIN_CORRELATION = 0.25f

    /** Tolérance de hauteur : une demi-octave avant de considérer une autre voix. */
    private const val PITCH_TOLERANCE_OCTAVES = 0.5f
    private const val MIN_SPREAD_HZ = 25f

    private const val PITCH_WEIGHT = 0.55f
    private const val CENTROID_WEIGHT = 0.30f
    private const val SPREAD_WEIGHT = 0.15f
}
