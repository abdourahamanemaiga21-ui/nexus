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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.core.local.CoreState

/**
 * Thèmes de l'orbe : 4 teintes, choisies dans les réglages.
 * [ring/heart] pilotent le dégradé, [particles] la couleur des étincelles.
 */
data class OrbTheme(
    val name: String,
    val ring: Color,
    val heart: Color,
    val deep: Color,
    val particles: Color,
) {
    companion object {
        val list = listOf(
            OrbTheme("Violet", NexusDesign.Nexus, NexusDesign.NexusBright, NexusDesign.NexusDeep, NexusDesign.NexusBright),
            OrbTheme("Océan", Color(0xFF60A5FA), Color(0xFFBFDBFE), Color(0xFF1E3A8A), Color(0xFF93C5FD)),
            OrbTheme("Émeraude", Color(0xFF34D399), Color(0xFFA7F3D0), Color(0xFF065F46), Color(0xFF6EE7B7)),
            OrbTheme("Braise", Color(0xFFFB923C), Color(0xFFFED7AA), Color(0xFF7C2D12), Color(0xFFFDBA74)),
        )
    }
}

/** Sélecteur de style + teinte de l'orbe (réglages, personnalisation poussée). */
@Composable
fun OrbStylePanel(
    style: Int,
    theme: Int,
    onStyle: (Int) -> Unit,
    onTheme: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.Text(
            "Apparence de l'orbe",
            fontSize = 11.sp,
            color = NexusDesign.Dim,
        )
        // Styles
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Halo", "Particules", "Anneau", "Minimal").forEachIndexed { i, label ->
                val selected = style == i
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            if (selected) NexusDesign.Nexus.copy(alpha = 0.22f) else NexusDesign.Raised,
                            RoundedCornerShape(10.dp),
                        )
                        .border(
                            1.dp,
                            if (selected) NexusDesign.NexusFocus else NexusDesign.Hairline,
                            RoundedCornerShape(10.dp),
                        )
                        .clickable { onStyle(i) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = 11.sp,
                        color = if (selected) NexusDesign.NexusBright else NexusDesign.Fog,
                    )
                }
            }
        }
        // Teintes
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OrbTheme.list.forEachIndexed { i, t ->
                val selected = theme == i
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(Brush.radialGradient(listOf(t.heart, t.deep)), CircleShape)
                        .border(
                            if (selected) 2.dp else 1.dp,
                            if (selected) NexusDesign.Fg else NexusDesign.HairlineStrong,
                            CircleShape,
                        )
                        .clickable { onTheme(i) },
                )
            }
        }
    }
}
