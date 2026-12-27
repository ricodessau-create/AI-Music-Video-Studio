package com.example.aivideostudio.ui.server

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.aivideostudio.comfyui.ComfyUiAddress
import com.example.aivideostudio.comfyui.ComfyUiClient
import com.example.aivideostudio.comfyui.ComfyUiConnectionConfig
import com.example.aivideostudio.comfyui.ComfyUiSettings
import com.example.aivideostudio.ui.components.Hint
import kotlinx.coroutines.launch

/** Adresse und Zugang, gespeichert beim Tippen; ein Link mit ?token= füllt beides aus. */
@Composable
fun ServerFields(context: Context, onAddress: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(ComfyUiSettings.load(context)) }
    var secret by remember { mutableStateOf(ComfyUiSettings.loadSecret(context, address)) }
    var status by remember { mutableStateOf<String?>(null) }

    OutlinedTextField(
        value = address,
        onValueChange = {
            val token = ComfyUiAddress.tokenFromLink(it)
            address = if (token.isEmpty()) it else ComfyUiAddress.normalize(it)
            status = null
            ComfyUiSettings.save(context, address)
            if (token.isEmpty()) {
                secret = ComfyUiSettings.loadSecret(context, address)
            } else {
                secret = token
                ComfyUiSettings.saveSecret(context, address, token)
            }
            onAddress(address)
        },
        label = { Text("Server-Adresse") },
        placeholder = { Text("http://IP:Port") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = secret,
        onValueChange = {
            secret = it
            status = null
            ComfyUiSettings.saveSecret(context, address, it)
        },
        label = { Text("Token oder benutzer:passwort") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedButton(
        onClick = {
            status = "Verbindung wird geprüft ..."
            scope.launch {
                val client = ComfyUiClient(ComfyUiConnectionConfig(address, secret = secret))
                status = client.connectionError() ?: "Verbindung steht."
            }
        },
        enabled = address.isNotBlank(),
        modifier = Modifier.fillMaxWidth()
    ) { Text("Verbindung testen") }
    status?.let { Hint(it) }
}
