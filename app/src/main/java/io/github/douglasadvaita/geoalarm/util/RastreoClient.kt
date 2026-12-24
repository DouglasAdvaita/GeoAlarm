package io.github.douglasadvaita.geoalarm.util

import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

// Cliente minimo del servidor de rastreo (sin librerias nuevas).
// BASE_URL se actualiza cuando el link publico cambie (Render o tunel nuevo).
object RastreoClient {
    const val BASE_URL = "https://geoalarmuy.onrender.com"
    const val DEVICE_TOKEN = "Rqs36jCLAN8rVHXbZLl7Q_UijpaDYHZX"

    data class Estado(val ping: Boolean, val sonar: Boolean)

    fun estado(): Estado {
        return try {
            val conn = (URL("$BASE_URL/api/estado").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("X-Device-Token", DEVICE_TOKEN)
            }
            val ok = conn.responseCode == 200
            val texto = if (ok) conn.inputStream.bufferedReader().use { it.readText() } else ""
            conn.disconnect()
            if (ok && texto.isNotBlank()) {
                val j = JSONObject(texto)
                Estado(j.optBoolean("ping", false), j.optBoolean("sonar", false))
            } else Estado(false, false)
        } catch (_: Exception) {
            Estado(false, false)
        }
    }

    // true = hay busqueda pedida desde la web (resto: false, tambien ante error)
    fun hayPedido(): Boolean {
        return try {
            val conn = (URL("$BASE_URL/api/estado").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("X-Device-Token", DEVICE_TOKEN)
            }
            val ok = conn.responseCode == 200
            val texto = if (ok) conn.inputStream.bufferedReader().use { it.readText() } else ""
            conn.disconnect()
            ok && texto.isNotBlank() && JSONObject(texto).optBoolean("ping", false)
        } catch (_: Exception) {
            false
        }
    }

    fun mandarPunto(lat: Double, lng: Double, precisionM: Float, velocidad: Float, bateria: Int): Boolean {
        return try {
            val cuerpo = JSONObject().apply {
                put("lat", lat)
                put("lng", lng)
                put("precision_m", precisionM.toDouble())
                put("velocidad", velocidad.toDouble())
                put("bateria", bateria)
            }.toString()
            val conn = (URL("$BASE_URL/api/punto").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Device-Token", DEVICE_TOKEN)
            }
            OutputStreamWriter(conn.outputStream).use { it.write(cuerpo) }
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }

    fun guardarCredenciales(user: String, password: String): Boolean {
        return try {
            val cuerpo = JSONObject().apply {
                put("user", user)
                put("password", password)
            }.toString()
            val conn = (URL("$BASE_URL/api/credenciales").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Device-Token", DEVICE_TOKEN)
            }
            OutputStreamWriter(conn.outputStream).use { it.write(cuerpo) }
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }

    fun usuarioActual(): String {
        return try {
            val conn = (URL("$BASE_URL/api/credenciales").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("X-Device-Token", DEVICE_TOKEN)
            }
            val ok = conn.responseCode == 200
            val texto = if (ok) conn.inputStream.bufferedReader().use { it.readText() } else ""
            conn.disconnect()
            if (ok && texto.isNotBlank()) JSONObject(texto).optString("user", "") else ""
        } catch (_: Exception) {
            ""
        }
    }
}
