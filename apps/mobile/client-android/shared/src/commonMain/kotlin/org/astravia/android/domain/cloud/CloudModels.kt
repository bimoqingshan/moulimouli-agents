package org.astravia.android.domain.cloud

import kotlinx.serialization.Serializable

/** Top-level mode of the mobile app: direct cloud chat vs remote-controlling a desktop. */
enum class AppMode {
    Cloud,
    Computer,
    ;

    companion object {
        fun fromStorage(value: String?): AppMode? =
            entries.firstOrNull { it.name == value }
    }
}

@Serializable
data class CloudUser(
    val id: Int,
    val username: String,
    val nickname: String = "",
    val email: String = "",
    val avatar: String = "",
    val isActive: Boolean = true,
    val createdAt: String = "",
) {
    val displayName: String
        get() = nickname.ifBlank { username }
}

@Serializable
data class CloudSubscriptionWindow(
    val kind: String = "month",
    val limit: Long = 0,
    val consumed: Long = 0,
    val resetAt: String = "",
) {
    val remaining: Long
        get() = (limit - consumed).coerceAtLeast(0)
}

@Serializable
data class CloudSubscription(
    val active: Boolean = false,
    val goEnabled: Boolean = false,
    val tierId: String = "",
    val tierName: String = "",
    val badgeText: String = "",
    val description: String = "",
    val windows: List<CloudSubscriptionWindow> = emptyList(),
    val expiresAt: String? = null,
)

@Serializable
data class CloudModelOption(
    val id: String,
    val modelId: String,
    val name: String,
    val vendor: String = "",
    val category: String = "text",
    val reasoning: Boolean = false,
    val contextWindow: Int = 0,
) {
    val displayName: String
        get() = name.ifBlank { modelId }
}

@Serializable
data class CloudConversationSummary(
    val id: String,
    val title: String = "",
    val model: String = "",
    val systemPrompt: String = "",
    val pinned: Boolean = false,
    val messageCount: Int = 0,
    val lastMessagePreview: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
data class CloudMessage(
    val id: String,
    val conversationId: String = "",
    val role: String,
    val content: String,
    val reasoning: String = "",
    val model: String = "",
    val createdAt: Long = 0,
    val streaming: Boolean = false,
    val error: String? = null,
)

@Serializable
data class CloudOnlineDesktop(
    val deviceId: String,
    val deviceName: String,
    val osLabel: String = "",
    val desktopIdentityKey: String = "",
    val lanEndpoints: List<String> = emptyList(),
    val relayBaseUrl: String = "",
    val runningSessions: Int = 0,
    val lastSeenAt: Long = 0,
)

data class CloudPairRequestState(
    val requestId: String,
    val targetDeviceId: String,
    val status: String,
    val inviteUri: String? = null,
)

sealed interface CloudAuthResult {
    data class Authenticated(
        val accessToken: String,
        val refreshToken: String,
    ) : CloudAuthResult

    data class TwoFactorRequired(
        val challenge: String,
    ) : CloudAuthResult
}

data class CloudState(
    val ready: Boolean = false,
    val serverUrl: String = DEFAULT_CLOUD_SERVER_URL,
    val authenticated: Boolean = false,
    val user: CloudUser? = null,
    val subscription: CloudSubscription? = null,
    val models: List<CloudModelOption> = emptyList(),
    val selectedModelId: String = "",
    val conversations: List<CloudConversationSummary> = emptyList(),
    val activeConversationId: String? = null,
    val messages: List<CloudMessage> = emptyList(),
    val streaming: Boolean = false,
    val loadingConversations: Boolean = false,
    val loadingMessages: Boolean = false,
    val onlineDesktops: List<CloudOnlineDesktop> = emptyList(),
    val pairingDesktopId: String? = null,
    val error: String? = null,
) {
    val activeModel: CloudModelOption?
        get() = models.firstOrNull { it.modelId == selectedModelId || it.id == selectedModelId } ?: models.firstOrNull()
}

const val DEFAULT_CLOUD_SERVER_URL = "https://api.moulimouli.com"
