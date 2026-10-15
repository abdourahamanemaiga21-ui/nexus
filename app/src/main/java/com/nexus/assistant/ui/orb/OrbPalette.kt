package com.nexus.assistant.ui.orb

import com.nexus.assistant.core.local.CoreState

/**
 * Palette de couleurs d'un orbe (registre ui/orb).
 *
 * Les couleurs sont des entiers ARGB 32 bits (`0xAARRGGBB`) et non des
 * `androidx.compose.ui.graphics.Color` : le registre et son mélange restent
 * du Kotlin pur, testables en JVM, exactement comme [OrbStyles]. La couche
 * Compose ([OrbStage], écran vocal, réglages) convertit au moment du dessin.
 *
 * [accent] = halo et anneaux, [heart] = cœur et filaments, [deep] = variante
 * sombre (dégradés), [spark] = points lumineux, [danger] = état d'erreur.
 */
data class OrbPalette(
    val nameFr: String,
    val nameEn: String,
    val accent: Long,
    val heart: Long,
    val deep: Long,
    val spark: Long,
    val danger: Long = DANGER,
) {
    fun name(french: Boolean): String = if (french) nameFr else nameEn

    /**
     * Mélange cette palette vers la couleur d'état [other] : [factor] 0 rend la
     * palette inchangée, 1 la remplace entièrement. Le fond sombre [deep] ne
     * suit qu'à moitié pour garder du contraste, et l'alerte reste inchangée.
     */
    fun blendToward(other: Long, factor: Float): OrbPalette {
        val f = factor.coerceIn(0f, 1f)
        return copy(
            accent = blend(accent, other, f),
            heart = blend(heart, other, f * 0.75f),
            spark = blend(spark, other, f * 0.9f),
            deep = blend(deep, darken(other), f * 0.45f),
        )
    }

    companion object {
        /** Rouge d'alerte commun à toutes les palettes (NexusDesign.Danger). */
        const val DANGER = 0xFFF87171L
    }
}

/** Mélange canal par canal de deux couleurs ARGB (canal alpha inclus). */
internal fun blend(from: Long, to: Long, factor: Float): Long {
    val f = factor.coerceIn(0f, 1f)
    if (f <= 0f) return from
    if (f >= 1f) return to
    fun channel(shift: Int): Long {
        val a = (from shr shift) and 0xFF
        val b = (to shr shift) and 0xFF
        return ((a + (b - a) * f).toLong() and 0xFF) shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}

/** Assombrit une couleur (mélange vers le noir) pour les dégradés profonds. */
private fun darken(color: Long): Long = blend(color, 0xFF000000L, 0.55f)

/**
 * Registre des palettes + teinte de l'état réel de Nexus.
 *
 * L'index est la valeur persistée `settings.orbTheme` : les quatre premières
 * palettes sont, dans l'ordre, celles déjà livrées (Violet par défaut), donc
 * un réglage existant garde exactement la même couleur après mise à jour.
 */
object OrbPalettes {

    private val violet = OrbPalette("Violet", "Violet", 0xFFA78BFAL, 0xFFE9D5FFL, 0xFF5B21B6L, 0xFFE9D5FFL)
    private val ocean = OrbPalette("Océan", "Ocean", 0xFF60A5FAL, 0xFFBFDBFEL, 0xFF1E3A8AL, 0xFF93C5FDL)
    private val emeraude = OrbPalette("Émeraude", "Emerald", 0xFF34D399L, 0xFFA7F3D0L, 0xFF065F46L, 0xFF6EE7B7L)
    private val braise = OrbPalette("Braise", "Ember", 0xFFFB923CL, 0xFFFED7AAL, 0xFF7C2D12L, 0xFFFDBA74L)
    private val corail = OrbPalette("Corail", "Coral", 0xFFF472B6L, 0xFFFBCFE8L, 0xFF831843L, 0xFFF9A8D4L)
    private val glacier = OrbPalette("Glacier", "Glacier", 0xFF22D3EEL, 0xFFA5F3FCL, 0xFF155E75L, 0xFF67E8F9L)
    private val or = OrbPalette("Or", "Gold", 0xFFFBBF24L, 0xFFFDE68AL, 0xFF78350FL, 0xFFFCD34DL)
    private val indigo = OrbPalette("Indigo", "Indigo", 0xFF818CF8L, 0xFFC7D2FEL, 0xFF312E81L, 0xFFA5B4FCL)

    /** Palettes disponibles : index = `settings.orbTheme` (0 = Violet). */
    val list: List<OrbPalette> = listOf(violet, ocean, emeraude, braise, corail, glacier, or, indigo)

    val lastIndex: Int get() = list.lastIndex

    fun at(index: Int): OrbPalette = list.getOrElse(index) { list.first() }

    // --- Teinte de l'état réel ------------------------------------------------

    /** Écoute : cyan (le micro est ouvert). */
    private const val LISTENING = 0xFF22D3EEL

    /** Réflexion : violet (Nexus travaille). */
    private const val THINKING = 0xFFA78BFAL

    /** Parole : saumon, la couleur signature de la voix. */
    private const val SPEAKING = 0xFFE8795AL

    /** Exécution d'une action : vert. */
    private const val EXECUTING = 0xFF34D399L

    /**
     * Couleur de l'état réel de Nexus, ou null si l'état ne doit rien teinter
     * (au repos, l'orbe garde la couleur choisie par l'utilisateur).
     */
    fun stateColor(state: CoreState): Long? = when (state) {
        CoreState.IDLE -> null
        CoreState.LISTENING -> LISTENING
        CoreState.THINKING -> THINKING
        CoreState.SPEAKING -> SPEAKING
        CoreState.EXECUTING -> EXECUTING
        CoreState.ERROR -> OrbPalette.DANGER
    }

    /** Force de la teinte d'état (une erreur doit être impossible à manquer). */
    fun stateBlend(state: CoreState): Float = if (state == CoreState.ERROR) 0.85f else 0.55f

    /**
     * Palette réellement dessinée : la palette choisie, teintée par l'état
     * réel quand l'orbe dynamique est activé ([dynamic] = réglage utilisateur).
     * Au repos (IDLE) la couleur choisie est rendue telle quelle.
     */
    fun effective(base: OrbPalette, state: CoreState, dynamic: Boolean): OrbPalette {
        if (!dynamic) return base
        val tint = stateColor(state) ?: return base
        return base.blendToward(tint, stateBlend(state))
    }
}
