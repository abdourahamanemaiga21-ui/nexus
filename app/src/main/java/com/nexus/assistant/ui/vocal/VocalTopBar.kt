package com.nexus.assistant.ui.vocal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.ui.modern.NexusDesign

/**
 * Barre du haut de l'écran vocal : « Nexus » en gras à gauche, texte d'état de
 * connexion + pastille (rouge/orange/vert), et deux icônes à droite
 * (rafraîchir la connexion, caméra). Les réglages sont dans la barre du bas.
 */
@Composable
fun VocalTopBar(
    connectionLevel: ConnectionLevel,
    connectionText: String,
    onRefreshConnection: () -> Unit,
    onCamera: () -> Unit,
) {
    val dot = when (connectionLevel) {
        ConnectionLevel.OFFLINE -> NexusDesign.Danger
        ConnectionLevel.RECONNECTING -> NexusDesign.Salmon
        ConnectionLevel.READY -> Color(0xFF34D399)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Text(
            "Nexus",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = NexusDesign.Fg,
        )
        Spacer(Modifier.width(10.dp))
        // Pastille compacte : point + libellé court, jamais une phrase. Elle
        // se rétrécit (ellipse) au lieu de pousser les icônes hors de l'écran.
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .widthIn(max = 168.dp)
                .background(NexusDesign.CardDeep, RoundedCornerShape(20.dp))
                .border(1.dp, NexusDesign.HairlineStrong, RoundedCornerShape(20.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(dot, CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                connectionText,
                fontSize = 11.sp,
                color = NexusDesign.Fog,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onRefreshConnection) {
            Icon(Icons.Filled.Refresh, contentDescription = "Rafraîchir la connexion", tint = NexusDesign.Fog)
        }
        IconButton(onClick = onCamera) {
            Icon(Icons.Filled.PhotoCamera, contentDescription = "Caméra", tint = NexusDesign.Fog)
        }
    }
}
