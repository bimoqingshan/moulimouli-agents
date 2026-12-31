package org.astravia.android.ui.design

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.astravia.android.resources.Res
import org.astravia.android.resources.app_name
import org.jetbrains.compose.resources.stringResource

/** Semantic badge colors matching the clean grouped settings aesthetic. */
object MouliBadgeColors {
    val Slate = Color(0xFF6B7280)
    val Blue = Color(0xFF2563EB)
    val Sky = Color(0xFF0EA5E9)
    val Violet = Color(0xFF7C3AED)
    val Teal = Color(0xFF0D9488)
    val Orange = Color(0xFFEA580C)
    val Green = Color(0xFF16A34A)
    val UserAvatarBg = Color(0xFF9CD95B)
    val UserAvatarInk = Color(0xFF2B4B10)
}

/**
 * Ensures Compose lazy lists never throw `IllegalArgumentException: Key was already used`
 * when a backend payload contains duplicate or empty identifiers. First non-blank occurrences
 * keep their original key for smooth item animations.
 */
internal fun <T> List<T>.withUniqueKeys(keyOf: (T) -> String): List<Pair<String, T>> {
    val seen = mutableMapOf<String, Int>()
    return map { item ->
        val raw = keyOf(item).ifBlank { "item" }
        val count = seen[raw] ?: 0
        seen[raw] = count + 1
        val unique = if (count == 0) raw else "$raw#$count"
        unique to item
    }
}

/** Phases matching `home-dynamic-logo.tsx` in moulimouli-canvas. */
enum class MouliLogoPhase {
    Wordmark,
    Play,
    Idle,
    LookUp,
    Working,
    Waiting,
    Done,
}

/** Pure animation snapshot for one frame of the MouliMouli mascot logo. */
data class MouliLogoFrame(
    val phase: MouliLogoPhase,
    val headY: Float,
    val headRotDeg: Float,
    val headScaleX: Float,
    val headScaleY: Float,
    val eyeTx: Float,
    val eyeTy: Float,
    val eyeScaleX: Float,
    val eyeScaleY: Float,
    val eyeRotDeg: Float,
    val pillOpacity: Float,
    val playOpacity: Float,
    val playScale: Float,
    val smileOpacity: Float,
    val smileScale: Float,
    val orbitWorkingOpacity: Float,
    val orbitDoneOpacity: Float,
    val dashOffset1: Float,
    val dashOffset2: Float,
)

/**
 * Pure 14.8-second 7-phase state machine ported from
 * `moulimouli-canvas/web/src/components/home/home-dynamic-logo.tsx`.
 */
object MouliLogoMotion {
    const val CYCLE_DURATION_MS = 14_800.0
    const val REPLAY_OFFSET_MS = 2_850.0

    fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        if (edge1 <= edge0) return if (x >= edge1) 1.0 else 0.0
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    fun phaseAt(cycleMs: Double): Pair<MouliLogoPhase, Double> {
        val wrapped = ((cycleMs % CYCLE_DURATION_MS) + CYCLE_DURATION_MS) % CYCLE_DURATION_MS
        return when {
            wrapped < 2_800.0 -> MouliLogoPhase.Wordmark to (wrapped / 2_800.0)
            wrapped < 5_300.0 -> MouliLogoPhase.Play to ((wrapped - 2_800.0) / 2_500.0)
            wrapped < 7_500.0 -> MouliLogoPhase.Idle to ((wrapped - 5_300.0) / 2_200.0)
            wrapped < 9_100.0 -> MouliLogoPhase.LookUp to ((wrapped - 7_500.0) / 1_600.0)
            wrapped < 11_700.0 -> MouliLogoPhase.Working to ((wrapped - 9_100.0) / 2_600.0)
            wrapped < 13_000.0 -> MouliLogoPhase.Waiting to ((wrapped - 11_700.0) / 1_300.0)
            else -> MouliLogoPhase.Done to ((wrapped - 13_000.0) / 1_800.0)
        }
    }

    fun staticFrame(): MouliLogoFrame =
        MouliLogoFrame(
            phase = MouliLogoPhase.Wordmark,
            headY = 0f,
            headRotDeg = 0f,
            headScaleX = 1f,
            headScaleY = 1f,
            eyeTx = 0f,
            eyeTy = 0f,
            eyeScaleX = 1f,
            eyeScaleY = 1f,
            eyeRotDeg = 0f,
            pillOpacity = 1f,
            playOpacity = 0f,
            playScale = 0.55f,
            smileOpacity = 0f,
            smileScale = 0.82f,
            orbitWorkingOpacity = 0f,
            orbitDoneOpacity = 0f,
            dashOffset1 = 0f,
            dashOffset2 = 0f,
        )

    fun frame(elapsedMs: Double, nowMs: Double, clickPulse: Float = 0f): MouliLogoFrame {
        val cycleMs = ((elapsedMs % CYCLE_DURATION_MS) + CYCLE_DURATION_MS) % CYCLE_DURATION_MS
        val (phase, progress) = phaseAt(cycleMs)

        val breath = sin(nowMs * 0.0022)
        var headY = breath * 0.9
        var headRot = breath * 0.8
        var headScaleX = 1.0 - breath * 0.008
        var headScaleY = 1.0 + breath * 0.01

        if (clickPulse > 0.01f) {
            headY -= clickPulse * 4.5
            headScaleX -= clickPulse * 0.04
            headScaleY += clickPulse * 0.055
        }

        var eyeTx = 0.0
        var eyeTy = 0.0
        var eyeScaleX = 1.0
        var eyeScaleY = 1.0
        var eyeRot = 0.0
        var pillOpacity = 1.0
        var playOpacity = 0.0
        var playScale = 0.55
        var smileOpacity = 0.0
        var smileScale = 0.82
        var orbitWorkingOpacity = 0.0
        var orbitDoneOpacity = 0.0

        val blinkWave = (cycleMs % 3_400.0) / 3_400.0
        var blinkScaleY = 1.0
        if ((phase == MouliLogoPhase.Wordmark || phase == MouliLogoPhase.Idle) && blinkWave > 0.86 && blinkWave < 0.92) {
            val bt = (blinkWave - 0.86) / 0.06
            blinkScaleY = 1.0 - sin(bt * PI) * 0.9
        }

        when (phase) {
            MouliLogoPhase.Wordmark -> {
                eyeScaleY = blinkScaleY
            }
            MouliLogoPhase.Play -> {
                val enter = smoothstep(0.0, 0.22, progress)
                val exit = 1.0 - smoothstep(0.76, 1.0, progress)
                val envelope = enter * exit
                pillOpacity = 1.0 - envelope
                playOpacity = envelope
                playScale = 0.58 + envelope * 0.44 + sin(progress * PI * 2.0) * 0.04 * envelope
                headY -= envelope * 2.2
                headRot += sin(progress * PI) * 3.8
                headScaleX += sin(progress * PI) * 0.02
                headScaleY -= sin(progress * PI) * 0.018
            }
            MouliLogoPhase.Idle -> {
                val settle = smoothstep(0.0, 0.24, progress)
                eyeScaleX = 0.9 + settle * 0.1
                eyeScaleY = (0.86 + settle * 0.14) * blinkScaleY
            }
            MouliLogoPhase.LookUp -> {
                val env = smoothstep(0.0, 0.25, progress) * (1.0 - smoothstep(0.78, 1.0, progress))
                eyeTx = 4.1 * env
                eyeTy = -3.3 * env
                headY -= env * 3.1
                headRot -= env * 4.2
                headScaleX -= env * 0.015
                headScaleY += env * 0.024
            }
            MouliLogoPhase.Working -> {
                val env = smoothstep(0.0, 0.18, progress) * (1.0 - smoothstep(0.84, 1.0, progress))
                val bob = sin(progress * PI * 4.0)
                headY += bob * 2.1 * env - env * 1.4
                headRot += sin(progress * PI * 2.0) * 4.5 * env
                headScaleX += cos(progress * PI * 4.0) * 0.026 * env
                headScaleY -= cos(progress * PI * 4.0) * 0.028 * env
                eyeTx = sin(progress * PI * 3.0) * 3.4 * env
                eyeTy = -1.2 * env
                eyeScaleY = 1.0 - env * 0.3
                eyeRot = -6.5 * env
                orbitWorkingOpacity = env * 0.88
            }
            MouliLogoPhase.Waiting -> {
                val env = smoothstep(0.0, 0.25, progress) * (1.0 - smoothstep(0.78, 1.0, progress))
                eyeScaleX = 1.0 + env * 0.24
                eyeScaleY = 1.0 - env * 0.76
                headY += env * 1.3
                headScaleX += env * 0.018
                headScaleY -= env * 0.022
            }
            MouliLogoPhase.Done -> {
                val enter = smoothstep(0.0, 0.22, progress)
                val exit = 1.0 - smoothstep(0.76, 1.0, progress)
                val env = enter * exit
                pillOpacity = 1.0 - env
                smileOpacity = env
                smileScale = 0.76 + env * 0.26
                val hop = sin(min(1.0, progress * 1.5) * PI)
                headY -= hop * 4.6 * env
                headScaleX -= hop * 0.032 * env
                headScaleY += hop * 0.048 * env
                orbitDoneOpacity = env * 0.82
            }
        }

        val dashOffset1 = -((nowMs * 0.065) % 240.0)
        val dashOffset2 = (nowMs * 0.052) % 240.0

        return MouliLogoFrame(
            phase = phase,
            headY = headY.toFloat(),
            headRotDeg = headRot.toFloat(),
            headScaleX = headScaleX.toFloat(),
            headScaleY = headScaleY.toFloat(),
            eyeTx = eyeTx.toFloat(),
            eyeTy = eyeTy.toFloat(),
            eyeScaleX = eyeScaleX.toFloat(),
            eyeScaleY = eyeScaleY.toFloat(),
            eyeRotDeg = eyeRot.toFloat(),
            pillOpacity = pillOpacity.toFloat().coerceIn(0f, 1f),
            playOpacity = playOpacity.toFloat().coerceIn(0f, 1f),
            playScale = playScale.toFloat(),
            smileOpacity = smileOpacity.toFloat().coerceIn(0f, 1f),
            smileScale = smileScale.toFloat(),
            orbitWorkingOpacity = orbitWorkingOpacity.toFloat().coerceIn(0f, 1f),
            orbitDoneOpacity = orbitDoneOpacity.toFloat().coerceIn(0f, 1f),
            dashOffset1 = dashOffset1.toFloat(),
            dashOffset2 = dashOffset2.toFloat(),
        )
    }
}

private object MouliMascotPaths {
    val head: Path by lazy {
        Path().apply {
            moveTo(50.00f, 42.43f)
            cubicTo(45.31f, 36.96f, 38.87f, 33.06f, 29.10f, 32.67f)
            cubicTo(23.44f, 32.37f, 22.95f, 22.51f, 27.73f, 13.72f)
            cubicTo(28.03f, 13.04f, 26.27f, 12.84f, 24.02f, 13.33f)
            cubicTo(11.33f, 16.55f, 5.08f, 25.83f, 5.37f, 33.84f)
            cubicTo(5.47f, 38.13f, 7.23f, 41.46f, 9.67f, 43.80f)
            cubicTo(6.45f, 48.10f, 4.88f, 53.96f, 4.88f, 61.57f)
            cubicTo(4.88f, 67.14f, 4.88f, 72.51f, 4.88f, 77.29f)
            cubicTo(4.88f, 82.76f, 9.18f, 86.96f, 14.55f, 86.96f)
            cubicTo(19.92f, 86.96f, 24.22f, 82.76f, 24.22f, 77.29f)
            cubicTo(24.22f, 72.51f, 24.22f, 67.63f, 24.22f, 63.23f)
            cubicTo(24.22f, 57.28f, 27.73f, 54.44f, 32.62f, 54.44f)
            cubicTo(39.06f, 54.44f, 44.53f, 62.35f, 50.00f, 64.01f)
            cubicTo(55.47f, 62.35f, 60.94f, 54.44f, 67.38f, 54.44f)
            cubicTo(72.27f, 54.44f, 75.78f, 57.28f, 75.78f, 63.23f)
            cubicTo(75.78f, 67.63f, 75.78f, 72.51f, 75.78f, 77.29f)
            cubicTo(75.78f, 82.76f, 80.08f, 86.96f, 85.45f, 86.96f)
            cubicTo(90.82f, 86.96f, 95.12f, 82.76f, 95.12f, 77.29f)
            cubicTo(95.12f, 72.51f, 95.12f, 67.14f, 95.12f, 61.57f)
            cubicTo(95.12f, 53.96f, 93.55f, 48.10f, 90.33f, 43.80f)
            cubicTo(92.77f, 41.46f, 94.53f, 38.13f, 94.63f, 33.84f)
            cubicTo(94.92f, 25.83f, 88.67f, 16.55f, 75.98f, 13.33f)
            cubicTo(73.73f, 12.84f, 71.97f, 13.04f, 72.27f, 13.72f)
            cubicTo(77.05f, 22.51f, 76.56f, 32.37f, 70.90f, 32.67f)
            cubicTo(61.13f, 33.06f, 54.69f, 36.96f, 50.00f, 42.43f)
            close()
        }
    }

    val playTriangle: Path by lazy {
        Path().apply {
            moveTo(44.8f, 73.1f)
            lineTo(57.9f, 79.9f)
            lineTo(44.8f, 86.7f)
            close()
        }
    }

    val leftSmile: Path by lazy {
        Path().apply {
            moveTo(37.6f, 82.8f)
            quadraticTo(42.2f, 74.6f, 46.8f, 82.8f)
        }
    }

    val rightSmile: Path by lazy {
        Path().apply {
            moveTo(53.2f, 82.8f)
            quadraticTo(57.8f, 74.6f, 62.4f, 82.8f)
        }
    }

    val orbit1Back: Path by lazy {
        Path().apply {
            arcTo(Rect(-60f, -19f, 60f, 19f), startAngleDegrees = 180f, sweepAngleDegrees = 180f, forceMoveTo = true)
        }
    }

    val orbit1Front: Path by lazy {
        Path().apply {
            arcTo(Rect(-60f, -19f, 60f, 19f), startAngleDegrees = 0f, sweepAngleDegrees = 180f, forceMoveTo = true)
        }
    }

    val orbit2Back: Path by lazy {
        Path().apply {
            arcTo(Rect(-57f, -17f, 57f, 17f), startAngleDegrees = 180f, sweepAngleDegrees = 180f, forceMoveTo = true)
        }
    }

    val orbit2Front: Path by lazy {
        Path().apply {
            arcTo(Rect(-57f, -17f, 57f, 17f), startAngleDegrees = 0f, sweepAngleDegrees = 180f, forceMoveTo = true)
        }
    }

    val orbit1Brush =
        Brush.linearGradient(
            colors = listOf(Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFFF472B6)),
            start = Offset(-60f, -19f),
            end = Offset(60f, 19f),
        )

    val orbit2Brush =
        Brush.linearGradient(
            colors = listOf(Color(0xFFFBBF24), Color(0xFFFB7185), Color(0xFFA78BFA)),
            start = Offset(57f, -17f),
            end = Offset(-57f, 17f),
        )
}

private fun DrawScope.drawMouliMascot(
    frame: MouliLogoFrame,
    inkColor: Color,
) {
    // Map SVG viewBox="-16 -10 132 118" into the canvas bounds.
    val sx = size.width / 132f
    val sy = size.height / 118f
    val uniformScale = min(sx, sy)
    val offsetX = (size.width - 132f * uniformScale) / 2f + 16f * uniformScale
    val offsetY = (size.height - 118f * uniformScale) / 2f + 10f * uniformScale

    val combinedOrbit2 = maxOf(frame.orbitWorkingOpacity * 0.68f, frame.orbitDoneOpacity)

    withTransform({
        translate(left = offsetX, top = offsetY)
        scale(scaleX = uniformScale, scaleY = uniformScale, pivot = Offset.Zero)
    }) {
        // Back 3D orbital ribbons
        if (frame.orbitWorkingOpacity > 0.005f) {
            withTransform({
                translate(left = 50f, top = 56f)
                rotate(degrees = -17f, pivot = Offset.Zero)
            }) {
                drawPath(
                    path = MouliMascotPaths.orbit1Back,
                    brush = MouliMascotPaths.orbit1Brush,
                    alpha = (frame.orbitWorkingOpacity * 0.72f).coerceIn(0f, 1f),
                    style =
                        Stroke(
                            width = 3.2f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(78f, 162f), frame.dashOffset1),
                        ),
                )
            }
        }
        if (combinedOrbit2 > 0.005f) {
            withTransform({
                translate(left = 50f, top = 52f)
                rotate(degrees = 14f, pivot = Offset.Zero)
            }) {
                drawPath(
                    path = MouliMascotPaths.orbit2Back,
                    brush = MouliMascotPaths.orbit2Brush,
                    alpha = (combinedOrbit2 * 0.65f).coerceIn(0f, 1f),
                    style =
                        Stroke(
                            width = 2.8f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(66f, 174f), frame.dashOffset2),
                        ),
                )
            }
        }

        // Mascot head silhouette
        withTransform({
            translate(left = 0f, top = frame.headY)
            rotate(degrees = frame.headRotDeg, pivot = Offset(50f, 50f))
            scale(scaleX = frame.headScaleX, scaleY = frame.headScaleY, pivot = Offset(50f, 50f))
        }) {
            drawPath(path = MouliMascotPaths.head, color = inkColor)
        }

        // Expressive pill eyes
        if (frame.pillOpacity > 0.005f) {
            withTransform({
                translate(left = frame.eyeTx, top = frame.eyeTy + frame.headY * 0.85f)
                rotate(degrees = frame.eyeRotDeg, pivot = Offset(50f, 79.9f))
            }) {
                withTransform({
                    scale(scaleX = frame.eyeScaleX, scaleY = frame.eyeScaleY, pivot = Offset(42.24f, 79.94f))
                }) {
                    drawRoundRect(
                        color = inkColor.copy(alpha = frame.pillOpacity),
                        topLeft = Offset(37.89f, 73.39f),
                        size = Size(8.69f, 13.09f),
                        cornerRadius = CornerRadius(4.35f, 4.35f),
                    )
                }
                withTransform({
                    scale(scaleX = frame.eyeScaleX, scaleY = frame.eyeScaleY, pivot = Offset(57.76f, 79.94f))
                }) {
                    drawRoundRect(
                        color = inkColor.copy(alpha = frame.pillOpacity),
                        topLeft = Offset(53.42f, 73.39f),
                        size = Size(8.69f, 13.09f),
                        cornerRadius = CornerRadius(4.35f, 4.35f),
                    )
                }
            }
        }

        // Play triangle morph
        if (frame.playOpacity > 0.005f) {
            withTransform({
                translate(left = 0f, top = frame.headY * 0.85f)
                scale(scaleX = frame.playScale, scaleY = frame.playScale, pivot = Offset(50f, 79.9f))
            }) {
                val playColor = inkColor.copy(alpha = frame.playOpacity)
                drawPath(path = MouliMascotPaths.playTriangle, color = playColor)
                drawPath(
                    path = MouliMascotPaths.playTriangle,
                    color = playColor,
                    style = Stroke(width = 2.4f, join = StrokeJoin.Round, cap = StrokeCap.Round),
                )
            }
        }

        // Happy smile eyes
        if (frame.smileOpacity > 0.005f) {
            withTransform({
                translate(left = 0f, top = frame.headY * 0.85f)
                scale(scaleX = frame.smileScale, scaleY = frame.smileScale, pivot = Offset(50f, 79.9f))
            }) {
                val smileColor = inkColor.copy(alpha = frame.smileOpacity)
                val smileStroke = Stroke(width = 3.5f, cap = StrokeCap.Round)
                drawPath(path = MouliMascotPaths.leftSmile, color = smileColor, style = smileStroke)
                drawPath(path = MouliMascotPaths.rightSmile, color = smileColor, style = smileStroke)
            }
        }

        // Front 3D orbital ribbons
        if (frame.orbitWorkingOpacity > 0.005f) {
            withTransform({
                translate(left = 50f, top = 56f)
                rotate(degrees = -17f, pivot = Offset.Zero)
            }) {
                drawPath(
                    path = MouliMascotPaths.orbit1Front,
                    brush = MouliMascotPaths.orbit1Brush,
                    alpha = frame.orbitWorkingOpacity.coerceIn(0f, 1f),
                    style =
                        Stroke(
                            width = 3.4f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(78f, 162f), frame.dashOffset1 - 70f),
                        ),
                )
            }
        }
        if (combinedOrbit2 > 0.005f) {
            withTransform({
                translate(left = 50f, top = 52f)
                rotate(degrees = 14f, pivot = Offset.Zero)
            }) {
                drawPath(
                    path = MouliMascotPaths.orbit2Front,
                    brush = MouliMascotPaths.orbit2Brush,
                    alpha = combinedOrbit2.coerceIn(0f, 1f),
                    style =
                        Stroke(
                            width = 3.0f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(66f, 174f), frame.dashOffset2 + 62f),
                        ),
                )
            }
        }
    }
}

/**
 * Horizontal MouliMouli brand lockup (mascot + bold wordmark) matching Figure 1 in moulimouli-canvas.
 * Tapping replays the Play -> Working orbits -> Happy smile sequence.
 */
@Composable
fun MouliDynamicLogo(
    modifier: Modifier = Modifier,
    iconHeight: Dp = 56.dp,
    wordmarkSize: TextUnit = 34.sp,
    animated: Boolean = true,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, _ ->
                resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var startNanos by remember { mutableStateOf(0L) }
    var lastFrameNanos by remember { mutableStateOf(0L) }
    var cycleOffsetMs by remember { mutableStateOf(0.0) }
    var pulseStartNanos by remember { mutableStateOf(0L) }
    var pendingPulse by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf(MouliLogoMotion.staticFrame()) }

    val running = animated && resumed
    LaunchedEffect(running) {
        if (!running) {
            frame = MouliLogoMotion.staticFrame()
            return@LaunchedEffect
        }
        startNanos = 0L
        while (true) {
            withInfiniteAnimationFrameNanos { nanos ->
                lastFrameNanos = nanos
                if (startNanos == 0L) startNanos = nanos
                if (pendingPulse) {
                    pulseStartNanos = nanos
                    pendingPulse = false
                }
                val nowMs = nanos / 1_000_000.0
                val elapsedMs = (nanos - startNanos) / 1_000_000.0 + cycleOffsetMs
                val pulse =
                    if (pulseStartNanos > 0L) {
                        val dtMs = ((nanos - pulseStartNanos) / 1_000_000.0).coerceAtLeast(0.0)
                        val decayed = 0.88.pow(dtMs / 16.6667).toFloat()
                        if (decayed > 0.005f) decayed else 0f
                    } else {
                        0f
                    }
                frame = MouliLogoMotion.frame(elapsedMs = elapsedMs, nowMs = nowMs, clickPulse = pulse)
            }
        }
    }

    val ink = MaterialTheme.colorScheme.onBackground
    val iconWidth = iconHeight * (132f / 118f)
    val gap = iconHeight * 0.22f
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(18.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                ) {
                    if (animated) {
                        startNanos = 0L
                        cycleOffsetMs = MouliLogoMotion.REPLAY_OFFSET_MS
                        pulseStartNanos = lastFrameNanos
                        pendingPulse = lastFrameNanos == 0L
                        frame = MouliLogoMotion.frame(elapsedMs = MouliLogoMotion.REPLAY_OFFSET_MS, nowMs = 0.0, clickPulse = 1f)
                    }
                }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        Canvas(modifier = Modifier.width(iconWidth).height(iconHeight)) {
            drawMouliMascot(frame = frame, inkColor = ink)
        }
        Text(
            text = stringResource(Res.string.app_name),
            color = ink,
            fontSize = wordmarkSize,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.025).em,
            lineHeight = wordmarkSize * 1.05f,
            maxLines = 1,
        )
    }
}

/** Static compact MouliMouli mascot mark matching the top-left sidebar logo in Figure 1. */
@Composable
fun MouliMascotMark(
    size: Dp,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onBackground,
) {
    val staticFrame = remember { MouliLogoMotion.staticFrame() }
    val width = size * (132f / 118f)
    Canvas(modifier.width(width).height(size)) {
        drawMouliMascot(frame = staticFrame, inkColor = color)
    }
}

/**
 * MouliMouli brand avatar matching `mouli-preset-avatar.tsx` (charcoal radial medallion
 * with the white MouliMouli mascot silhouette and pill eyes).
 */
@Composable
fun MouliBrandAvatar(
    size: Dp,
    modifier: Modifier = Modifier,
    showBackdrop: Boolean = true,
) {
    val fallbackInk = MaterialTheme.colorScheme.onBackground
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        if (showBackdrop) {
            drawCircle(
                brush =
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF2E3038), Color(0xFF1C1D23), Color(0xFF111216)),
                        start = Offset(w * 0.12f, h * 0.08f),
                        end = Offset(w * 0.88f, h * 0.94f),
                    ),
                radius = w * 0.50f,
                center = Offset(cx, cy),
            )
            drawCircle(
                brush =
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(cx, h * 0.28f),
                        radius = w * 0.60f,
                    ),
                radius = w * 0.50f,
                center = Offset(cx, cy),
            )
        }

        val mascotColor = if (showBackdrop) Color(0xFFFAFAFA) else fallbackInk
        val scale = if (showBackdrop) w * 0.0068f else min(w, h) / 100f
        val dx = if (showBackdrop) w * 0.16f else (w - 100f * scale) / 2f
        val dy = if (showBackdrop) h * 0.16f else (h - 100f * scale) / 2f

        withTransform({
            translate(left = dx, top = dy)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            drawPath(path = MouliMascotPaths.head, color = mascotColor)
            drawRoundRect(
                color = mascotColor,
                topLeft = Offset(37.89f, 73.39f),
                size = Size(8.69f, 13.09f),
                cornerRadius = CornerRadius(4.35f, 4.35f),
            )
            drawRoundRect(
                color = mascotColor,
                topLeft = Offset(53.42f, 73.39f),
                size = Size(8.69f, 13.09f),
                cornerRadius = CornerRadius(4.35f, 4.35f),
            )
        }
    }
}

/** 30dp rounded-square colored badge used for grouped settings rows. */
@Composable
fun SettingsIconBadge(
    icon: ImageVector,
    containerColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    iconTint: Color = Color.White,
) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(size * 0.62f),
        )
    }
}

/** Fresh circular avatar for the signed-in user in drawer footer & settings profile card. */
@Composable
fun UserAvatarCircle(
    name: String,
    size: Dp = 38.dp,
    modifier: Modifier = Modifier,
) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString()
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(MouliBadgeColors.UserAvatarBg),
        contentAlignment = Alignment.Center,
    ) {
        if (initial != null && initial.all { it.isLetterOrDigit() }) {
            Text(
                text = initial,
                color = MouliBadgeColors.UserAvatarInk,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.42f).sp,
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                tint = MouliBadgeColors.UserAvatarInk,
                modifier = Modifier.size(size * 0.60f),
            )
        }
    }
}

/** Minimalist double-line menu glyph matching the clean drawer/settings top-bar style. */
@Composable
fun DoubleLineMenuIcon(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    Canvas(modifier.size(size)) {
        val stroke = 2.dp.toPx()
        val inset = this.size.width * 0.14f
        val end = this.size.width - inset
        val y1 = this.size.height * 0.36f
        val y2 = this.size.height * 0.64f
        drawLine(color, Offset(inset, y1), Offset(end, y1), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(inset, y2), Offset(end, y2), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}
