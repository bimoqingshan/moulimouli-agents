package org.astravia.android.ui.cloud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudAuthResult
import org.astravia.android.domain.cloud.CloudOAuthPkce
import org.astravia.android.resources.Res
import org.astravia.android.resources.auth_help_server
import org.astravia.android.resources.auth_hero_badge
import org.astravia.android.resources.auth_hero_greeting
import org.astravia.android.resources.auth_password_login_cta
import org.astravia.android.resources.auth_quick_login_cta
import org.astravia.android.resources.auth_terms_and
import org.astravia.android.resources.auth_terms_prefix
import org.astravia.android.resources.auth_terms_privacy_policy
import org.astravia.android.resources.auth_terms_required
import org.astravia.android.resources.auth_terms_user_agreement
import org.astravia.android.resources.back
import org.astravia.android.resources.close
import org.astravia.android.resources.cloud_auth_2fa_code
import org.astravia.android.resources.cloud_auth_2fa_hint
import org.astravia.android.resources.cloud_auth_code_required
import org.astravia.android.resources.cloud_auth_nickname
import org.astravia.android.resources.cloud_auth_password
import org.astravia.android.resources.cloud_auth_password_short
import org.astravia.android.resources.cloud_auth_quick_failed
import org.astravia.android.resources.cloud_auth_quick_reopen
import org.astravia.android.resources.cloud_auth_quick_waiting
import org.astravia.android.resources.cloud_auth_required
import org.astravia.android.resources.cloud_auth_server
import org.astravia.android.resources.cloud_auth_submit_login
import org.astravia.android.resources.cloud_auth_submit_register
import org.astravia.android.resources.cloud_auth_submit_verify
import org.astravia.android.resources.cloud_auth_tab_login
import org.astravia.android.resources.cloud_auth_tab_register
import org.astravia.android.resources.cloud_auth_title_2fa
import org.astravia.android.resources.cloud_auth_title_login
import org.astravia.android.resources.cloud_auth_title_register
import org.astravia.android.resources.cloud_auth_username
import org.astravia.android.ui.design.MouliDynamicLogo
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.theme.astraviaExtra
import org.astravia.android.ui.work.workColors

private enum class AuthTab { Login, Register }
private enum class AuthStage { Hero, Credentials }

@Composable
fun CloudAuthSheet(
    initialServerUrl: String,
    initialError: String? = null,
    onLogin: suspend (username: String, password: String, serverUrl: String?) -> CloudAuthResult,
    onRegister: suspend (username: String, password: String, nickname: String, serverUrl: String?) -> CloudAuthResult,
    onVerify2FA: suspend (challenge: String, code: String) -> CloudAuthResult,
    onStartBrowserOAuth: ((serverUrl: String?) -> String)? = null,
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val openBrowser = rememberExternalBrowserLauncher()
    var stage by remember { mutableStateOf(AuthStage.Hero) }
    var tab by remember { mutableStateOf(AuthTab.Login) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf(initialServerUrl) }
    var showServer by remember { mutableStateOf(false) }
    var agreedTerms by remember { mutableStateOf(false) }
    var twoFactorChallenge by remember { mutableStateOf<String?>(null) }
    var twoFactorCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingBrowserUrl by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember(initialError) { mutableStateOf(initialError) }

    val requiredErr = stringResource(Res.string.cloud_auth_required)
    val shortPwdErr = stringResource(Res.string.cloud_auth_password_short)
    val codeErr = stringResource(Res.string.cloud_auth_code_required)
    val browserOpenFailedErr = stringResource(Res.string.cloud_auth_quick_failed)
    val termsRequiredErr = stringResource(Res.string.auth_terms_required)

    fun startQuickAuth() {
        if (!agreedTerms) {
            errorMessage = termsRequiredErr
            return
        }
        val starter = onStartBrowserOAuth ?: run {
            stage = AuthStage.Credentials
            return
        }
        errorMessage = null
        val targetServer = serverUrl.trim().takeIf { showServer && it.isNotEmpty() }
        val authorizeUrl =
            runCatching { starter(targetServer) }
                .onFailure { err ->
                    pendingBrowserUrl = null
                    errorMessage = err.message?.takeIf { it.isNotBlank() } ?: browserOpenFailedErr
                }
                .getOrNull() ?: return
        val launched = openBrowser(authorizeUrl)
        if (launched) {
            pendingBrowserUrl = authorizeUrl
        } else {
            pendingBrowserUrl = null
            errorMessage = browserOpenFailedErr
        }
    }

    fun submit() {
        if (busy) return
        if (!agreedTerms) {
            errorMessage = termsRequiredErr
            return
        }
        val challenge = twoFactorChallenge
        if (challenge != null) {
            if (twoFactorCode.trim().isEmpty()) {
                errorMessage = codeErr
                return
            }
            busy = true
            errorMessage = null
            scope.launch {
                try {
                    val result = onVerify2FA(challenge, twoFactorCode)
                    if (result is CloudAuthResult.Authenticated) {
                        onAuthenticated()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    errorMessage = e.message
                } finally {
                    busy = false
                }
            }
            return
        }

        if (username.trim().isEmpty() || password.isEmpty()) {
            errorMessage = requiredErr
            return
        }
        if (tab == AuthTab.Register && password.length < 8) {
            errorMessage = shortPwdErr
            return
        }
        busy = true
        errorMessage = null
        scope.launch {
            try {
                val targetServer = serverUrl.trim().takeIf { showServer && it.isNotEmpty() }
                val result =
                    if (tab == AuthTab.Login) {
                        onLogin(username, password, targetServer)
                    } else {
                        onRegister(username, password, nickname, targetServer)
                    }
                when (result) {
                    is CloudAuthResult.Authenticated -> onAuthenticated()
                    is CloudAuthResult.TwoFactorRequired -> {
                        twoFactorChallenge = result.challenge
                        twoFactorCode = ""
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errorMessage = e.message
            } finally {
                busy = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val extra = MaterialTheme.astraviaExtra
        val primaryInk = MaterialTheme.colorScheme.onBackground
        val buttonBg = if (extra.isDark) Color(0xFFF4F5F6) else Color(0xFF0B0C0E)
        val buttonInk = if (extra.isDark) Color(0xFF0B0C0E) else Color.White

        Column(
            Modifier
                .fillMaxSize()
                .background(extra.canvasBackground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top bar matching minimal hero style
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (stage == AuthStage.Credentials || twoFactorChallenge != null) {
                    IconButton(
                        onClick = {
                            if (twoFactorChallenge != null) {
                                twoFactorChallenge = null
                            } else {
                                stage = AuthStage.Hero
                            }
                            errorMessage = null
                        },
                        modifier =
                            Modifier
                                .align(Alignment.CenterStart)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.workColors.card2),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.back),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text =
                        when {
                            twoFactorChallenge != null -> stringResource(Res.string.cloud_auth_title_2fa)
                            stage == AuthStage.Credentials && tab == AuthTab.Register -> stringResource(Res.string.cloud_auth_title_register)
                            stage == AuthStage.Credentials -> stringResource(Res.string.cloud_auth_title_login)
                            else -> stringResource(Res.string.auth_hero_badge)
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = primaryInk.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.Center),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier =
                        Modifier
                            .align(Alignment.CenterEnd)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.workColors.card2)
                            .testTag("cloud.auth.close"),
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(Res.string.close),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (stage == AuthStage.Hero && twoFactorChallenge == null) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(64.dp))
                    MouliDynamicLogo(iconHeight = 60.dp, wordmarkSize = 36.sp)
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = stringResource(Res.string.auth_hero_greeting),
                        fontSize = 18.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium,
                        color = primaryInk.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(44.dp))

                    // Primary black pill CTA
                    Button(
                        onClick = ::startQuickAuth,
                        enabled = !busy,
                        shape = RoundedCornerShape(28.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = buttonBg, contentColor = buttonInk),
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("cloud.auth.quickBrowser"),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(Res.string.auth_quick_login_cta),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f).padding(end = 20.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))

                    // Secondary outlined pill CTA
                    OutlinedButton(
                        onClick = {
                            stage = AuthStage.Credentials
                            tab = AuthTab.Login
                            errorMessage = null
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, extra.border),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = extra.canvasBackground, contentColor = primaryInk),
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("cloud.auth.openCredentials"),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(
                                text = stringResource(Res.string.auth_password_login_cta),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f).padding(end = 20.dp),
                            )
                        }
                    }

                    AnimatedVisibility(pendingBrowserUrl != null) {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                stringResource(Res.string.cloud_auth_quick_waiting),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { pendingBrowserUrl?.let { openBrowser(it) } }) {
                                Text(stringResource(Res.string.cloud_auth_quick_reopen), color = extra.accentBlue)
                            }
                        }
                    }

                    errorMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.workColors.red,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 14.dp).testTag("cloud.auth.error"),
                        )
                    }

                    Spacer(Modifier.height(32.dp))
                }
            } else {
                // Credentials / Register / 2FA form
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (twoFactorChallenge == null) {
                        Picker(
                            listOf(
                                Segment(
                                    label = stringResource(Res.string.cloud_auth_tab_login),
                                    selected = tab == AuthTab.Login,
                                    tag = "cloud.auth.tab.login",
                                    onSelect = {
                                        tab = AuthTab.Login
                                        errorMessage = null
                                    },
                                ),
                                Segment(
                                    label = stringResource(Res.string.cloud_auth_tab_register),
                                    selected = tab == AuthTab.Register,
                                    tag = "cloud.auth.tab.register",
                                    onSelect = {
                                        tab = AuthTab.Register
                                        errorMessage = null
                                    },
                                ),
                            ),
                        )
                        OutlinedTextField(
                            value = username,
                            onValueChange = {
                                username = it
                                errorMessage = null
                            },
                            label = { Text(stringResource(Res.string.cloud_auth_username)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth().testTag("cloud.auth.username"),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                errorMessage = null
                            },
                            label = { Text(stringResource(Res.string.cloud_auth_password)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().testTag("cloud.auth.password"),
                        )
                        AnimatedVisibility(tab == AuthTab.Register) {
                            OutlinedTextField(
                                value = nickname,
                                onValueChange = { nickname = it },
                                label = { Text(stringResource(Res.string.cloud_auth_nickname)) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                modifier = Modifier.fillMaxWidth().testTag("cloud.auth.nickname"),
                            )
                        }
                        AnimatedVisibility(showServer) {
                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                label = { Text(stringResource(Res.string.cloud_auth_server)) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                                modifier = Modifier.fillMaxWidth().testTag("cloud.auth.server"),
                            )
                        }
                    } else {
                        Text(
                            stringResource(Res.string.cloud_auth_2fa_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = twoFactorCode,
                            onValueChange = {
                                twoFactorCode = it
                                errorMessage = null
                            },
                            label = { Text(stringResource(Res.string.cloud_auth_2fa_code)) },
                            leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().testTag("cloud.auth.2fa"),
                        )
                    }

                    errorMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.workColors.red,
                            modifier = Modifier.testTag("cloud.auth.error"),
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    if (busy) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        }
                    } else {
                        val submitLabel =
                            when {
                                twoFactorChallenge != null -> stringResource(Res.string.cloud_auth_submit_verify)
                                tab == AuthTab.Register -> stringResource(Res.string.cloud_auth_submit_register)
                                else -> stringResource(Res.string.cloud_auth_submit_login)
                            }
                        Button(
                            onClick = ::submit,
                            shape = RoundedCornerShape(28.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = buttonBg, contentColor = buttonInk),
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("cloud.auth.submit"),
                        ) {
                            Text(submitLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Bottom terms & server help footer
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val legalBase =
                    CloudOAuthPkce.normalizeServerUrl(
                        serverUrl.trim().takeIf { showServer && it.isNotEmpty() } ?: initialServerUrl,
                    )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (agreedTerms) primaryInk else MaterialTheme.workColors.card2)
                            .clickable {
                                agreedTerms = !agreedTerms
                                if (agreedTerms && errorMessage == termsRequiredErr) errorMessage = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (agreedTerms) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = extra.canvasBackground,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                    Text(
                        stringResource(Res.string.auth_terms_prefix),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.auth_terms_user_agreement),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = extra.accentBlue,
                        modifier = Modifier.clickable { openBrowser("$legalBase/user-agreement") },
                    )
                    Text(
                        stringResource(Res.string.auth_terms_and),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.auth_terms_privacy_policy),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = extra.accentBlue,
                        modifier = Modifier.clickable { openBrowser("$legalBase/privacy-policy") },
                    )
                }
                TextButton(
                    onClick = {
                        showServer = !showServer
                        if (showServer) stage = AuthStage.Credentials
                    },
                ) {
                    Text(
                        stringResource(Res.string.auth_help_server),
                        style = MaterialTheme.typography.bodySmall,
                        color = extra.accentBlue,
                    )
                }
            }
        }
    }
}
