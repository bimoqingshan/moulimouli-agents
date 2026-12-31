package org.astravia.android.domain.cloud

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable
import org.astravia.android.domain.work.PromptAttachment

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
    val mediaModes: List<String> = emptyList(),
) {
    val displayName: String
        get() = name.ifBlank { modelId }
}

@Serializable
enum class CloudAgentMode(val wire: String) {
    Agent("agent"),
    Image("image"),
    Video("video"),
    Slides("slides"),
}

@Serializable
data class CloudMediaOptions(
    val imageModel: String = "",
    val videoModel: String = "",
    val aspectRatio: String = "1:1",
    val durationSeconds: Int = 5,
)

@Serializable
data class CloudToolCallRecord(
    val id: String,
    val name: String,
    val status: String = "running",
    val summary: String = "",
    val progress: Double = 0.0,
    val taskId: String = "",
    val error: String = "",
)

data class CloudMediaTaskPollResult(
    val status: String,
    val progress: Double = 0.0,
    val attachment: CloudAttachment? = null,
    val error: String = "",
)

sealed interface CloudAgentEvent {
    data class Thinking(val delta: String) : CloudAgentEvent
    data class Text(val delta: String) : CloudAgentEvent
    data class ToolCall(val id: String, val name: String, val label: String) : CloudAgentEvent
    data class ToolProgress(
        val id: String,
        val name: String,
        val status: String,
        val progress: Double,
        val taskId: String,
        val detail: String,
    ) : CloudAgentEvent
    data class ToolResult(
        val id: String,
        val name: String,
        val ok: Boolean,
        val summary: String,
        val error: String,
    ) : CloudAgentEvent
    data class Artifact(val attachment: CloudAttachment) : CloudAgentEvent
    data class Done(val finishReason: String) : CloudAgentEvent
    data class Error(val code: Int, val message: String) : CloudAgentEvent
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
    val workspaceId: String = "",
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
    val assetId: String = "",
    val assetUrl: String = "",
    val title: String = "",
    val taskId: String = "",
    val protocol: String = "",
    val status: String = "",
    val durationSeconds: Int = 0,
    val pageCount: Int = 0,
    val previewAssetId: String = "",
    val previewUrl: String = "",
    val sizeBytes: Long = 0L,
    val textStatus: String = "",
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
    val toolCalls: List<CloudToolCallRecord> = emptyList(),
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

enum class CloudDraftResult { Accepted, NoModel, UploadFailed, TooLarge, Cancelled }

const val MAX_CLOUD_ATTACHMENTS = 4

enum class CloudTurnFailure { Fork, Stop }

data class CloudState(
    val pushRoute: String? = null,
    val schedulePushRoute: String? = null,
    val schedulePushRemoving: Boolean = false,
    val scheduleRemovalFailed: Boolean = false,
    val pushRemovalFailed: Boolean = false,
    val ready: Boolean = false,
    val serverUrl: String = DEFAULT_CLOUD_SERVER_URL,
    val authenticated: Boolean = false,
    val user: CloudUser? = null,
    val subscription: CloudSubscription? = null,
    val models: List<CloudModelOption> = emptyList(),
    val selectedModelId: String = "",
    val defaultTextModelId: String = "",
    val conversations: List<CloudConversationSummary> = emptyList(),
    val workspaces: List<CloudWorkspace>? = null,
    val workspaceFilterId: String = "",
    val workspaceFiles: Boolean = false,
    val workspaceGit: Boolean = false,
    val workspaceRun: Boolean = false,
    val workspaceSchedules: Boolean = false,
    val workspaceSchedulePush: Boolean = false,
    val scheduleEnabled: Boolean = false,
    val scheduleUnread: Map<String, Int> = emptyMap(),
    val scheduleRefreshFailed: Boolean = false,
    val conversationOffset: Int? = null,
    val conversationsFailed: Boolean = false,
    val workspaceSaving: Boolean = false,
    val activeDetails: CloudConversationSummary? = null,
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
    val cloudResources: List<CloudResourceAsset> = emptyList(),
    val loadingResources: Boolean = false,
    val resourcesError: String? = null,
    val draftText: String = "",
    val draftAttachments: List<PromptAttachment> = emptyList(),
    val workspaceAttachments: Map<String, CloudAttachment> = emptyMap(),
    val preparingDraft: Boolean = false,
    val lastErrorIsQuota: Boolean = false,
    val turnFailure: CloudTurnFailure? = null,
    val agentMode: CloudAgentMode = CloudAgentMode.Agent,
    val mediaOptions: CloudMediaOptions = CloudMediaOptions(),
    val webSearchEnabled: Boolean = true,
    val error: String? = null,
) {
    val activeChat get() = activeDetails?.takeIf { it.id == activeConversationId }
        ?: conversations.firstOrNull { !loadingMessages && it.id == activeConversationId }
    val activeWorkspaceId get() = if (activeConversationId == null) workspaceFilterId else activeChat?.workspaceId.orEmpty()

    val textModels: List<CloudModelOption>
        get() = models.filter { it.category == "text" }

    val imageModels: List<CloudModelOption>
        get() = models.filter { it.category == "image" }

    val videoModels: List<CloudModelOption>
        get() = models.filter { it.category == "video" }

    val activeModel: CloudModelOption?
        get() =
            models.firstOrNull { it.modelId == selectedModelId || it.id == selectedModelId }
                ?: textModels.firstOrNull()
                ?: models.firstOrNull()

    val activeDefaultTextModel: CloudModelOption?
        get() =
            models.firstOrNull { it.modelId == defaultTextModelId || it.id == defaultTextModelId }
                ?: activeModel?.takeIf { it.category == "text" }
                ?: textModels.firstOrNull()

    val activeDefaultImageModel: CloudModelOption?
        get() =
            imageModels.firstOrNull { it.modelId == mediaOptions.imageModel || it.id == mediaOptions.imageModel }
                ?: imageModels.firstOrNull()

    val activeDefaultVideoModel: CloudModelOption?
        get() =
            videoModels.firstOrNull { it.modelId == mediaOptions.videoModel || it.id == mediaOptions.videoModel }
                ?: videoModels.firstOrNull()
}

data class CloudModelVendorGroup(
    val vendor: String,
    val models: List<CloudModelOption>,
)

object CloudModelCatalogGrouper {
    fun inferVendor(model: CloudModelOption): String {
        val explicit = model.vendor.trim()
        if (explicit.isNotEmpty()) return normalizeVendorDisplay(explicit)
        val id = model.modelId.lowercase()
        val name = model.name.lowercase()
        val combined = "$id $name"
        return when {
            "/" in model.modelId -> normalizeVendorDisplay(model.modelId.substringBefore("/"))
            combined.contains("minimax") || combined.contains("hailuo") || combined.contains("海螺") -> "MiniMax"
            combined.contains("kling") || combined.contains("可灵") -> "Kling"
            combined.contains("seedance") || combined.contains("seedream") || combined.contains("doubao") || combined.contains("jimeng") || combined.contains("即梦") -> "ByteDance"
            combined.contains("deepseek") -> "DeepSeek"
            combined.contains("gpt") || combined.contains("openai") || combined.contains("sora") || id.startsWith("o1") || id.startsWith("o3") || id.startsWith("o4") -> "OpenAI"
            combined.contains("claude") || combined.contains("anthropic") -> "Anthropic"
            combined.contains("gemini") || combined.contains("veo") || combined.contains("nano-banana") || combined.contains("banana") || combined.contains("imagen") -> "Google"
            combined.contains("qwen") || combined.contains("happywan") || combined.contains("wan") || combined.contains("通义") || combined.contains("万相") -> "Alibaba"
            combined.contains("glm") || combined.contains("zhipu") || combined.contains("智谱") -> "Zhipu"
            combined.contains("kimi") || combined.contains("moonshot") -> "Moonshot"
            combined.contains("vidu") -> "Vidu"
            combined.contains("pixverse") -> "PixVerse"
            combined.contains("flux") -> "FLUX"
            combined.contains("midjourney") -> "Midjourney"
            combined.contains("grok") || combined.contains("xai") -> "xAI"
            combined.contains("llama") || combined.contains("meta") -> "Meta"
            combined.contains("mistral") -> "Mistral"
            combined.contains("muse") -> "Muse"
            combined.contains("magi") -> "Magi"
            else -> ""
        }
    }

    private fun normalizeVendorDisplay(raw: String): String {
        val trimmed = raw.trim()
        return when (trimmed.lowercase()) {
            "openai" -> "OpenAI"
            "anthropic" -> "Anthropic"
            "google" -> "Google"
            "deepseek" -> "DeepSeek"
            "minimax", "hailuo" -> "MiniMax"
            "kling" -> "Kling"
            "bytedance", "doubao", "volcengine", "seedance", "seedream" -> "ByteDance"
            "alibaba", "qwen", "dashscope", "aliyun" -> "Alibaba"
            "zhipu", "glm" -> "Zhipu"
            "moonshot", "kimi" -> "Moonshot"
            "xai", "x-ai" -> "xAI"
            "meta" -> "Meta"
            "mistral" -> "Mistral"
            "vidu" -> "Vidu"
            "pixverse" -> "PixVerse"
            "flux", "black-forest-labs" -> "FLUX"
            "midjourney" -> "Midjourney"
            else -> trimmed
        }
    }

    fun groupByVendor(
        models: List<CloudModelOption>,
        query: String = "",
        otherVendorLabel: String = "Other",
    ): List<CloudModelVendorGroup> {
        val needle = query.trim().lowercase()
        val filtered =
            if (needle.isEmpty()) {
                models
            } else {
                models.filter { m ->
                    val vendor = inferVendor(m)
                    m.modelId.lowercase().contains(needle) ||
                        m.displayName.lowercase().contains(needle) ||
                        vendor.lowercase().contains(needle)
                }
            }
        if (filtered.isEmpty()) return emptyList()
        val map = linkedMapOf<String, MutableList<CloudModelOption>>()
        for (model in filtered) {
            val vendor = inferVendor(model).ifBlank { otherVendorLabel }
            map.getOrPut(vendor) { mutableListOf() }.add(model)
        }
        return map.entries
            .sortedWith(
                compareBy<Map.Entry<String, MutableList<CloudModelOption>>> { it.key == otherVendorLabel }
                    .thenBy { it.key.lowercase() },
            )
            .map { (vendor, list) -> CloudModelVendorGroup(vendor = vendor, models = list) }
    }
}

@Serializable
data class CloudMarketSkill(
    val slug: String,
    val name: String,
    val type: String = "skill",
    val description: String = "",
    val prompt: String = "",
    val category: String = "",
    val author: String = "",
    val version: String = "",
    val tags: List<String> = emptyList(),
    val downloadCount: Int = 0,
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

data class CloudResourceAsset(
    val id: String,
    val conversationId: String = "",
    val conversationTitle: String = "",
    val kind: String = "file",
    val category: String = "other",
    val name: String,
    val title: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val assetUrl: String = "",
    val previewUrl: String = "",
    val dataUrl: String = "",
    val textContent: String = "",
    val pageCount: Int = 0,
    val durationSeconds: Int = 0,
    val createdAt: Long = 0L,
    val deletable: Boolean = false,
) {
    /** A project link protects the original from deletion without making it an inline message. */
    val hasOriginal get() = deletable || id.startsWith("casset_")
}

data class CloudResourceListResult(
    val assets: List<CloudResourceAsset> = emptyList(),
    val total: Int = 0,
    val counts: Map<String, Int> = emptyMap(),
)

data class CloudMemoryState(
    val enabled: Boolean = false,
    val content: String = "",
    val updatedAt: Long = 0L,
)

const val DEFAULT_CLOUD_SERVER_URL = "https://api.moulimouli.com"
