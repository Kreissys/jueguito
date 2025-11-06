package com.example.blindforgecompanion.game

import com.example.blindforgecompanion.network.UdpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import kotlin.random.Random

// --- LÓGICA DEL JUEGO (AHORA VIVE AQUÍ) ---

// 1. Data classes para la lógica
data class Vector2Int(val x: Int, val y: Int)
data class CellOption(val description: String, val actionCommand: String)
data class CellEvent(val description: String, val options: List<CellOption> = emptyList(), val objectType: String = "")

// 2. Estado del Juego
private var currentCell = Vector2Int(6, 6) // El jugador empieza en (6,6)
private const val BOARD_WIDTH = 12
private const val BOARD_HEIGHT = 12

// 3. El Mapa de Eventos (El cerebro)
private val cellEvents = mapOf(
    Vector2Int(6, 8) to CellEvent(
        "Estás frente a una puerta de madera.",
        listOf(
            CellOption("Abrir la puerta", "OPEN_DOOR"),
            CellOption("Investigar la puerta", "INVESTIGATE_DOOR")
        ),
        "door" // Tipo de objeto a generar en Unity
    ),
    Vector2Int(8, 6) to CellEvent(
        "¡Peligro! Un eco hostil se acerca.",
        listOf(
            CellOption("Atacar al enemigo", "ATTACK_ENEMY"),
            CellOption("Huir", "FLEE")
        ),
        "enemy" // Tipo de objeto a generar en Unity
    ),
    Vector2Int(4, 4) to CellEvent(
        "Detectas un cofre cerrado.",
        listOf(
            CellOption("Forzar la cerradura", "FORCE_LOCK"),
            CellOption("Buscar una llave", "SEARCH_KEY")
        ),
        "chest" // Tipo de objeto a generar en Unity
    )
)
// -------------------------------------------------

class GameManager {

    private var udpServer: UdpServer? = null
    private var onNarration: (String) -> Unit = {} // Lambda para actualizar la UI

    // MainActivity nos pasa el servidor UDP y la función de narrar
    fun initialize(server: UdpServer, onNarrate: (String) -> Unit) {
        this.udpServer = server
        this.onNarration = onNarrate
        Timber.i("GameManager inicializado.")
    }

    // MainActivity llama a esta función cuando recibe un comando de Unity
    fun processCommand(json: JSONObject) {
        when (json.optString("cmd")) {
            "roll_dice" -> handleRollDice()
            "choose_option" -> handleChooseOption(json.optInt("option"))
            "test" -> handleTest(json)
            "ack" -> Timber.i("📩 ACK recibido de Unity: $json")
            "start_game" -> startGame()
            else -> Timber.i("Comando no reconocido: $json")
        }
    }

    private fun startGame() {
        Timber.i("¡Juego iniciado! Moviendo jugador a la celda de inicio.")
        currentCell = Vector2Int(6, 6) // Celda de inicio

        val moveJson = JSONObject().apply {
            put("cmd", "move_player_to")
            put("x", currentCell.x)
            put("z", currentCell.y)
        }
        sendToUnity(moveJson)

        val narrateMsg = "Bienvenido a BlindForge. Estás en el centro del tablero. Presiona (R) para lanzar el dado."
        narrate(narrateMsg)
    }

    // --- MANEJADORES DE LÓGICA DEL JUEGO ---

    private fun handleRollDice() {
        Timber.i("Recibida petición 'roll_dice'")

        val roll = Random.nextInt(1, 21)
        val steps = (roll / 4).coerceIn(1, 5) // El daño es el valor *entero* de roll/4

        val dirs = listOf(Vector2Int(1, 0), Vector2Int(-1, 0), Vector2Int(0, 1), Vector2Int(0, -1))
        val randomDir = dirs.random()

        var newX = currentCell.x + randomDir.x * steps
        var newZ = currentCell.y + randomDir.y * steps

        // ARREGLO 1: Usamos coerceIn para asegurar que no sale del tablero.
        newX = newX.coerceIn(0, BOARD_WIDTH - 1)
        newZ = newZ.coerceIn(0, BOARD_HEIGHT - 1)
        currentCell = Vector2Int(newX, newZ) // Actualiza el estado

        Timber.i("Dado D20=$roll. Moviendo a celda: $currentCell")

        // 5. Enviar orden a Unity para MOVER
        val moveJson = JSONObject().apply {
            put("cmd", "move_player_to")
            put("x", currentCell.x)
            put("z", currentCell.y)
        }
        sendToUnity(moveJson)

        // 6. Revisar evento en la nueva celda
        val event = cellEvents[currentCell]
        var narrationMessage: String // <-- CORREGIDO: Ahora es 'var' para poder usar +=

        if (event != null) {
            narrationMessage = event.description

            // 6b. ENVIAR ORDEN DE SPAWN y HAPTICS (simulación)
            if (event.objectType.isNotEmpty()) {
                val spawnJson = JSONObject().apply {
                    put("cmd", "spawn_object")
                    put("text", event.objectType) // type: door, enemy, chest
                    put("x", currentCell.x)
                    put("z", currentCell.y)
                }
                sendToUnity(spawnJson)

                // Simulación Háptica: Si es enemigo, vibración de peligro
                if (event.objectType == "enemy") {
                    val hapticJson = JSONObject().apply {
                        put("cmd", "haptic_event")
                        put("type", "danger_close") // Unity mostrará un pulso rojo
                    }
                    sendToUnity(hapticJson)
                }
            }

            // 6c. Construir mensaje de opciones
            if (event.options.isNotEmpty()) {
                narrationMessage += " Opciones: " // <-- CORREGIDO: Uso de += en 'var'
                event.options.forEachIndexed { index, option ->
                    narrationMessage += "${index + 1}. ${option.description}, "
                }
            }
        } else {
            narrationMessage = "La celda está vacía. Avanzas."
            // Limpiar objetos y haptics (si no hay evento, limpia la escena)
            sendToUnity(JSONObject().apply { put("cmd", "clear_scene") })
        }

        // 7. Enviar orden para NARRAR (con retraso para dar tiempo al movimiento)
        GlobalScope.launch {
            delay(1500)
            narrate(narrationMessage)
        }
    }

    private fun handleChooseOption(optionNumber: Int) {
        Timber.i("Recibida petición 'choose_option': $optionNumber")

        val event = cellEvents[currentCell]
        var narrationMessage = "Opción inválida."

        if (event != null && optionNumber > 0 && optionNumber <= event.options.size) {
            val chosenOption = event.options[optionNumber - 1]
            Timber.i("Jugador eligió: ${chosenOption.actionCommand}")

            when (chosenOption.actionCommand) {
                "OPEN_DOOR" -> narrationMessage = "Intentas abrir la puerta. Está atascada."
                "INVESTIGATE_DOOR" -> narrationMessage = "La puerta parece vieja y huele a humedad."
                "ATTACK_ENEMY" -> narrationMessage = "¡Atacas al eco! Se dispersa con un chillido."
                "FLEE" -> {
                    narrationMessage = "Huyes de la amenaza. Pierdes el equilibrio y caes en una celda contigua."
                    // Lógica de castigo por huir (mueve 1 celda atrás)
                    var backX = currentCell.x - 1
                    var backY = currentCell.y - 1

                    // ARREGLO 2: Usamos coerceIn en X y Y por separado.
                    backX = backX.coerceIn(0, BOARD_WIDTH - 1)
                    backY = backY.coerceIn(0, BOARD_HEIGHT - 1)

                    currentCell = Vector2Int(backX, backY) // Actualiza la posición

                    val moveJson = JSONObject().apply {
                        put("cmd", "move_player_to")
                        put("x", currentCell.x)
                        put("z", currentCell.y)
                    }
                    sendToUnity(moveJson)
                }
                "FORCE_LOCK" -> narrationMessage = "Fuerzas la cerradura. ¡Éxito! Encuentras una gema."
                "SEARCH_KEY" -> narrationMessage = "Buscas una llave. No encuentras nada."
            }
        }

        narrate(narrationMessage)
    }

    private fun handleTest(json: JSONObject) {
        Timber.i("📩 Ping recibido de Unity: $json")
        narrate("Ping de Unity recibido!")
        val response = JSONObject().apply {
            put("cmd", "ack")
            put("text", "Respuesta de Kotlin al Ping")
        }
        sendToUnity(response)
    }

    // --- Funciones Centrales de Comunicación ---

    // Envía la narración a Unity (para subtítulos) Y actualiza la UI de Android
    private fun narrate(message: String) {
        val narrateJson = JSONObject().apply {
            put("cmd", "narrate")
            put("text", message)
        }
        sendToUnity(narrateJson)

        // Actualiza la UI de Android (asegurándose de que esté en el hilo principal)
        GlobalScope.launch(Dispatchers.Main) {
            onNarration(message)
        }
    }

    // Envía cualquier JSON a Unity
    private fun sendToUnity(json: JSONObject) {
        udpServer?.sendToUnity(json)
    }
}