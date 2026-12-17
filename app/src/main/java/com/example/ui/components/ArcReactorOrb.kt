package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ArcCobalt
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanBright
import com.example.ui.theme.ArcElectricBlue
import com.example.ui.theme.HudAlertRed
import com.example.ui.theme.HudAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class ReactorMode {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    ERROR,
}

@Composable
fun ArcReactorOrb(
    mode: ReactorMode,
    rmsLevel: Float,
    contentDescriptionText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "arc_reactor_transition")

    val slowOrbit by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "slow_orbit",
    )

    val fastOrbit by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mode) {
                    ReactorMode.PROCESSING -> 2600
                    ReactorMode.LISTENING -> 4200
                    ReactorMode.SPEAKING -> 4800
                    else -> 9500
                },
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "fast_orbit",
    )

    val calmPulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "calm_pulse",
    )

    val activePulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "active_pulse",
    )

    val rippleWave by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ripple_wave",
    )

    val smoothedRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.7f),
        label = "smoothed_rms",
    )

    val primaryColor by animateColorAsState(
        targetValue = when (mode) {
            ReactorMode.IDLE -> ArcCyan
            ReactorMode.LISTENING -> ArcCyanBright
            ReactorMode.PROCESSING -> ArcElectricBlue
            ReactorMode.SPEAKING -> ArcCyanBright
            ReactorMode.ERROR -> HudAlertRed
        },
        animationSpec = tween(320),
        label = "primary_color",
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (mode) {
            ReactorMode.IDLE -> ArcCobalt
            ReactorMode.LISTENING -> ArcCyan
            ReactorMode.PROCESSING -> HudAmber
            ReactorMode.SPEAKING -> ArcCobalt
            ReactorMode.ERROR -> HudAmber
        },
        animationSpec = tween(320),
        label = "secondary_color",
    )

    val pulseFactor = when (mode) {
        ReactorMode.IDLE -> 0.15f + calmPulse * 0.25f
        ReactorMode.LISTENING -> 0.45f + activePulse * 0.35f + smoothedRms * 0.35f
        ReactorMode.PROCESSING -> 0.50f + activePulse * 0.40f
        ReactorMode.SPEAKING -> 0.40f + activePulse * 0.50f
        ReactorMode.ERROR -> 0.25f + activePulse * 0.30f
    }

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .aspectRatio(1f)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .testTag("arc_reactor_orb")
            .semantics { contentDescription = contentDescriptionText }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = primaryColor),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = minDim * 0.48f

            // Ambient radial halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.28f + pulseFactor * 0.22f),
                        secondaryColor.copy(alpha = 0.12f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = maxRadius * (1.02f + pulseFactor * 0.08f),
                ),
                radius = maxRadius * 1.05f,
                center = center,
            )

            // Expanding sonar ring when listening or speaking
            if (mode == ReactorMode.LISTENING || mode == ReactorMode.SPEAKING) {
                val waveRadius = maxRadius * (0.58f + rippleWave * 0.42f)
                val waveAlpha = (1f - rippleWave) * 0.55f
                drawCircle(
                    color = primaryColor.copy(alpha = waveAlpha),
                    radius = waveRadius,
                    center = center,
                    style = Stroke(width = minDim * 0.008f),
                )
            }

            // Outer telemetry tick ring
            val tickOuterR = maxRadius * 0.92f
            val tickInnerR = maxRadius * 0.87f
            val tickCount = 36
            rotate(degrees = slowOrbit * 0.35f, pivot = center) {
                for (i in 0 until tickCount) {
                    val angleRad = (i * (360f / tickCount)) * (PI / 180.0)
                    val isMajor = i % 3 == 0
                    val startR = if (isMajor) tickInnerR - minDim * 0.012f else tickInnerR
                    val tickAlpha = if (isMajor) 0.72f else 0.30f
                    val start = Offset(
                        x = center.x + (startR * cos(angleRad)).toFloat(),
                        y = center.y + (startR * sin(angleRad)).toFloat(),
                    )
                    val end = Offset(
                        x = center.x + (tickOuterR * cos(angleRad)).toFloat(),
                        y = center.y + (tickOuterR * sin(angleRad)).toFloat(),
                    )
                    drawLine(
                        color = primaryColor.copy(alpha = tickAlpha),
                        start = start,
                        end = end,
                        strokeWidth = if (isMajor) minDim * 0.007f else minDim * 0.004f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Segmented outer housing arcs
            val outerArcR = maxRadius * 0.80f
            val outerTopLeft = Offset(center.x - outerArcR, center.y - outerArcR)
            val outerSize = Size(outerArcR * 2f, outerArcR * 2f)
            rotate(degrees = slowOrbit, pivot = center) {
                val segmentCount = 4
                for (i in 0 until segmentCount) {
                    drawArc(
                        color = primaryColor.copy(alpha = 0.68f),
                        startAngle = i * 90f + 10f,
                        sweepAngle = 62f,
                        useCenter = false,
                        topLeft = outerTopLeft,
                        size = outerSize,
                        style = Stroke(width = minDim * 0.020f, cap = StrokeCap.Butt),
                    )
                }
            }

            // Counter-rotating mid containment coils (10 bright segments)
            val midArcR = maxRadius * 0.64f
            val midTopLeft = Offset(center.x - midArcR, center.y - midArcR)
            val midSize = Size(midArcR * 2f, midArcR * 2f)
            rotate(degrees = fastOrbit, pivot = center) {
                val coilCount = 10
                val step = 360f / coilCount
                for (i in 0 until coilCount) {
                    drawArc(
                        color = secondaryColor.copy(alpha = 0.85f),
                        startAngle = i * step + 4f,
                        sweepAngle = step - 10f,
                        useCenter = false,
                        topLeft = midTopLeft,
                        size = midSize,
                        style = Stroke(width = minDim * 0.028f, cap = StrokeCap.Round),
                    )
                }
            }

            // Speaking / listening dynamic radial equalizer bars
            if (mode == ReactorMode.SPEAKING || mode == ReactorMode.LISTENING) {
                val barCount = 24
                val baseBarR = maxRadius * 0.49f
                for (i in 0 until barCount) {
                    val angle = (i * (360f / barCount)) * (PI / 180.0)
                    val harmonic = 0.5f + 0.5f * sin(angle * 3.0 + rippleWave * 2 * PI).toFloat()
                    val energy = if (mode == ReactorMode.LISTENING) {
                        (0.25f + smoothedRms * 0.75f) * harmonic
                    } else {
                        (0.35f + activePulse * 0.65f) * harmonic
                    }
                    val barLength = maxRadius * (0.04f + energy * 0.11f)
                    val start = Offset(
                        x = center.x + (baseBarR * cos(angle)).toFloat(),
                        y = center.y + (baseBarR * sin(angle)).toFloat(),
                    )
                    val end = Offset(
                        x = center.x + ((baseBarR + barLength) * cos(angle)).toFloat(),
                        y = center.y + ((baseBarR + barLength) * sin(angle)).toFloat(),
                    )
                    drawLine(
                        color = ArcCyanBright.copy(alpha = 0.85f),
                        start = start,
                        end = end,
                        strokeWidth = minDim * 0.008f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Inner geometric energy ring
            val innerRingR = maxRadius * (0.42f + pulseFactor * 0.03f)
            drawCircle(
                color = primaryColor.copy(alpha = 0.90f),
                radius = innerRingR,
                center = center,
                style = Stroke(width = minDim * 0.012f),
            )

            // Glowing plasma core
            val coreR = maxRadius * (0.31f + pulseFactor * 0.05f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.95f),
                        ArcCyanBright.copy(alpha = 0.92f),
                        primaryColor.copy(alpha = 0.75f),
                        secondaryColor.copy(alpha = 0.15f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = coreR * 1.25f,
                ),
                radius = coreR * 1.25f,
                center = center,
            )

            // Crisp inner core ring
            drawCircle(
                color = Color.White.copy(alpha = 0.80f),
                radius = coreR * 0.56f,
                center = center,
                style = Stroke(width = minDim * 0.007f),
            )
        }
    }
}
