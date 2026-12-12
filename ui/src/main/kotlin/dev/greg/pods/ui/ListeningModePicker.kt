package dev.greg.pods.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.greg.pods.proto.model.ListeningMode

/** Short labels so four fit on a phone; the order runs from most to least outside sound. */
private val MODES = listOf(
    ListeningMode.OFF to "Off",
    ListeningMode.TRANSPARENCY to "Transp.",
    ListeningMode.ADAPTIVE to "Adaptive",
    ListeningMode.NOISE_CANCELLATION to "ANC",
)

/** One connected row of four toggle buttons. [selected] is null until the pods report their mode. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ListeningModePicker(
    selected: ListeningMode?,
    enabled: Boolean,
    onSelect: (ListeningMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        MODES.forEachIndexed { index, (mode, label) ->
            ToggleButton(
                checked = selected == mode,
                onCheckedChange = { if (it) onSelect(mode) },
                enabled = enabled,
                modifier = Modifier.weight(1f).semantics {
                    role = Role.RadioButton
                },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    MODES.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 14.dp),
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
