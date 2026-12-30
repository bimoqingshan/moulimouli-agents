package org.astravia.android.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.remote.RemotePush
import org.astravia.android.domain.work.DesktopMirror

enum class PushProblem { Permission, Unavailable, Connect, Failed, Removal }

data class PushState(val busy: Boolean = false, val problem: PushProblem? = null)

/** One opt-in per signed-in phone and computer. Provider tokens are never persisted here. */
class DesktopPush(
    private val scope: CoroutineScope,
    private val cloud: CloudChatStore,
    private val mirror: DesktopMirror,
) {
    private val status = MutableStateFlow(PushState())
    val state = status.asStateFlow()
    private val pending = MutableStateFlow<RemotePush?>(null)
    val requested = pending.asStateFlow()
    private var provider: (suspend () -> String)? = null
    private var started = false

    private data class Connection(val authenticated: Boolean, val userId: Int?, val paired: Boolean, val route: String?)

    fun install(source: (suspend () -> String)?) {
        provider = source
        if (started) return
        started = true
        scope.launch {
            combine(cloud.state, mirror.state) { auth, desktop ->
                if (!auth.ready || !desktop.ready) null
                else Connection(auth.authenticated, auth.user?.id, desktop.paired, desktop.link.desktop?.pushRoute?.takeIf { desktop.online })
            }.distinctUntilChanged().collect { connection ->
                if (connection == null) return@collect
                val saved = cloud.state.value.pushRoute
                val differentComputer = connection.route != null && connection.route != saved
                if (!connection.paired || !connection.authenticated || differentComputer) pending.value = null
                if (!connection.authenticated || connection.userId == null || saved == null) return@collect
                if (!connection.paired || differentComputer) {
                    setEnabled(false)
                } else if (connection.route == saved) {
                    setEnabled(true)
                }
            }
        }
    }

    fun request(push: RemotePush) {
        val auth = cloud.state.value
        if (mirror.state.value.paired && (!auth.ready || auth.authenticated) && push.route == auth.pushRoute) pending.value = push
    }

    fun handled() { pending.value = null }

    fun denied() { status.update { it.copy(problem = PushProblem.Permission) } }

    fun setEnabled(enabled: Boolean) {
        if (status.value.busy) return
        status.value = PushState(busy = true)
        scope.launch {
            val auth = cloud.state.value
            val route = mirror.state.value.run { link.desktop?.pushRoute?.takeIf { online } }
            var problem: PushProblem? = null
            try {
                if (!enabled) {
                    cloud.removePush()
                    pending.value = null
                    if (route != null && route == auth.pushRoute) mirror.configurePush(route, false)
                } else if (route == null || !auth.authenticated || auth.user == null) {
                    problem = PushProblem.Connect
                } else {
                    val token = provider?.invoke() ?: throw UnsupportedOperationException()
                    check(cloud.state.value.user?.id == auth.user.id && mirror.state.value.link.desktop?.pushRoute == route)
                    cloud.enablePush(route, token) { mirror.configurePush(route, true) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: UnsupportedOperationException) {
                problem = PushProblem.Unavailable
            } catch (error: Exception) {
                problem = if (!enabled && cloud.state.value.pushRoute != null) PushProblem.Removal else PushProblem.Failed
            } finally {
                status.value = PushState(problem = problem)
            }
        }
    }

    suspend fun rotated(token: String) {
        val route = cloud.state.value.pushRoute ?: return
        if (cloud.state.value.user == null || status.value.busy) return
        try {
            cloud.enablePush(route, token) {}
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            status.update { it.copy(problem = PushProblem.Failed) }
        }
    }
}
