package com.nexus.assistant.ui.orb

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.ui.modern.NexusDesign

/** Titre du sélecteur (FR/EN), pure fonction → testable en JVM. */
fun orbPickerTitle(french: Boolean): String =
    if (french) "STYLE DE L'ORBE" else "ORB STYLE"

/** Intitulé de la section couleur (FR/EN), pure fonction → testable en JVM. */
fun orbPickerColourLabel(french: Boolean): String =
    if (french) "COULEUR" else "COLOUR"

/**
 * Sélecteur « STYLE DE L'ORBE » : panneau superposé atteint par appui long sur
 * l'orbe ou depuis les réglages. Chaque case affiche un aperçu vivant du style
 * via [OrbStage] ; un appui sélectionne, sauvegarde (le réglage est persisté
 * par NexusStore) et referme. Le panneau porte aussi les couleurs de l'orbe
 * (registre [OrbPalettes]) et l'interrupteur « orbe dynamique » ; l'aperçu
 * montre donc exactement la couleur qui sera utilisée.
 *
 * Le contenu est défilable : avec quinze styles et huit couleurs, le panneau
 * doit rester entièrement atteignable sur un petit écran.
 */
@Composable
fun OrbStylePicker(
    selected: Int,
    theme: Int,
    dynamic: Boolean,
    french: Boolean,
    onSelect: (Int) -> Unit,
    onTheme: (Int) -> Unit,
    onToggleDynamic: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Logo « N » au centre de l'orbe (petit, translucide). */
    logo: Boolean = true,
    onToggleLogo: () -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NexusDesign.Ink.copy(alpha = 0.78f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .background(NexusDesign.CardDeep, NexusDesign.ShapePanel)
                .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapePanel)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .clickable(enabled = false) {}, // le panneau avale les clics
        ) {
            // En-tête : titre + fermeture.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = orbPickerTitle(french),
                    color = NexusDesign.Fg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 3.sp,
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", color = NexusDesign.Fog, fontSize = 16.sp)
                }
            }

            Spacer(Modifier.height(14.dp))

            // Grille : 3 colonnes d'aperçus vivants, à la couleur réellement
            // utilisée (palette choisie, teintée par l'état si dynamique).
            OrbStyles.all.chunked(3).forEach { rowStyles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowStyles.forEach { style ->
                        StyleCell(
                            style = style,
                            selected = style.id == selected,
                            theme = theme,
                            dynamic = dynamic,
                            french = french,
                            logo = logo,
                            onClick = { onSelect(style.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Remplissage de la dernière ligne incomplète.
                    repeat(3 - rowStyles.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // Couleurs : huit pastilles, deux lignes de quatre.
            Text(
                text = orbPickerColourLabel(french),
                color = NexusDesign.Fog,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
            )
            Spacer(Modifier.height(8.dp))
            OrbPalettes.list.chunked(4).forEach { rowPalettes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowPalettes.forEach { palette ->
                        val index = OrbPalettes.list.indexOf(palette)
                        ColourCell(
                            palette = palette,
                            selected = theme == index,
                            french = french,
                            onClick = { onTheme(index) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(4 - rowPalettes.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // Orbe dynamique : la couleur suit l'état réel de Nexus.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (french) "Orbe dynamique" else "Dynamic orb",
                        color = NexusDesign.Fg,
                        fontSize = 13.sp,
                    )
                    Text(
                        if (french) "Couleur selon l'état réel" else "Colour follows the real state",
                        color = NexusDesign.Dim,
                        fontSize = 11.sp,
                    )
                }
                Switch(checked = dynamic, onCheckedChange = { onToggleDynamic() })
            }

            Spacer(Modifier.height(8.dp))

            // Logo « N » : petit et translucide au centre. Désactivable pour
            // laisser l'animation seule (le défaut précédent, un N géant, a
            // été corrigé — le logo ne masque plus le mouvement).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (french) "Logo au centre" else "Centre logo",
                        color = NexusDesign.Fg,
                        fontSize = 13.sp,
                    )
                    Text(
                        if (french) "« N » discret, l'animation reste visible"
                        else "Small “N”, animation stays visible",
                        color = NexusDesign.Dim,
                        fontSize = 11.sp,
                    )
                }
                Switch(checked = logo, onCheckedChange = { onToggleLogo() })
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = if (french) "Appuie sur un style ou une couleur pour l'appliquer."
                else "Tap a style or a colour to apply it.",
                color = NexusDesign.Dim,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StyleCell(
    style: OrbStyle,
    selected: Boolean,
    theme: Int,
    dynamic: Boolean,
    french: Boolean,
    logo: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(
                if (selected) NexusDesign.AccentSoft else NexusDesign.Raised,
                RoundedCornerShape(14.dp),
            )
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) NexusDesign.Accent else NexusDesign.Hairline,
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(top = 8.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Aperçu : même moteur et mêmes couleurs que l'écran vocal, mais
        // SEUL le style sélectionné s'anime. Quinze Canvas animés en même
        // temps faisaient chuter l'image sur un Redmi ; les autres montrent
        // une image fixe, parfaitement lisible.
        OrbStage(
            state = CoreState.IDLE,
            audioLevel = 0f,
            style = style.id,
            onTap = onClick,
            onLongPress = onClick,
            modifier = Modifier.size(64.dp),
            palette = OrbPalettes.at(theme),
            dynamic = dynamic,
            active = selected,
            // Le logo reste celui du réglage, petit et translucide : l'aperçu
            // montre exactement ce que l'utilisateur verra.
            showLogo = logo,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = style.name(french),
            color = if (selected) NexusDesign.Accent else NexusDesign.Fog,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** Pastille de couleur : le dégradé du cœur donne l'allure réelle de l'orbe. */
@Composable
private fun ColourCell(
    palette: OrbPalette,
    selected: Boolean,
    french: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(
                if (selected) NexusDesign.AccentSoft else NexusDesign.Raised,
                RoundedCornerShape(12.dp),
            )
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) NexusDesign.Accent else NexusDesign.Hairline,
                RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(
                    Brush.radialGradient(listOf(Color(palette.heart), Color(palette.accent), Color(palette.deep))),
                    CircleShape,
                ),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = palette.name(french),
            color = if (selected) NexusDesign.Accent else NexusDesign.Fog,
            fontSize = 10.sp,
            maxLines = 1,
        )
    }
}

/** Pastille résumée du style courant (ligne des réglages). */
@Composable
fun OrbStyleSummary(styleIndex: Int, french: Boolean, modifier: Modifier = Modifier) {
    val style = OrbStyles.at(styleIndex)
    Box(
        modifier = modifier
            .background(NexusDesign.Ink, RoundedCornerShape(8.dp))
            .border(1.dp, NexusDesign.HairlineStrong, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = style.name(french),
            color = Color(0xFF3B9AE8),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
