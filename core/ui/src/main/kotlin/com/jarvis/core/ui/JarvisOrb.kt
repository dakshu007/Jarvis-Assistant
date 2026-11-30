package com.jarvis.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.core.model.VoiceEngineStage
import kotlin.math.PI
import kotlin.math.sin

/**
 * Reactive JARVIS Core Orb rendered natively with Compose Canvas.
 * Respects system/app reduced-motion preferences and TalkBack accessibility semantics.
 */
@Composable
fun JarvisOrb(
    stage: VoiceEngineStage,
    audioLevel: Float,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    onClick: (() -> Unit)? = null
) {
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current

    val primaryTint by animateColorAsState(
        targetValue = when (stage) {
            VoiceEngineStage.IDLE, VoiceEngineStage.WAKE_STANDBY -> JarvisPalette.ElectricCyan
            VoiceEngineStage.LISTENING, VoiceEngineStage.TRANSCRIBING -> Color(0xFF00F5D4)
            VoiceEngineStage.THINKING, VoiceEngineStage.EXECUTING_TOOLS -> JarvisPalette.ArcBlue
            VoiceEngineStage.SPEAKING -> JarvisPalette.SoftIce
            VoiceEngineStage.AWAITING_CONFIRMATION -> JarvisPalette.WarningAmber
            VoiceEngineStage.ERROR -> JarvisPalette.DangerRed
        },
        animationSpec = tween(350),
        label = "orbTint"
    )

    val levelSmooth by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(90),
        label = "audioLevel"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulse by if (reducedMotion) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    } else {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (stage == VoiceEngineStage.THINKING) 1400 else 2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse"
        )
    }

    val rotation by if (reducedMotion) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    } else {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (stage == VoiceEngineStage.THINKING) 3200 else 9000, easing = LinearEasing)
            ),
            label = "orbit"
        )
    }

    val stageLabel = when (stage) {
        VoiceEngineStage.IDLE -> "Idle. Tap to talk to JARVIS."
        VoiceEngineStage.WAKE_STANDBY -> "Wake word standby active. Tap to speak."
        VoiceEngineStage.LISTENING -> "Listening to your voice."
        VoiceEngineStage.TRANSCRIBING -> "Transcribing speech."
        VoiceEngineStage.THINKING -> "Thinking."
        VoiceEngineStage.EXECUTING_TOOLS -> "Executing authorized device action."
        VoiceEngineStage.SPEAKING -> "JARVIS is speaking. Tap to interrupt."
        VoiceEngineStage.AWAITING_CONFIRMATION -> "Awaiting your security confirmation."
        VoiceEngineStage.ERROR -> "Error state. Tap to retry."
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .semantics {
                contentDescription = "JARVIS Core Orb"
                stateDescription = stageLabel
                if (onClick != null) role = Role.Button
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClick()
                    }
                } else Modifier
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = this.size.minDimension / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val reactScale = 1f + levelSmooth * 0.14f + pulse * 0.04f

            // Ambient outer aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryTint.copy(alpha = 0.28f + levelSmooth * 0.15f),
                        primaryTint.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )

            // Precision outer arc ring
            val ringRadius = radius * 0.72f * reactScale.coerceAtMost(1.12f)
            drawArc(
                color = primaryTint.copy(alpha = 0.75f),
                startAngle = rotation,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                size = Size(ringRadius * 2f, ringRadius * 2f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = primaryTint.copy(alpha = 0.35f),
                startAngle = rotation + 180f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                size = Size(ringRadius * 2f, ringRadius * 2f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )

            // Inner core circle
            val innerRadius = radius * 0.54f * (1f + levelSmooth * 0.10f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryTint.copy(alpha = 0.9f),
                        JarvisPalette.ArcBlue.copy(alpha = 0.65f),
                        JarvisPalette.MidnightNavy
                    ),
                    center = center,
                    radius = innerRadius
                ),
                radius = innerRadius,
                center = center
            )
        }

        Icon(
            imageVector = when (stage) {
                VoiceEngineStage.SPEAKING -> JarvisIcons.VolumeOn
                VoiceEngineStage.ERROR -> JarvisIcons.Alert
                VoiceEngineStage.AWAITING_CONFIRMATION -> JarvisIcons.Lock
                else -> JarvisIcons.Mic
            },
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.22f)
        )
    }
}

/**
 * Live audio waveform bars driven by microphone RMS or TTS energy.
 */
@Composable
fun LiveWaveform(
    level: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 18,
    accent: Color = JarvisPalette.ElectricCyan
) {
    val reducedMotion = LocalReducedMotion.current
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by if (reducedMotion || !isActive) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    } else {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
            label = "wavePhase"
        )
    }

    Row(
        modifier = modifier.height(36.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until barCount) {
            val normalizedPos = i.toFloat() / barCount
            val waveFactor = if (isActive) {
                val sine = (sin(phase + normalizedPos * 6.5f) + 1f) / 2f
                (0.18f + level.coerceIn(0.05f, 1f) * (0.45f + 0.55f * sine)).coerceIn(0.14f, 1f)
            } else {
                0.14f
            }
            val barColor = if (isActive) accent.copy(alpha = 0.55f + 0.45f * waveFactor) else accent.copy(alpha = 0.25f)
            Canvas(
                modifier = Modifier
                    .width(4.dp)
                    .height(34.dp)
            ) {
                val h = size.height * waveFactor
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(0f, (size.height - h) / 2f),
                    size = Size(size.width, h),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }
        }
    }
}
