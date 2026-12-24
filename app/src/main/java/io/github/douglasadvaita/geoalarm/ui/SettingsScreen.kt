package io.github.douglasadvaita.geoalarm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.douglasadvaita.geoalarm.service.WatchService
import io.github.douglasadvaita.geoalarm.util.RastreoClient
import io.github.douglasadvaita.geoalarm.util.RastreoPrefs
import java.io.File
import io.github.douglasadvaita.geoalarm.util.ReleaseInfo
import io.github.douglasadvaita.geoalarm.util.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onViewer: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var latest by remember { mutableStateOf<ReleaseInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(-1) }
    var apkListo by remember { mutableStateOf<File?>(null) }
    var comentario by remember { mutableStateOf("") }
    var rastreoOn by remember { mutableStateOf(RastreoPrefs.enabled(ctx)) }
    var rastreoUser by remember { mutableStateOf(RastreoPrefs.ownUser(ctx)) }
    var rastreoPass by remember { mutableStateOf(RastreoPrefs.ownPass(ctx)) }
    var rastreoMsg by remember { mutableStateOf("") }
    var creando by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        scope.launch {
            val u = withContext(Dispatchers.IO) { RastreoClient.usuarioActual() }
            if (u.isNotBlank() && rastreoUser.isBlank()) {
                rastreoUser = u
                RastreoPrefs.setOwnUser(ctx, u)
            }
        }
    }
    val curCode = remember { UpdateChecker.currentCode(ctx) }
    val curName = remember { UpdateChecker.currentName(ctx) }

    Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text("Ajustes") },
                navigationIcon = { TextButton(onClick = onBack) { Text("←", style = MaterialTheme.typography.headlineMedium) } }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad).padding(16.dp)) {
            Text("Versión instalada: $curName", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            // La sección "Buscar este celular" está al final de Ajustes.
            Button(
                enabled = !busy,
                onClick = {
                    busy = true; progress = -1
                    scope.launch {
                        try {
                            val previo = apkListo
                            if (previo != null && previo.exists()) {
                                status = "Abriendo instalador de Android…"
                                val abierto = UpdateChecker.installApk(ctx, previo)
                                status = if (abierto)
                                    "Instalador abierto: tocá «Instalar» para terminar."
                                else
                                    "No se abrió el instalador. Permití «Instalar apps desconocidas» para GeoAlarm y tocá de nuevo el botón."
                                return@launch
                            }
                            status = "Consultando GitHub…"; latest = null
                            val r = UpdateChecker.checkLatest()
                            latest = r
                            if (r.versionCode <= curCode) {
                                status = "Ya estás al día (${r.tag})."
                                return@launch
                            }
                            status = "Hay actualización ${r.tag}. Descargando…"
                            progress = 0
                            val apk = UpdateChecker.downloadApk(ctx, r.apkUrl) { progress = it }
                            apkListo = apk
                            status = "Descargado. Abriendo instalador de Android…"
                            val abierto = UpdateChecker.installApk(ctx, apk)
                            status = if (abierto)
                                "Instalador abierto: tocá «Instalar» para terminar."
                            else
                                "No se abrió el instalador. Permití «Instalar apps desconocidas» para GeoAlarm y tocá de nuevo el botón."
                        } catch (e: Exception) {
                            status = "Error: ${e.message}"
                        } finally { busy = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (apkListo != null) "Instalar actualización" else "Buscar actualización") }
            Spacer(Modifier.height(8.dp))
            if (status.isNotEmpty()) Text(status)
            latest?.let { r ->
                if (r.versionCode > curCode && r.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(r.notes.take(500), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (progress >= 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = progress / 100f, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(16.dp))

            // ---- Comentarios por correo ----
            HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
            Text("Comentarios", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = comentario, onValueChange = { comentario = it },
                label = { Text("Tu comentario") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val asunto = "Comentario GeoAlarm"
                    val cuerpo = comentario
                    val uri = Uri.parse(
                        "mailto:carterapersonalizada.uy@gmail.com" +
                            "?subject=" + Uri.encode(asunto) +
                            "&body=" + Uri.encode(cuerpo)
                    )
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_SENDTO, uri))
                    } catch (e: Exception) {
                        val alt = Intent(Intent.ACTION_SEND).apply {
                            type = "message/rfc822"
                            putExtra(Intent.EXTRA_EMAIL, arrayOf("carterapersonalizada.uy@gmail.com"))
                            putExtra(Intent.EXTRA_SUBJECT, asunto)
                            putExtra(Intent.EXTRA_TEXT, cuerpo)
                        }
                        try { ctx.startActivity(Intent.createChooser(alt, "Enviar comentario")) }
                        catch (e2: Exception) {
                            Toast.makeText(ctx, "No hay app de correo instalada.", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                enabled = comentario.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Enviar comentario") }

            Spacer(Modifier.height(16.dp))

            // ---- Compartir la app (APK) ----
            HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
            Text("Compartir", style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = {
                    try {
                        val src = File(ctx.applicationInfo.sourceDir)
                        val dst = File(ctx.cacheDir, "geoalarm-compartir.apk")
                        src.copyTo(dst, overwrite = true)
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            ctx, "${ctx.packageName}.fileprovider", dst,
                        )
                        val i = Intent(Intent.ACTION_SEND).apply {
                            type = "application/vnd.android.package-archive"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        ctx.startActivity(Intent.createChooser(i, "Compartir GeoAlarm (APK)"))
                    } catch (e: Exception) {
                        val i = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Probá GeoAlarm (alarmas por geolocalización).")
                        }
                        ctx.startActivity(Intent.createChooser(i, "Compartir GeoAlarm"))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Compartir la app (APK)") }

            Spacer(Modifier.height(16.dp))

            // ---- Buscar este celular (rastreo a pedido) ----
            HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(
                    "Buscar este celular",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = rastreoOn,
                    onCheckedChange = { v ->
                        rastreoOn = v
                        RastreoPrefs.setEnabled(ctx, v)
                        if (v) {
                            try {
                                ContextCompat.startForegroundService(
                                    ctx,
                                    Intent(ctx, WatchService::class.java)
                                        .apply { action = WatchService.ACTION_START }
                                )
                            } catch (_: Exception) {}
                        }
                    }
                )
            }
            Text(
                "La ubicación aparece en geoalarm.onrender.com",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = rastreoUser,
                onValueChange = { rastreoUser = it; RastreoPrefs.setOwnUser(ctx, it) },
                label = { Text("Usuario (correo)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = rastreoPass,
                onValueChange = { rastreoPass = it; RastreoPrefs.setOwnPass(ctx, it) },
                label = { Text("Contraseña") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                enabled = !creando,
                onClick = {
                    if (rastreoUser.isBlank() || rastreoPass.isBlank()) {
                        rastreoMsg = "Completá el usuario y la contraseña."
                    } else {
                        creando = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                RastreoClient.guardarCredenciales(rastreoUser.trim(), rastreoPass)
                            }
                            creando = false
                            rastreoMsg = if (ok)
                                "Usuario creado: entrá a la página con ese usuario y esa contraseña."
                            else
                                "No se pudo crear: revisá la conexión y probá de nuevo."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Crear") }
            if (rastreoMsg.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(rastreoMsg)
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onViewer,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Ver la página de búsqueda") }
        }
    }
}
