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

    fun estado(user: String): Estado {
        return try {
            val conn = (URL("$BASE_URL/api/estado").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("X-Device-Token", DEVICE_TOKEN)
                setRequestProperty("X-User", user)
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

    fun mandarPunto(lat: Double, lng: Double, precisionM: Float, velocidad: Float, bateria: Int, user: String): Boolean {
        return try {
            val cuerpo = JSONObject().apply {
                put("lat", lat)
                put("lng", lng)
                put("precision_m", precisionM.toDouble())
                put("velocidad", velocidad.toDouble())
                put("bateria", bateria)
                put("user", user)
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

    data class PuntoRastreo(
        val lat: Double, val lng: Double, val precisionM: Double,
        val bateria: Int, val atMs: Long
    )

    data class DatosRastreo(
        val puntos: List<PuntoRastreo>, val ultimoContacto: Long,
        val pingHasta: Long, val sonarHasta: Long
    )

    // Entra a la pagina con usuario/contrasena y trae las ubicaciones.
    fun datos(user: String, password: String): DatosRastreo? {
        return try {
            val cuerpoLogin = JSONObject().apply {
                put("user", user)
                put("password", password)
            }.toString()
            val connLogin = (URL("$BASE_URL/api/login").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 20_000
                readTimeout = 20_000
                setRequestProperty("Content-Type", "application/json")
            }
            OutputStreamWriter(connLogin.outputStream).use { it.write(cuerpoLogin) }
            val cookie = if (connLogin.responseCode == 200) {
                connLogin.getHeaderField("Set-Cookie")?.split(";")?.firstOrNull()
            } else null
            connLogin.disconnect()
            if (cookie.isNullOrBlank()) return null
            val conn = (URL("$BASE_URL/api/datos").openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 20_000
                setRequestProperty("Cookie", cookie)
            }
            val ok = conn.responseCode == 200
            val texto = if (ok) conn.inputStream.bufferedReader().use { it.readText() } else ""
            conn.disconnect()
            if (!ok || texto.isBlank()) return null
            val j = JSONObject(texto)
            val arr = j.optJSONArray("puntos") ?: return null
            val pts = mutableListOf<PuntoRastreo>()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                pts.add(
                    PuntoRastreo(
                        lat = p.optDouble("lat", 0.0),
                        lng = p.optDouble("lng", 0.0),
                        precisionM = p.optDouble("precision_m", 0.0),
                        bateria = if (p.has("bateria") && !p.isNull("bateria")) p.optInt("bateria", -1) else -1,
                        atMs = p.optLong("recibido_ms", 0L)
                    )
                )
            }
            DatosRastreo(
                puntos = pts,
                ultimoContacto = j.optLong("ultimo_contacto", 0L),
                pingHasta = j.optLong("ping_hasta", 0L),
                sonarHasta = j.optLong("sonar_hasta", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }
}
