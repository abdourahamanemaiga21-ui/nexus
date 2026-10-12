package com.nexus.assistant.ui.vocal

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.ui.modern.NexusDesign

/** Les cinq entrées de la barre de navigation flottante. */
enum class RootTab(val labelFr: String, val labelEn: String) {
    HOME("Accueil", "Home"),
    CHAT("Chat", "Chat"),
    VOICE("Voix", "Voice"),
    VISION("Vision", "Screen"),
    WEB("Web", "Web");

    fun label(french: Boolean): String = if (french) labelFr else labelEn
}

private val RootTab.icon: ImageVector
    get() = when (this) {
        RootTab.HOME -> Icons.Filled.Home
        RootTab.CHAT -> Icons.Filled.Forum
        RootTab.VOICE -> Icons.Filled.GraphicEq
        RootTab.VISION -> Icons.Filled.Visibility
        RootTab.WEB -> Icons.Filled.Language
    }

/**
 * Espace vertical occupé par la barre flottante (hauteur de la barre + marge
 * basse). Le contenu des onglets DOIT le réserver : sinon la barre recouvre
 * ce qui touche le bas de l'écran (barre de saisie du Chat, contrôles vocaux).
 */
val NexusNavSpace: Dp = 78.dp

/**
 * Barre de navigation arrondie et flottante : cinq entrées, l'entrée active
 * reçoit un fond saumon translucide.
 */
@Composable
fun NexusBottomNav(
    selected: RootTab,
    french: Boolean,
    onSelect: (RootTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .background(NexusDesign.CardDeep, NexusDesign.ShapeNav)
            .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeNav)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        RootTab.entries.forEach { tab ->
            NavEntry(
                tab = tab,
                label = tab.label(french),
                active = tab == selected,
                onClick = { onSelect(tab) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NavEntry(
    tab: RootTab,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(
                if (active) NexusDesign.SalmonSoft else androidx.compose.ui.graphics.Color.Transparent,
                NexusDesign.ShapeChip,
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            tab.icon,
            contentDescription = label,
            tint = if (active) NexusDesign.Salmon else NexusDesign.Dim,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) NexusDesign.Salmon else NexusDesign.Dim,
        )
    }
}
