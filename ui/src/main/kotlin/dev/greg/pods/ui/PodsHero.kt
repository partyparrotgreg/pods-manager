package dev.greg.pods.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.LidState
import dev.greg.pods.proto.model.PodsState
import dev.greg.pods.ui.theme.LOW_BATTERY_PERCENT
import dev.greg.pods.ui.theme.PodsAccents

/** Left pod, case and right pod, each inside a battery ring. */
@Composable
fun PodsHero(state: PodsState, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    // A pod in the ear turns blue, so "which one is in" reads at a glance.
    val leftInk = if (state.leftInEar) PodsAccents.inEar else ink
    val rightInk = if (state.rightInEar) PodsAccents.inEar else ink
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        BatteryRing("Left", state.left, state.leftInEar) { Canvas(Modifier.size(40.dp)) { drawPod(leftInk, stemOnLeft = false) } }
        BatteryRing("Case", state.case, inEar = false) {
            Canvas(Modifier.size(40.dp)) { drawCase(ink, lidOpen = state.lid == LidState.OPEN) }
        }
        BatteryRing("Right", state.right, state.rightInEar) { Canvas(Modifier.size(40.dp)) { drawPod(rightInk, stemOnLeft = true) } }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BatteryRing(label: String, battery: Battery, inEar: Boolean, illustration: @Composable () -> Unit) {
    val percent = battery.percent
    val progress by animateFloatAsState(
        targetValue = (percent ?: 0) / 100f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "battery",
    )
    val low = percent != null && percent <= LOW_BATTERY_PERCENT
    val color = when {
        battery.charging -> PodsAccents.charging
        low -> PodsAccents.low
        else -> MaterialTheme.colorScheme.primary
    }
    val description = when {
        percent == null -> "$label battery unknown"
        battery.charging -> "$label $percent percent, charging"
        inEar -> "$label $percent percent, in ear"
        else -> "$label $percent percent"
    }
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
            if (battery.charging) {
                CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxSize(), color = color)
            } else {
                CircularProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxSize(), color = color)
            }
            illustration()
        }
        Text(
            text = percent?.let { "$it%" } ?: "–",
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = if (low && !battery.charging) PodsAccents.low else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = when {
                battery.charging -> "$label · charging"
                low -> "$label · low"
                inEar -> "$label · in ear"
                else -> label
            },
            style = MaterialTheme.typography.labelMedium,
            color = when {
                battery.charging -> PodsAccents.charging
                low -> PodsAccents.low
                inEar -> PodsAccents.inEar
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/** Own drawing: a round head with a stem. */
private fun DrawScope.drawPod(color: Color, stemOnLeft: Boolean) {
    val w = size.width
    val h = size.height
    val headRadius = w * 0.26f
    val headX = if (stemOnLeft) w * 0.56f else w * 0.44f
    drawCircle(color, headRadius, Offset(headX, headRadius + h * 0.04f))
    val stemWidth = w * 0.2f
    val stemX = if (stemOnLeft) headX - headRadius else headX + headRadius - stemWidth
    drawRoundRect(
        color = color,
        topLeft = Offset(stemX, h * 0.2f),
        size = Size(stemWidth, h * 0.76f),
        cornerRadius = CornerRadius(stemWidth / 2),
    )
}

/** Own drawing: a pill-shaped case whose lid lifts when open. */
private fun DrawScope.drawCase(color: Color, lidOpen: Boolean) {
    val w = size.width
    val h = size.height
    val radius = CornerRadius(w * 0.2f)
    val lidHeight = h * 0.24f
    val lidTop = if (lidOpen) 0f else h * 0.14f
    drawRoundRect(color, Offset(w * 0.08f, lidTop), Size(w * 0.84f, lidHeight), radius)
    drawRoundRect(color, Offset(w * 0.08f, h * 0.42f), Size(w * 0.84f, h * 0.5f), radius)
}
