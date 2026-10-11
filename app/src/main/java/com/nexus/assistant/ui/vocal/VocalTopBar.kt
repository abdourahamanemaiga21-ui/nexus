package com.nexus.assistant.ui.vocal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.ui.modern.NexusDesign

/**
 * Barre du haut de l'écran vocal : « Nexus » en gras à gauche, texte d'état de
 * connexion + pastille (rouge/orange/vert), et trois icônes à droite
 * (réglages, rafraîchir la connexion, caméra).
 */
@Composable
fun VocalTopBar(
    connectionLevel: ConnectionLevel,
    connectionText: String,
    onSettings: () -> Unit,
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
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = NexusDesign.Fg,
        )
        Spacer(Modifier.width(12.dp))
        Text(connectionText, fontSize = 12.sp, color = NexusDesign.Fog)
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(dot, CircleShape),
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onSettings) {
            Icon(Icons.Filled.Settings, contentDescription = "Réglages", tint = NexusDesign.Fog)
        }
        IconButton(onClick = onRefreshConnection) {
            Icon(Icons.Filled.Refresh, contentDescription = "Rafraîchir la connexion", tint = NexusDesign.Fog)
        }
        IconButton(onClick = onCamera) {
            Icon(Icons.Filled.PhotoCamera, contentDescription = "Caméra", tint = NexusDesign.Fog)
        }
    }
}
