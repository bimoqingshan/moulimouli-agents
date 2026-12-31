package org.astravia.android.app

import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.cloud.CloudSchedulePush
import org.astravia.android.domain.cloud.CloudState

enum class SchedulePushProblem { Permission, Unavailable, Provider, Failed, Removed, Limit, Removal }

data class SchedulePushState(val busy: Boolean = false, val problem: SchedulePushProblem? = null)

val CloudState.showSchedulePush: Boolean
    get() = authenticated && user != null && (schedulePushRoute != null || workspaceSchedules && workspaceSchedulePush)

/** Uses the installation's token independently of desktop pairing and desktop notification preferences. */
class SchedulePush(private val scope: CoroutineScope, private val cloud: CloudChatStore) {
    private val status = MutableStateFlow(SchedulePushState())
    val state = status.asStateFlow()
    private val pending = MutableStateFlow<CloudSchedulePush?>(null)
    val requested = pending.asStateFlow()
    private var provider: (suspend () -> String)? = null
    private var allowed: () -> Boolean = { false }
    private var installed = false
    private var latestToken: String? = null
    val supported get() = provider != null

    fun install(canNotify: () -> Boolean, source: (suspend () -> String)?) {
        provider = source
        allowed = canNotify
        if (installed) return
        installed = true
        scope.launch {
            var epoch = cloud.authEpoch
            cloud.state.map { auth ->
                if (pending.value?.matches(auth) == false) pending.value = null
                if (epoch != cloud.authEpoch) {
                    epoch = cloud.authEpoch
                    latestToken = null
                    status.value = SchedulePushState()
                }
                if (auth.ready && auth.authenticated && auth.user != null && auth.workspaceSchedulePush) epoch else null
            }.distinctUntilChanged().collect { owner ->
                if (owner == null) return@collect
                val auth = cloud.state.value
                if (auth.schedulePushRoute != null && !auth.schedulePushRemoving) sync(restore = true)
            }
        }
    }

    fun request(push: CloudSchedulePush) {
        if (push.matches(cloud.state.value)) pending.value = push
    }

    fun handled() { pending.value = null }
    fun denied() { status.value = SchedulePushState(problem = SchedulePushProblem.Permission) }

    fun setEnabled(enabled: Boolean) {
        if (enabled && !cloud.state.value.showSchedulePush) return
        sync(remove = !enabled)
    }

    suspend fun rotated(token: String, canNotify: () -> Boolean = allowed) {
        val original = cloud.state.value.schedulePushRoute ?: return
        val auth = cloud.state.first { it.ready && !it.loadingConversations }
        if (auth.schedulePushRoute != original || !auth.workspaceSchedulePush || auth.schedulePushRemoving || auth.user == null) return
        if (status.value.busy) latestToken = token else sync(rotated = token, canNotify = canNotify)
    }

    private fun sync(remove: Boolean = false, restore: Boolean = false, rotated: String? = null, canNotify: () -> Boolean = allowed) {
        if (status.value.busy) return
        val epoch = cloud.authEpoch
        val initial = cloud.state.value
        status.value = SchedulePushState(busy = true)
        scope.launch {
            var problem: SchedulePushProblem? = null
            try {
                if (epoch != cloud.authEpoch) return@launch
                if (remove) {
                    pending.value = null
                    cloud.disableSchedulePush()
                    return@launch
                }
                if (!canNotify()) {
                    problem = SchedulePushProblem.Permission
                    return@launch
                }
                if (restore) {
                    val registration = cloud.verifySchedulePush(checkNotNull(initial.schedulePushRoute))
                    if (!registration.registered || !registration.deliveryEnabled) {
                        problem = if (!registration.registered) SchedulePushProblem.Removed else SchedulePushProblem.Provider
                        return@launch
                    }
                }
                val token = rotated ?: provider?.invoke() ?: throw UnsupportedOperationException()
                if (epoch != cloud.authEpoch || cloud.state.value.schedulePushRoute != initial.schedulePushRoute) return@launch
                if (!canNotify()) {
                    problem = SchedulePushProblem.Permission
                    return@launch
                }
                val language = if (Locale.getDefault().language == "zh") "zh" else "en"
                cloud.enableSchedulePush(epoch, token, language)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                problem = when {
                    remove -> SchedulePushProblem.Removal
                    error is CloudApiException && error.code == 40907 -> SchedulePushProblem.Limit
                    error is CloudApiException && error.statusCode == 503 -> SchedulePushProblem.Provider
                    error is UnsupportedOperationException -> SchedulePushProblem.Unavailable
                    else -> SchedulePushProblem.Failed
                }
            } finally {
                if (epoch == cloud.authEpoch) {
                    status.value = SchedulePushState(problem = problem)
                    val token = latestToken
                    latestToken = null
                    if (token != null && !remove && cloud.state.value.schedulePushRoute != null && !cloud.state.value.schedulePushRemoving) {
                        sync(rotated = token, canNotify = canNotify)
                    }
                }
            }
        }
    }
}
