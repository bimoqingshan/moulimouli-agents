import Foundation
import Observation

@Observable
public final class CloudChatModel {
	static let accessTokenKey = "moulimouli.cloud.access_token"
	static let refreshTokenKey = "moulimouli.cloud.refresh_token"
	static let serverUrlKey = "moulimouli.cloud.server_url"
	static let modelIdKey = "moulimouli.cloud.model_id"
	static let appModeKey = "moulimouli.prefs.app_mode"
	static let deviceIdKey = "moulimouli.cloud.device_id"
	static let pendingOAuthKey = "moulimouli.cloud.pending_oauth"
	static let defaultSystemPromptKey = "moulimouli.cloud.default_system_prompt"
	static let reasoningEffortKey = "moulimouli.cloud.reasoning_effort"
	static let autoExpandThinkingKey = "moulimouli.cloud.auto_expand_thinking"
	static let cachedConversationsKey = "moulimouli.cloud.cached_conversations"
	static let draftTextKey = "moulimouli.cloud.draft_text"

	private let settings: KeyValueStore
	private let secrets: KeyValueStore
	private let api: any CloudAPI
	private let deviceName: String
	private let deviceId: String
	private var streamTask: Task<Void, Never>?
	private var started = false
	private var pendingOAuth: PendingOAuthSession?

	public private(set) var ready = false
	public var mode: AppMode
	public private(set) var serverUrl: String
	public private(set) var authenticated = false
	public private(set) var user: CloudUser?
	public private(set) var subscription: CloudSubscription?
	public private(set) var models: [CloudModelOption] = []
	public private(set) var selectedModelId: String
	public private(set) var conversations: [CloudConversationSummary] = []
	public private(set) var activeConversationId: String?
	public private(set) var messages: [CloudMessage] = []
	public private(set) var streaming = false
	public private(set) var loadingConversations = false
	public private(set) var loadingMessages = false
	public private(set) var onlineDesktops: [CloudOnlineDesktop] = []
	public private(set) var pairingDesktopId: String?
	public private(set) var defaultSystemPrompt: String
	public private(set) var reasoningEffort: CloudReasoningEffort
	public private(set) var autoExpandThinking: Bool
	public private(set) var usageSeries: CloudUsageSeries?
	public private(set) var usageDays: Int = 30
	public private(set) var loadingUsage = false
	public private(set) var announcements: [CloudAnnouncement] = []
	public private(set) var marketSkills: [CloudMarketSkill] = []
	public private(set) var draftText: String = ""
	public private(set) var lastErrorIsQuota = false
	public var error: String?

	public var activeModel: CloudModelOption? {
		models.first { $0.modelId == selectedModelId || $0.id == selectedModelId } ?? models.first
	}

	public init(
		settings: KeyValueStore,
		secrets: KeyValueStore,
		api: any CloudAPI = URLSessionCloudAPI(),
		deviceName: String = "iPhone",
		defaultMode: AppMode = .cloud
	) {
		self.settings = settings
		self.secrets = secrets
		self.api = api
		self.deviceName = deviceName
		self.serverUrl = settings.get(Self.serverUrlKey)?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty ?? defaultCloudServerUrl
		self.selectedModelId = settings.get(Self.modelIdKey) ?? ""
		self.mode = settings.get(Self.appModeKey).flatMap(AppMode.init(rawValue:)) ?? defaultMode
		self.defaultSystemPrompt = settings.get(Self.defaultSystemPromptKey) ?? ""
		self.reasoningEffort = settings.get(Self.reasoningEffortKey).flatMap(CloudReasoningEffort.init(rawValue:)) ?? .auto
		self.autoExpandThinking = settings.get(Self.autoExpandThinkingKey) == "true"
		self.draftText = settings.get(Self.draftTextKey) ?? ""
		if let cachedRaw = settings.get(Self.cachedConversationsKey)?.data(using: .utf8),
		   let cached = try? JSONDecoder().decode([CloudConversationSummary].self, from: cachedRaw)
		{
			self.conversations = cached
		}
		if let existing = settings.get(Self.deviceIdKey), !existing.isEmpty {
			self.deviceId = existing
		} else {
			let created = "ios_\(UUID().uuidString.replacingOccurrences(of: "-", with: "").prefix(16))"
			settings.set(Self.deviceIdKey, created)
			self.deviceId = created
		}
	}

	public func setMode(_ next: AppMode, persist: Bool = true) {
		mode = next
		if persist || next == .cloud {
			settings.set(Self.appModeKey, next.rawValue)
		}
		if next == .computer && !persist && authenticated {
			refreshOnlineDesktops()
		}
	}

	public func ensureValidStartupMode(paired: Bool) {
		if mode == .computer && !paired && authenticated {
			mode = .cloud
		}
	}

	public func start() {
		guard !started else { return }
		started = true
		guard hasTokens else {
			ready = true
			authenticated = false
			return
		}
		Task { await restoreSession() }
	}

	private var hasTokens: Bool {
		(secrets.get(Self.accessTokenKey)?.isEmpty == false) || (secrets.get(Self.refreshTokenKey)?.isEmpty == false)
	}

	private func restoreSession() async {
		do {
			let profile = try await withAuth { token in
				try await self.api.fetchMe(serverUrl: self.serverUrl, accessToken: token)
			}
			user = profile
			authenticated = true
			ready = true
			error = nil
			refreshWorkspace()
		} catch is CloudAPIError {
			clearSession()
		} catch {
			authenticated = secrets.get(Self.accessTokenKey)?.isEmpty == false
			ready = true
		}
	}

	public func login(username: String, password: String, serverUrl overrideUrl: String? = nil) async throws -> CloudAuthResult {
		if let overrideUrl { saveServerUrl(overrideUrl) }
		let result = try await api.login(
			serverUrl: serverUrl,
			username: username.trimmingCharacters(in: .whitespacesAndNewlines),
			password: password,
			deviceId: deviceId,
			deviceName: deviceName
		)
		if case let .authenticated(access, refresh) = result {
			try await applyAuth(accessToken: access, refreshToken: refresh)
		}
		return result
	}

	public func login2FA(challenge: String, code: String) async throws -> CloudAuthResult {
		let result = try await api.login2FA(
			serverUrl: serverUrl,
			challenge: challenge,
			code: code.trimmingCharacters(in: .whitespacesAndNewlines),
			deviceId: deviceId,
			deviceName: deviceName
		)
		if case let .authenticated(access, refresh) = result {
			try await applyAuth(accessToken: access, refreshToken: refresh)
		}
		return result
	}

	public func register(username: String, password: String, nickname: String = "", serverUrl overrideUrl: String? = nil) async throws -> CloudAuthResult {
		if let overrideUrl { saveServerUrl(overrideUrl) }
		let result = try await api.register(
			serverUrl: serverUrl,
			username: username.trimmingCharacters(in: .whitespacesAndNewlines),
			password: password,
			nickname: nickname.trimmingCharacters(in: .whitespacesAndNewlines),
			deviceId: deviceId,
			deviceName: deviceName
		)
		if case let .authenticated(access, refresh) = result {
			try await applyAuth(accessToken: access, refreshToken: refresh)
		}
		return result
	}

	public func startBrowserOAuth(serverUrl overrideUrl: String? = nil, clientVersion: String = "1.0.0") -> URL {
		if let overrideUrl { saveServerUrl(overrideUrl) }
		let (session, url) = CloudOAuthPKCE.createAuthorizeSession(
			serverUrl: serverUrl,
			clientVersion: clientVersion,
			deviceId: deviceId,
			deviceName: deviceName,
			platform: "ios"
		)
		pendingOAuth = session
		if let data = try? JSONEncoder().encode(session), let text = String(data: data, encoding: .utf8) {
			settings.set(Self.pendingOAuthKey, text)
		}
		return url
	}

	public func completeBrowserOAuth(callbackURL: URL) async throws -> Bool {
		guard let params = CloudOAuthPKCE.parseCallbackURL(callbackURL) else { return false }
		let session: PendingOAuthSession? = pendingOAuth ?? settings.get(Self.pendingOAuthKey).flatMap { raw in
			guard let data = raw.data(using: .utf8) else { return nil }
			return try? JSONDecoder().decode(PendingOAuthSession.self, from: data)
		}
		pendingOAuth = nil
		settings.remove(Self.pendingOAuthKey)
		guard let session else { return false }
		guard WallClock.nowMs() - session.createdAtMs <= CloudOAuthPKCE.sessionTTLMs else { return false }
		guard params.state == session.state else { return false }
		saveServerUrl(session.serverUrl)
		let tokens = try await api.exchangeOAuthCode(
			serverUrl: session.serverUrl,
			code: params.code,
			codeVerifier: session.codeVerifier
		)
		try await applyAuth(accessToken: tokens.accessToken, refreshToken: tokens.refreshToken)
		return true
	}

	public func createWebHandoffUrl(next: String = "/wallet") async throws -> URL? {
		let urlString = try await withAuth { token in
			try await self.api.createWebHandoffUrl(serverUrl: self.serverUrl, accessToken: token, next: next)
		}
		return URL(string: urlString)
	}

	public func updateNickname(_ nickname: String) async throws -> CloudUser {
		let clean = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
		let updated = try await withAuth { token in
			try await self.api.updateProfile(serverUrl: self.serverUrl, accessToken: token, nickname: clean)
		}
		user = updated
		return updated
	}

	public func changePassword(oldPassword: String, newPassword: String) async throws {
		try await withAuth { token in
			try await self.api.changePassword(serverUrl: self.serverUrl, accessToken: token, oldPassword: oldPassword, newPassword: newPassword)
		}
	}

	public func redeemCode(_ code: String) async throws -> CloudRedeemResult {
		let result = try await withAuth { token in
			try await self.api.redeemCode(serverUrl: self.serverUrl, accessToken: token, code: code.trimmingCharacters(in: .whitespacesAndNewlines))
		}
		if let sub = try? await withAuth({ try await self.api.fetchSubscription(serverUrl: self.serverUrl, accessToken: $0) }) {
			subscription = sub
		}
		return result
	}

	public func refreshUsage(days: Int? = nil) {
		guard authenticated else { return }
		let targetDays = days ?? usageDays
		usageDays = targetDays
		loadingUsage = true
		Task {
			defer { loadingUsage = false }
			if let series = try? await withAuth({ try await self.api.fetchUsageSeries(serverUrl: self.serverUrl, accessToken: $0, days: targetDays) }) {
				usageSeries = series
			}
		}
	}

	public func refreshAnnouncements() {
		guard authenticated else { return }
		Task {
			if let list = try? await withAuth({ try await self.api.fetchAnnouncements(serverUrl: self.serverUrl, accessToken: $0) }) {
				announcements = list
			}
		}
	}

	public func markAnnouncementRead(_ id: String) {
		announcements = announcements.map { item in
			var copy = item
			if copy.id == id { copy.read = true }
			return copy
		}
		Task {
			try? await withAuth { token in
				try await self.api.markAnnouncementRead(serverUrl: self.serverUrl, accessToken: token, announcementId: id)
			}
		}
	}

	public func setDefaultSystemPrompt(_ prompt: String) {
		defaultSystemPrompt = prompt
		settings.set(Self.defaultSystemPromptKey, prompt)
	}

	public func setReasoningEffort(_ effort: CloudReasoningEffort) {
		reasoningEffort = effort
		settings.set(Self.reasoningEffortKey, effort.rawValue)
	}

	public func setAutoExpandThinking(_ enabled: Bool) {
		autoExpandThinking = enabled
		settings.set(Self.autoExpandThinkingKey, enabled ? "true" : "false")
	}

	public func updateServerUrl(_ url: String) {
		saveServerUrl(url)
	}

	private func applyAuth(accessToken: String, refreshToken: String) async throws {
		secrets.set(Self.accessTokenKey, accessToken)
		if !refreshToken.isEmpty { secrets.set(Self.refreshTokenKey, refreshToken) }
		user = try await withAuth { token in
			try await self.api.fetchMe(serverUrl: self.serverUrl, accessToken: token)
		}
		authenticated = true
		ready = true
		error = nil
		refreshWorkspace()
	}

	public func refreshWorkspace() {
		guard authenticated else { return }
		Task {
			if let sub = try? await withAuth({ try await self.api.fetchSubscription(serverUrl: self.serverUrl, accessToken: $0) }) {
				subscription = sub
			}
		}
		Task {
			if let fetched = try? await withAuth({ try await self.api.fetchModels(serverUrl: self.serverUrl, accessToken: $0) }) {
				models = fetched
				if !fetched.contains(where: { $0.modelId == selectedModelId || $0.id == selectedModelId }),
				   let first = fetched.first
				{
					selectedModelId = first.modelId
					settings.set(Self.modelIdKey, first.modelId)
				}
			}
		}
		refreshConversations()
		refreshOnlineDesktops()
		Task {
			if let skills = try? await withAuth({ try await self.api.fetchMarketSkills(serverUrl: self.serverUrl, accessToken: $0) }) {
				marketSkills = skills
			}
		}
	}

	public func setDraftText(_ text: String) {
		guard draftText != text else { return }
		draftText = text
		if text.isEmpty {
			settings.remove(Self.draftTextKey)
		} else {
			settings.set(Self.draftTextKey, text)
		}
	}

	public func refreshConversations() {
		guard authenticated else { return }
		loadingConversations = true
		Task {
			defer { loadingConversations = false }
			if let rows = try? await withAuth({ try await self.api.listConversations(serverUrl: self.serverUrl, accessToken: $0) }) {
				conversations = rows
				saveCachedConversations(rows)
			}
		}
	}

	public func refreshOnlineDesktops() {
		guard authenticated else { return }
		Task {
			if let rows = try? await withAuth({ try await self.api.listOnlineDesktops(serverUrl: self.serverUrl, accessToken: $0) }) {
				onlineDesktops = rows
			}
		}
	}

	public func selectModel(_ modelId: String) {
		selectedModelId = modelId
		settings.set(Self.modelIdKey, modelId)
		if let activeId = activeConversationId {
			Task {
				_ = try? await withAuth { token in
					try await self.api.updateConversation(
						serverUrl: self.serverUrl,
						accessToken: token,
						conversationId: activeId,
						title: nil,
						model: modelId,
						systemPrompt: nil,
						pinned: nil
					)
				}
			}
		}
	}

	public func newConversation() {
		stopStreaming()
		activeConversationId = nil
		messages = []
		error = nil
	}

	public func selectConversation(_ id: String) {
		if id == activeConversationId && !messages.isEmpty { return }
		stopStreaming()
		activeConversationId = id
		messages = []
		loadingMessages = true
		error = nil
		Task {
			defer { loadingMessages = false }
			do {
				let (conv, loaded) = try await withAuth { token in
					try await self.api.getConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id)
				}
				guard activeConversationId == id else { return }
				messages = loaded
				if !conv.model.isEmpty { selectedModelId = conv.model }
			} catch {
				if activeConversationId == id { self.error = error.localizedDescription }
			}
		}
	}

	public func sendMessage(_ rawText: String, attachments: [CloudAttachment] = []) {
		let text = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
		guard (!text.isEmpty || !attachments.isEmpty), !streaming, authenticated else { return }
		let modelId = activeModel?.modelId ?? selectedModelId
		guard !modelId.isEmpty else {
			error = L10n.Cloud.noModels
			lastErrorIsQuota = false
			return
		}
		let isImageModel = activeModel?.category == "image"

		let now = Int64(Date().timeIntervalSince1970 * 1000)
		let userMsg = CloudMessage(id: localId("u"), role: "user", content: text, model: modelId, attachments: attachments, createdAt: now)
		let assistantId = localId("a")
		let placeholder = CloudMessage(id: assistantId, role: "assistant", content: "", model: modelId, createdAt: now + 1, streaming: true)
		let history = messages.filter { !$0.streaming && (!$0.content.isEmpty || !$0.attachments.isEmpty) } + [userMsg]
		let activeConv = conversations.first { $0.id == activeConversationId }
		let effectiveSystemPrompt = (activeConv?.systemPrompt.isEmpty == false ? activeConv?.systemPrompt : nil) ?? defaultSystemPrompt
		let effort = reasoningEffort

		messages.append(userMsg)
		messages.append(placeholder)
		streaming = true
		error = nil
		lastErrorIsQuota = false

		streamTask = Task {
			var convId = activeConversationId
			var contentAcc = ""
			var reasoningAcc = ""
			var generatedAttachments: [CloudAttachment] = []
			defer {
				streaming = false
				streamTask = nil
			}
			do {
				if convId == nil {
					let created = try await withAuth { token in
						try await self.api.createConversation(serverUrl: self.serverUrl, accessToken: token, model: modelId, title: "", systemPrompt: self.defaultSystemPrompt)
					}
					convId = created.id
					activeConversationId = created.id
					let nextList = [created] + conversations.filter { $0.id != created.id }
					conversations = nextList
					saveCachedConversations(nextList)
				}
				if isImageModel {
					let img = try await withAuth { token in
						try await self.api.generateImage(
							serverUrl: self.serverUrl,
							accessToken: token,
							model: modelId,
							prompt: text.isEmpty ? "Generate an image" : text
						)
					}
					generatedAttachments = [img]
					if let idx = messages.firstIndex(where: { $0.id == assistantId }) {
						messages[idx].attachments = generatedAttachments
						messages[idx].streaming = false
					}
				} else {
					try await withAuth { token in
						try await self.api.streamChatCompletion(
							serverUrl: self.serverUrl,
							accessToken: token,
							model: modelId,
							messages: history,
							systemPrompt: effectiveSystemPrompt,
							reasoningEffort: effort,
							onDelta: { delta in
								contentAcc += delta
								self.updateMessage(id: assistantId, content: contentAcc, reasoning: reasoningAcc, streaming: true)
							},
							onReasoningDelta: { delta in
								reasoningAcc += delta
								self.updateMessage(id: assistantId, content: contentAcc, reasoning: reasoningAcc, streaming: true)
							}
						)
					}
					updateMessage(id: assistantId, content: contentAcc, reasoning: reasoningAcc, streaming: false)
				}
				if let convId {
					try await persistTurn(conversationId: convId, userMsg: userMsg, assistantId: assistantId, content: contentAcc, reasoning: reasoningAcc, modelId: modelId, attachments: generatedAttachments)
				}
			} catch is CancellationError {
				updateMessage(id: assistantId, content: contentAcc, reasoning: reasoningAcc, streaming: false)
				if let convId, !contentAcc.isEmpty {
					try? await persistTurn(conversationId: convId, userMsg: userMsg, assistantId: assistantId, content: contentAcc, reasoning: reasoningAcc, modelId: modelId, attachments: generatedAttachments)
				}
			} catch {
				let msg = error.localizedDescription
				self.error = msg
				self.lastErrorIsQuota = Self.isQuotaError(error)
				if let idx = messages.firstIndex(where: { $0.id == assistantId }) {
					messages[idx].streaming = false
					messages[idx].content = contentAcc
					messages[idx].reasoning = reasoningAcc
					messages[idx].error = msg
				}
			}
		}
	}

	public func regenerateFrom(_ assistantMessageId: String) {
		guard !streaming, let idx = messages.firstIndex(where: { $0.id == assistantMessageId }), idx > 0 else { return }
		guard let userMsg = messages[0..<idx].last(where: { $0.role == "user" }) else { return }
		editAndResend(messageId: userMsg.id, newText: userMsg.content)
	}

	public func editAndResend(messageId: String, newText: String) {
		guard !streaming, let idx = messages.firstIndex(where: { $0.id == messageId }) else { return }
		let original = messages[idx]
		let convId = activeConversationId
		messages = Array(messages[0..<idx])
		error = nil
		Task {
			if let convId {
				_ = try? await withAuth { token in
					try await self.api.truncateConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: convId, fromMessageId: messageId)
				}
			}
			sendMessage(newText, attachments: original.attachments)
		}
	}

	public func renameConversation(_ id: String, title: String) {
		let clean = title.trimmingCharacters(in: .whitespacesAndNewlines)
		guard !clean.isEmpty else { return }
		Task {
			guard let updated = try? await withAuth({ token in
				try await self.api.updateConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id, title: clean, model: nil, systemPrompt: nil, pinned: nil)
			}) else { return }
			conversations = conversations.map { $0.id == updated.id ? updated : $0 }
		}
	}

	public func updateConversationSystemPrompt(_ id: String, systemPrompt: String) {
		Task {
			guard let updated = try? await withAuth({ token in
				try await self.api.updateConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id, title: nil, model: nil, systemPrompt: systemPrompt, pinned: nil)
			}) else { return }
			conversations = conversations.map { $0.id == updated.id ? updated : $0 }
		}
	}

	public func exportConversationMarkdown() -> String {
		let title = conversations.first(where: { $0.id == activeConversationId })?.title.nilIfEmpty ?? "MouliMouli Chat"
		var lines: [String] = ["# \(title)"]
		for msg in messages where !msg.streaming {
			lines.append("")
			lines.append(msg.role == "user" ? "## User" : "## MouliMouli")
			if !msg.attachments.isEmpty {
				lines.append("")
				lines.append("Attachments: \(msg.attachments.map(\.name).joined(separator: ", "))")
			}
			lines.append("")
			lines.append(msg.content)
		}
		return lines.joined(separator: "\n")
	}

	private func persistTurn(conversationId: String, userMsg: CloudMessage, assistantId: String, content: String, reasoning: String, modelId: String, attachments: [CloudAttachment] = []) async throws {
		var savedUser = userMsg
		savedUser.conversationId = conversationId
		let savedAssistant = CloudMessage(
			id: assistantId,
			conversationId: conversationId,
			role: "assistant",
			content: content,
			reasoning: reasoning,
			model: modelId,
			attachments: attachments,
			createdAt: Int64(Date().timeIntervalSince1970 * 1000)
		)
		let (updated, _) = try await withAuth { token in
			try await self.api.appendMessages(
				serverUrl: self.serverUrl,
				accessToken: token,
				conversationId: conversationId,
				messages: [savedUser, savedAssistant]
			)
		}
		let nextList = ([updated] + conversations.filter { $0.id != updated.id }).sorted { lhs, rhs in
			if lhs.pinned != rhs.pinned { return lhs.pinned && !rhs.pinned }
			return lhs.updatedAt > rhs.updatedAt
		}
		conversations = nextList
		saveCachedConversations(nextList)
	}

	private func updateMessage(id: String, content: String, reasoning: String, streaming: Bool) {
		guard let idx = messages.firstIndex(where: { $0.id == id }) else { return }
		messages[idx].content = content
		messages[idx].reasoning = reasoning
		messages[idx].streaming = streaming
	}

	public func stopStreaming() {
		streamTask?.cancel()
		streamTask = nil
	}

	public func pinConversation(_ id: String, pinned: Bool) {
		Task {
			guard let updated = try? await withAuth({ token in
				try await self.api.updateConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id, title: nil, model: nil, systemPrompt: nil, pinned: pinned)
			}) else { return }
			conversations = conversations.map { $0.id == updated.id ? updated : $0 }.sorted { lhs, rhs in
				if lhs.pinned != rhs.pinned { return lhs.pinned && !rhs.pinned }
				return lhs.updatedAt > rhs.updatedAt
			}
		}
	}

	public func deleteConversation(_ id: String) {
		Task {
			guard (try? await withAuth({ token in
				try await self.api.deleteConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id)
			})) != nil else { return }
			conversations.removeAll { $0.id == id }
			if activeConversationId == id {
				activeConversationId = nil
				messages = []
			}
		}
	}

	public func pairWithOnlineDesktop(_ targetDeviceId: String, pollAttempts: Int = 30, pollIntervalNs: UInt64 = 1_500_000_000) async -> String? {
		pairingDesktopId = targetDeviceId
		error = nil
		defer { pairingDesktopId = nil }
		do {
			let created = try await withAuth { token in
				try await self.api.requestDesktopPair(
					serverUrl: self.serverUrl,
					accessToken: token,
					targetDeviceId: targetDeviceId,
					mobileDeviceId: self.deviceId,
					mobileDeviceName: self.deviceName,
					mobileIdentityKey: ""
				)
			}
			for _ in 0..<pollAttempts {
				let polled = try await withAuth { token in
					try await self.api.pollDesktopPairRequest(serverUrl: self.serverUrl, accessToken: token, requestId: created.requestId)
				}
				if polled.status == "approved" { return polled.inviteUri }
				if polled.status == "rejected" { return nil }
				try? await Task.sleep(nanoseconds: pollIntervalNs)
			}
			return nil
		} catch {
			self.error = error.localizedDescription
			return nil
		}
	}

	public func signOut() {
		stopStreaming()
		let access = secrets.get(Self.accessTokenKey)
		let refresh = secrets.get(Self.refreshTokenKey)
		let url = serverUrl
		clearSession()
		if let access, !access.isEmpty {
			Task { await api.logout(serverUrl: url, accessToken: access, refreshToken: refresh) }
		}
	}

	private func saveCachedConversations(_ rows: [CloudConversationSummary]) {
		let trimmed = Array(rows.prefix(50))
		if let data = try? JSONEncoder().encode(trimmed), let text = String(data: data, encoding: .utf8) {
			settings.set(Self.cachedConversationsKey, text)
		}
	}

	private static func isQuotaError(_ error: Error) -> Bool {
		if let apiErr = error as? CloudAPIError, apiErr.statusCode == 402 || apiErr.statusCode == 429 {
			return true
		}
		let msg = error.localizedDescription.lowercased()
		return msg.contains("quota") || msg.contains("balance") || msg.contains("credit")
			|| msg.contains("insufficient") || msg.contains("余额") || msg.contains("配额") || msg.contains("额度")
	}

	private func clearSession() {
		secrets.remove(Self.accessTokenKey)
		secrets.remove(Self.refreshTokenKey)
		settings.remove(Self.cachedConversationsKey)
		settings.remove(Self.draftTextKey)
		draftText = ""
		lastErrorIsQuota = false
		authenticated = false
		user = nil
		subscription = nil
		models = []
		conversations = []
		activeConversationId = nil
		messages = []
		onlineDesktops = []
		ready = true
	}

	private func withAuth<T>(_ op: (String) async throws -> T) async throws -> T {
		let token: String
		if let saved = secrets.get(Self.accessTokenKey), !saved.isEmpty {
			token = saved
		} else if let refreshed = await refreshAccessToken() {
			token = refreshed
		} else {
			throw CloudAPIError(statusCode: 401, code: 40100, message: "Unauthorized")
		}
		do {
			return try await op(token)
		} catch let apiError as CloudAPIError where apiError.statusCode == 401 {
			guard let refreshed = await refreshAccessToken() else {
				clearSession()
				throw apiError
			}
			return try await op(refreshed)
		}
	}

	private func refreshAccessToken() async -> String? {
		guard let refresh = secrets.get(Self.refreshTokenKey), !refresh.isEmpty else { return nil }
		guard let result = try? await api.refresh(serverUrl: serverUrl, refreshToken: refresh) else { return nil }
		secrets.set(Self.accessTokenKey, result.accessToken)
		secrets.set(Self.refreshTokenKey, result.refreshToken)
		return result.accessToken
	}

	private func saveServerUrl(_ url: String) {
		var clean = url.trimmingCharacters(in: .whitespacesAndNewlines)
		while clean.hasSuffix("/") { clean.removeLast() }
		let resolved = clean.isEmpty ? defaultCloudServerUrl : clean
		serverUrl = resolved
		settings.set(Self.serverUrlKey, resolved)
	}

	private func localId(_ prefix: String) -> String {
		"\(prefix)_\(UUID().uuidString.prefix(12))"
	}
}

private extension String {
	var nilIfEmpty: String? { isEmpty ? nil : self }
}
