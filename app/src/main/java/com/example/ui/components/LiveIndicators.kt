package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.ViewfinderCyan

@Composable
fun PulsingStatusPill(
    label: String,
    dotColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    pulse: Boolean = true
) {
    val transition = rememberInfiniteTransition(label = "status_pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (pulse) 0.3f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(containerColor)
            .border(1.dp, dotColor.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .alpha(pulseAlpha)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = dotColor,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun NoRecordBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(SignalEmerald.copy(alpha = 0.14f))
            .border(1.dp, SignalEmerald.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.VideocamOff,
            contentDescription = null,
            tint = SignalEmerald,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = SignalEmerald,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun LiveVoiceMeter(
    audioLevel: Float,
    muted: Boolean,
    modifier: Modifier = Modifier
) {
    val weights = listOf(0.45f, 0.78f, 1.0f, 0.85f, 0.55f)
    val clamped = if (muted) 0f else audioLevel.coerceIn(0f, 1f)
    val activeColor = if (muted) LiveCrimson else ViewfinderCyan

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        weights.forEach { w ->
            val heightDp = (5f + (clamped * 19f * w)).dp
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(heightDp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (clamped > 0.03f) activeColor else activeColor.copy(alpha = 0.35f))
            )
        }
    }
}
