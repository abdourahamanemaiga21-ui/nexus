package com.nexus.assistant.ui.vocal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.ui.modern.NexusDesign
import com.nexus.assistant.ui.modern.NexusViewModel

/**
 * Onglet « Vision d'écran » : lit le contenu de l'écran courant via
 * l'accessibilité. Réutilise l'intent local existant (« lis l'écran ») et
 * affiche la dernière réponse de Nexus : aucune nouvelle logique.
 */
@Composable
fun VisionTab(viewModel: NexusViewModel) {
    val ui by viewModel.ui.collectAsState()
    val french = ui.settings.locale == Locale.FR
    val last = ui.messages.lastOrNull { !it.fromUser }?.text

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        TabHeader(if (french) "VISION D'ÉCRAN" else "SCREEN VISION")
        Spacer(Modifier.height(12.dp))
        Text(
            if (french) {
                "Nexus lit le texte affiché à l'écran et peut toucher des éléments, " +
                    "uniquement quand tu le demandes. Active l'accessibilité Nexus " +
                    "dans Réglages → Accessibilité."
            } else {
                "Nexus reads the text on screen and can tap elements, only when you ask. " +
                    "Enable Nexus accessibility in Settings → Accessibility."
            },
            fontSize = 13.sp,
            color = NexusDesign.Fog,
        )
        Spacer(Modifier.height(20.dp))
        PillButton(if (french) "LIRE L'ÉCRAN" else "READ SCREEN") {
            viewModel.send(if (french) "lis l'écran" else "read my screen")
        }
        Spacer(Modifier.height(24.dp))
        ResultCard(last)
        Spacer(Modifier.height(104.dp))
    }
}

/**
 * Onglet « Web » : recherche Google par la voie locale existante
 * (« cherche … ») qui ouvre le navigateur.
 */
@Composable
fun WebTab(viewModel: NexusViewModel) {
    val ui by viewModel.ui.collectAsState()
    val french = ui.settings.locale == Locale.FR
    val last = ui.messages.lastOrNull { !it.fromUser }?.text
    var query by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        TabHeader("WEB")
        Spacer(Modifier.height(12.dp))
        Text(
            if (french) "Recherche sur le web et ouvre le navigateur."
            else "Search the web and open the browser.",
            fontSize = 13.sp,
            color = NexusDesign.Fog,
        )
        Spacer(Modifier.height(20.dp))
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = NexusDesign.Fg),
            cursorBrush = SolidColor(NexusDesign.Accent),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .background(NexusDesign.CardDeep, NexusDesign.ShapeInput)
                        .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeInput)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (query.isEmpty()) {
                        Text(
                            if (french) "Que chercher ?" else "What to search?",
                            fontSize = 15.sp,
                            color = NexusDesign.Dim,
                        )
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.height(14.dp))
        PillButton(if (french) "CHERCHER" else "SEARCH") {
            val q = query.trim()
            if (q.isNotEmpty()) {
                viewModel.send(if (french) "cherche $q" else "search $q")
                query = ""
            }
        }
        Spacer(Modifier.height(24.dp))
        ResultCard(last)
        Spacer(Modifier.height(104.dp))
    }
}

@Composable
private fun TabHeader(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = NexusDesign.Accent,
        letterSpacing = 5.sp,
    )
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(NexusDesign.AccentSoft, NexusDesign.ShapeChip)
            .border(1.dp, NexusDesign.AccentRing, NexusDesign.ShapeChip)
            .clickable(onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NexusDesign.Accent, letterSpacing = 2.sp)
    }
}

@Composable
private fun ResultCard(text: String?) {
    if (text.isNullOrBlank()) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusDesign.CardDeep, NexusDesign.ShapeBubble)
            .border(1.dp, NexusDesign.Hairline, NexusDesign.ShapeBubble)
            .padding(14.dp),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = NexusDesign.Fg)
        }
    }
}
