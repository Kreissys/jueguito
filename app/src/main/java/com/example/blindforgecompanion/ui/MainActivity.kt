package com.example.blindforgecompanion.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.blindforgecompanion.game.GameManager
import com.example.blindforgecompanion.network.UdpServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import timber.log.Timber

// --- ESTADO DE LA UI ---
private val _lastMessageState = MutableStateFlow("Esperando datos...")
val lastMessageState = _lastMessageState.asStateFlow()

class MainActivity : ComponentActivity() {

    private lateinit var udpServer: UdpServer
    private val gameManager = GameManager() // Crea el cerebro del juego

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Timber.plant(Timber.DebugTree())

        // 1. Inicia el servidor UDP
        udpServer = UdpServer(this) { json ->
            // 2. Cuando llega un mensaje, pásalo al cerebro (GameManager)
            gameManager.processCommand(json)
        }
        udpServer.start()

        // 3. Pasa el servidor UDP al GameManager y la función para actualizar la UI
        gameManager.initialize(udpServer) { narrationMessage ->
            // Esto es lo que el GameManager llamará para actualizar la pantalla
            _lastMessageState.value = narrationMessage
        }

        // 4. Interfaz Jetpack Compose
        setContent {
            BlindForgeAppUI(udpServer) // Pasa el servidor a la UI (solo para el botón de Test)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        udpServer.stop()
    }
}

// ==========================
// UI (Sin cambios)
// ==========================
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun BlindForgeAppUI(udpServer: UdpServer) {
    val lastMessage by lastMessageState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(text = "BlindForge Companion") })
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = lastMessage, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(20.dp))
            Button(onClick = {
                val test = JSONObject().apply {
                    put("cmd", "test")
                    put("msg", "Ping desde Companion (App)")
                }
                udpServer.sendToUnity(test)
                _lastMessageState.value = "Mensaje de prueba enviado a Unity."
            }) {
                Text("Probar Conexión con Unity")
            }
        }
    }
}