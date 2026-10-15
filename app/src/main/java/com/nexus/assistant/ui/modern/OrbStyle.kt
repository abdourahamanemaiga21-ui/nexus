package com.nexus.assistant.ui.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.ui.orb.OrbPalettes
import com.nexus.assistant.ui.orb.OrbStyleSummary

/**
 * Thème de l'orbe : la teinte choisie dans les réglages.
 * [ring/heart] pilotent le dégradé, [particles] la couleur des étincelles.
 *
 * La liste est dérivée du registre du moteur d'orbes ([OrbPalettes]) : une
 * seule source de couleurs pour les deux moteurs de rendu, et un index
 * persisté (`settings.orbTheme`) identique partout.
 */
data class OrbTheme(
    val name: String,
    val ring: Color,
    val heart: Color,
    val deep: Color,
    val particles: Color,
) {
    companion object {
        val list: List<OrbTheme> = OrbPalettes.list.map {
            OrbTheme(
                name = it.nameFr,
                ring = Color(it.accent),
                heart = Color(it.heart),
                deep = Color(it.deep),
                particles = Color(it.spark),
            )
        }
    }
}

/**
 * Réglages de l'orbe : la ligne style ouvre le sélecteur « STYLE DE L'ORBE »
 * (même panneau que l'appui long sur l'écran vocal), les teintes se choisissent
 * directement, et l'orbe dynamique fait suivre la couleur à l'état réel de
 * Nexus. La sélection est persistée par NexusStore et restaurée au démarrage.
 */
@Composable
fun OrbStylePanel(
    style: Int,
    theme: Int,
    dynamic: Boolean,
    french: Boolean,
    onOpenStyle: () -> Unit,
    onTheme: (Int) -> Unit,
    onDynamic: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Apparence de l'orbe",
            fontSize = 11.sp,
            color = NexusDesign.Dim,
        )
        // Style courant → ouvre le sélecteur complet.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrbStyleSummary(styleIndex = style, french = french)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(NexusDesign.Raised, RoundedCornerShape(10.dp))
                    .border(1.dp, NexusDesign.Hairline, RoundedCornerShape(10.dp))
                    .clickable { onOpenStyle() }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (french) "Choisir un style" else "Pick a style",
                    fontSize = 11.sp,
                    color = NexusDesign.Fog,
                )
            }
        }

        // Teintes : huit pastilles, sur deux lignes de quatre.
        Text(
            if (french) "COULEUR DE L'ORBE" else "ORB COLOUR",
            fontSize = 10.sp,
            color = NexusDesign.Dim,
        )
        OrbTheme.list.chunked(4).forEach { rowThemes ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowThemes.forEach { t ->
                    val index = OrbTheme.list.indexOf(t)
                    val selected = theme == index
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(Brush.radialGradient(listOf(t.heart, t.deep)), CircleShape)
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) NexusDesign.Fg else NexusDesign.HairlineStrong,
                                CircleShape,
                            )
                            .clickable { onTheme(index) },
                    )
                }
            }
        }
        Text(
            text = OrbPalettes.at(theme).name(french),
            fontSize = 11.sp,
            color = NexusDesign.Fog,
        )

        // Orbe dynamique : la couleur suit l'état réel (écoute, réflexion,
        // parole, action, panne) au lieu de rester figée sur la teinte.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (french) "Orbe dynamique" else "Dynamic orb",
                    fontSize = 13.sp,
                    color = NexusDesign.Fg,
                )
                Text(
                    if (french) "La couleur suit l'état réel : cyan en écoute, vert à l'exécution, rouge en panne"
                    else "Colour follows the real state: cyan listening, green executing, red on failure",
                    fontSize = 11.sp,
                    color = NexusDesign.Dim,
                )
            }
            Switch(checked = dynamic, onCheckedChange = onDynamic)
        }
    }
}
