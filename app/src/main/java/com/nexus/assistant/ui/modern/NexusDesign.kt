package com.nexus.assistant.ui.modern

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design system du zip, transposé 1:1 dans Compose :
 * Ink/Panel/Raised/Fg/Fog/Dim/Nexus + bordures hairline rgba(255,255,255,0.06),
 * chips monospace uppercase, coins 12/16/18/20.
 */
object NexusDesign {
    // Palette (styles.css : tokens du zip)
    val Ink = Color(0xFF050508)
    val Panel = Color(0xFF0C0C12)
    val Raised = Color(0xFF14141C)
    val Fg = Color(0xFFF4F1FF)
    val Fog = Color(0xFF9B96B0)
    val Dim = Color(0xFF6E6A82)
    val Nexus = Color(0xFFA78BFA)
    val NexusBright = Color(0xFFE9D5FF)
    val NexusDeep = Color(0xFF5B21B6)
    val Danger = Color(0xFFF87171)

    // Bordures hairline (shadow-[0_0_0_1px_rgb(255_255_255/0.06)])
    val Hairline = Color(0x0FFFFFFF)
    val HairlineStrong = Color(0x14FFFFFF)
    val NexusRing = Color(0x33A78BFA) // rgba(167,139,250,0.2)
    val NexusFocus = Color(0x73A78BFA) // rgba(167,139,250,0.45)

    // --- Direction artistique « écran vocal » -----------------------------
    // Fond quasi noir #050508 (== Ink), accents bleu clair #3B9AE8 et
    // saumon orangé #E8795A, bouton STOP brun-rouge très sombre. Ajoutés à
    // côté du système violet existant : aucune couleur existante n'est
    // modifiée, les anciens écrans restent identiques.
    val Accent = Color(0xFF3B9AE8)
    val AccentSoft = Color(0x333B9AE8)
    val AccentRing = Color(0x803B9AE8)
    val Salmon = Color(0xFFE8795A)
    val SalmonSoft = Color(0x33E8795A)
    val SalmonRing = Color(0x66E8795A)

    /** Fond du bouton STOP : brun-rouge très sombre, texte saumon. */
    val StopBg = Color(0xFF2A1512)
    val StopStroke = Color(0x59E8795A)

    /** Carte très sombre des surfaces vocales (fenêtres, pastilles). */
    val CardDeep = Color(0xFF0B0C11)

    // Formes (zip : rounded-lg 8, xl 12, 2xl 16, full)
    val ShapeInput = RoundedCornerShape(12.dp)
    val ShapeComposer = RoundedCornerShape(16.dp)
    val ShapeBubble = RoundedCornerShape(18.dp)
    val ShapeChip = RoundedCornerShape(20.dp)
    val ShapeSmall = RoundedCornerShape(8.dp)

    /** Fenêtres « coins très arrondis » du sélecteur / barre de navigation. */
    val ShapePanel = RoundedCornerShape(28.dp)
    val ShapeNav = RoundedCornerShape(30.dp)

    /** Typographie display : titres de panneaux (font-display). */
    val TitleStyle = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = Fg,
    )

    /** Étiquette de section : uppercase tracking wide (text-xs fog). */
    val SectionStyle = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = Fog,
        letterSpacing = 1.sp,
    )

    /** Code monospace d'état / chips (font-mono). */
    val MonoChip = TextStyle(
        fontSize = 10.sp,
        fontFamily = FontFamily.Monospace,
        color = Fog,
        letterSpacing = 1.sp,
    )
}

/** Couleurs des champs de saisie, identiques partout (fieldColors du zip). */
@Composable
fun fieldColors() = androidx.compose.material3.TextFieldDefaults.colors(
    focusedTextColor = NexusDesign.Fg,
    unfocusedTextColor = NexusDesign.Fg,
    focusedContainerColor = NexusDesign.Panel,
    unfocusedContainerColor = NexusDesign.Panel,
    cursorColor = NexusDesign.Nexus,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    disabledTextColor = NexusDesign.Fg,
)
