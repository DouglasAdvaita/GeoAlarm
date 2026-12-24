package io.github.douglasadvaita.geoalarm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.douglasadvaita.geoalarm.util.RastreoClient
import io.github.douglasadvaita.geoalarm.util.RastreoPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Ventana de ubicacion: la primera vez pide usuario y contrasena, quedan
// guardados en el celular y despues entra directo al mapa (boton Cambiar).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UbicacionScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf(RastreoPrefs.user(ctx)) }
    var pass by remember { mutableStateOf(RastreoPrefs.password(ctx)) }
    var entrar by remember {
        mutableStateOf(RastreoPrefs.user(ctx).isNotBlank() && RastreoPrefs.password(ctx).isNotBlank())
    }
    var datos by remember { mutableStateOf<RastreoClient.DatosRastreo?>(null) }
    var cargando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val cargar: () -> Unit = {
        cargando = true
        scope.launch {
            val d = withContext(Dispatchers.IO) {
                RastreoClient.datos(RastreoPrefs.user(ctx), RastreoPrefs.password(ctx))
            }
            cargando = false
            if (d == null) {
                error = "No se pudo cargar la ubicación. Revisá la conexión y tocá Actualizar."
            } else {
                error = ""
                datos = d
            }
        }
    }
    LaunchedEffect(entrar) { if (entrar) cargar() }

    val ult = datos?.puntos?.lastOrNull()
    val infoTxt = when {
        error.isNotBlank() -> error
        cargando && datos == null -> "Cargando ubicación…"
        ult == null -> "Todavía no hay ubicaciones. El celular las manda cuando pedís buscarlo desde la página."
        else -> {
            val fmt = SimpleDateFormat("dd/MM HH:mm", Locale("es", "UY"))
            buildString {
                append("Última ubicación: ")
                append(fmt.format(Date(ult.atMs)))
                if (ult.bateria >= 0) append(" · batería ${ult.bateria}%")
                if (ult.precisionM > 0) append(" · precisión ${ult.precisionM.toInt()} m")
                append(" · ${datos!!.puntos.size} puntos")
            }
        }
    }

    Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text("Ubicación del celular") },
                navigationIcon = { TextButton(onClick = onBack) { Text("←", style = MaterialTheme.typography.headlineMedium) } },
                actions = {
                    if (entrar) {
                        TextButton(onClick = { entrar = false }) { Text("Cambiar") }
                    }
                }
            )
        }
    ) { pad ->
        if (!entrar) {
            Column(Modifier.fillMaxSize().padding(pad).padding(16.dp)) {
                Text(
                    "Entrá con tu usuario y contraseña. Quedan guardados en este celular para ver la ubicación la próxima vez sin volver a escribirlos.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("Usuario (correo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("Contraseña") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    enabled = user.isNotBlank() && pass.isNotBlank(),
                    onClick = {
                        RastreoPrefs.setCredenciales(ctx, user.trim(), pass)
                        entrar = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Entrar") }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(pad).padding(16.dp)) {
                Text(infoTxt, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    Button(
                        onClick = cargar,
                        enabled = !cargando,
                        modifier = Modifier.weight(1f)
                    ) { Text(if (cargando) "Cargando…" else "Actualizar") }
                }
                Spacer(Modifier.height(8.dp))
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { c ->
                        MapView(c).apply {
                            setTileSource(TileSourceFactory.MAPNIK)
                            setMultiTouchControls(true)
                            setTilesScaledToDpi(true)
                            setUseDataConnection(true)
                            controller.setZoom(14.0)
                            controller.setCenter(GeoPoint(-34.9011, -56.1645))
                            onResume()
                        }
                    },
                    update = { mv ->
                        mv.overlays.clear()
                        val pts = datos?.puntos ?: emptyList()
                        val geo = pts.map { GeoPoint(it.lat, it.lng) }
                        if (geo.size >= 2) {
                            mv.overlays.add(Polyline().apply {
                                setPoints(geo)
                                outlinePaint.color = 0xFF2E7D32.toInt()
                                outlinePaint.strokeWidth = 5f
                            })
                        }
                        geo.lastOrNull()?.let { gp ->
                            mv.overlays.add(Marker(mv).apply {
                                position = gp
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                title = "Celular"
                            })
                        }
                        mv.invalidate()
                        if (geo.isNotEmpty()) {
                            mv.post {
                                try {
                                    if (geo.size == 1) {
                                        mv.controller.setZoom(16.0)
                                        mv.controller.setCenter(geo[0])
                                    } else {
                                        mv.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo), false, 120)
                                    }
                                } catch (_: Exception) {}
                            }
                        }
                    },
                    onRelease = { mv -> try { mv.onPause() } catch (_: Exception) {}; mv.onDetach() }
                )
            }
        }
    }
}
