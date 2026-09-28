package com.nexus.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Les 5 états visibles de Nexus (section 20 du plan)
enum class NexusState { IDLE, LISTENING, THINKING, SPEAKING, EXECUTING }

data class ChatMessage(val fromUser: Boolean, val text: String)

// Palette : noir profond + violet néon
val NexusBackground = Color(0xFF0A0A0F)
val NexusSurface = Color(0xFF15121F)
val NexusPurple = Color(0xFF9D4EFF)
val NexusPurpleDim = Color(0xFF6B2FB3)
val NexusText = Color(0xFFEDEBF5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = NexusBackground,
                    surface = NexusSurface,
                    primary = NexusPurple
                )
            ) {
                NexusScreen()
            }
        }
    }
}

@Composable
fun NexusScreen() {
    var state by remember { mutableStateOf(NexusState.IDLE) }
    var input by remember { mutableStateOf("") }
    val messages = remember {
        mutableStateListOf(
            ChatMessage(fromUser = false, text = "Nexus est en ligne. Écris-moi quelque chose.")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusBackground)
            .padding(16.dp)
    ) {
        NexusCore(state = state)

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            items(messages) { msg ->
                ChatBubble(msg)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Écris à Nexus...", color = NexusText.copy(alpha = 0.4f)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NexusPurple,
                    unfocusedBorderColor = NexusPurpleDim,
                    focusedTextColor = NexusText,
                    unfocusedTextColor = NexusText
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    if (input.isNotBlank()) {
                        messages.add(ChatMessage(fromUser = true, text = input))
                        state = NexusState.THINKING
                        // TODO Phase D/E : envoyer "input" à NexusBrain -> AI Manager (Gemini/Groq/xAI)
                        // et remplacer cette réponse simulée par la vraie réponse IA.
                        val userText = input
                        input = ""
                        messages.add(
                            ChatMessage(
                                fromUser = false,
                                text = "(réponse simulée, en attente du cerveau IA) tu as dit : \"$userText\""
                            )
                        )
                        state = NexusState.IDLE
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = NexusPurple)
            ) {
                Text("Envoyer")
            }
        }
    }
}

@Composable
fun NexusCore(state: NexusState) {
    val label = when (state) {
        NexusState.IDLE -> "IDLE"
        NexusState.LISTENING -> "LISTENING"
        NexusState.THINKING -> "THINKING"
        NexusState.SPEAKING -> "SPEAKING"
        NexusState.EXECUTING -> "EXECUTING"
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(NexusPurpleDim, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(NexusPurple, CircleShape)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = NexusPurple,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun ChatBubble(msg: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .background(
                    if (msg.fromUser) NexusPurple else NexusSurface,
                    RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .widthIn(max = 280.dp)
        ) {
            Text(
                text = msg.text,
                color = if (msg.fromUser) Color.White else NexusText
            )
        }
    }
}
