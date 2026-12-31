import Foundation

public protocol CloudAPI: Sendable {
	func login(serverUrl: String, username: String, password: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult
	func login2FA(serverUrl: String, challenge: String, code: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult
	func register(serverUrl: String, username: String, password: String, nickname: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult
	func refresh(serverUrl: String, refreshToken: String) async throws -> (accessToken: String, refreshToken: String)
	func exchangeOAuthCode(serverUrl: String, code: String, codeVerifier: String) async throws -> (accessToken: String, refreshToken: String)
	func createWebHandoffUrl(serverUrl: String, accessToken: String, next: String) async throws -> String
	func logout(serverUrl: String, accessToken: String, refreshToken: String?) async
	func fetchMe(serverUrl: String, accessToken: String) async throws -> CloudUser
	func updateProfile(serverUrl: String, accessToken: String, nickname: String) async throws -> CloudUser
	func changePassword(serverUrl: String, accessToken: String, oldPassword: String, newPassword: String) async throws
	func fetchSubscription(serverUrl: String, accessToken: String) async throws -> CloudSubscription
	func redeemCode(serverUrl: String, accessToken: String, code: String) async throws -> CloudRedeemResult
	func fetchUsageSeries(serverUrl: String, accessToken: String, days: Int) async throws -> CloudUsageSeries
	func fetchAnnouncements(serverUrl: String, accessToken: String) async throws -> [CloudAnnouncement]
	func markAnnouncementRead(serverUrl: String, accessToken: String, announcementId: String) async throws
	func fetchModels(serverUrl: String, accessToken: String) async throws -> [CloudModelOption]
	func fetchMarketSkills(serverUrl: String, accessToken: String) async throws -> [CloudMarketSkill]
	func generateImage(serverUrl: String, accessToken: String, model: String, prompt: String, aspectRatio: String) async throws -> CloudAttachment
	func listConversations(serverUrl: String, accessToken: String, workspaceId: String?, offset: Int) async throws -> CloudConversationPage
	func saveWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace?, draft: CloudWorkspaceDraft) async throws -> CloudWorkspace
	func deleteWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace, deleteFiles: Bool, deleteGit: Bool) async throws
	func gitStatus(serverUrl: String, accessToken: String, workspaceId: String) async throws -> CloudGitStatus
	func gitChange(serverUrl: String, accessToken: String, workspaceId: String, path: String, source: CloudGitSource) async throws -> CloudGitPreview
	func commitGit(serverUrl: String, accessToken: String, workspaceId: String, snapshot: String, message: String) async throws -> CloudGitCommit
	func gitCommit(serverUrl: String, accessToken: String, workspaceId: String, oid: String) async throws -> CloudGitRevision
	func gitBundle(serverUrl: String, accessToken: String, workspaceId: String, head: String) async throws -> Data
	func listProjectFiles(serverUrl: String, accessToken: String, workspaceId: String) async throws -> [CloudProjectFile]
	func readProjectFile(serverUrl: String, accessToken: String, file: CloudProjectFile) async throws -> CloudProjectDocument
	func runProjectScript(serverUrl: String, accessToken: String, file: CloudProjectFile, stdin: String, files: [CloudProjectFile]) async throws -> CloudScriptResult
	func listSchedules(serverUrl: String, accessToken: String, workspaceId: String) async throws -> [CloudScriptSchedule]
	func fetchScheduleReminders(serverUrl: String, accessToken: String) async throws -> CloudScheduleReminders
	func schedulePushStatus(serverUrl: String, accessToken: String, route: String) async throws -> CloudSchedulePushStatus
	func registerSchedulePush(serverUrl: String, accessToken: String, route: String, token: String, language: String) async throws -> CloudSchedulePushStatus
	func removeSchedulePush(serverUrl: String, accessToken: String, route: String) async throws -> CloudSchedulePushStatus
	func createSchedule(serverUrl: String, accessToken: String, draft: CloudScheduleDraft) async throws -> CloudScriptSchedule
	func updateSchedule(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule, nextAt: Int64?) async throws -> CloudScriptSchedule
	func deleteSchedule(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule) async throws
	func listScheduleRuns(serverUrl: String, accessToken: String, schedule: CloudScriptSchedule) async throws -> [CloudScheduleRun]
	func markScheduleRunRead(serverUrl: String, accessToken: String, run: CloudScheduleRun) async throws
	func saveProjectFile(serverUrl: String, accessToken: String, workspaceId: String, write: CloudProjectWrite) async throws -> CloudProjectFile
	func deleteProjectFile(serverUrl: String, accessToken: String, file: CloudProjectFile) async throws
	func moveConversation(serverUrl: String, accessToken: String, conversation: CloudConversationSummary, to workspaceId: String?) async throws -> CloudConversationSummary
	func createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String, workspaceId: String?) async throws -> CloudConversationSummary
	func getConversation(serverUrl: String, accessToken: String, conversationId: String) async throws -> (CloudConversationSummary, [CloudMessage])
	func updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, systemPrompt: String?, pinned: Bool?) async throws -> CloudConversationSummary
	func deleteConversation(serverUrl: String, accessToken: String, conversationId: String) async throws
	func appendMessages(serverUrl: String, accessToken: String, conversationId: String, messages: [CloudMessage]) async throws -> (CloudConversationSummary, [CloudMessage])
	func forkConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String) async throws -> (CloudConversationSummary, [CloudMessage])
	func truncateConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String) async throws -> CloudConversationSummary
	func listOnlineDesktops(serverUrl: String, accessToken: String) async throws -> [CloudOnlineDesktop]
	func requestDesktopPair(serverUrl: String, accessToken: String, targetDeviceId: String, mobileDeviceId: String, mobileDeviceName: String, mobileIdentityKey: String) async throws -> CloudPairRequestState
	func pollDesktopPairRequest(serverUrl: String, accessToken: String, requestId: String) async throws -> CloudPairRequestState
	func streamChatCompletion(
		serverUrl: String,
		accessToken: String,
		model: String,
		messages: [CloudMessage],
		systemPrompt: String,
		reasoningEffort: CloudReasoningEffort,
		onDelta: @MainActor (String) -> Void,
		onReasoningDelta: @MainActor (String) -> Void
	) async throws
	func streamCloudAgentRun(
		serverUrl: String,
		accessToken: String,
		conversationId: String?,
		workspaceId: String?,
		model: String,
		mode: CloudAgentMode,
		messages: [CloudMessage],
		systemPrompt: String,
		reasoningEffort: CloudReasoningEffort,
		webSearchEnabled: Bool,
		mediaOptions: CloudMediaOptions,
		userMessageId: String,
		assistantMessageId: String,
		onEvent: @MainActor (CloudAgentEvent) -> Void
	) async throws
	func cancelCloudAgentRun(serverUrl: String, accessToken: String, assistantMessageId: String) async throws -> String
	func pollMediaTask(
		serverUrl: String,
		accessToken: String,
		taskId: String,
		protocolName: String,
		conversationId: String?
	) async throws -> CloudMediaTaskPollResult
	func listCloudResources(
		serverUrl: String,
		accessToken: String,
		category: String,
		query: String,
		limit: Int,
		offset: Int
	) async throws -> CloudResourceListResult
	func deleteCloudResource(
		serverUrl: String,
		accessToken: String,
		assetId: String
	) async throws
	func uploadCloudAsset(
		serverUrl: String,
		accessToken: String,
		conversationId: String?,
		kind: String,
		name: String,
		mimeType: String,
		data: Data
	) async throws -> CloudUploadedAsset
	func downloadCloudBytes(url: String, accessToken: String?) async throws -> Data
	func deleteAccount(serverUrl: String, accessToken: String, password: String) async throws
	func registerPush(serverUrl: String, accessToken: String, route: String, token: String) async throws -> Bool
	func removePush(serverUrl: String, accessToken: String, route: String) async throws
	func fetchCloudMemory(serverUrl: String, accessToken: String) async throws -> CloudMemoryState
	func updateCloudMemory(serverUrl: String, accessToken: String, enabled: Bool, content: String) async throws -> CloudMemoryState
	func submitReport(
		serverUrl: String,
		accessToken: String,
		category: String,
		conversationId: String?,
		messageId: String?,
		reason: String,
		detail: String,
		platform: String
	) async throws
}

extension CloudAPI {
	public func cancelCloudAgentRun(serverUrl: String, accessToken: String, assistantMessageId: String) async throws -> String {
		throw CloudAPIError(statusCode: 0, code: -1, message: "Cloud agent cancellation unsupported")
	}
	public func generateImage(serverUrl: String, accessToken: String, model: String, prompt: String) async throws -> CloudAttachment {
		try await generateImage(serverUrl: serverUrl, accessToken: accessToken, model: model, prompt: prompt, aspectRatio: "")
	}

	public func forkConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String) async throws -> (CloudConversationSummary, [CloudMessage]) {
		throw CloudAPIError(statusCode: 0, code: -1, message: "Conversation branching unsupported")
	}

	public func listCloudResources(
		serverUrl: String,
		accessToken: String,
		category: String = "all",
		query: String = "",
		limit: Int = 100,
		offset: Int = 0
	) async throws -> CloudResourceListResult {
		CloudResourceListResult()
	}

	public func deleteCloudResource(serverUrl: String, accessToken: String, assetId: String) async throws {}

	public func uploadCloudAsset(
		serverUrl: String,
		accessToken: String,
		conversationId: String? = nil,
		kind: String = "file",
		name: String,
		mimeType: String,
		data: Data
	) async throws -> CloudUploadedAsset {
		throw CloudAPIError(statusCode: 0, code: -1, message: "Upload unsupported")
	}

	public func downloadCloudBytes(url: String, accessToken: String?) async throws -> Data {
		throw CloudAPIError(statusCode: 0, code: -1, message: "Download unsupported")
	}

	public func deleteAccount(serverUrl: String, accessToken: String, password: String) async throws {
		throw CloudAPIError(statusCode: 0, code: -1, message: "Account deletion unsupported")
	}

	public func registerPush(serverUrl: String, accessToken: String, route: String, token: String) async throws -> Bool {
		throw PushProblem.unavailable
	}

	public func removePush(serverUrl: String, accessToken: String, route: String) async throws {
		throw PushProblem.unavailable
	}

	public func fetchCloudMemory(serverUrl: String, accessToken: String) async throws -> CloudMemoryState {
		throw CloudAPIError(statusCode: 0, code: -1, message: "Cloud memory unsupported")
	}

	public func updateCloudMemory(serverUrl: String, accessToken: String, enabled: Bool, content: String) async throws -> CloudMemoryState {
		CloudMemoryState(enabled: enabled, content: content, updatedAt: 0)
	}

	public func submitReport(
		serverUrl: String,
		accessToken: String,
		category: String,
		conversationId: String? = nil,
		messageId: String? = nil,
		reason: String,
		detail: String = "",
		platform: String = "ios"
	) async throws {}
}

enum CloudImageResponseStep: Equatable {
	case ready(CloudAttachment)
	case pending(taskId: String, status: String)
	case failed(String)
}

enum CloudImageAsyncProtocol {
	static func aspectRatioToSize(_ aspectRatio: String) -> String {
		switch aspectRatio.trimmingCharacters(in: .whitespacesAndNewlines) {
		case "1:1": return "1024x1024"
		case "16:9": return "1536x1024"
		case "9:16": return "1024x1536"
		case "4:3": return "1024x768"
		case "3:4": return "768x1024"
		default: return ""
		}
	}

	static func isSucceededStatus(_ status: String) -> Bool {
		switch status.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
		case "succeeded", "success", "completed", "done": return true
		default: return false
		}
	}

	static func isFailedStatus(_ status: String) -> Bool {
		switch status.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
		case "failed", "failure", "error", "cancelled", "canceled": return true
		default: return false
		}
	}

	static func resolveMediaURL(baseUrl: String, rawUrl: String) -> String {
		let trimmed = rawUrl.trimmingCharacters(in: .whitespacesAndNewlines)
		guard !trimmed.isEmpty else { return "" }
		let cleanBase = baseUrl.hasSuffix("/") ? String(baseUrl.dropLast()) : baseUrl
		if trimmed.hasPrefix("/llm/") { return cleanBase + trimmed }
		if trimmed.hasPrefix("/v1/images/") || trimmed.hasPrefix("/v1/videos/") { return cleanBase + "/llm" + trimmed }
		if trimmed.hasPrefix("/") { return cleanBase + trimmed }
		if trimmed.hasPrefix(cleanBase + "/v1/images/") || trimmed.hasPrefix(cleanBase + "/v1/videos/") {
			let suffix = String(trimmed.dropFirst(cleanBase.count))
			return cleanBase + "/llm" + suffix
		}
		return trimmed
	}

	static func extractError(_ root: JSONValue?) -> String {
		guard let root else { return "" }
		if let msg = root["error"]?["message"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !msg.isEmpty {
			return msg
		}
		if let errStr = root["error"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !errStr.isEmpty {
			return errStr
		}
		if let fail = root["fail_reason"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !fail.isEmpty {
			return fail
		}
		if let dataFail = root["data"]?["fail_reason"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !dataFail.isEmpty {
			return dataFail
		}
		return root["message"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
	}

	static func parseResponse(_ root: JSONValue?, baseUrl: String, fallbackTaskId: String = "") -> CloudImageResponseStep? {
		guard let root else { return nil }
		if let first = root["data"]?.arrayValue?.first {
			if let b64 = first["b64_json"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !b64.isEmpty {
				let dataUrl = b64.hasPrefix("data:") ? b64 : "data:image/png;base64,\(b64)"
				return .ready(CloudAttachment(kind: "image", name: "generated.png", mimeType: "image/png", dataUrl: dataUrl))
			}
			if let imgUrl = first["url"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !imgUrl.isEmpty {
				return .ready(CloudAttachment(kind: "image", name: "generated.png", mimeType: "image/png", dataUrl: resolveMediaURL(baseUrl: baseUrl, rawUrl: imgUrl)))
			}
		}
		let rawId = root["id"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
		let altId = root["task_id"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
		let taskId = !rawId.isEmpty ? rawId : (!altId.isEmpty ? altId : fallbackTaskId.trimmingCharacters(in: .whitespacesAndNewlines))
		let topStatus = root["status"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
		let dataStatus = root["data"]?["status"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
		let status = !topStatus.isEmpty ? topStatus : dataStatus
		if isFailedStatus(status) {
			let msg = extractError(root)
			return .failed(msg.isEmpty ? "Image generation failed" : msg)
		}
		guard !taskId.isEmpty else { return nil }
		return .pending(taskId: taskId, status: status)
	}
}

public final class URLSessionCloudAPI: CloudAPI, Sendable {
	private let session: URLSession

	public init(session: URLSession = .shared) { self.session = session }

	public func login(serverUrl: String, username: String, password: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/login",
			method: "POST",
			body: [
				"username": username,
				"password": password,
				"device_id": deviceId,
				"device_name": deviceName,
				"platform": "ios",
				"client": "mobile",
			]
		)
		return try parseAuthResult(data)
	}

	public func login2FA(serverUrl: String, challenge: String, code: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/login/2fa",
			method: "POST",
			body: [
				"challenge": challenge,
				"code": code,
				"device_id": deviceId,
				"device_name": deviceName,
				"platform": "ios",
				"client": "mobile",
			]
		)
		return try parseAuthResult(data)
	}

	public func register(serverUrl: String, username: String, password: String, nickname: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		var body: [String: Any] = [
			"username": username,
			"password": password,
			"device_id": deviceId,
			"device_name": deviceName,
			"platform": "ios",
			"client": "mobile",
		]
		if !nickname.isEmpty { body["nickname"] = nickname }
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/auth/register", method: "POST", body: body)
		return try parseAuthResult(data)
	}

	public func refresh(serverUrl: String, refreshToken: String) async throws -> (accessToken: String, refreshToken: String) {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/refresh",
			method: "POST",
			body: ["refresh_token": refreshToken]
		)
		let access = data["access_token"]?.stringValue ?? ""
		let nextRefresh = data["refresh_token"]?.stringValue ?? refreshToken
		guard !access.isEmpty else {
			throw CloudAPIError(statusCode: 401, code: 40100, message: "Invalid refresh response")
		}
		return (access, nextRefresh.isEmpty ? refreshToken : nextRefresh)
	}

	public func exchangeOAuthCode(serverUrl: String, code: String, codeVerifier: String) async throws -> (accessToken: String, refreshToken: String) {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/token",
			method: "POST",
			body: [
				"code": code,
				"code_verifier": codeVerifier,
			]
		)
		let access = data["access_token"]?.stringValue ?? ""
		let refresh = data["refresh_token"]?.stringValue ?? ""
		guard !access.isEmpty else {
			throw CloudAPIError(statusCode: 401, code: 40100, message: "Invalid OAuth token response")
		}
		return (access, refresh)
	}

	public func createWebHandoffUrl(serverUrl: String, accessToken: String, next: String = "/wallet") async throws -> String {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/web-handoff",
			method: "POST",
			bearer: accessToken,
			body: ["next": next]
		)
		guard let url = data["url"]?.stringValue, !url.isEmpty else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Missing web handoff URL")
		}
		return url
	}

	public func logout(serverUrl: String, accessToken: String, refreshToken: String?) async {
		var body: [String: Any] = [:]
		if let refreshToken, !refreshToken.isEmpty { body["refresh_token"] = refreshToken }
		_ = try? await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/logout",
			method: "POST",
			bearer: accessToken,
			body: body
		)
	}

	public func fetchMe(serverUrl: String, accessToken: String) async throws -> CloudUser {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/users/me", method: "GET", bearer: accessToken)
		return CloudUser(
			id: Int(data["id"]?.numberValue ?? 0),
			username: data["username"]?.stringValue ?? "",
			nickname: data["nickname"]?.stringValue ?? "",
			email: data["email"]?.stringValue ?? "",
			avatar: data["avatar"]?.stringValue ?? "",
			isActive: data["is_active"]?.boolValue ?? true,
			createdAt: data["created_at"]?.stringValue ?? ""
		)
	}

	public func updateProfile(serverUrl: String, accessToken: String, nickname: String) async throws -> CloudUser {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/users/me",
			method: "PUT",
			bearer: accessToken,
			body: ["nickname": nickname]
		)
		return CloudUser(
			id: Int(data["id"]?.numberValue ?? 0),
			username: data["username"]?.stringValue ?? "",
			nickname: data["nickname"]?.stringValue ?? "",
			email: data["email"]?.stringValue ?? "",
			avatar: data["avatar"]?.stringValue ?? "",
			isActive: data["is_active"]?.boolValue ?? true,
			createdAt: data["created_at"]?.stringValue ?? ""
		)
	}

	public func changePassword(serverUrl: String, accessToken: String, oldPassword: String, newPassword: String) async throws {
		_ = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/password/change",
			method: "POST",
			bearer: accessToken,
			body: [
				"old_password": oldPassword,
				"new_password": newPassword,
			]
		)
	}

	public func redeemCode(serverUrl: String, accessToken: String, code: String) async throws -> CloudRedeemResult {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/redeem",
			method: "POST",
			bearer: accessToken,
			body: ["code": code]
		)
		let granted = data["granted"]
		return CloudRedeemResult(
			quotaTokens: Int64(granted?["quotaTokens"]?.numberValue ?? 0),
			budgetCost: granted?["budgetCost"]?.numberValue ?? 0,
			currency: parseCurrency(data)
		)
	}

	public func fetchUsageSeries(serverUrl: String, accessToken: String, days: Int = 30) async throws -> CloudUsageSeries {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/usage/me/series?days=\(days)",
			method: "GET",
			bearer: accessToken
		)
		let points = (data["points"]?.arrayValue ?? []).map { obj in
			CloudUsagePoint(
				date: obj["date"]?.stringValue ?? "",
				credits: obj["credits"]?.numberValue ?? 0,
				tokens: Int64(obj["tokens"]?.numberValue ?? 0),
				requests: Int64(obj["requests"]?.numberValue ?? 0)
			)
		}
		return CloudUsageSeries(
			points: points,
			totalCredits: points.reduce(0) { $0 + $1.credits },
			totalTokens: points.reduce(0) { $0 + $1.tokens },
			totalRequests: points.reduce(0) { $0 + $1.requests },
			currency: parseCurrency(data)
		)
	}

	public func fetchAnnouncements(serverUrl: String, accessToken: String) async throws -> [CloudAnnouncement] {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/announcements", method: "GET", bearer: accessToken)
		return (data["list"]?.arrayValue ?? []).compactMap { obj in
			let id = obj["id"]?.stringValue ?? ""
			guard !id.isEmpty else { return nil }
			return CloudAnnouncement(
				id: id,
				title: obj["title"]?.stringValue ?? "",
				content: obj["content"]?.stringValue ?? "",
				level: (obj["level"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? "info",
				createdAt: obj["created_at"]?.stringValue ?? "",
				read: obj["read"]?.boolValue ?? false
			)
		}
	}

	public func markAnnouncementRead(serverUrl: String, accessToken: String, announcementId: String) async throws {
		_ = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/announcements/\(announcementId)/read",
			method: "POST",
			bearer: accessToken
		)
	}

	public func fetchSubscription(serverUrl: String, accessToken: String) async throws -> CloudSubscription {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/subscription/me", method: "GET", bearer: accessToken)
		let windows = (data["windows"]?.arrayValue ?? []).map { obj in
			CloudSubscriptionWindow(
				kind: obj["kind"]?.stringValue ?? "month",
				limit: Int64(obj["limit"]?.numberValue ?? 0),
				consumed: Int64(obj["consumed"]?.numberValue ?? 0),
				resetAt: obj["reset_at"]?.stringValue ?? ""
			)
		}
		return CloudSubscription(
			active: data["active"]?.boolValue ?? false,
			goEnabled: data["go_enabled"]?.boolValue ?? false,
			tierId: data["tier_id"]?.stringValue ?? "",
			tierName: data["tier_name"]?.stringValue ?? "",
			badgeText: data["badge_text"]?.stringValue ?? "",
			description: data["description"]?.stringValue ?? "",
			windows: windows,
			expiresAt: data["expires_at"]?.stringValue,
			currency: parseCurrency(data)
		)
	}

	private func parseCurrency(_ data: JSONValue) -> CloudCurrencyConfig {
		guard let obj = data["currency"] else { return CloudCurrencyConfig() }
		let rawType = obj["display_type"]?.stringValue ?? ""
		let displayType = rawType.isEmpty ? "USD" : rawType
		let rawSymbol = obj["symbol"]?.stringValue ?? ""
		let defaultSymbol = displayType.uppercased() == "CNY" ? "¥" : "$"
		let symbol = rawSymbol.isEmpty ? defaultSymbol : rawSymbol
		let perUnitRaw = obj["quota_per_unit"]?.numberValue ?? 0
		let perUnit = perUnitRaw > 0 ? perUnitRaw : 500_000
		let rateRaw = obj["usd_exchange_rate"]?.numberValue ?? 0
		let rate = rateRaw > 0 ? rateRaw : 1
		return CloudCurrencyConfig(
			displayType: displayType,
			symbol: symbol,
			quotaPerUnit: perUnit,
			usdExchangeRate: rate
		)
	}

	public func fetchModels(serverUrl: String, accessToken: String) async throws -> [CloudModelOption] {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/providers/models.json", method: "GET", bearer: accessToken)
		guard let providers = data["providers"]?.objectValue else { return [] }
		var seen = Set<String>()
		var results: [CloudModelOption] = []
		for provider in providers.values {
			for item in provider["models"]?.arrayValue ?? [] {
				let category = item["category"]?.stringValue ?? "text"
				guard category == "text" || category == "image" || category == "video" else { continue }
				let modelId = (item["modelId"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? (item["id"]?.stringValue ?? "")
				guard !modelId.isEmpty, seen.insert(modelId).inserted else { continue }
				let mediaModes = (item["mediaModes"]?.arrayValue ?? []).compactMap(\.stringValue)
				results.append(
					CloudModelOption(
						id: item["id"]?.stringValue ?? modelId,
						modelId: modelId,
						name: item["name"]?.stringValue ?? modelId,
						vendor: item["vendor"]?.stringValue ?? "",
						category: category,
						reasoning: item["reasoning"]?.boolValue ?? false,
						contextWindow: Int(item["contextWindow"]?.numberValue ?? 0),
						mediaModes: mediaModes
					)
				)
			}
		}
		return results
	}

	public func fetchMarketSkills(serverUrl: String, accessToken: String) async throws -> [CloudMarketSkill] {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/abilities/market", method: "GET", bearer: accessToken)
		let rows: [JSONValue] =
			data.arrayValue
			?? data["items"]?.arrayValue
			?? data["list"]?.arrayValue
			?? []
		return rows.compactMap { obj in
			let slug = obj["slug"]?.stringValue ?? ""
			let name = (obj["name"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? slug
			guard !slug.isEmpty || !name.isEmpty else { return nil }
			let type = (obj["type"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? "skill"
			let desc = obj["description"]?.stringValue ?? ""
			let prompt = (obj["detail"]?["prompt"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 }
				?? (obj["config"]?["system_prompt"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 }
				?? desc
			let tags = (obj["tags"]?.arrayValue ?? []).compactMap(\.stringValue)
			return CloudMarketSkill(
				slug: slug.isEmpty ? name : slug,
				name: name,
				type: type,
				description: desc,
				prompt: prompt,
				category: obj["category"]?.stringValue ?? "",
				author: obj["author"]?.stringValue ?? "",
				version: obj["version"]?.stringValue ?? "",
				tags: tags,
				downloadCount: Int(obj["download_count"]?.numberValue ?? 0)
			)
		}
	}

	public func listCloudResources(
		serverUrl: String,
		accessToken: String,
		category: String = "all",
		query: String = "",
		limit: Int = 100,
		offset: Int = 0
	) async throws -> CloudResourceListResult {
		var comps = URLComponents(string: "\(normalize(serverUrl))/api/v1/cloud-assets")
		var items: [URLQueryItem] = [
			URLQueryItem(name: "limit", value: String(limit)),
			URLQueryItem(name: "offset", value: String(offset)),
		]
		if !category.isEmpty && category != "all" {
			items.append(URLQueryItem(name: "category", value: category))
		}
		let trimmedQuery = query.trimmingCharacters(in: .whitespacesAndNewlines)
		if !trimmedQuery.isEmpty {
			items.append(URLQueryItem(name: "q", value: trimmedQuery))
		}
		comps?.queryItems = items
		let url = comps?.url?.absoluteString ?? "\(normalize(serverUrl))/api/v1/cloud-assets"
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		let assets = (data["assets"]?.arrayValue ?? []).compactMap { obj -> CloudResourceAsset? in
			guard let id = obj["id"]?.stringValue, !id.isEmpty,
			      let name = obj["name"]?.stringValue, !name.isEmpty
			else { return nil }
			return CloudResourceAsset(
				id: id,
				conversationId: obj["conversation_id"]?.stringValue ?? "",
				conversationTitle: obj["conversation_title"]?.stringValue ?? "",
				kind: (obj["kind"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? "file",
				category: (obj["category"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? "other",
				name: name,
				title: obj["title"]?.stringValue ?? "",
				mimeType: (obj["mime_type"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? "application/octet-stream",
				sizeBytes: Int64(obj["size_bytes"]?.numberValue ?? 0),
				assetUrl: obj["asset_url"]?.stringValue ?? "",
				previewUrl: obj["preview_url"]?.stringValue ?? "",
				dataUrl: obj["data_url"]?.stringValue ?? "",
				textContent: obj["text_content"]?.stringValue ?? "",
				pageCount: Int(obj["page_count"]?.numberValue ?? 0),
				durationSeconds: Int(obj["duration_seconds"]?.numberValue ?? 0),
				createdAt: Int64(obj["created_at"]?.numberValue ?? 0),
				deletable: obj["deletable"]?.boolValue == true
			)
		}
		var counts: [String: Int] = [:]
		if let obj = data["counts"]?.objectValue {
			for (k, v) in obj {
				if let n = v.numberValue { counts[k] = Int(n) }
			}
		}
		let total = Int(data["total"]?.numberValue ?? Double(assets.count))
		return CloudResourceListResult(assets: assets, total: total, counts: counts)
	}

	public func deleteCloudResource(serverUrl: String, accessToken: String, assetId: String) async throws {
		let encoded = assetId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? assetId
		_ = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-assets/\(encoded)", method: "DELETE", bearer: accessToken)
	}

	public func uploadCloudAsset(
		serverUrl: String,
		accessToken: String,
		conversationId: String?,
		kind: String,
		name: String,
		mimeType: String,
		data: Data
	) async throws -> CloudUploadedAsset {
		var body: [String: Any] = [
			"kind": kind,
			"name": name,
			"mime_type": mimeType,
			"data_base64": data.base64EncodedString(),
		]
		if kind == "file" { body["extract_text"] = true }
		if let conversationId, !conversationId.isEmpty {
			body["conversation_id"] = conversationId
		}
		let resp = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-assets",
			method: "POST",
			bearer: accessToken,
			body: body
		)
		guard let id = resp["id"]?.stringValue, !id.isEmpty else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Upload returned empty asset id")
		}
		return CloudUploadedAsset(
			id: id,
			kind: resp["kind"]?.stringValue ?? kind,
			name: resp["name"]?.stringValue ?? name,
			mimeType: resp["mime_type"]?.stringValue ?? mimeType,
			sizeBytes: Int64(resp["size_bytes"]?.numberValue ?? Double(data.count)),
			assetUrl: resp["asset_url"]?.stringValue ?? "",
			textContent: resp["text_content"]?.stringValue ?? "",
			textStatus: resp["text_status"]?.stringValue ?? ""
		)
	}

	public func deleteAccount(serverUrl: String, accessToken: String, password: String) async throws {
		_ = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/users/me/delete",
			method: "POST",
			bearer: accessToken,
			body: [
				"password": password,
				"confirm": "DELETE",
			]
		)
	}

	public func registerPush(serverUrl: String, accessToken: String, route: String, token: String) async throws -> Bool {
		guard RemotePush.validRoute(route) != nil, !token.isEmpty else { throw PushProblem.invalid }
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/push-tokens", method: "POST", bearer: accessToken,
			body: ["device_id": route, "platform": "ios", "provider": "apns", "token": token]
		)
		return data["delivery_enabled"]?.boolValue == true && data["device_id"]?.stringValue == route
	}

	public func removePush(serverUrl: String, accessToken: String, route: String) async throws {
		guard RemotePush.validRoute(route) != nil else { throw PushProblem.invalid }
		_ = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/push-tokens?device_id=\(route)&platform=ios",
			method: "DELETE", bearer: accessToken
		)
	}

	public func fetchCloudMemory(serverUrl: String, accessToken: String) async throws -> CloudMemoryState {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-memory",
			method: "GET",
			bearer: accessToken
		)
		return CloudMemoryState(
			enabled: data["enabled"]?.boolValue == true,
			content: data["content"]?.stringValue ?? "",
			updatedAt: Int64(data["updated_at"]?.numberValue ?? 0)
		)
	}

	public func updateCloudMemory(serverUrl: String, accessToken: String, enabled: Bool, content: String) async throws -> CloudMemoryState {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-memory",
			method: "PUT",
			bearer: accessToken,
			body: [
				"enabled": enabled,
				"content": content,
			]
		)
		return CloudMemoryState(
			enabled: data["enabled"]?.boolValue == true,
			content: data["content"]?.stringValue ?? content,
			updatedAt: Int64(data["updated_at"]?.numberValue ?? 0)
		)
	}

	public func submitReport(
		serverUrl: String,
		accessToken: String,
		category: String,
		conversationId: String?,
		messageId: String?,
		reason: String,
		detail: String,
		platform: String
	) async throws {
		var body: [String: Any] = [
			"category": category,
			"reason": reason,
			"detail": detail,
			"platform": platform,
		]
		if let conversationId, !conversationId.isEmpty { body["conversation_id"] = conversationId }
		if let messageId, !messageId.isEmpty { body["message_id"] = messageId }
		_ = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/reports",
			method: "POST",
			bearer: accessToken,
			body: body
		)
	}

	public func downloadCloudBytes(url: String, accessToken: String?) async throws -> Data {
		guard let parsed = URL(string: url) else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid URL")
		}
		var request = URLRequest(url: parsed)
		request.httpMethod = "GET"
		request.timeoutInterval = 45
		if let token = accessToken, !token.isEmpty {
			request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
		}
		let (data, response) = try await session.data(for: request)
		guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
			let code = (response as? HTTPURLResponse)?.statusCode ?? 0
			throw CloudAPIError(statusCode: code, code: code, message: "Download failed (\(code))")
		}
		return data
	}

	public func generateImage(serverUrl: String, accessToken: String, model: String, prompt: String, aspectRatio: String = "") async throws -> CloudAttachment {
		let baseUrl = normalize(serverUrl)
		guard let url = URL(string: "\(baseUrl)/llm/v1/images/generations") else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid server URL")
		}
		var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 120)
		request.httpMethod = "POST"
		request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
		request.setValue("application/json", forHTTPHeaderField: "Content-Type")
		var payload: [String: Any] = [
			"model": model,
			"prompt": prompt,
			"n": 1,
		]
		let trimmedRatio = aspectRatio.trimmingCharacters(in: .whitespacesAndNewlines)
		if !trimmedRatio.isEmpty {
			payload["aspect_ratio"] = trimmedRatio
			let size = CloudImageAsyncProtocol.aspectRatioToSize(trimmedRatio)
			if !size.isEmpty { payload["size"] = size }
		}
		request.httpBody = try JSONSerialization.data(withJSONObject: payload)
		let (data, response) = try await session.data(for: request)
		guard let http = response as? HTTPURLResponse else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
		}
		guard (200...299).contains(http.statusCode) else {
			let raw = String(data: data, encoding: .utf8) ?? ""
			let msg = extractErrorMessage(raw)
			throw CloudAPIError(statusCode: http.statusCode, code: http.statusCode, message: msg.isEmpty ? "HTTP \(http.statusCode)" : msg)
		}
		let root = try? JSONValue.parse(data)
		guard let initial = CloudImageAsyncProtocol.parseResponse(root, baseUrl: baseUrl) else {
			throw CloudAPIError(statusCode: http.statusCode, code: 50000, message: "Empty image generation response")
		}
		switch initial {
		case let .ready(att):
			return try await resolveImageAttachmentPayload(att, baseUrl: baseUrl, accessToken: accessToken)
		case let .failed(msg):
			throw CloudAPIError(statusCode: http.statusCode, code: 50000, message: msg)
		case let .pending(taskId, status):
			let encodedId = taskId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? taskId
			let contentUrl = "\(baseUrl)/llm/v1/images/\(encodedId)/content?index=0"
			if CloudImageAsyncProtocol.isSucceededStatus(status) {
				return try await downloadImageContentAsDataURL(urlString: contentUrl, accessToken: accessToken)
			}
			for _ in 0..<80 {
				try await Task.sleep(nanoseconds: 1_500_000_000)
				guard let pollURL = URL(string: "\(baseUrl)/llm/v1/images/\(encodedId)") else {
					throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid poll URL")
				}
				var pollReq = URLRequest(url: pollURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 60)
				pollReq.httpMethod = "GET"
				pollReq.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
				let (pollData, pollResp) = try await session.data(for: pollReq)
				guard let pollHTTP = pollResp as? HTTPURLResponse else {
					throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
				}
				guard (200...299).contains(pollHTTP.statusCode) else {
					let raw = String(data: pollData, encoding: .utf8) ?? ""
					let msg = extractErrorMessage(raw)
					throw CloudAPIError(statusCode: pollHTTP.statusCode, code: pollHTTP.statusCode, message: msg.isEmpty ? "HTTP \(pollHTTP.statusCode)" : msg)
				}
				let pollRoot = try? JSONValue.parse(pollData)
				if let step = CloudImageAsyncProtocol.parseResponse(pollRoot, baseUrl: baseUrl, fallbackTaskId: taskId) {
					switch step {
					case let .ready(att):
						return try await resolveImageAttachmentPayload(att, baseUrl: baseUrl, accessToken: accessToken)
					case let .failed(msg):
						throw CloudAPIError(statusCode: pollHTTP.statusCode, code: 50000, message: msg)
					case let .pending(_, pollStatus):
						if CloudImageAsyncProtocol.isSucceededStatus(pollStatus) {
							return try await downloadImageContentAsDataURL(urlString: contentUrl, accessToken: accessToken)
						}
					}
				}
			}
			throw CloudAPIError(statusCode: 504, code: 50400, message: "Image generation timed out")
		}
	}

	private func resolveImageAttachmentPayload(_ attachment: CloudAttachment, baseUrl: String, accessToken: String) async throws -> CloudAttachment {
		let rawUrl = attachment.dataUrl.trimmingCharacters(in: .whitespacesAndNewlines)
		if rawUrl.isEmpty || rawUrl.hasPrefix("data:") {
			return attachment
		}
		if rawUrl.hasPrefix("\(baseUrl)/llm/") || rawUrl.hasPrefix("\(baseUrl)/api/v1/") {
			return try await downloadImageContentAsDataURL(urlString: rawUrl, accessToken: accessToken)
		}
		return attachment
	}

	private func downloadImageContentAsDataURL(urlString: String, accessToken: String) async throws -> CloudAttachment {
		guard let url = URL(string: urlString) else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid image URL")
		}
		var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 60)
		req.httpMethod = "GET"
		req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
		let (data, resp) = try await session.data(for: req)
		guard let http = resp as? HTTPURLResponse else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
		}
		guard (200...299).contains(http.statusCode) else {
			let raw = String(data: data, encoding: .utf8) ?? ""
			let msg = extractErrorMessage(raw)
			throw CloudAPIError(statusCode: http.statusCode, code: http.statusCode, message: msg.isEmpty ? "HTTP \(http.statusCode)" : msg)
		}
		guard !data.isEmpty else {
			throw CloudAPIError(statusCode: http.statusCode, code: 50000, message: "Empty image content response")
		}
		let rawCT = (http.value(forHTTPHeaderField: "Content-Type") ?? "").split(separator: ";").first.map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
		let mime = rawCT.hasPrefix("image/") ? rawCT : "image/png"
		let ext = mime.contains("jpeg") || mime.contains("jpg") ? "jpg" : (mime.contains("webp") ? "webp" : "png")
		return CloudAttachment(
			kind: "image",
			name: "generated.\(ext)",
			mimeType: mime,
			dataUrl: "data:\(mime);base64,\(data.base64EncodedString())"
		)
	}

	public func listConversations(serverUrl: String, accessToken: String, workspaceId: String?, offset: Int) async throws -> CloudConversationPage {
		var url = "\(normalize(serverUrl))/api/v1/cloud-chats?include_workspaces=1&limit=\(CloudConversationPage.limit)&offset=\(offset)"
		if let workspaceId { url += "&workspace_id=\(try encodedID(workspaceId))" }
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		guard let rows = data["conversations"]?.arrayValue else { throw CloudWorkspaceIssue.invalidResponse }
		let workspaces = try data["workspaces"].map { value -> [CloudWorkspace] in
			guard let list = value.arrayValue else { throw CloudWorkspaceIssue.invalidResponse }
			let parsed = try list.map(CloudWorkspace.parse)
			guard Set(parsed.map(\.id)).count == parsed.count else { throw CloudWorkspaceIssue.invalidResponse }
			return parsed
		}
		let conversations = try rows.map(parseConversation)
		guard workspaceId == nil || conversations.allSatisfy({ $0.workspaceId == workspaceId }) else {
			throw CloudWorkspaceIssue.invalidResponse
		}
		let reminders = try CloudScheduleReminders.parse(data, fromDirectory: true)
		return CloudConversationPage(
			conversations: conversations, workspaces: workspaces,
			workspaceFiles: data["workspace_files"]?.boolValue == true, workspaceGit: data["workspace_git"]?.boolValue == true,
			workspaceRun: data["workspace_run"]?.boolValue == true, workspaceSchedules: reminders.workspaceSchedules,
			scheduleEnabled: reminders.scheduleEnabled, scheduleUnread: reminders.scheduleUnread,
			workspaceSchedulePush: data["workspace_schedule_push"]?.boolValue == true
		)
	}

	func encodedID(_ id: String) throws -> String {
		guard id != ".", id != ".." else { throw CloudWorkspaceIssue.invalidResponse }
		return try encodedValue(id)
	}

	private func encodedValue(_ value: String) throws -> String {
		guard !value.isEmpty,
		      let escaped = value.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-._~")))
		else { throw CloudWorkspaceIssue.invalidResponse }
		return escaped
	}

	public func saveWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace?, draft: CloudWorkspaceDraft) async throws -> CloudWorkspace {
		var url = "\(normalize(serverUrl))/api/v1/cloud-workspaces"
		var body: [String: Any] = ["name": draft.normalizedName, "instructions": draft.instructions]
		if let workspace {
			url += "/\(try encodedID(workspace.id))"
			body["revision"] = workspace.revision
		}
		let data = try await sendJSON(url: url, method: workspace == nil ? "POST" : "PATCH", bearer: accessToken, body: body)
		let saved = try CloudWorkspace.parse(data)
		guard workspace == nil || workspace?.id == saved.id else { throw CloudWorkspaceIssue.invalidResponse }
		return saved
	}

	public func deleteWorkspace(serverUrl: String, accessToken: String, workspace: CloudWorkspace, deleteFiles: Bool = false, deleteGit: Bool = false) async throws {
		var url = "\(normalize(serverUrl))/api/v1/cloud-workspaces/\(try encodedID(workspace.id))?revision=\(workspace.revision)"
		if deleteFiles { url += "&delete_files=true" }
		if deleteFiles && deleteGit { url += "&delete_git=true" }
		let data = try await sendJSON(url: url, method: "DELETE", bearer: accessToken)
		guard data["deleted"]?.boolValue == true else { throw CloudWorkspaceIssue.invalidResponse }
	}

	private func gitURL(_ server: String, _ workspaceId: String) throws -> String {
		"\(normalize(server))/api/v1/cloud-workspaces/\(try encodedID(workspaceId))/git"
	}

	public func gitStatus(serverUrl: String, accessToken: String, workspaceId: String) async throws -> CloudGitStatus {
		let data = try await sendJSON(url: gitURL(serverUrl, workspaceId), method: "GET", bearer: accessToken)
		return try CloudGitStatus.parse(data)
	}

	public func gitChange(serverUrl: String, accessToken: String, workspaceId: String, path: String, source: CloudGitSource) async throws -> CloudGitPreview {
		guard CloudProjectFile.validPath(path) else { throw CloudFileIssue.invalid }
		var url = try gitURL(serverUrl, workspaceId) + "/change?path=" + encodedValue(path)
		switch source {
		case .snapshot(let snapshot): url += "&snapshot=\(try encodedValue(snapshot))"
		case .oid(let oid):
			guard CloudGitCommit.validOID(oid) else { throw CloudFileIssue.invalid }
			url += "&oid=\(oid)"
		}
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		return try CloudGitPreview.parse(data, path: path)
	}

	public func commitGit(serverUrl: String, accessToken: String, workspaceId: String, snapshot: String, message: String) async throws -> CloudGitCommit {
		guard !snapshot.isEmpty, let normalized = CloudGitCommit.normalizedMessage(message) else { throw CloudFileIssue.invalid }
		let url = try gitURL(serverUrl, workspaceId) + "/commits"
		let data = try await sendJSON(url: url, method: "POST", bearer: accessToken, body: ["snapshot": snapshot, "message": normalized])
		return try CloudGitCommit.parse(data)
	}

	public func gitCommit(serverUrl: String, accessToken: String, workspaceId: String, oid: String) async throws -> CloudGitRevision {
		guard CloudGitCommit.validOID(oid) else { throw CloudFileIssue.invalid }
		let url = try gitURL(serverUrl, workspaceId) + "/commits/" + oid
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		return try CloudGitRevision.parse(data, oid: oid)
	}

	public func gitBundle(serverUrl: String, accessToken: String, workspaceId: String, head: String) async throws -> Data {
		guard CloudGitCommit.validOID(head),
		      let url = URL(string: try gitURL(serverUrl, workspaceId) + "/bundle?head=" + head) else { throw CloudFileIssue.invalid }
		var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 45)
		request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
		request.setValue("application/x-git-bundle", forHTTPHeaderField: "Accept")
		let (data, response) = try await session.data(for: request)
		guard let http = response as? HTTPURLResponse else { throw CloudFileIssue.failed }
		guard http.statusCode == 200 else {
			let code = (try? JSONValue.parse(data))?["code"]?.numberValue.flatMap(Int.init(exactly:))
			throw CloudAPIError(statusCode: http.statusCode, code: code ?? http.statusCode, message: "Git export failed")
		}
		guard data.count <= 30 * 1024 * 1024 else { throw CloudFileIssue.tooLarge }
		let header = "# v2 git bundle\n\(head) refs/heads/main\n\(head) HEAD\n\nPACK"
		guard http.mimeType == "application/x-git-bundle", data.starts(with: header.utf8), data.count > header.utf8.count
		else { throw CloudFileIssue.failed }
		return data
	}

	private func projectFilesURL(_ server: String, _ workspaceId: String, fileId: String? = nil) throws -> String {
		var url = "\(normalize(server))/api/v1/cloud-workspaces/\(try encodedID(workspaceId))/files"
		if let fileId { url += "/\(try encodedID(fileId))" }
		return url
	}

	public func listProjectFiles(serverUrl: String, accessToken: String, workspaceId: String) async throws -> [CloudProjectFile] {
		let url = try projectFilesURL(serverUrl, workspaceId)
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		guard let rows = data["files"]?.arrayValue else { throw CloudFileIssue.failed }
		let files = try rows.map { try CloudProjectFile.parse($0, in: workspaceId) }
		guard Set(files.map(\.id)).count == files.count else { throw CloudFileIssue.failed }
		return files
	}

	public func readProjectFile(serverUrl: String, accessToken: String, file: CloudProjectFile) async throws -> CloudProjectDocument {
		let url = try projectFilesURL(serverUrl, file.workspaceId, fileId: file.id)
		let data = try await sendJSON(url: url, method: "GET", bearer: accessToken)
		return try CloudProjectDocument.parse(data, for: file)
	}

	public func runProjectScript(
		serverUrl: String, accessToken: String, file: CloudProjectFile, stdin: String, files: [CloudProjectFile]
	) async throws -> CloudScriptResult {
		guard CloudScriptRunner.validInputs(file: file, stdin: stdin, files: files) else { throw CloudFileIssue.invalid }
		let url = try projectFilesURL(serverUrl, file.workspaceId, fileId: file.id) + "/run"
		let inputs: [[String: Any]] = files.map { ["id": $0.id, "revision": $0.revision] }
		let body: [String: Any] = ["revision": file.revision, "stdin": stdin, "files": inputs]
		let data = try await sendJSON(url: url, method: "POST", bearer: accessToken, body: body)
		return try CloudScriptResult.parse(data, file: file)
	}

	public func saveProjectFile(serverUrl: String, accessToken: String, workspaceId: String, write: CloudProjectWrite) async throws -> CloudProjectFile {
		let url = try projectFilesURL(serverUrl, workspaceId, fileId: write.original?.id)
		var body: [String: Any] = ["path": write.path]
		if let original = write.original { body["revision"] = original.revision }
		if let text = write.content { body["content"] = text }
		if write.original == nil, let asset = write.assetId { body["asset_id"] = asset }
		let data = try await sendJSON(url: url, method: write.original == nil ? "POST" : "PATCH", bearer: accessToken, body: body)
		let result = try CloudProjectFile.parse(data, in: workspaceId)
		guard write.original == nil || result.id == write.original?.id,
		      result.path == write.path, result.assetId == write.assetId else { throw CloudFileIssue.failed }
		return result
	}

	public func deleteProjectFile(serverUrl: String, accessToken: String, file: CloudProjectFile) async throws {
		let url = try projectFilesURL(serverUrl, file.workspaceId, fileId: file.id)
		let data = try await sendJSON(url: "\(url)?revision=\(file.revision)", method: "DELETE", bearer: accessToken)
		guard data["deleted"]?.boolValue == true else { throw CloudFileIssue.failed }
	}

	public func moveConversation(serverUrl: String, accessToken: String, conversation: CloudConversationSummary, to workspaceId: String?) async throws -> CloudConversationSummary {
		let body = ["workspace_id": workspaceId ?? "", "previous_workspace_id": conversation.workspaceId ?? ""]
		let url = "\(normalize(serverUrl))/api/v1/cloud-chats/\(try encodedID(conversation.id))"
		let data = try await sendJSON(url: url, method: "PATCH", bearer: accessToken, body: body)
		let updated = try parseConversation(data)
		guard updated.id == conversation.id, updated.workspaceId == workspaceId else { throw CloudWorkspaceIssue.invalidResponse }
		return updated
	}

	public func createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String, workspaceId: String? = nil) async throws -> CloudConversationSummary {
		var body: [String: Any] = ["model": model]
		if let workspaceId { body["workspace_id"] = workspaceId }
		if !title.isEmpty { body["title"] = title }
		if !systemPrompt.isEmpty { body["system_prompt"] = systemPrompt }
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats", method: "POST", bearer: accessToken, body: body)
		let created = try parseConversation(data)
		guard created.workspaceId == workspaceId else { throw CloudWorkspaceIssue.conflict }
		return created
	}

	public func getConversation(serverUrl: String, accessToken: String, conversationId: String) async throws -> (CloudConversationSummary, [CloudMessage]) {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)", method: "GET", bearer: accessToken)
		guard let convValue = data["conversation"] else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Invalid conversation response")
		}
		let messages = (data["messages"]?.arrayValue ?? []).map(parseMessage)
		let summary = try parseConversation(convValue)
		guard summary.id == conversationId else { throw CloudWorkspaceIssue.invalidResponse }
		return (summary, messages)
	}

	public func updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, systemPrompt: String? = nil, pinned: Bool?) async throws -> CloudConversationSummary {
		var body: [String: Any] = [:]
		if let title { body["title"] = title }
		if let model { body["model"] = model }
		if let systemPrompt { body["system_prompt"] = systemPrompt }
		if let pinned { body["pinned"] = pinned }
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)", method: "PATCH", bearer: accessToken, body: body)
		return try parseConversation(data)
	}

	public func deleteConversation(serverUrl: String, accessToken: String, conversationId: String) async throws {
		_ = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)", method: "DELETE", bearer: accessToken)
	}

	public func appendMessages(serverUrl: String, accessToken: String, conversationId: String, messages: [CloudMessage]) async throws -> (CloudConversationSummary, [CloudMessage]) {
		let encoded = messages.map { msg -> [String: Any] in
			var item: [String: Any] = ["role": msg.role, "content": msg.content]
			if !msg.id.isEmpty { item["id"] = msg.id }
			if !msg.reasoning.isEmpty { item["reasoning"] = msg.reasoning }
			if !msg.model.isEmpty { item["model"] = msg.model }
			if !msg.attachments.isEmpty {
				item["attachments"] = msg.attachments.map { att -> [String: Any] in
					var encodedAtt: [String: Any] = [
						"kind": att.kind,
						"name": att.name,
						"mime_type": att.mimeType,
					]
					if !att.dataUrl.isEmpty { encodedAtt["data_url"] = att.dataUrl }
					if !att.textContent.isEmpty { encodedAtt["text_content"] = att.textContent }
					if !att.textStatus.isEmpty { encodedAtt["text_status"] = att.textStatus }
					if !att.assetId.isEmpty { encodedAtt["asset_id"] = att.assetId }
					if !att.assetUrl.isEmpty { encodedAtt["asset_url"] = att.assetUrl }
					if !att.title.isEmpty { encodedAtt["title"] = att.title }
					if !att.taskId.isEmpty { encodedAtt["task_id"] = att.taskId }
					if !att.protocolName.isEmpty { encodedAtt["protocol"] = att.protocolName }
					if !att.status.isEmpty { encodedAtt["status"] = att.status }
					if att.durationSeconds > 0 { encodedAtt["duration_seconds"] = att.durationSeconds }
					if att.pageCount > 0 { encodedAtt["page_count"] = att.pageCount }
					if !att.previewAssetId.isEmpty { encodedAtt["preview_asset_id"] = att.previewAssetId }
					if !att.previewUrl.isEmpty { encodedAtt["preview_url"] = att.previewUrl }
					if att.sizeBytes > 0 { encodedAtt["size_bytes"] = att.sizeBytes }
					return encodedAtt
				}
			}
			if !msg.toolCalls.isEmpty {
				item["tool_calls"] = msg.toolCalls.map { tc -> [String: Any] in
					var encodedTC: [String: Any] = [
						"id": tc.id,
						"name": tc.name,
						"status": tc.status,
					]
					if !tc.summary.isEmpty { encodedTC["summary"] = tc.summary }
					if tc.progress > 0 { encodedTC["progress"] = tc.progress }
					if !tc.taskId.isEmpty { encodedTC["task_id"] = tc.taskId }
					if !tc.error.isEmpty { encodedTC["error"] = tc.error }
					return encodedTC
				}
			}
			return item
		}
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)/messages",
			method: "POST",
			bearer: accessToken,
			body: ["messages": encoded]
		)
		guard let convValue = data["conversation"] else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Invalid append response")
		}
		let saved = (data["messages"]?.arrayValue ?? []).map(parseMessage)
		return (try parseConversation(convValue), saved)
	}

	public func truncateConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String) async throws -> CloudConversationSummary {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)/truncate",
			method: "POST",
			bearer: accessToken,
			body: ["from_message_id": fromMessageId]
		)
		guard let convValue = data["conversation"] else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Invalid truncate response")
		}
		return try parseConversation(convValue)
	}

	public func forkConversation(serverUrl: String, accessToken: String, conversationId: String, fromMessageId: String) async throws -> (CloudConversationSummary, [CloudMessage]) {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)/fork",
			method: "POST",
			bearer: accessToken,
			body: ["from_message_id": fromMessageId]
		)
		guard let convValue = data["conversation"], let rows = data["messages"]?.arrayValue else {
			throw CloudWorkspaceIssue.invalidResponse
		}
		let branch = try parseConversation(convValue)
		guard branch.id != conversationId, branch.messageCount == rows.count,
		      rows.allSatisfy({ $0["id"]?.stringValue?.isEmpty == false && $0["conversation_id"]?.stringValue == branch.id }) else {
			throw CloudWorkspaceIssue.invalidResponse
		}
		return (branch, rows.map(parseMessage))
	}

	public func listOnlineDesktops(serverUrl: String, accessToken: String) async throws -> [CloudOnlineDesktop] {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/remote-devices", method: "GET", bearer: accessToken)
		return (data["devices"]?.arrayValue ?? []).compactMap { obj in
			let deviceId = obj["device_id"]?.stringValue ?? ""
			guard !deviceId.isEmpty else { return nil }
			return CloudOnlineDesktop(
				deviceId: deviceId,
				deviceName: (obj["device_name"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? deviceId,
				osLabel: obj["os_label"]?.stringValue ?? "",
				desktopIdentityKey: obj["desktop_identity_key"]?.stringValue ?? "",
				lanEndpoints: (obj["lan_endpoints"]?.arrayValue ?? []).compactMap(\.stringValue),
				relayBaseUrl: obj["relay_base_url"]?.stringValue ?? "",
				runningSessions: Int(obj["running_sessions"]?.numberValue ?? 0),
				lastSeenAt: Int64(obj["last_seen_at"]?.numberValue ?? 0)
			)
		}
	}

	public func requestDesktopPair(serverUrl: String, accessToken: String, targetDeviceId: String, mobileDeviceId: String, mobileDeviceName: String, mobileIdentityKey: String) async throws -> CloudPairRequestState {
		var body: [String: Any] = [
			"mobile_device_id": mobileDeviceId,
			"mobile_device_name": mobileDeviceName,
		]
		if !mobileIdentityKey.isEmpty { body["mobile_identity_key"] = mobileIdentityKey }
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/remote-devices/\(targetDeviceId)/pair-request",
			method: "POST",
			bearer: accessToken,
			body: body
		)
		return parsePairRequest(data)
	}

	public func pollDesktopPairRequest(serverUrl: String, accessToken: String, requestId: String) async throws -> CloudPairRequestState {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/remote-devices/pair-requests/\(requestId)",
			method: "GET",
			bearer: accessToken
		)
		return parsePairRequest(data)
	}

	public func streamChatCompletion(
		serverUrl: String,
		accessToken: String,
		model: String,
		messages: [CloudMessage],
		systemPrompt: String = "",
		reasoningEffort: CloudReasoningEffort = .auto,
		onDelta: @MainActor (String) -> Void,
		onReasoningDelta: @MainActor (String) -> Void
	) async throws {
		guard let url = URL(string: "\(normalize(serverUrl))/llm/v1/chat/completions") else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid server URL")
		}
		var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 120)
		request.httpMethod = "POST"
		request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
		request.setValue("application/json", forHTTPHeaderField: "Content-Type")
		request.setValue("text/event-stream", forHTTPHeaderField: "Accept")
		var encodedMessages: [[String: Any]] = []
		if !systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
			encodedMessages.append(["role": "system", "content": systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines)])
		}
		for msg in messages {
			let textAttachments = msg.attachments.filter { !$0.textContent.isEmpty }
			var text = msg.content
			if !textAttachments.isEmpty {
				let blocks = textAttachments.map {
					let label = $0.textStatus == "partial" ? "Partial attachment text" : "Attachment"
					return "[\(label): \($0.name)]\n\($0.textContent)"
				}.joined(separator: "\n\n")
				text = text.isEmpty ? blocks : "\(text)\n\n\(blocks)"
			}
			let images = msg.attachments.filter { $0.dataUrl.hasPrefix("data:image/") }
			if msg.role == "user" && !images.isEmpty {
				var parts: [[String: Any]] = [
					["type": "text", "text": text.isEmpty ? "Please inspect the attached image." : text]
				]
				for img in images {
					parts.append(["type": "image_url", "image_url": ["url": img.dataUrl]])
				}
				encodedMessages.append(["role": msg.role, "content": parts])
			} else {
				encodedMessages.append(["role": msg.role, "content": text])
			}
		}
		var payload: [String: Any] = [
			"model": model,
			"stream": true,
			"messages": encodedMessages,
		]
		if reasoningEffort != .auto {
			payload["reasoning_effort"] = reasoningEffort.rawValue
		}
		request.httpBody = try JSONSerialization.data(withJSONObject: payload)

		let (bytes, response) = try await session.bytes(for: request)
		guard let http = response as? HTTPURLResponse else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
		}
		guard (200...299).contains(http.statusCode) else {
			var errData = Data()
			for try await byte in bytes {
				errData.append(byte)
				if errData.count > 8192 { break }
			}
			let raw = String(data: errData, encoding: .utf8) ?? ""
			let msg = extractErrorMessage(raw)
			throw CloudAPIError(statusCode: http.statusCode, code: http.statusCode, message: msg.isEmpty ? "HTTP \(http.statusCode)" : msg)
		}
		for try await line in bytes.lines {
			try Task.checkCancellation()
			guard let chunk = CloudSseParser.parseOpenAiSseDataLine(line) else { continue }
			if !chunk.reasoningDelta.isEmpty { onReasoningDelta(chunk.reasoningDelta) }
			if !chunk.contentDelta.isEmpty { onDelta(chunk.contentDelta) }
			if chunk.done { break }
		}
	}

	public func streamCloudAgentRun(
		serverUrl: String,
		accessToken: String,
		conversationId: String?,
		workspaceId: String? = nil,
		model: String,
		mode: CloudAgentMode,
		messages: [CloudMessage],
		systemPrompt: String,
		reasoningEffort: CloudReasoningEffort,
		webSearchEnabled: Bool,
		mediaOptions: CloudMediaOptions,
		userMessageId: String = "",
		assistantMessageId: String = "",
		onEvent: @MainActor (CloudAgentEvent) -> Void
	) async throws {
		guard let url = URL(string: "\(normalize(serverUrl))/api/v1/cloud-agent/runs") else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid server URL")
		}
		var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 240)
		request.httpMethod = "POST"
		request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
		request.setValue("application/json", forHTTPHeaderField: "Content-Type")
		request.setValue("text/event-stream", forHTTPHeaderField: "Accept")

		let encodedMessages: [[String: Any]] = messages.map { msg in
			var item: [String: Any] = ["role": msg.role, "content": msg.content]
			if !msg.attachments.isEmpty {
				item["attachments"] = msg.attachments.map { att -> [String: Any] in
					var encoded: [String: Any] = [
						"kind": att.kind,
						"name": att.name,
						"mime_type": att.mimeType,
					]
					if !att.dataUrl.isEmpty { encoded["data_url"] = att.dataUrl }
					if !att.textContent.isEmpty { encoded["text_content"] = att.textContent }
					if !att.textStatus.isEmpty { encoded["text_status"] = att.textStatus }
					if !att.assetId.isEmpty { encoded["asset_id"] = att.assetId }
					if !att.title.isEmpty { encoded["title"] = att.title }
					return encoded
				}
			}
			return item
		}
		var mediaPayload: [String: Any] = [:]
		if !mediaOptions.imageModel.isEmpty { mediaPayload["image_model"] = mediaOptions.imageModel }
		if !mediaOptions.videoModel.isEmpty { mediaPayload["video_model"] = mediaOptions.videoModel }
		if !mediaOptions.aspectRatio.isEmpty { mediaPayload["aspect_ratio"] = mediaOptions.aspectRatio }
		if mediaOptions.durationSeconds > 0 { mediaPayload["duration_seconds"] = mediaOptions.durationSeconds }

		var payload: [String: Any] = [
			"model": model,
			"mode": mode.rawValue,
			"web_search": webSearchEnabled,
			"messages": encodedMessages,
			"media_options": mediaPayload,
		]
		if let conversationId, !conversationId.isEmpty { payload["conversation_id"] = conversationId }
		if let workspaceId { payload["workspace_id"] = workspaceId }
		if !userMessageId.isEmpty { payload["user_message_id"] = userMessageId }
		if !assistantMessageId.isEmpty { payload["assistant_message_id"] = assistantMessageId }
		if !systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
			payload["system_prompt"] = systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines)
		}
		if reasoningEffort != .auto {
			payload["reasoning_effort"] = reasoningEffort.rawValue
		}
		request.httpBody = try JSONSerialization.data(withJSONObject: payload)

		let (bytes, response) = try await session.bytes(for: request)
		guard let http = response as? HTTPURLResponse else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
		}
		guard (200...299).contains(http.statusCode) else {
			var errData = Data()
			for try await byte in bytes {
				errData.append(byte)
				if errData.count > 8192 { break }
			}
			let raw = String(data: errData, encoding: .utf8) ?? ""
			let msg = extractErrorMessage(raw)
			throw CloudAPIError(statusCode: http.statusCode, code: http.statusCode, message: msg.isEmpty ? "HTTP \(http.statusCode)" : msg)
		}
		var currentEvent = ""
		for try await rawLine in bytes.lines {
			try Task.checkCancellation()
			let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
			if line.isEmpty {
				currentEvent = ""
				continue
			}
			if line.hasPrefix("event:") {
				currentEvent = String(line.dropFirst(6)).trimmingCharacters(in: .whitespacesAndNewlines)
				continue
			}
			if line.hasPrefix("data:"), let ev = CloudSseParser.parseCloudAgentSseEvent(eventName: currentEvent, dataLine: line) {
				onEvent(ev)
				if case .done = ev { break }
			}
		}
	}

	public func cancelCloudAgentRun(serverUrl: String, accessToken: String, assistantMessageId: String) async throws -> String {
		let encoded = assistantMessageId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? assistantMessageId
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-agent/runs/\(encoded)/cancel",
			method: "POST",
			bearer: accessToken
		)
		guard let status = data["status"]?.stringValue, status == "cancelled" || status == "already_finished" else {
			throw CloudWorkspaceIssue.invalidResponse
		}
		return status
	}

	public func pollMediaTask(
		serverUrl: String,
		accessToken: String,
		taskId: String,
		protocolName: String,
		conversationId: String?
	) async throws -> CloudMediaTaskPollResult {
		var comps = URLComponents(string: "\(normalize(serverUrl))/api/v1/cloud-agent/media-tasks/\(taskId)")
		var items = [URLQueryItem(name: "protocol", value: protocolName.isEmpty ? "openai" : protocolName)]
		if let conversationId, !conversationId.isEmpty {
			items.append(URLQueryItem(name: "conversation_id", value: conversationId))
		}
		comps?.queryItems = items
		guard let urlStr = comps?.url?.absoluteString else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid URL")
		}
		let data = try await sendJSON(url: urlStr, method: "GET", bearer: accessToken)
		let att: CloudAttachment? = data["attachment"].flatMap { obj in
			let name = obj["name"]?.stringValue ?? ""
			let kind = obj["kind"]?.stringValue ?? "video"
			guard !name.isEmpty else { return nil }
			return CloudAttachment(
				kind: kind,
				name: name,
				mimeType: obj["mime_type"]?.stringValue ?? "video/mp4",
				dataUrl: obj["data_url"]?.stringValue ?? "",
				textContent: obj["text_content"]?.stringValue ?? "",
				assetId: obj["asset_id"]?.stringValue ?? "",
				assetUrl: obj["asset_url"]?.stringValue ?? "",
				title: obj["title"]?.stringValue ?? "",
				taskId: obj["task_id"]?.stringValue ?? taskId,
				protocolName: obj["protocol"]?.stringValue ?? protocolName,
				status: obj["status"]?.stringValue ?? "succeeded",
				durationSeconds: Int(obj["duration_seconds"]?.numberValue ?? 0),
				pageCount: Int(obj["page_count"]?.numberValue ?? 0),
				previewAssetId: obj["preview_asset_id"]?.stringValue ?? "",
				previewUrl: obj["preview_url"]?.stringValue ?? "",
				sizeBytes: Int64(obj["size_bytes"]?.numberValue ?? 0)
			)
		}
		return CloudMediaTaskPollResult(
			status: data["status"]?.stringValue ?? "running",
			progress: data["progress"]?.numberValue ?? 0,
			attachment: att,
			error: data["error"]?.stringValue ?? ""
		)
	}

	func sendJSON(url: String, method: String, bearer: String? = nil, body: [String: Any]? = nil) async throws -> JSONValue {
		guard let parsed = URL(string: url) else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid URL")
		}
		var request = URLRequest(url: parsed, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
		request.httpMethod = method
		request.setValue("application/json", forHTTPHeaderField: "Accept")
		if let bearer, !bearer.isEmpty {
			request.setValue("Bearer \(bearer)", forHTTPHeaderField: "Authorization")
		}
		if let body {
			request.setValue("application/json", forHTTPHeaderField: "Content-Type")
			request.httpBody = try JSONSerialization.data(withJSONObject: body)
		}
		let (data, response) = try await session.data(for: request)
		guard let http = response as? HTTPURLResponse else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
		}
		let root = try? JSONValue.parse(data)
		let code = Int(root?["code"]?.numberValue ?? Double(http.statusCode))
		let raw = String(data: data, encoding: .utf8) ?? ""
		let msg = (root?["message"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? extractErrorMessage(raw)
		if !(200...299).contains(http.statusCode) || (root?["code"] != nil && code != 0) {
			throw CloudAPIError(statusCode: http.statusCode, code: code, message: msg.isEmpty ? "Request failed (\(http.statusCode))" : msg)
		}
		return root?["data"] ?? .object([:])
	}

	private func parseAuthResult(_ data: JSONValue) throws -> CloudAuthResult {
		if data["two_factor_required"]?.boolValue == true {
			return .twoFactorRequired(challenge: data["challenge"]?.stringValue ?? "")
		}
		let access = data["access_token"]?.stringValue ?? ""
		let refresh = data["refresh_token"]?.stringValue ?? ""
		guard !access.isEmpty else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Missing access token")
		}
		return .authenticated(accessToken: access, refreshToken: refresh)
	}

	private func parseConversation(_ obj: JSONValue) throws -> CloudConversationSummary {
		guard let id = obj["id"]?.stringValue, !id.isEmpty,
		      obj["workspace_id"] == nil || obj["workspace_id"]?.stringValue != nil
		else { throw CloudWorkspaceIssue.invalidResponse }
		return CloudConversationSummary(
			id: id,
			workspaceId: obj["workspace_id"]?.stringValue.flatMap { $0.isEmpty ? nil : $0 },
			title: obj["title"]?.stringValue ?? "",
			model: obj["model"]?.stringValue ?? "",
			systemPrompt: obj["system_prompt"]?.stringValue ?? "",
			pinned: obj["pinned"]?.boolValue ?? false,
			messageCount: Int(obj["message_count"]?.numberValue ?? 0),
			lastMessagePreview: obj["last_message_preview"]?.stringValue ?? "",
			createdAt: Int64(obj["created_at"]?.numberValue ?? 0),
			updatedAt: Int64(obj["updated_at"]?.numberValue ?? 0)
		)
	}

	private func parseMessage(_ obj: JSONValue) -> CloudMessage {
		let attachments: [CloudAttachment] = (obj["attachments"]?.arrayValue ?? []).compactMap { att in
			let name = att["name"]?.stringValue ?? ""
			guard !name.isEmpty else { return nil }
			return CloudAttachment(
				kind: (att["kind"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? "file",
				name: name,
				mimeType: (att["mime_type"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? "application/octet-stream",
				dataUrl: att["data_url"]?.stringValue ?? "",
				textContent: att["text_content"]?.stringValue ?? "",
				textStatus: att["text_status"]?.stringValue ?? "",
				assetId: att["asset_id"]?.stringValue ?? "",
				assetUrl: att["asset_url"]?.stringValue ?? "",
				title: att["title"]?.stringValue ?? "",
				taskId: att["task_id"]?.stringValue ?? "",
				protocolName: att["protocol"]?.stringValue ?? "",
				status: att["status"]?.stringValue ?? "",
				durationSeconds: Int(att["duration_seconds"]?.numberValue ?? 0),
				pageCount: Int(att["page_count"]?.numberValue ?? 0),
				previewAssetId: att["preview_asset_id"]?.stringValue ?? "",
				previewUrl: att["preview_url"]?.stringValue ?? "",
				sizeBytes: Int64(att["size_bytes"]?.numberValue ?? 0)
			)
		}
		let toolCalls: [CloudToolCallRecord] = (obj["tool_calls"]?.arrayValue ?? []).compactMap { tc in
			let name = tc["name"]?.stringValue ?? ""
			guard !name.isEmpty else { return nil }
			return CloudToolCallRecord(
				id: tc["id"]?.stringValue ?? name,
				name: name,
				status: tc["status"]?.stringValue ?? "succeeded",
				summary: tc["summary"]?.stringValue ?? "",
				progress: tc["progress"]?.numberValue ?? 0,
				taskId: tc["task_id"]?.stringValue ?? "",
				error: tc["error"]?.stringValue ?? ""
			)
		}
		let role = obj["role"]?.stringValue ?? "assistant"
		let createdAt = Int64(obj["created_at"]?.numberValue ?? 0)
		let rawId = obj["id"]?.stringValue ?? ""
		let resolvedId = rawId.isEmpty ? "srv-\(createdAt)-\(role)-\(UUID().uuidString.prefix(8))" : rawId
		return CloudMessage(
			id: resolvedId,
			conversationId: obj["conversation_id"]?.stringValue ?? "",
			role: role,
			content: obj["content"]?.stringValue ?? "",
			reasoning: obj["reasoning"]?.stringValue ?? "",
			model: obj["model"]?.stringValue ?? "",
			attachments: attachments,
			toolCalls: toolCalls,
			createdAt: createdAt
		)
	}

	private func parsePairRequest(_ obj: JSONValue) -> CloudPairRequestState {
		CloudPairRequestState(
			requestId: obj["request_id"]?.stringValue ?? "",
			targetDeviceId: obj["target_device_id"]?.stringValue ?? "",
			status: obj["status"]?.stringValue ?? "",
			inviteUri: obj["invite_uri"]?.stringValue
		)
	}

	private func extractErrorMessage(_ raw: String) -> String {
		guard let root = try? JSONValue.parse(raw) else { return "" }
		if let msg = root["error"]?["message"]?.stringValue, !msg.isEmpty { return msg }
		return root["message"]?.stringValue ?? ""
	}

	func normalize(_ url: String) -> String {
		CloudOAuthPKCE.normalizeServerURL(url)
	}
}
