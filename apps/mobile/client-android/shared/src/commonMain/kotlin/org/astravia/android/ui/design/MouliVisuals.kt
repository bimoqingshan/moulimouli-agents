package org.astravia.android.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
 * MouliMouli brand character avatar used on the welcome/auth screen, drawer header item,
 * settings persona row, and empty chat state.
 */
@Composable
fun MouliBrandAvatar(
    size: Dp,
    modifier: Modifier = Modifier,
    showBackdrop: Boolean = true,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        if (showBackdrop) {
            drawCircle(
                brush =
                    Brush.radialGradient(
                        colors = listOf(Color(0xFFCDE5FF), Color(0xFFB8DAFF)),
                        center = Offset(cx, cy * 0.92f),
                        radius = w * 0.50f,
                    ),
                radius = w * 0.48f,
                center = Offset(cx, cy),
            )
        }

        // Outer soft silhouette (shoulders / scarf accent)
        drawCircle(
            color = Color(0xFF1F2329),
            radius = w * 0.27f,
            center = Offset(cx, h * 0.80f),
        )
        drawRoundRect(
            color = Color(0xFFC62839),
            topLeft = Offset(cx - w * 0.16f, h * 0.59f),
            size = Size(w * 0.32f, h * 0.16f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
        )
        // Hair back
        drawCircle(
            color = Color(0xFF2B1F1E),
            radius = w * 0.28f,
            center = Offset(cx, h * 0.41f),
        )
        // Face
        drawCircle(
            color = Color(0xFFFCE2D4),
            radius = w * 0.205f,
            center = Offset(cx, h * 0.44f),
        )
        // Hair bangs
        drawArc(
            color = Color(0xFF2B1F1E),
            startAngle = 190f,
            sweepAngle = 160f,
            useCenter = true,
            topLeft = Offset(cx - w * 0.24f, h * 0.16f),
            size = Size(w * 0.48f, h * 0.30f),
        )
        // Warm rosy cheeks
        drawCircle(
            color = Color(0xFFF5A3A3).copy(alpha = 0.45f),
            radius = w * 0.038f,
            center = Offset(cx - w * 0.115f, h * 0.485f),
        )
        drawCircle(
            color = Color(0xFFF5A3A3).copy(alpha = 0.45f),
            radius = w * 0.038f,
            center = Offset(cx + w * 0.115f, h * 0.485f),
        )
        // Friendly eyes
        val eyeY = h * 0.445f
        val eyeOffset = w * 0.075f
        drawCircle(
            color = Color(0xFF241A19),
            radius = w * 0.036f,
            center = Offset(cx - eyeOffset, eyeY),
        )
        drawCircle(
            color = Color(0xFF241A19),
            radius = w * 0.036f,
            center = Offset(cx + eyeOffset, eyeY),
        )
        // Eye highlights
        drawCircle(
            color = Color.White,
            radius = w * 0.013f,
            center = Offset(cx - eyeOffset - w * 0.011f, eyeY - w * 0.012f),
        )
        drawCircle(
            color = Color.White,
            radius = w * 0.013f,
            center = Offset(cx + eyeOffset - w * 0.011f, eyeY - w * 0.012f),
        )
        // Smile
        drawArc(
            color = Color(0xFF8C4540),
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(cx - w * 0.06f, h * 0.485f),
            size = Size(w * 0.12f, h * 0.065f),
            style = Stroke(width = (w * 0.022f).coerceAtLeast(1.2f), cap = StrokeCap.Round),
        )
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
