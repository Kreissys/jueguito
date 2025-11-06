package com.example.blindforgecompanion.network

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.*
import org.json.JSONObject
import timber.log.Timber
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class UdpServer(
    private val context: Context,
    private val port: Int = 9025, // Puerto donde Android escucha
    private val onMessage: (JSONObject) -> Unit
) {
    private var socket: DatagramSocket? = null
    private var job: Job? = null

    fun start() {
        job = CoroutineScope(Dispatchers.IO).launch {
            try {
                socket = DatagramSocket(port)
                val buffer = ByteArray(2048)
                Timber.i("UDP server iniciado en el puerto $port")

                while (isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket!!.receive(packet) // Escuchando mensajes de Unity
                    val text = String(packet.data, 0, packet.length)
                    Timber.i("Mensaje UDP recibido: $text")
                    try {
                        val json = JSONObject(text)
                        // Enviamos el JSON al hilo principal (UI) de forma segura
                        withContext(Dispatchers.Main) {
                            onMessage(json)
                        }
                    } catch (e: Exception) {
                        Timber.e("Error al parsear JSON: $text")
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Error en el servidor UDP: ${e.message}")
            }
        }
    }

    fun stop() {
        job?.cancel()
        socket?.close()
        Timber.i("Servidor UDP detenido")
    }

    // ¡¡CAMBIA ESTA IP POR LA DE TU PC (HOTSPOT)!!
    fun sendToUnity(json: JSONObject, unityIp: String = "10.234.22.174", unityPort: Int = 9100) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val data = json.toString().toByteArray()
                // Usa la IP del Hotspot de tu PC para encontrar a Unity
                val packet = DatagramPacket(data, data.size, InetAddress.getByName(unityIp), unityPort)
                DatagramSocket().use { sock ->
                    sock.send(packet)
                }
                Timber.i("✅ Mensaje enviado a Unity (IP Real): $json")
            } catch (e: Exception) {
                Timber.e(e, "Error al enviar mensaje UDP a Unity")
            }
        }
    }

    companion object {
        fun vibrate(context: Context, duration: Int = 300) {
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26)
                v.vibrate(VibrationEffect.createOneShot(duration.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") v.vibrate(duration.toLong())
        }
    }
}