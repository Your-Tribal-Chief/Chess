package com.tribalchief.offlinearena.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

fun powerColor(p: Float): Color = if (p < 0.5f) lerp(Color(0xFF2FE0A0), Color(0xFFFFC93C), p * 2) else lerp(Color(0xFFFFC93C), Color(0xFFFF4B45), p * 2 - 1)

/** Pull to charge, let go to shoot. Sliding back to the start cancels the shot. */
@Composable
fun PowerBar(enabled: Boolean, power: Float, onChange: (Float) -> Unit, onRelease: (Float) -> Unit, modifier: Modifier = Modifier, hint: String = "Pull right, let go to shoot") {
    val on by rememberUpdatedState(enabled)
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onRelease)
    val alpha by animateFloatAsState(if (enabled) 1f else 0.4f)
    Box(modifier.height(56.dp).graphicsLayer { this.alpha = alpha }.semantics { contentDescription = "Shot power" }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (!on) return@awaitEachGesture
            down.consume()
            var value = 0f
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!on) break
                value = ((c.position.x - down.position.x) / (size.width * 0.72f)).coerceIn(0f, 1f)
                c.consume()
                if (!c.pressed) { change(0f); if (value > 0.04f) release(value); return@awaitEachGesture }
                change(value)
            }
            change(0f)
        }
    }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = CornerRadius(size.height * 0.32f)
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF070B0D), Color(0xFF1B272C))), cornerRadius = r)
            val pad = 6.dp.toPx(); val n = 26; val gap = 3.dp.toPx(); val w = (size.width - pad * 2 - gap * (n - 1)) / n
            for (i in 0 until n) {
                val k = (i + 1f) / n; val lit = power > 0f && power >= k - 1f / n
                val h = (size.height - pad * 2) * (0.38f + 0.62f * k)
                drawRoundRect(if (lit) powerColor(k) else Color.White.copy(alpha = 0.07f), Offset(pad + i * (w + gap), size.height - pad - h), Size(w, h), CornerRadius(w * 0.4f))
            }
        }
        if (power <= 0f) Text(hint, style = MaterialTheme.typography.titleSmall, color = Arena.Text)
        else Text("${(power * 100).toInt()}%", style = MaterialTheme.typography.headlineSmall, color = Color.White)
    }
}
