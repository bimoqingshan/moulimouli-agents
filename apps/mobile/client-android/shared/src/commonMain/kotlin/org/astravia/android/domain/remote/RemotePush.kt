package org.astravia.android.domain.remote

/** Untrusted delivery data may only navigate after matching the current pairing. */
@ConsistentCopyVisibility
data class RemotePush private constructor(val route: String, val kind: String, val sessionId: String?) {
    fun matches(registered: String?, current: String?, approvals: Boolean): Boolean =
        route == registered && route == current && (kind != "approval" || approvals)

    companion object {
        private val routePattern = Regex("pr_[0-9a-f]{32}")
        private val sessionPattern = Regex("[0-9a-f]{24}")

        fun validRoute(value: String): Boolean = routePattern.matches(value)

        fun read(data: Map<String, String>): RemotePush? {
            val route = data["route"]?.takeIf(::validRoute) ?: return null
            val id = data["sessionId"].orEmpty()
            return when (val kind = data["kind"]) {
                "approval" -> if (id.isEmpty()) RemotePush(route, kind, null) else null
                "waiting", "failed", "completed" -> if (sessionPattern.matches(id)) RemotePush(route, kind, id) else null
                else -> null
            }
        }
    }
}
