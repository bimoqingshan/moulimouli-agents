import Foundation

public let defaultCloudServerUrl = "https://api.moulimouli.com"

public enum AppMode: String, Codable, Sendable, Equatable {
	case cloud
	case computer
}

public struct CloudUser: Equatable, Sendable {
	public var id: Int
	public var username: String
	public var nickname: String
	public var email: String
	public var avatar: String
	public var isActive: Bool
	public var createdAt: String

	public var displayName: String {
		nickname.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? username : nickname
	}

	public init(
		id: Int,
		username: String,
		nickname: String = "",
		email: String = "",
		avatar: String = "",
		isActive: Bool = true,
		createdAt: String = ""
	) {
		self.id = id
		self.username = username
		self.nickname = nickname
		self.email = email
		self.avatar = avatar
		self.isActive = isActive
		self.createdAt = createdAt
	}
}

public struct CloudSubscriptionWindow: Equatable, Sendable {
	public var kind: String
	public var limit: Int64
	public var consumed: Int64
	public var resetAt: String

	public var remaining: Int64 { max(0, limit - consumed) }

	public init(kind: String = "month", limit: Int64 = 0, consumed: Int64 = 0, resetAt: String = "") {
		self.kind = kind
		self.limit = limit
		self.consumed = consumed
		self.resetAt = resetAt
	}
}

public struct CloudCurrencyConfig: Codable, Equatable, Sendable {
	public var displayType: String
	public var symbol: String
	public var quotaPerUnit: Double
	public var usdExchangeRate: Double

	public init(
		displayType: String = "USD",
		symbol: String = "$",
		quotaPerUnit: Double = 500_000,
		usdExchangeRate: Double = 1
	) {
		self.displayType = displayType
		self.symbol = symbol
		self.quotaPerUnit = quotaPerUnit
		self.usdExchangeRate = usdExchangeRate
	}

	public func formatQuota(_ rawQuota: Int64) -> String {
		if displayType.uppercased() == "TOKENS" || quotaPerUnit <= 0 {
			return "\(rawQuota)"
		}
		let rate = usdExchangeRate > 0 ? usdExchangeRate : 1
		let amount = (Double(rawQuota) / quotaPerUnit) * rate
		return "\(symbol)\(Self.formatTwoDecimals(amount))"
	}

	public func formatUsdCost(_ usd: Double) -> String {
		if displayType.uppercased() == "TOKENS" {
			return Self.formatTwoDecimals(usd)
		}
		let rate = usdExchangeRate > 0 ? usdExchangeRate : 1
		return "\(symbol)\(Self.formatTwoDecimals(usd * rate))"
	}

	private static func formatTwoDecimals(_ value: Double) -> String {
		let sign = value < 0 ? "-" : ""
		let cents = Int64((abs(value) * 100.0).rounded())
		let whole = cents / 100
		let frac = cents % 100
		return String(format: "%@%lld.%02lld", sign, whole, frac)
	}
}

public struct CloudSubscription: Equatable, Sendable {
	public var active: Bool
	public var goEnabled: Bool
	public var tierId: String
	public var tierName: String
	public var badgeText: String
	public var description: String
	public var windows: [CloudSubscriptionWindow]
	public var expiresAt: String?
	public var currency: CloudCurrencyConfig

	public init(
		active: Bool = false,
		goEnabled: Bool = false,
		tierId: String = "",
		tierName: String = "",
		badgeText: String = "",
		description: String = "",
		windows: [CloudSubscriptionWindow] = [],
		expiresAt: String? = nil,
		currency: CloudCurrencyConfig = CloudCurrencyConfig()
	) {
		self.active = active
		self.goEnabled = goEnabled
		self.tierId = tierId
		self.tierName = tierName
		self.badgeText = badgeText
		self.description = description
		self.windows = windows
		self.expiresAt = expiresAt
		self.currency = currency
	}
}

public struct CloudModelOption: Equatable, Sendable, Identifiable {
	public var id: String
	public var modelId: String
	public var name: String
	public var vendor: String
	public var category: String
	public var reasoning: Bool
	public var contextWindow: Int

	public var displayName: String {
		name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? modelId : name
	}

	public init(
		id: String,
		modelId: String,
		name: String,
		vendor: String = "",
		category: String = "text",
		reasoning: Bool = false,
		contextWindow: Int = 0
	) {
		self.id = id
		self.modelId = modelId
		self.name = name
		self.vendor = vendor
		self.category = category
		self.reasoning = reasoning
		self.contextWindow = contextWindow
	}
}

public struct CloudConversationSummary: Codable, Equatable, Sendable, Identifiable {
	public var id: String
	public var title: String
	public var model: String
	public var systemPrompt: String
	public var pinned: Bool
	public var messageCount: Int
	public var lastMessagePreview: String
	public var createdAt: Int64
	public var updatedAt: Int64

	public init(
		id: String,
		title: String = "",
		model: String = "",
		systemPrompt: String = "",
		pinned: Bool = false,
		messageCount: Int = 0,
		lastMessagePreview: String = "",
		createdAt: Int64 = 0,
		updatedAt: Int64 = 0
	) {
		self.id = id
		self.title = title
		self.model = model
		self.systemPrompt = systemPrompt
		self.pinned = pinned
		self.messageCount = messageCount
		self.lastMessagePreview = lastMessagePreview
		self.createdAt = createdAt
		self.updatedAt = updatedAt
	}
}

public struct CloudAttachment: Equatable, Sendable, Identifiable {
	public var id: String { "\(kind)-\(name)-\(mimeType)" }
	public var kind: String
	public var name: String
	public var mimeType: String
	public var dataUrl: String
	public var textContent: String

	public init(kind: String, name: String, mimeType: String = "application/octet-stream", dataUrl: String = "", textContent: String = "") {
		self.kind = kind
		self.name = name
		self.mimeType = mimeType
		self.dataUrl = dataUrl
		self.textContent = textContent
	}
}

public struct CloudMessage: Equatable, Sendable, Identifiable {
	public var id: String
	public var conversationId: String
	public var role: String
	public var content: String
	public var reasoning: String
	public var model: String
	public var attachments: [CloudAttachment]
	public var createdAt: Int64
	public var streaming: Bool
	public var error: String?

	public init(
		id: String,
		conversationId: String = "",
		role: String,
		content: String,
		reasoning: String = "",
		model: String = "",
		attachments: [CloudAttachment] = [],
		createdAt: Int64 = 0,
		streaming: Bool = false,
		error: String? = nil
	) {
		self.id = id
		self.conversationId = conversationId
		self.role = role
		self.content = content
		self.reasoning = reasoning
		self.model = model
		self.attachments = attachments
		self.createdAt = createdAt
		self.streaming = streaming
		self.error = error
	}
}

public struct CloudOnlineDesktop: Equatable, Sendable, Identifiable {
	public var id: String { deviceId }
	public var deviceId: String
	public var deviceName: String
	public var osLabel: String
	public var desktopIdentityKey: String
	public var lanEndpoints: [String]
	public var relayBaseUrl: String
	public var runningSessions: Int
	public var lastSeenAt: Int64

	public init(
		deviceId: String,
		deviceName: String,
		osLabel: String = "",
		desktopIdentityKey: String = "",
		lanEndpoints: [String] = [],
		relayBaseUrl: String = "",
		runningSessions: Int = 0,
		lastSeenAt: Int64 = 0
	) {
		self.deviceId = deviceId
		self.deviceName = deviceName
		self.osLabel = osLabel
		self.desktopIdentityKey = desktopIdentityKey
		self.lanEndpoints = lanEndpoints
		self.relayBaseUrl = relayBaseUrl
		self.runningSessions = runningSessions
		self.lastSeenAt = lastSeenAt
	}
}

public struct CloudPairRequestState: Equatable, Sendable {
	public var requestId: String
	public var targetDeviceId: String
	public var status: String
	public var inviteUri: String?

	public init(requestId: String, targetDeviceId: String, status: String, inviteUri: String? = nil) {
		self.requestId = requestId
		self.targetDeviceId = targetDeviceId
		self.status = status
		self.inviteUri = inviteUri
	}
}

public enum CloudAuthResult: Equatable, Sendable {
	case authenticated(accessToken: String, refreshToken: String)
	case twoFactorRequired(challenge: String)
}

public struct CloudAPIError: Error, Equatable, Sendable, LocalizedError {
	public var statusCode: Int
	public var code: Int
	public var message: String

	public var errorDescription: String? { message }

	public init(statusCode: Int, code: Int, message: String) {
		self.statusCode = statusCode
		self.code = code
		self.message = message
	}
}

public enum CloudReasoningEffort: String, CaseIterable, Codable, Sendable, Equatable, Identifiable {
	case auto
	case low
	case medium
	case high

	public var id: String { rawValue }
}

public struct CloudUsagePoint: Equatable, Sendable, Identifiable {
	public var id: String { date }
	public var date: String
	public var credits: Double
	public var tokens: Int64
	public var requests: Int64

	public init(date: String, credits: Double = 0, tokens: Int64 = 0, requests: Int64 = 0) {
		self.date = date
		self.credits = credits
		self.tokens = tokens
		self.requests = requests
	}
}

public struct CloudUsageSeries: Equatable, Sendable {
	public var points: [CloudUsagePoint]
	public var totalCredits: Double
	public var totalTokens: Int64
	public var totalRequests: Int64
	public var currency: CloudCurrencyConfig

	public init(
		points: [CloudUsagePoint] = [],
		totalCredits: Double = 0,
		totalTokens: Int64 = 0,
		totalRequests: Int64 = 0,
		currency: CloudCurrencyConfig = CloudCurrencyConfig()
	) {
		self.points = points
		self.totalCredits = totalCredits
		self.totalTokens = totalTokens
		self.totalRequests = totalRequests
		self.currency = currency
	}
}

public struct CloudAnnouncement: Equatable, Sendable, Identifiable {
	public var id: String
	public var title: String
	public var content: String
	public var level: String
	public var createdAt: String
	public var read: Bool

	public init(id: String, title: String = "", content: String = "", level: String = "info", createdAt: String = "", read: Bool = false) {
		self.id = id
		self.title = title
		self.content = content
		self.level = level
		self.createdAt = createdAt
		self.read = read
	}
}

public struct CloudRedeemResult: Equatable, Sendable {
	public var quotaTokens: Int64
	public var budgetCost: Double
	public var currency: CloudCurrencyConfig

	public init(quotaTokens: Int64 = 0, budgetCost: Double = 0, currency: CloudCurrencyConfig = CloudCurrencyConfig()) {
		self.quotaTokens = quotaTokens
		self.budgetCost = budgetCost
		self.currency = currency
	}
}

public struct CloudMarketSkill: Codable, Equatable, Sendable, Identifiable {
	public var id: String { slug }
	public var slug: String
	public var name: String
	public var description: String
	public var prompt: String

	public init(slug: String, name: String, description: String = "", prompt: String = "") {
		self.slug = slug
		self.name = name
		self.description = description
		self.prompt = prompt
	}
}
