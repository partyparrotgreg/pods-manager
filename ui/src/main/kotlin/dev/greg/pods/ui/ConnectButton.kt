package dev.greg.pods.ui

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.greg.pods.proto.model.AudioLink

/** Offers to pull the pods' audio to this phone. Renders nothing while connected or unknown. */
@Composable
fun ConnectButton(link: AudioLink, onConnect: () -> Unit, modifier: Modifier = Modifier) {
    when (link) {
        AudioLink.DISCONNECTED -> Button(onClick = onConnect, modifier = modifier) { Text("Connect to this phone") }
        AudioLink.CONNECTING -> Button(onClick = {}, enabled = false, modifier = modifier) { Text("Connecting…") }
        AudioLink.CONNECTED, AudioLink.UNKNOWN -> Unit
    }
}
