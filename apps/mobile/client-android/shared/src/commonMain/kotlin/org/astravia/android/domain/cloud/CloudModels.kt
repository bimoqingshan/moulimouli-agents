package org.astravia.android.domain.cloud

import kotlin.math.abs
import kotlin.math.roundToLong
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
data class CloudCurrencyConfig(
    val displayType: String = "USD",
    val symbol: String = "$",
    val quotaPerUnit: Double = 500_000.0,
    val usdExchangeRate: Double = 1.0,
) {
    /** Formats a raw backend quota integer into display currency (e.g. ¥88.34). */
    fun formatQuota(rawQuota: Long): String {
        if (displayType.equals("TOKENS", ignoreCase = true) || quotaPerUnit <= 0.0) {
            return rawQuota.toString()
        }
        val rate = if (usdExchangeRate > 0.0) usdExchangeRate else 1.0
        val amount = (rawQuota.toDouble() / quotaPerUnit) * rate
        return "$symbol${formatCurrencyNumber(amount)}"
    }

    /** Formats a USD amount (such as usage series credits) into display currency. */
    fun formatUsdCost(usd: Double): String {
        if (displayType.equals("TOKENS", ignoreCase = true)) {
            return formatCurrencyNumber(usd)
        }
        val rate = if (usdExchangeRate > 0.0) usdExchangeRate else 1.0
        return "$symbol${formatCurrencyNumber(usd * rate)}"
    }

    private fun formatCurrencyNumber(value: Double): String {
        val sign = if (value < 0.0) "-" else ""
        val cents = (abs(value) * 100.0).roundToLong()
        val whole = cents / 100L
        val frac = (cents % 100L).toString().padStart(2, '0')
        return "$sign$whole.$frac"
    }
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
    val currency: CloudCurrencyConfig = CloudCurrencyConfig(),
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
data class CloudAttachment(
    val kind: String,
    val name: String,
    val mimeType: String = "application/octet-stream",
    val dataUrl: String = "",
    val textContent: String = "",
)

@Serializable
data class CloudMessage(
    val id: String,
    val conversationId: String = "",
    val role: String,
    val content: String,
    val reasoning: String = "",
    val model: String = "",
    val attachments: List<CloudAttachment> = emptyList(),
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
    val defaultSystemPrompt: String = "",
    val reasoningEffort: CloudReasoningEffort = CloudReasoningEffort.Auto,
    val autoExpandThinking: Boolean = false,
    val usageSeries: CloudUsageSeries? = null,
    val usageDays: Int = 30,
    val loadingUsage: Boolean = false,
    val announcements: List<CloudAnnouncement> = emptyList(),
    val marketSkills: List<CloudMarketSkill> = emptyList(),
    val draftText: String = "",
    val lastErrorIsQuota: Boolean = false,
    val error: String? = null,
) {
    val activeModel: CloudModelOption?
        get() = models.firstOrNull { it.modelId == selectedModelId || it.id == selectedModelId } ?: models.firstOrNull()
}

@Serializable
data class CloudMarketSkill(
    val slug: String,
    val name: String,
    val description: String = "",
    val prompt: String = "",
)

@Serializable
enum class CloudReasoningEffort(val wire: String) {
    Auto("auto"),
    Low("low"),
    Medium("medium"),
    High("high"),
    ;

    companion object {
        fun fromStorage(value: String?): CloudReasoningEffort =
            entries.firstOrNull { it.name == value || it.wire == value } ?: Auto
    }
}

@Serializable
data class CloudUsagePoint(
    val date: String,
    val credits: Double = 0.0,
    val tokens: Long = 0,
    val requests: Long = 0,
)

@Serializable
data class CloudUsageSeries(
    val points: List<CloudUsagePoint> = emptyList(),
    val totalCredits: Double = 0.0,
    val totalTokens: Long = 0,
    val totalRequests: Long = 0,
    val currency: CloudCurrencyConfig = CloudCurrencyConfig(),
)

@Serializable
data class CloudAnnouncement(
    val id: String,
    val title: String = "",
    val content: String = "",
    val level: String = "info",
    val createdAt: String = "",
    val read: Boolean = false,
)

data class CloudRedeemResult(
    val quotaTokens: Long = 0,
    val budgetCost: Double = 0.0,
    val currency: CloudCurrencyConfig = CloudCurrencyConfig(),
)

const val DEFAULT_CLOUD_SERVER_URL = "https://api.moulimouli.com"
