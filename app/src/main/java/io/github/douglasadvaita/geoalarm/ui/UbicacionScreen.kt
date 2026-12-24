package io.github.douglasadvaita.geoalarm.ui

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.douglasadvaita.geoalarm.util.RastreoClient
import io.github.douglasadvaita.geoalarm.util.RastreoPrefs
import org.json.JSONObject

// Ventana de ubicacion: la primera vez pide usuario y contrasena, quedan
// guardados en el celular y despues entra directo (boton Cambiar para editar).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UbicacionScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var user by remember { mutableStateOf(RastreoPrefs.user(ctx)) }
    var pass by remember { mutableStateOf(RastreoPrefs.password(ctx)) }
    var entrar by remember {
        mutableStateOf(RastreoPrefs.user(ctx).isNotBlank() && RastreoPrefs.password(ctx).isNotBlank())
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
                    "Entrá con tu usuario y contraseña. Quedan guardados en este celular para la próxima vez.",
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
            AndroidView(
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                val u = JSONObject.quote(RastreoPrefs.user(c))
                                val p = JSONObject.quote(RastreoPrefs.password(c))
                                val js = "(function(){var u=document.getElementById('usuario');" +
                                    "var p=document.getElementById('clave');" +
                                    "var b=document.getElementById('btnEntrar');" +
                                    "if(u&&p&&b&&u.offsetParent!==null){u.value=$u;p.value=$p;b.click();}})()"
                                    .replace("$u", u).replace("$p", p)
                                view?.evaluateJavascript(js, null)
                            }
                        }
                        loadUrl(RastreoClient.BASE_URL)
                    }
                },
                modifier = Modifier.fillMaxSize().padding(pad)
            )
        }
    }
}
