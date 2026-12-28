package org.astravia.android.ui.pairing

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.remote.pairing.InviteLookup
import org.astravia.android.domain.remote.pairing.PairingPhase
import org.astravia.android.domain.work.UnlinkReason
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.pair_code_hint
import org.astravia.android.resources.pair_connecting
import org.astravia.android.resources.pair_invite
import org.astravia.android.resources.pair_manual
import org.astravia.android.resources.pair_scan_hint
import org.astravia.android.resources.pair_title
import org.astravia.android.resources.pair_troubleshoot
import org.astravia.android.resources.pair_troubleshoot_firewall
import org.astravia.android.resources.pair_troubleshoot_relay
import org.astravia.android.resources.pair_troubleshoot_same_wifi
import org.astravia.android.resources.pair_verification_code
import org.astravia.android.resources.pair_waiting_approval
import org.astravia.android.resources.cloud_welcome_description
import org.astravia.android.resources.cloud_welcome_pair
import org.astravia.android.resources.cloud_welcome_sign_in
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.draw.clip
import org.astravia.android.resources.auth_hero_badge
import org.astravia.android.resources.auth_hero_greeting
import org.astravia.android.resources.auth_pair_computer_cta
import org.astravia.android.resources.auth_quick_login_cta
import org.astravia.android.ui.design.MouliBrandAvatar
import org.astravia.android.resources.unlinked_description
import org.astravia.android.resources.unlinked_this_computer
import org.astravia.android.resources.unlinked_title_computer
import org.astravia.android.resources.unlinked_title_here
import org.astravia.android.resources.unlinked_view_sessions
import org.astravia.android.resources.work_unpaired_description
import org.astravia.android.resources.work_unpaired_scan
import org.astravia.android.resources.work_unpaired_title
import org.astravia.android.ui.PairingError
import org.astravia.android.ui.design.GlassCapsuleButton
import org.astravia.android.ui.design.GlassSurface
import org.astravia.android.ui.design.AstraviaMotion
import org.astravia.android.ui.design.AstraviaSheet
import org.astravia.android.ui.design.springClickable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import org.astravia.android.domain.cloud.CloudOnlineDesktop
import org.astravia.android.resources.back
import org.astravia.android.resources.cloud_back_to_chat
import org.astravia.android.resources.cloud_drawer_computers
import org.astravia.android.resources.cloud_drawer_connect
import org.astravia.android.resources.cloud_drawer_connecting
import org.astravia.android.resources.cloud_drawer_refresh
import org.astravia.android.resources.cloud_drawer_sessions_running
import org.astravia.android.resources.cloud_unpaired_online_hint
import org.astravia.android.ui.design.GlassCircleButton
import org.astravia.android.ui.shell.DrawerButton
import org.astravia.android.ui.shell.LocalHomeBeside
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.design.springContentSize
import org.astravia.android.ui.i18n.resolve
import org.astravia.android.ui.remote.PairingCameraPreview
import org.astravia.android.ui.work.BotAvatar
import org.astravia.android.ui.work.ManualPairDialog
import org.astravia.android.ui.work.workColors

/**
 * Pairing, as a sheet over whatever is showing (the iPhone's `PairView`): the frame is
 * the camera, so pointing it at the computer's code pairs straight away. The page then
 * follows the pairing: connecting, the code to check on the computer, or why it failed.
 * A connection code and password from the computer work when the phone is elsewhere,
 * and typing the computer's address when both are on one network. Closing the sheet
 * stops a pairing under way.
 */
@Composable
fun PairingSheet(
    phase: PairingPhase,
    connecting: Boolean,
    error: PairingError?,
    onScanned: (String) -> Unit,
    onManual: (String) -> Unit,
    onCancelPairing: () -> Unit,
    onDismiss: () -> Unit,
    onCode: (code: String, password: String, relayBaseUrl: String?) -> Unit = { _, _, _ -> },
    /** Why the last connection code led nowhere, for its page. */
    inviteFailure: InviteLookup? = null,
) {
    var manualOpen by remember { mutableStateOf(false) }
    var codeOpen by remember { mutableStateOf(false) }
    var helpOpen by remember { mutableStateOf(false) }
    val waiting = phase as? PairingPhase.AwaitingApproval
    // A code or address sheet covers the frame; keep the camera off so a code behind it is not paired.
    val scanning = waiting == null && !connecting && !manualOpen && !codeOpen
    AstraviaSheet(onDismiss = onDismiss, title = stringResource(Res.string.pair_title), expanded = true) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .springContentSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ScanFrame(scanning = scanning, onScanned = onScanned, modifier = Modifier.padding(top = 16.dp))
            AnimatedContent(
                waiting,
                transitionSpec = { fadeIn(AstraviaMotion.snappy()) togetherWith fadeOut(AstraviaMotion.snappy()) },
                contentAlignment = Alignment.TopCenter,
                label = "pairing step",
            ) { approval ->
                if (approval != null) {
                    VerificationCode(approval.verificationCode, onCancelPairing)
                } else {
                    Column(Modifier.padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.pair_scan_hint), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(Res.string.work_unpaired_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            AnimatedVisibility(connecting && waiting == null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                GlassSurface(Modifier.padding(top = 20.dp), shape = RoundedCornerShape(50)) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = MaterialTheme.workColors.green, strokeWidth = 2.dp)
                        Text(stringResource(Res.string.pair_connecting), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.workColors.ink2)
                    }
                }
            }
            AnimatedVisibility(error != null && !connecting, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                error?.let {
                    Text(
                        it.message.resolve(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.workColors.red,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 16.dp).testTag("pair.error"),
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
            GlassCapsuleButton(
                text = stringResource(Res.string.pair_invite),
                icon = Icons.Filled.Password,
                prominent = true,
                enabled = !connecting,
                onClick = { codeOpen = true },
                modifier = Modifier.fillMaxWidth(),
                tag = "pair.invite",
            )
            GlassCapsuleButton(
                text = stringResource(Res.string.pair_manual),
                icon = Icons.Filled.Keyboard,
                enabled = !connecting,
                onClick = { manualOpen = true },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                tag = "pair.manual",
            )
            Row(
                Modifier.padding(top = 16.dp).springClickable { helpOpen = !helpOpen }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(Res.string.pair_troubleshoot), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            }
            AnimatedVisibility(helpOpen, enter = fadeIn() + expandVertically(AstraviaMotion.snappy()), exit = fadeOut() + shrinkVertically(AstraviaMotion.snappy())) {
                Column(Modifier.padding(top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(Res.string.pair_troubleshoot_same_wifi, Res.string.pair_troubleshoot_firewall, Res.string.pair_troubleshoot_relay).forEach { tip ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(tip), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (codeOpen) {
        InvitePairScreen(
            connecting = connecting,
            error = error,
            failure = inviteFailure,
            onConnect = onCode,
            onDismiss = { codeOpen = false },
        )
    }
    if (manualOpen) {
        ManualPairDialog(
            onConnect = { endpoint ->
                manualOpen = false
                onManual(endpoint)
            },
            onDismiss = { manualOpen = false },
        )
    }
}

/**
 * The computer asks its user to allow this phone: both screens show the same code, so
 * the person can tell it is their computer. Cancelling stops the pairing.
 */
@Composable
private fun VerificationCode(code: String?, onCancel: () -> Unit) {
    Column(Modifier.padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(Res.string.pair_verification_code), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (code != null) {
            Text(code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 40.sp, letterSpacing = 8.sp, modifier = Modifier.testTag("pair.code"))
        }
        Text(stringResource(Res.string.pair_waiting_approval), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Text(stringResource(Res.string.pair_code_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        TextButton(onClick = onCancel, modifier = Modifier.testTag("pair.cancel")) { Text(stringResource(Res.string.cancel)) }
    }
}

/**
 * The viewfinder: corner brackets over the camera, and a scan line while the preview
 * is showing.
 */
@Composable
private fun ScanFrame(scanning: Boolean, onScanned: (String) -> Unit, modifier: Modifier = Modifier) {
    var live by remember { mutableStateOf(false) }
    val showLine = live
    val colors = MaterialTheme.workColors
    val sweep by rememberInfiniteTransition(label = "scan").animateFloat(0.08f, 0.92f, infiniteRepeatable(tween(1_800, easing = LinearEasing), RepeatMode.Reverse), label = "scan line")
    val line = colors.green
    GlassSurface(modifier.size(220.dp).testTag("pair.frame"), shape = RoundedCornerShape(36.dp)) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                drawContent()
                val edge = 22.dp.toPx()
                inset(edge) {
                    val stroke = 4.dp.toPx()
                    // A dark edge under the white stroke, so the brackets stay visible on the
                    // glass and on whatever the camera is looking at.
                    cornerBrackets(Color.Black.copy(alpha = 0.45f), stroke + 2.dp.toPx())
                    cornerBrackets(Color.White, stroke)
                    if (showLine) {
                        val y = size.height * sweep
                        drawRoundRect(
                            Brush.horizontalGradient(listOf(line.copy(alpha = 0f), line, line.copy(alpha = 0f))),
                            topLeft = Offset(size.width * 0.08f, y - 1.5.dp.toPx()),
                            size = Size(size.width * 0.84f, 3.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                    }
                }
            },
        ) {
            PairingCameraPreview(
                active = scanning,
                onScanned = onScanned,
                onLive = { if (it != live) live = it },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun DrawScope.cornerBrackets(color: Color, widthPx: Float) {
    val arm = size.minDimension * 0.22f
    val cap = StrokeCap.Round
    val w = size.width
    val h = size.height
    listOf(
        Offset(0f, 0f) to Pair(Offset(arm, 0f), Offset(0f, arm)),
        Offset(w, 0f) to Pair(Offset(w - arm, 0f), Offset(w, arm)),
        Offset(0f, h) to Pair(Offset(arm, h), Offset(0f, h - arm)),
        Offset(w, h) to Pair(Offset(w - arm, h), Offset(w, h - arm)),
    ).forEach { (corner, ends) ->
        drawLine(color, corner, ends.first, widthPx, cap)
        drawLine(color, corner, ends.second, widthPx, cap)
    }
}

/** Shown on launch before the user signs in to MouliMouli Cloud or pairs a desktop. */
@Composable
fun UnpairedView(
    onPair: () -> Unit,
    modifier: Modifier = Modifier,
    onSignIn: (() -> Unit)? = null,
    onBackToCloud: (() -> Unit)? = null,
    onOpenHome: (() -> Unit)? = null,
    onlineDesktops: List<CloudOnlineDesktop> = emptyList(),
    pairingDesktopId: String? = null,
    onConnectOnlineDesktop: (String) -> Unit = {},
    onRefreshDesktops: () -> Unit = {},
) {
    val showTopBar = onBackToCloud != null || onOpenHome != null
    Column(
        modifier
            .fillMaxSize()
            .then(if (showTopBar) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier),
    ) {
        if (showTopBar) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onBackToCloud != null) {
                    GlassCircleButton(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(Res.string.cloud_back_to_chat),
                        onClick = onBackToCloud,
                        size = 44.dp,
                        tag = "unpaired.backToCloud",
                    )
                }
                if (onOpenHome != null && !LocalHomeBeside.current) {
                    DrawerButton(onClick = onOpenHome)
                }
                Spacer(Modifier.weight(1f))
                if (onBackToCloud != null) {
                    IconButton(onClick = onRefreshDesktops, modifier = Modifier.testTag("unpaired.refreshDesktops")) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(Res.string.cloud_drawer_refresh),
                        )
                    }
                }
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.astraviaExtra.canvasBackground)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val extra = MaterialTheme.astraviaExtra
            val primaryInk = MaterialTheme.colorScheme.onBackground
            val buttonBg = if (extra.isDark) Color(0xFFF4F5F6) else Color(0xFF0B0C0E)
            val buttonInk = if (extra.isDark) Color(0xFF0B0C0E) else Color.White

            if (onSignIn != null) {
                Text(
                    stringResource(Res.string.auth_hero_badge),
                    style = MaterialTheme.typography.bodyMedium,
                    color = primaryInk.copy(alpha = 0.65f),
                    modifier = Modifier.padding(bottom = 24.dp),
                )
            }
            MouliBrandAvatar(size = if (onSignIn != null) 172.dp else 112.dp, showBackdrop = true)
            if (onSignIn != null) {
                Row(
                    Modifier.padding(top = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(Res.string.auth_hero_greeting),
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryInk,
                    )
                    Box(Modifier.size(16.dp).clip(CircleShape).background(primaryInk))
                }
            } else {
                Text(
                    stringResource(Res.string.work_unpaired_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
            Text(
                stringResource(
                    when {
                        onSignIn != null -> Res.string.cloud_welcome_description
                        onlineDesktops.isNotEmpty() -> Res.string.cloud_unpaired_online_hint
                        else -> Res.string.work_unpaired_description
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp),
            )
            if (onBackToCloud != null && onlineDesktops.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(Res.string.cloud_drawer_computers),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    onlineDesktops.forEach { desktop ->
                        val connecting = pairingDesktopId == desktop.deviceId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.workColors.card2,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Outlined.DesktopWindows, contentDescription = null, modifier = Modifier.size(20.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(desktop.deviceName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    val sub =
                                        if (connecting) {
                                            stringResource(Res.string.cloud_drawer_connecting)
                                        } else {
                                            listOfNotNull(
                                                desktop.osLabel.takeIf { it.isNotBlank() },
                                                desktop.runningSessions.takeIf { it > 0 }?.let { stringResource(Res.string.cloud_drawer_sessions_running, it) },
                                            ).joinToString(" · ")
                                        }
                                    if (sub.isNotBlank()) {
                                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (connecting) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    TextButton(onClick = { onConnectOnlineDesktop(desktop.deviceId) }) {
                                        Text(stringResource(Res.string.cloud_drawer_connect))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (onSignIn != null) {
                Button(
                    onClick = onSignIn,
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = buttonBg, contentColor = buttonInk),
                    modifier = Modifier.fillMaxWidth().height(54.dp).padding(top = 0.dp).let {
                        Modifier.padding(top = 34.dp).fillMaxWidth().height(54.dp)
                    }.testTag("welcome.signIn"),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            stringResource(Res.string.auth_quick_login_cta),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).padding(end = 20.dp),
                        )
                    }
                }
                OutlinedButton(
                    onClick = onPair,
                    shape = RoundedCornerShape(28.dp),
                    border = BorderStroke(1.dp, extra.border),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = extra.canvasBackground, contentColor = primaryInk),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(54.dp).testTag("home.pair"),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            stringResource(Res.string.auth_pair_computer_cta),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).padding(end = 20.dp),
                        )
                    }
                }
            } else {
                Button(
                    onClick = onPair,
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = buttonBg, contentColor = buttonInk),
                    modifier = Modifier.fillMaxWidth().padding(top = 28.dp).height(52.dp).testTag("home.pair"),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(Res.string.work_unpaired_scan), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (onBackToCloud != null) {
                    OutlinedButton(
                        onClick = onBackToCloud,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, extra.border),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = extra.canvasBackground, contentColor = primaryInk),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp).testTag("unpaired.returnCloud"),
                    ) {
                        Text(stringResource(Res.string.cloud_back_to_chat), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * New Session after an unpairing: nothing can start without a computer, but nothing was
 * taken away either. Says so, and leads to the earlier sessions or to pairing again.
 */
@Composable
fun UnlinkedView(desktopName: String, reason: UnlinkReason, onPair: () -> Unit, onOpenHome: () -> Unit, modifier: Modifier = Modifier) {
    val name = desktopName.ifBlank { stringResource(Res.string.unlinked_this_computer) }
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BotAvatar(size = 56.dp, asleep = true)
        Text(
            stringResource(if (reason == UnlinkReason.UnpairedOnComputer) Res.string.unlinked_title_computer else Res.string.unlinked_title_here, name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 24.dp),
        )
        Text(
            stringResource(Res.string.unlinked_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        GlassCapsuleButton(
            text = stringResource(Res.string.work_unpaired_scan),
            icon = Icons.Filled.QrCodeScanner,
            prominent = true,
            onClick = onPair,
            modifier = Modifier.padding(top = 28.dp),
            tag = "unlinked.pair",
        )
        GlassCapsuleButton(
            text = stringResource(Res.string.unlinked_view_sessions),
            onClick = onOpenHome,
            modifier = Modifier.padding(top = 12.dp),
            tag = "unlinked.sessions",
        )
    }
}
