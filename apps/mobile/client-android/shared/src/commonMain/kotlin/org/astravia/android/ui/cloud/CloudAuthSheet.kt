package org.astravia.android.ui.cloud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.domain.cloud.CloudAuthResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_auth_2fa_code
import org.astravia.android.resources.cloud_auth_2fa_hint
import org.astravia.android.resources.cloud_auth_code_required
import org.astravia.android.resources.cloud_auth_nickname
import org.astravia.android.resources.cloud_auth_or_password
import org.astravia.android.resources.cloud_auth_password
import org.astravia.android.resources.cloud_auth_password_short
import org.astravia.android.resources.cloud_auth_quick_browser
import org.astravia.android.resources.cloud_auth_quick_failed
import org.astravia.android.resources.cloud_auth_quick_reopen
import org.astravia.android.resources.cloud_auth_quick_waiting
import org.astravia.android.resources.cloud_auth_required
import org.astravia.android.resources.cloud_auth_server
import org.astravia.android.resources.cloud_auth_server_toggle
import org.astravia.android.resources.cloud_auth_submit_login
import org.astravia.android.resources.cloud_auth_submit_register
import org.astravia.android.resources.cloud_auth_submit_verify
import org.astravia.android.resources.cloud_auth_tab_login
import org.astravia.android.resources.cloud_auth_tab_register
import org.astravia.android.resources.cloud_auth_title_2fa
import org.astravia.android.resources.cloud_auth_title_login
import org.astravia.android.resources.cloud_auth_title_register
import org.astravia.android.resources.cloud_auth_username
import org.astravia.android.ui.design.AstraviaSheet
import org.astravia.android.ui.design.GlassCapsuleButton
import org.astravia.android.ui.design.form.Picker
import org.astravia.android.ui.design.form.Segment
import org.astravia.android.ui.work.workColors

private enum class AuthTab { Login, Register }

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
    var tab by remember { mutableStateOf(AuthTab.Login) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf(initialServerUrl) }
    var showServer by remember { mutableStateOf(false) }
    var twoFactorChallenge by remember { mutableStateOf<String?>(null) }
    var twoFactorCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingBrowserUrl by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember(initialError) { mutableStateOf(initialError) }

    val requiredErr = stringResource(Res.string.cloud_auth_required)
    val shortPwdErr = stringResource(Res.string.cloud_auth_password_short)
    val codeErr = stringResource(Res.string.cloud_auth_code_required)
    val browserOpenFailedErr = stringResource(Res.string.cloud_auth_quick_failed)

    fun startQuickAuth() {
        val starter = onStartBrowserOAuth ?: return
        errorMessage = null
        val targetServer = serverUrl.trim().takeIf { showServer && it.isNotEmpty() }
        val authorizeUrl = starter(targetServer)
        val launched = openBrowser(authorizeUrl)
        if (launched) {
            pendingBrowserUrl = authorizeUrl
        } else {
            pendingBrowserUrl = null
            errorMessage = browserOpenFailedErr
        }
    }

    val title =
        when {
            twoFactorChallenge != null -> stringResource(Res.string.cloud_auth_title_2fa)
            tab == AuthTab.Register -> stringResource(Res.string.cloud_auth_title_register)
            else -> stringResource(Res.string.cloud_auth_title_login)
        }

    fun submit() {
        if (busy) return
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

    AstraviaSheet(onDismiss = onDismiss, title = title, expanded = true) { _ ->
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (twoFactorChallenge == null) {
                if (onStartBrowserOAuth != null && tab == AuthTab.Login) {
                    GlassCapsuleButton(
                        text = stringResource(Res.string.cloud_auth_quick_browser),
                        icon = Icons.Outlined.OpenInBrowser,
                        prominent = true,
                        enabled = !busy,
                        onClick = ::startQuickAuth,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "cloud.auth.quickBrowser",
                    )
                    AnimatedVisibility(pendingBrowserUrl != null) {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                stringResource(Res.string.cloud_auth_quick_waiting),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { pendingBrowserUrl?.let { openBrowser(it) } }) {
                                Text(stringResource(Res.string.cloud_auth_quick_reopen))
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HorizontalDivider(Modifier.weight(1f))
                        Text(
                            stringResource(Res.string.cloud_auth_or_password),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(Modifier.weight(1f))
                    }
                }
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
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth().testTag("cloud.auth.nickname"),
                    )
                }
                TextButton(
                    onClick = { showServer = !showServer },
                    modifier = Modifier.align(Alignment.Start),
                ) {
                    Text(stringResource(Res.string.cloud_auth_server_toggle))
                }
                AnimatedVisibility(showServer) {
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text(stringResource(Res.string.cloud_auth_server)) },
                        singleLine = true,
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
                    singleLine = true,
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

            Spacer(Modifier.height(4.dp))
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
                GlassCapsuleButton(
                    text = submitLabel,
                    prominent = true,
                    onClick = ::submit,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "cloud.auth.submit",
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
