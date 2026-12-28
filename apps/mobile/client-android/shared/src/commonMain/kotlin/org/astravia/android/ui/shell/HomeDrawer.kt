package org.astravia.android.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.astravia.android.ui.design.AstraviaMotion
import kotlin.math.abs

/**
 * Layered drawer occupying ~84% of the screen width (max 340dp). The main canvas shifts
 * right to reveal a rounded peek card that closes the drawer when tapped.
 */
@Composable
fun HomeDrawer(
    open: Boolean,
    enabled: Boolean,
    onOpenChange: (Boolean) -> Unit,
    closableByDrag: Boolean,
    backProgress: Float?,
    content: @Composable () -> Unit,
    drawer: @Composable () -> Unit,
) {
    val progress = remember { Animatable(if (open) 1f else 0f) }
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    val currentOpen by rememberUpdatedState(open)
    val change by rememberUpdatedState(onOpenChange)
    val focus = LocalFocusManager.current
    val covered by remember { derivedStateOf { progress.value > 0f } }

    LaunchedEffect(backProgress) {
        val swipe = backProgress ?: return@LaunchedEffect
        progress.snapTo(if (currentOpen) 1f - swipe * 0.5f else swipe * 0.5f)
    }
    LaunchedEffect(open, backProgress == null, dragging) {
        if (backProgress == null && !dragging) progress.animateTo(if (open) 1f else 0f, AstraviaMotion.snappy())
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val fullWidth = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val drawerWidthDp = (maxWidth * 0.84f).coerceAtMost(340.dp)
        val drawerWidthPx = with(density) { drawerWidthDp.toPx() }.coerceAtLeast(1f)
        val edge = with(density) { EDGE.toPx() }
        val fling = with(density) { FLING.toPx() }

        fun settle(velocity: Float) {
            val target = if (abs(velocity) > fling) velocity > 0 else progress.value > 0.45f
            dragging = false
            if (target != currentOpen) change(target)
            scope.launch { progress.animateTo(if (target) 1f else 0f, AstraviaMotion.snappy(), initialVelocity = velocity / drawerWidthPx) }
        }

        // Drawer layer beneath the shifted content card.
        if (enabled && (covered || open)) {
            Box(
                Modifier
                    .width(drawerWidthDp)
                    .fillMaxSize()
                    .then(if (!open) Modifier.clearAndSetSemantics {} else Modifier)
                    .testTag("home.drawer")
                    .then(
                        if (!open || !closableByDrag) {
                            Modifier
                        } else {
                            Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    val start = awaitDominantHorizontalDrag(down, towardsRight = false, slop = viewConfiguration.touchSlop) ?: return@awaitEachGesture
                                    focus.clearFocus()
                                    dragging = true
                                    val velocity = followDrag(start, down.position.x) { dx -> scope.launch { progress.snapTo((1f + dx / drawerWidthPx).coerceIn(0f, 1f)) } }
                                    settle(velocity)
                                }
                            }
                        },
                    )
                    .graphicsLayer {
                        translationX = (progress.value - 1f) * drawerWidthPx * 0.22f
                        alpha = 0.6f + 0.4f * progress.value
                    },
            ) {
                drawer()
            }
        }

        // Main content card shifts right and rounds its corners while the drawer is open.
        val corner = (progress.value * 24f).dp
        val cardShape = RoundedCornerShape(corner)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = progress.value * drawerWidthPx
                    clip = progress.value > 0.01f
                    shape = cardShape
                    shadowElevation = progress.value * with(density) { 18.dp.toPx() }
                }
                .then(if (progress.value > 0.01f) Modifier.shadow(elevation = 14.dp, shape = cardShape).clip(cardShape) else Modifier)
                .then(if (open) Modifier.clearAndSetSemantics {} else Modifier)
                .pointerInput(enabled, fullWidth) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (currentOpen || down.position.x > edge) return@awaitEachGesture
                        val start = awaitDominantHorizontalDrag(down, towardsRight = true, slop = viewConfiguration.touchSlop) ?: return@awaitEachGesture
                        focus.clearFocus()
                        dragging = true
                        val velocity = followDrag(start, down.position.x) { dx -> scope.launch { progress.snapTo((dx / drawerWidthPx).coerceIn(0f, 1f)) } }
                        settle(velocity)
                    }
                },
        ) {
            content()
            if (covered) {
                val tapSource = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = progress.value }
                        .background(Color.Black.copy(alpha = 0.04f))
                        .clickable(interactionSource = tapSource, indication = null) {
                            change(false)
                        },
                )
            }
        }
    }
}

/** How close to the left edge a drag must start to pull the drawer out. */
private val EDGE = 24.dp

/** A release faster than this goes where it was flung, however far it got. */
private val FLING = 500.dp

/**
 * Waits for the pointer to travel past the touch slop mostly sideways and in the given
 * direction, and claims it then; a vertical move, a release or a child that took the
 * pointer first gives it up, so scrolling keeps working underneath.
 */
private suspend fun AwaitPointerEventScope.awaitDominantHorizontalDrag(
    down: PointerInputChange,
    towardsRight: Boolean,
    slop: Float,
): PointerInputChange? {
    var total = Offset.Zero
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == down.id } ?: return null
        if (!change.pressed || change.isConsumed) return null
        total += change.positionChange()
        if (abs(total.y) > slop && abs(total.y) >= abs(total.x)) return null
        if (abs(total.x) > slop) {
            if ((total.x > 0) != towardsRight || abs(total.x) < abs(total.y) * 1.5f) return null
            change.consume()
            return change
        }
    }
}

/**
 * Follows the claimed pointer until it lifts, reporting its sideways travel from `origin`,
 * where it went down, and returns its sideways speed in pixels per second when it let go.
 */
private suspend fun AwaitPointerEventScope.followDrag(start: PointerInputChange, origin: Float, onDrag: (Float) -> Unit): Float {
    val tracker = VelocityTracker()
    tracker.addPosition(start.uptimeMillis, start.position)
    onDrag(start.position.x - origin)
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == start.id } ?: break
        if (!change.pressed) {
            tracker.addPosition(change.uptimeMillis, change.position)
            break
        }
        change.consume()
        tracker.addPosition(change.uptimeMillis, change.position)
        onDrag(change.position.x - origin)
    }
    return tracker.calculateVelocity().x
}
