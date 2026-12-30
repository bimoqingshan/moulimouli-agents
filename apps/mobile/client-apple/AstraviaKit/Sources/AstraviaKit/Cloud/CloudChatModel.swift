import Foundation
import Observation

@Observable
public final class CloudChatModel {
	static let pushRouteKey = "moulimouli.cloud.push_route"
	public private(set) var pushRoute: String?
	static let accessTokenKey = "moulimouli.cloud.access_token"
	static let refreshTokenKey = "moulimouli.cloud.refresh_token"
	static let serverUrlKey = "moulimouli.cloud.server_url"
	static let modelIdKey = "moulimouli.cloud.model_id"
	static let defaultTextModelKey = "moulimouli.cloud.default_text_model"
	static let defaultImageModelKey = "moulimouli.cloud.default_image_model"
	static let defaultVideoModelKey = "moulimouli.cloud.default_video_model"
	static let appModeKey = "moulimouli.prefs.app_mode"
	static let deviceIdKey = "moulimouli.cloud.device_id"
	static let pendingOAuthKey = "moulimouli.cloud.pending_oauth"
	static let defaultSystemPromptKey = "moulimouli.cloud.default_system_prompt"
	static let reasoningEffortKey = "moulimouli.cloud.reasoning_effort"
	static let autoExpandThinkingKey = "moulimouli.cloud.auto_expand_thinking"
	static let cachedConversationsKey = "moulimouli.cloud.cached_conversations"
	static let draftTextKey = "moulimouli.cloud.draft_text"
	static let themeModeKey = "moulimouli.prefs.theme_mode"
	static let textScaleKey = "moulimouli.prefs.text_scale"
	static let openNewChatOnLaunchKey = "moulimouli.prefs.open_new_chat_on_launch"
	static let defaultLaunchModeKey = "moulimouli.prefs.default_launch_mode"
	static let voiceAutoReadKey = "moulimouli.prefs.voice_auto_read"
	static let voiceRateKey = "moulimouli.prefs.voice_rate"
	static let cloudMemoryEnabledKey = "moulimouli.prefs.cloud_memory_enabled"
	static let cloudMemoryTextKey = "moulimouli.prefs.cloud_memory_text"

	private let settings: KeyValueStore
	private let secrets: KeyValueStore
	private let api: any CloudAPI
	private let deviceName: String
	private let deviceId: String
	private final class ActiveCloudRun {
		var convId: String?
		let assistantId: String
		var messages: [CloudMessage]
		var task: Task<Void, Never>?

		init(convId: String?, assistantId: String, messages: [CloudMessage]) {
			self.convId = convId
			self.assistantId = assistantId
			self.messages = messages
		}
	}

	private var activeRuns: [String: ActiveCloudRun] = [:]
	private var started = false
	private var pendingOAuth: PendingOAuthSession?
	private var oauthCompleting = false
	private var lastCompletedOAuthCode: String?
	private var cachedAccessToken: String?
	private var cachedRefreshToken: String?

	public private(set) var ready = false
	public var mode: AppMode
	public private(set) var serverUrl: String
	public private(set) var authenticated = false
	public private(set) var user: CloudUser?
	public private(set) var subscription: CloudSubscription?
	public private(set) var models: [CloudModelOption] = []
	public private(set) var selectedModelId: String
	public private(set) var defaultTextModelId: String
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
	public private(set) var cloudResources: [CloudResourceAsset] = []
	public private(set) var loadingResources = false
	public private(set) var resourcesError: String?
	public private(set) var draftText: String = ""
	public private(set) var draftAttachments: [CloudDraftAttachment] = []
	public private(set) var preparingDraft = false
	private var draftTarget = UUID()
	private var draftAssets: [UUID: CloudAttachment] = [:]
	private var modelRefresh: Task<Void, Never>?
	public private(set) var lastErrorIsQuota = false
	public var agentMode: CloudAgentMode = .agent
	public var mediaOptions = CloudMediaOptions()
	public var webSearchEnabled = true
	public var themeMode: AppThemeMode = .light
	public var textScale: ChatTextScale = .standard
	public var openNewChatOnLaunch = false
	public var defaultLaunchMode: AppMode = .cloud
	public var voiceAutoRead = false
	public var voiceRate: Float = 1.0
	public var cloudMemoryEnabled = true
	public var cloudMemoryText = ""
	public var error: String?

	public var textModels: [CloudModelOption] { models.filter { $0.category == "text" } }
	public var imageModels: [CloudModelOption] { models.filter { $0.category == "image" } }
	public var videoModels: [CloudModelOption] { models.filter { $0.category == "video" } }

	public var activeModel: CloudModelOption? {
		models.first { $0.modelId == selectedModelId || $0.id == selectedModelId } ?? textModels.first ?? models.first
	}

	public var activeDefaultTextModel: CloudModelOption? {
		models.first { $0.modelId == defaultTextModelId || $0.id == defaultTextModelId }
			?? activeModel.flatMap { $0.category == "text" ? $0 : nil }
			?? textModels.first
	}

	public var activeDefaultImageModel: CloudModelOption? {
		imageModels.first { $0.modelId == mediaOptions.imageModel || $0.id == mediaOptions.imageModel }
			?? imageModels.first
	}

	public var activeDefaultVideoModel: CloudModelOption? {
		videoModels.first { $0.modelId == mediaOptions.videoModel || $0.id == mediaOptions.videoModel }
			?? videoModels.first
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
		self.pushRoute = settings.get(Self.pushRouteKey).flatMap(RemotePush.validRoute)
		self.serverUrl = CloudOAuthPKCE.normalizeServerURL(settings.get(Self.serverUrlKey) ?? defaultCloudServerUrl)
		let legacyModel = settings.get(Self.modelIdKey) ?? ""
		let savedDefaultText = settings.get(Self.defaultTextModelKey)?.nilIfEmpty ?? legacyModel
		self.defaultTextModelId = savedDefaultText
		self.selectedModelId = legacyModel.isEmpty ? savedDefaultText : legacyModel
		self.mediaOptions = CloudMediaOptions(
			imageModel: settings.get(Self.defaultImageModelKey) ?? "",
			videoModel: settings.get(Self.defaultVideoModelKey) ?? ""
		)
		self.mode = settings.get(Self.appModeKey).flatMap(AppMode.init(rawValue:)) ?? defaultMode
		self.defaultSystemPrompt = settings.get(Self.defaultSystemPromptKey) ?? ""
		self.reasoningEffort = settings.get(Self.reasoningEffortKey).flatMap(CloudReasoningEffort.init(rawValue:)) ?? .auto
		self.autoExpandThinking = settings.get(Self.autoExpandThinkingKey) == "true"
		self.draftText = settings.get(Self.draftTextKey) ?? ""
		self.themeMode = settings.get(Self.themeModeKey).flatMap(AppThemeMode.init(rawValue:)) ?? .light
		self.textScale = settings.get(Self.textScaleKey).flatMap(ChatTextScale.init(rawValue:)) ?? .standard
		self.openNewChatOnLaunch = settings.get(Self.openNewChatOnLaunchKey) == "true"
		self.defaultLaunchMode = settings.get(Self.defaultLaunchModeKey).flatMap(AppMode.init(rawValue:)) ?? .cloud
		self.voiceAutoRead = settings.get(Self.voiceAutoReadKey) == "true"
		self.voiceRate = settings.get(Self.voiceRateKey).flatMap(Float.init) ?? 1.0
		if let memFlag = settings.get(Self.cloudMemoryEnabledKey) {
			self.cloudMemoryEnabled = memFlag == "true"
		}
		self.cloudMemoryText = settings.get(Self.cloudMemoryTextKey) ?? ""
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
		} else if defaultLaunchMode == .computer && paired {
			mode = .computer
		}
		if openNewChatOnLaunch && mode == .cloud {
			activeConversationId = nil
			messages = []
		}
	}

	public func setThemeMode(_ next: AppThemeMode) {
		themeMode = next
		settings.set(Self.themeModeKey, next.rawValue)
	}

	public func setTextScale(_ next: ChatTextScale) {
		textScale = next
		settings.set(Self.textScaleKey, next.rawValue)
	}

	public func setOpenNewChatOnLaunch(_ enabled: Bool) {
		openNewChatOnLaunch = enabled
		settings.set(Self.openNewChatOnLaunchKey, enabled ? "true" : "false")
	}

	public func setDefaultLaunchMode(_ next: AppMode) {
		defaultLaunchMode = next
		settings.set(Self.defaultLaunchModeKey, next.rawValue)
	}

	public func setVoiceAutoRead(_ enabled: Bool) {
		voiceAutoRead = enabled
		settings.set(Self.voiceAutoReadKey, enabled ? "true" : "false")
	}

	public func setVoiceRate(_ rate: Float) {
		let clamped = min(max(rate, 0.6), 1.6)
		voiceRate = clamped
		settings.set(Self.voiceRateKey, String(format: "%.1f", clamped))
	}

	public func setCloudMemoryEnabled(_ enabled: Bool) {
		cloudMemoryEnabled = enabled
		settings.set(Self.cloudMemoryEnabledKey, enabled ? "true" : "false")
		pushCloudMemory()
	}

	public func setCloudMemoryText(_ text: String) {
		cloudMemoryText = text
		settings.set(Self.cloudMemoryTextKey, text)
		pushCloudMemory()
	}

	public func refreshCloudMemory() {
		guard authenticated else { return }
		Task {
			if let remote = try? await withAuth({ try await self.api.fetchCloudMemory(serverUrl: self.serverUrl, accessToken: $0) }) {
				cloudMemoryEnabled = remote.enabled
				cloudMemoryText = remote.content
				settings.set(Self.cloudMemoryEnabledKey, remote.enabled ? "true" : "false")
				settings.set(Self.cloudMemoryTextKey, remote.content)
			}
		}
	}

	private func pushCloudMemory() {
		guard authenticated else { return }
		let enabled = cloudMemoryEnabled
		let content = cloudMemoryText
		Task {
			_ = try? await withAuth({ try await self.api.updateCloudMemory(serverUrl: self.serverUrl, accessToken: $0, enabled: enabled, content: content) })
		}
	}

	public func uploadAttachmentAsset(name: String, mimeType: String, data: Data, kind: String = "file") async throws -> CloudAttachment {
		let convId = activeConversationId
		let uploaded = try await withAuth { token in
			try await self.api.uploadCloudAsset(
				serverUrl: self.serverUrl,
				accessToken: token,
				conversationId: convId,
				kind: kind,
				name: name,
				mimeType: mimeType,
				data: data
			)
		}
		return CloudAttachment(
			kind: uploaded.kind,
			name: uploaded.name,
			mimeType: uploaded.mimeType,
			textContent: uploaded.textContent,
			textStatus: uploaded.textStatus,
			assetId: uploaded.id,
			assetUrl: uploaded.assetUrl,
			sizeBytes: uploaded.sizeBytes
		)
	}

	public func deleteAccount(password: String) async throws {
		try await withAuth { token in
			try await self.api.deleteAccount(serverUrl: self.serverUrl, accessToken: token, password: password)
		}
		stopAllStreaming()
		clearSession()
	}

	public func submitReport(
		category: String,
		conversationId: String? = nil,
		messageId: String? = nil,
		reason: String,
		detail: String = ""
	) async throws {
		try await withAuth { token in
			try await self.api.submitReport(
				serverUrl: self.serverUrl,
				accessToken: token,
				category: category,
				conversationId: conversationId,
				messageId: messageId,
				reason: reason,
				detail: detail,
				platform: "ios"
			)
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

	private var accessTokenValue: String? {
		if let cachedAccessToken, !cachedAccessToken.isEmpty { return cachedAccessToken }
		let saved = secrets.get(Self.accessTokenKey)?.nilIfEmpty
		if let saved { cachedAccessToken = saved }
		return saved
	}

	private var refreshTokenValue: String? {
		if let cachedRefreshToken, !cachedRefreshToken.isEmpty { return cachedRefreshToken }
		let saved = secrets.get(Self.refreshTokenKey)?.nilIfEmpty
		if let saved { cachedRefreshToken = saved }
		return saved
	}

	private var hasTokens: Bool {
		(accessTokenValue?.isEmpty == false) || (refreshTokenValue?.isEmpty == false)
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
			authenticated = accessTokenValue?.isEmpty == false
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
		if params.code == lastCompletedOAuthCode && authenticated { return true }
		guard !oauthCompleting else { return false }
		let session: PendingOAuthSession? = pendingOAuth ?? settings.get(Self.pendingOAuthKey).flatMap { raw in
			guard let data = raw.data(using: .utf8) else { return nil }
			return try? JSONDecoder().decode(PendingOAuthSession.self, from: data)
		}
		guard let session else { return false }
		guard WallClock.nowMs() - session.createdAtMs <= CloudOAuthPKCE.sessionTTLMs else {
			pendingOAuth = nil
			settings.remove(Self.pendingOAuthKey)
			return false
		}
		guard params.state == session.state else { return false }
		oauthCompleting = true
		defer { oauthCompleting = false }
		pendingOAuth = nil
		settings.remove(Self.pendingOAuthKey)
		saveServerUrl(session.serverUrl)
		let tokens = try await api.exchangeOAuthCode(
			serverUrl: session.serverUrl,
			code: params.code,
			codeVerifier: session.codeVerifier
		)
		try await applyAuth(accessToken: tokens.accessToken, refreshToken: tokens.refreshToken)
		lastCompletedOAuthCode = params.code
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
		cachedAccessToken = accessToken.nilIfEmpty
		secrets.set(Self.accessTokenKey, accessToken)
		if !refreshToken.isEmpty {
			cachedRefreshToken = refreshToken
			secrets.set(Self.refreshTokenKey, refreshToken)
		}
		user = try await withAuth { token in
			try await self.api.fetchMe(serverUrl: self.serverUrl, accessToken: token)
		}
		authenticated = true
		ready = true
		error = nil
		refreshWorkspace()
		// Complete sign-in with a selected model when available, independent of the other refreshes.
		await modelRefresh?.value
	}

	public func refreshWorkspace() {
		guard authenticated else { return }
		Task {
			if let sub = try? await withAuth({ try await self.api.fetchSubscription(serverUrl: self.serverUrl, accessToken: $0) }) {
				subscription = sub
			}
		}
		refreshModels()
		refreshConversations()
		refreshOnlineDesktops()
		refreshCloudMemory()
		Task {
			if let skills = try? await withAuth({ try await self.api.fetchMarketSkills(serverUrl: self.serverUrl, accessToken: $0) }) {
				marketSkills = skills
			}
		}
	}

	@discardableResult
	private func refreshModels() -> Task<Void, Never> {
		if let modelRefresh { return modelRefresh }
		let task = Task {
			defer { if !Task.isCancelled { modelRefresh = nil } }
			if let fetched = try? await withAuth({ try await self.api.fetchModels(serverUrl: self.serverUrl, accessToken: $0) }),
			   !Task.isCancelled, authenticated {
				models = fetched
				if !fetched.contains(where: { $0.category == "text" && ($0.modelId == defaultTextModelId || $0.id == defaultTextModelId) }),
				   let firstText = fetched.first(where: { $0.category == "text" }) ?? fetched.first
				{
					defaultTextModelId = firstText.modelId
					settings.set(Self.defaultTextModelKey, firstText.modelId)
				}
				if !fetched.contains(where: { $0.modelId == selectedModelId || $0.id == selectedModelId }) {
					let nextSelected = defaultTextModelId.isEmpty
						? ((fetched.first(where: { $0.category == "text" }) ?? fetched.first)?.modelId ?? "")
						: defaultTextModelId
					if !nextSelected.isEmpty {
						selectedModelId = nextSelected
						settings.set(Self.modelIdKey, nextSelected)
					}
				}
				if mediaOptions.imageModel.isEmpty || !fetched.contains(where: { $0.category == "image" && ($0.modelId == mediaOptions.imageModel || $0.id == mediaOptions.imageModel) }),
				   let imgFirst = fetched.first(where: { $0.category == "image" })
				{
					mediaOptions.imageModel = imgFirst.modelId
					settings.set(Self.defaultImageModelKey, imgFirst.modelId)
				}
				if mediaOptions.videoModel.isEmpty || !fetched.contains(where: { $0.category == "video" && ($0.modelId == mediaOptions.videoModel || $0.id == mediaOptions.videoModel) }),
				   let vidFirst = fetched.first(where: { $0.category == "video" })
				{
					mediaOptions.videoModel = vidFirst.modelId
					settings.set(Self.defaultVideoModelKey, vidFirst.modelId)
				}
			}
		}
		modelRefresh = task
		return task
	}

	@discardableResult
	public func addDraftAttachment(name: String, mimeType: String, data: Data) -> Bool {
		guard authenticated else { return false }
		guard draftAttachments.count < CloudDraftAttachment.maxCount else {
			error = L10n.Chat.attachTooMany(CloudDraftAttachment.maxCount)
			return false
		}
		guard !data.isEmpty, data.count <= CloudDraftAttachment.maxBytes else {
			error = L10n.MouliUI.cloudFileInvalid
			return false
		}
		draftAttachments.append(CloudDraftAttachment(name: name, mimeType: mimeType, data: data))
		return true
	}

	public func removeDraftAttachment(_ id: UUID) {
		draftAttachments.removeAll { $0.id == id }
		draftAssets.removeValue(forKey: id)
	}

	public func sendDraft() async {
		guard authenticated, !streaming, !preparingDraft, !loadingMessages else { return }
		let text = draftText
		let files = draftAttachments
		let generation = draftTarget
		let target = activeConversationId
		let account = user?.id
		let server = serverUrl
		func stillCurrent() -> Bool {
			!Task.isCancelled && generation == draftTarget && authenticated && !streaming && account == user?.id && serverUrl == server &&
				activeConversationId == target && draftText == text && files.map(\.id) == draftAttachments.map(\.id)
		}
		preparingDraft = true
		error = nil
		lastErrorIsQuota = false
		defer { if generation == draftTarget { preparingDraft = false } }
		let originalBytes = files.reduce(0) { $0 + $1.historyBytes }
		guard originalBytes <= 2_000_000 else {
			error = L10n.MouliUI.cloudUploadBudget
			return
		}
		if activeModel == nil { await refreshModels().value }
		guard stillCurrent() else { return }
		guard activeModel != nil else {
			error = L10n.Cloud.noModels
			return
		}
		var attachments: [CloudAttachment] = []
		do {
			for file in files {
				if let ready = draftAssets[file.id] ?? file.inline {
					attachments.append(ready)
				} else {
					let uploaded = try await uploadAttachmentAsset(name: file.name, mimeType: file.mimeType, data: file.data, kind: file.kind)
					guard stillCurrent() else { return }
					draftAssets[file.id] = uploaded
					attachments.append(uploaded)
				}
			}
		} catch {
			if stillCurrent() { self.error = L10n.MouliUI.cloudUploadFailed }
			return
		}
		let extractedBytes = attachments.reduce(0) { $0 + ($1.assetId.isEmpty ? 0 : $1.textContent.cloudHistoryBytes) }
		guard originalBytes + extractedBytes <= 2_000_000 else {
			error = L10n.MouliUI.cloudUploadBudget
			return
		}
		guard sendMessage(text, attachments: attachments) else { return }
		setDraftText("")
		draftAttachments.removeAll()
		draftAssets.removeAll()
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

	public func setDefaultTextModel(_ modelId: String) {
		let clean = modelId.trimmingCharacters(in: .whitespacesAndNewlines)
		defaultTextModelId = clean
		if clean.isEmpty {
			settings.remove(Self.defaultTextModelKey)
		} else {
			settings.set(Self.defaultTextModelKey, clean)
		}
		if activeConversationId == nil || selectedModelId.isEmpty {
			selectedModelId = clean
			settings.set(Self.modelIdKey, clean)
		}
	}

	public func setDefaultImageModel(_ modelId: String) {
		let clean = modelId.trimmingCharacters(in: .whitespacesAndNewlines)
		mediaOptions.imageModel = clean
		if clean.isEmpty {
			settings.remove(Self.defaultImageModelKey)
		} else {
			settings.set(Self.defaultImageModelKey, clean)
		}
	}

	public func setDefaultVideoModel(_ modelId: String) {
		let clean = modelId.trimmingCharacters(in: .whitespacesAndNewlines)
		mediaOptions.videoModel = clean
		if clean.isEmpty {
			settings.remove(Self.defaultVideoModelKey)
		} else {
			settings.set(Self.defaultVideoModelKey, clean)
		}
	}

	private func invalidateDraftTarget() {
		draftTarget = UUID()
		preparingDraft = false
		draftAssets.removeAll()
	}

	public func newConversation() {
		invalidateDraftTarget()
		activeConversationId = nil
		messages = []
		streaming = false
		loadingMessages = false
		if !defaultTextModelId.isEmpty {
			selectedModelId = defaultTextModelId
		}
		error = nil
	}

	public func selectConversation(_ id: String) {
		if id == activeConversationId && !messages.isEmpty { return }
		invalidateDraftTarget()
		if let running = activeRuns[id] {
			activeConversationId = id
			loadingMessages = false
			messages = running.messages
			streaming = true
			if let convModel = conversations.first(where: { $0.id == id })?.model, !convModel.isEmpty {
				selectedModelId = convModel
			}
			error = nil
			return
		}
		activeConversationId = id
		messages = []
		streaming = false
		loadingMessages = true
		error = nil
		Task {
			defer { if activeConversationId == id { loadingMessages = false } }
			do {
				let (conv, loaded) = try await withAuth { token in
					try await self.api.getConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id)
				}
				guard activeConversationId == id else { return }
				if let running = activeRuns[id] {
					messages = running.messages
					streaming = true
				} else {
					messages = loaded
					streaming = false
				}
				if !conv.model.isEmpty { selectedModelId = conv.model }
				resumePendingMediaTasks(conversationId: id)
			} catch {
				if activeConversationId == id { self.error = error.localizedDescription }
			}
		}
	}

	public func setAgentMode(_ next: CloudAgentMode) {
		agentMode = next
		if next == .video && (mediaOptions.aspectRatio == "1:1" || mediaOptions.aspectRatio == "3:4") {
			mediaOptions.aspectRatio = "16:9"
		}
	}

	public func setMediaOptions(_ next: CloudMediaOptions) {
		mediaOptions = next
		if !next.imageModel.isEmpty {
			settings.set(Self.defaultImageModelKey, next.imageModel)
		}
		if !next.videoModel.isEmpty {
			settings.set(Self.defaultVideoModelKey, next.videoModel)
		}
	}

	public func setWebSearchEnabled(_ enabled: Bool) {
		webSearchEnabled = enabled
	}

	public func resumePendingMediaTasks(conversationId: String) {
		let pending: [(msgId: String, taskId: String, proto: String)] = messages.flatMap { msg in
			msg.attachments.compactMap { att in
				guard att.kind == "video", att.status == "running", !att.taskId.isEmpty else { return nil }
				return (msg.id, att.taskId, att.protocolName.isEmpty ? "openai" : att.protocolName)
			}
		}
		guard !pending.isEmpty else { return }
		for item in pending {
			Task {
				for _ in 0..<60 {
					guard activeConversationId == conversationId else { return }
					guard let polled = try? await withAuth({ token in
						try await self.api.pollMediaTask(
							serverUrl: self.serverUrl,
							accessToken: token,
							taskId: item.taskId,
							protocolName: item.proto,
							conversationId: conversationId
						)
					}) else {
						try? await Task.sleep(nanoseconds: 3_000_000_000)
						continue
					}
					if polled.status == "succeeded", let doneAtt = polled.attachment {
						if let idx = messages.firstIndex(where: { $0.id == item.msgId }) {
							messages[idx].attachments = upsertAttachment(messages[idx].attachments, with: doneAtt)
							messages[idx].toolCalls = messages[idx].toolCalls.map { tc in
								guard tc.taskId == item.taskId || tc.name == "generate_video" else { return tc }
								var copy = tc
								copy.status = "succeeded"
								copy.progress = 1
								return copy
							}
						}
						return
					}
					if polled.status == "failed" {
						if let idx = messages.firstIndex(where: { $0.id == item.msgId }) {
							messages[idx].attachments = messages[idx].attachments.map { att in
								guard att.taskId == item.taskId else { return att }
								var copy = att
								copy.status = "failed"
								return copy
							}
						}
						return
					}
					try? await Task.sleep(nanoseconds: 3_000_000_000)
				}
			}
		}
	}

	private func upsertAttachment(_ list: [CloudAttachment], with next: CloudAttachment) -> [CloudAttachment] {
		if !next.taskId.isEmpty, let idx = list.firstIndex(where: { $0.taskId == next.taskId }) {
			var copy = list
			copy[idx] = next
			return copy
		}
		if !next.assetId.isEmpty, let idx = list.firstIndex(where: { $0.assetId == next.assetId }) {
			var copy = list
			copy[idx] = next
			return copy
		}
		return list + [next]
	}

	@discardableResult
	public func sendMessage(_ rawText: String, attachments: [CloudAttachment] = []) -> Bool {
		let text = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
		guard (!text.isEmpty || !attachments.isEmpty), !streaming, authenticated else { return false }
		guard let modelId = activeModel?.modelId, !modelId.isEmpty else {
			error = L10n.Cloud.noModels
			lastErrorIsQuota = false
			return false
		}
		let isImageModel = activeModel?.category == "image"
		let isVideoModel = activeModel?.category == "video"
		let effectiveMode: CloudAgentMode
		if isImageModel && agentMode == .agent {
			effectiveMode = .image
		} else if isVideoModel && agentMode == .agent {
			effectiveMode = .video
		} else {
			effectiveMode = agentMode
		}
		let activeWebSearch = webSearchEnabled
		let activeMedia = mediaOptions

		let now = Int64(Date().timeIntervalSince1970 * 1000)
		let userMsg = CloudMessage(id: localId("u"), role: "user", content: text, model: modelId, attachments: attachments, createdAt: now)
		let assistantId = localId("a")
		let placeholder = CloudMessage(id: assistantId, role: "assistant", content: "", model: modelId, createdAt: now + 1, streaming: true)
		let history = messages.filter { !$0.streaming && (!$0.content.isEmpty || !$0.attachments.isEmpty) } + [userMsg]
		let activeConv = conversations.first { $0.id == activeConversationId }
		let basePrompt = (activeConv?.systemPrompt.isEmpty == false ? activeConv?.systemPrompt : nil) ?? defaultSystemPrompt
		let trimmedMem = cloudMemoryEnabled ? cloudMemoryText.trimmingCharacters(in: .whitespacesAndNewlines) : ""
		let effectiveSystemPrompt: String
		if trimmedMem.isEmpty {
			effectiveSystemPrompt = basePrompt
		} else if basePrompt.isEmpty {
			effectiveSystemPrompt = "User memory:\n\(trimmedMem)"
		} else {
			effectiveSystemPrompt = "\(basePrompt)\n\nUser memory:\n\(trimmedMem)"
		}
		let effort = reasoningEffort

		let initialConvId = activeConversationId
		let initialMessages = messages + [userMsg, placeholder]
		let run = ActiveCloudRun(convId: initialConvId, assistantId: assistantId, messages: initialMessages)
		var runKey = initialConvId ?? "pending_\(assistantId)"
		activeRuns[runKey] = run

		messages = initialMessages
		streaming = true
		error = nil
		lastErrorIsQuota = false

		run.task = Task {
			var convId = initialConvId
			var contentAcc = ""
			var reasoningAcc = ""
			var generatedAttachments: [CloudAttachment] = []
			var toolCallsAcc: [CloudToolCallRecord] = []
			@MainActor func isViewingThisRun() -> Bool {
				if let convId { return activeConversationId == convId }
				return activeConversationId == nil
			}
			defer {
				activeRuns.removeValue(forKey: runKey)
				if isViewingThisRun() {
					streaming = false
				}
			}
			do {
				if convId == nil {
					let created = try await withAuth { token in
						try await self.api.createConversation(serverUrl: self.serverUrl, accessToken: token, model: modelId, title: "", systemPrompt: self.defaultSystemPrompt)
					}
					let wasViewingPending = activeConversationId == nil
					convId = created.id
					activeRuns.removeValue(forKey: runKey)
					runKey = created.id
					run.convId = created.id
					activeRuns[runKey] = run
					if wasViewingPending {
						activeConversationId = created.id
					}
					let nextList = [created] + conversations.filter { $0.id != created.id }
					conversations = nextList
					saveCachedConversations(nextList)
				}
				do {
					try await withAuth { token in
						try await self.api.streamCloudAgentRun(
							serverUrl: self.serverUrl,
							accessToken: token,
							conversationId: convId,
							model: modelId,
							mode: effectiveMode,
							messages: history,
							systemPrompt: effectiveSystemPrompt,
							reasoningEffort: effort,
							webSearchEnabled: activeWebSearch,
							mediaOptions: activeMedia,
							userMessageId: userMsg.id,
							assistantMessageId: assistantId
						) { event in
							switch event {
							case let .thinking(delta):
								reasoningAcc += delta
								self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
							case let .text(delta):
								contentAcc += delta
								self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
							case let .toolCall(id, name, _):
								if let idx = toolCallsAcc.firstIndex(where: { $0.id == id }) {
									toolCallsAcc[idx].status = "running"
								} else {
									toolCallsAcc.append(CloudToolCallRecord(id: id, name: name, status: "running"))
								}
								self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
							case let .toolProgress(id, name, status, progress, taskId, detail):
								if let idx = toolCallsAcc.firstIndex(where: { $0.id == id }) {
									toolCallsAcc[idx].status = status
									toolCallsAcc[idx].progress = progress
									if !taskId.isEmpty { toolCallsAcc[idx].taskId = taskId }
									if !detail.isEmpty { toolCallsAcc[idx].summary = detail }
								} else {
									toolCallsAcc.append(CloudToolCallRecord(id: id, name: name, status: status, summary: detail, progress: progress, taskId: taskId))
								}
								self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
							case let .toolResult(id, name, ok, summary, errMsg):
								if let idx = toolCallsAcc.firstIndex(where: { $0.id == id }) {
									toolCallsAcc[idx].status = ok ? "succeeded" : "failed"
									toolCallsAcc[idx].summary = summary
									toolCallsAcc[idx].error = errMsg
									if ok { toolCallsAcc[idx].progress = 1 }
								} else {
									toolCallsAcc.append(CloudToolCallRecord(id: id, name: name, status: ok ? "succeeded" : "failed", summary: summary, progress: ok ? 1 : 0, error: errMsg))
								}
								self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
							case let .artifact(att):
								generatedAttachments = self.upsertAttachment(generatedAttachments, with: att)
								self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
							case let .error(_, message):
								if isViewingThisRun() { self.error = message }
							case .done:
								break
							}
						}
					}
					updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: false)
				} catch let apiErr as CloudAPIError where apiErr.statusCode == 404 {
					// Legacy chat completions cannot carry uploaded file references.
					guard !userMsg.attachments.contains(where: { !$0.assetId.isEmpty }) else { throw apiErr }
					if isImageModel || effectiveMode == .image {
						let imgModel = !activeMedia.imageModel.isEmpty ? activeMedia.imageModel : (imageModels.first?.modelId ?? modelId)
						let img = try await withAuth { token in
							try await self.api.generateImage(
								serverUrl: self.serverUrl,
								accessToken: token,
								model: imgModel,
								prompt: text.isEmpty ? "Generate an image" : text,
								aspectRatio: activeMedia.aspectRatio
							)
						}
						generatedAttachments = [img]
						updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: false)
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
									self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
								},
								onReasoningDelta: { delta in
									reasoningAcc += delta
									self.updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: true)
								}
							)
						}
						updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: false)
					}
				}
				if let convId {
					try await persistTurn(conversationId: convId, userMsg: userMsg, assistantId: assistantId, content: contentAcc, reasoning: reasoningAcc, modelId: modelId, attachments: generatedAttachments, toolCalls: toolCallsAcc)
					if generatedAttachments.contains(where: { $0.kind == "video" && $0.status == "running" && !$0.taskId.isEmpty }) {
						resumePendingMediaTasks(conversationId: convId)
					}
				}
			} catch is CancellationError {
				updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: false)
				if let convId, (!contentAcc.isEmpty || !generatedAttachments.isEmpty || !toolCallsAcc.isEmpty) {
					let snapshotContent = contentAcc
					let snapshotReasoning = reasoningAcc
					let snapshotAtts = generatedAttachments
					let snapshotTCs = toolCallsAcc
					Task.detached { [self] in
						try? await self.persistTurn(conversationId: convId, userMsg: userMsg, assistantId: assistantId, content: snapshotContent, reasoning: snapshotReasoning, modelId: modelId, attachments: snapshotAtts, toolCalls: snapshotTCs)
					}
				}
			} catch {
				let msg = error.localizedDescription
				if let idx = run.messages.firstIndex(where: { $0.id == assistantId }) {
					run.messages[idx].streaming = false
					run.messages[idx].content = contentAcc
					run.messages[idx].reasoning = reasoningAcc
					run.messages[idx].attachments = generatedAttachments
					run.messages[idx].toolCalls = toolCallsAcc
					run.messages[idx].error = msg
				}
				if isViewingThisRun() {
					self.error = msg
					self.lastErrorIsQuota = Self.isQuotaError(error)
					messages = run.messages
				}
			}
		}
		return true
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
			_ = sendMessage(newText, attachments: original.attachments)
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

	private func persistTurn(conversationId: String, userMsg: CloudMessage, assistantId: String, content: String, reasoning: String, modelId: String, attachments: [CloudAttachment] = [], toolCalls: [CloudToolCallRecord] = []) async throws {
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
			toolCalls: toolCalls,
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

	private func updateRunMessage(_ run: ActiveCloudRun, content: String, reasoning: String, attachments: [CloudAttachment] = [], toolCalls: [CloudToolCallRecord] = [], streaming: Bool) {
		guard let idx = run.messages.firstIndex(where: { $0.id == run.assistantId }) else { return }
		run.messages[idx].content = content
		run.messages[idx].reasoning = reasoning
		if !attachments.isEmpty { run.messages[idx].attachments = attachments }
		if !toolCalls.isEmpty { run.messages[idx].toolCalls = toolCalls }
		run.messages[idx].streaming = streaming
		let isViewing = run.convId != nil ? activeConversationId == run.convId : activeConversationId == nil
		if isViewing {
			messages = run.messages
		}
	}

	public func stopStreaming() {
		if let activeId = activeConversationId {
			activeRuns[activeId]?.task?.cancel()
		} else {
			activeRuns.values.first(where: { $0.convId == nil })?.task?.cancel()
		}
	}

	public func stopAllStreaming() {
		let tasks = activeRuns.values.compactMap(\.task)
		activeRuns.removeAll()
		tasks.forEach { $0.cancel() }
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

	public func enablePush(route: String, token: String, confirm: () async throws -> Void) async throws {
		guard authenticated, let owner = user?.id, RemotePush.validRoute(route) != nil, !token.isEmpty else { throw PushProblem.invalid }
		let refreshing = pushRoute == route
		if !refreshing && pushRoute != nil { try await removePush() }
		let url = serverUrl
		let enabled = try await withAuth { access in
			try await self.api.registerPush(serverUrl: url, accessToken: access, route: route, token: token)
		}
		guard authenticated, owner == user?.id, url == serverUrl else { throw PushProblem.invalid }
		// Remember the address even during activation so a failed confirmation can be undone.
		settings.set(Self.pushRouteKey, route)
		pushRoute = route
		do {
			guard enabled else { throw PushProblem.unavailable }
			try await confirm()
		} catch {
			// A reconnect can race the phone switching networks. Keep a previously confirmed opt-in.
			if !refreshing && pushRoute == route && user?.id == owner { try await removePush() }
			throw error
		}
	}

	public func removePush() async throws {
		guard let route = pushRoute else { return }
		do {
			try await withAuth { access in
				try await self.api.removePush(serverUrl: self.serverUrl, accessToken: access, route: route)
			}
		} catch { throw PushProblem.removal }
		if pushRoute == route {
			settings.remove(Self.pushRouteKey)
			pushRoute = nil
		}
	}

	public func signOut() {
		stopAllStreaming()
		let access = accessTokenValue
		let refresh = refreshTokenValue
		let url = serverUrl
		let registration = pushRoute
		clearSession()
		if let access, !access.isEmpty {
			Task {
				if let registration {
					do { try await api.removePush(serverUrl: url, accessToken: access, route: registration) }
					catch { self.error = L10n.Push.removeFailed }
				}
				await api.logout(serverUrl: url, accessToken: access, refreshToken: refresh)
			}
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

	public func refreshCloudResources() async {
		guard authenticated else {
			cloudResources = []
			loadingResources = false
			resourcesError = nil
			return
		}
		loadingResources = true
		resourcesError = nil
		defer { loadingResources = false }
		do {
			let result = try await withAuth { token in
				try await self.api.listCloudResources(
					serverUrl: self.serverUrl,
					accessToken: token,
					category: "all",
					query: "",
					limit: 200,
					offset: 0
				)
			}
			cloudResources = result.assets
		} catch {
			resourcesError = error.localizedDescription
		}
	}

	public func deleteCloudResource(_ assetId: String) async -> Bool {
		guard authenticated else { return false }
		do {
			try await withAuth { token in
				try await self.api.deleteCloudResource(serverUrl: self.serverUrl, accessToken: token, assetId: assetId)
			}
			cloudResources.removeAll { $0.id == assetId }
			return true
		} catch {
			resourcesError = error.localizedDescription
			return false
		}
	}

	public func downloadCloudAssetData(url: String) async throws -> Data {
		if url.hasPrefix("data:"), let comma = url.firstIndex(of: ",") {
			let header = String(url[..<comma])
			let payload = String(url[url.index(after: comma)...])
			if header.contains(";base64"), let data = Data(base64Encoded: payload) {
				return data
			}
			if let text = payload.removingPercentEncoding?.data(using: .utf8) {
				return text
			}
		}
		let token = authenticated ? accessTokenValue : nil
		return try await api.downloadCloudBytes(url: url, accessToken: token)
	}

	private func clearSession() {
		settings.remove(Self.pushRouteKey)
		pushRoute = nil
		cachedAccessToken = nil
		cachedRefreshToken = nil
		lastCompletedOAuthCode = nil
		secrets.remove(Self.accessTokenKey)
		secrets.remove(Self.refreshTokenKey)
		settings.remove(Self.cachedConversationsKey)
		settings.remove(Self.draftTextKey)
		draftText = ""
		draftAttachments.removeAll()
		invalidateDraftTarget()
		modelRefresh?.cancel()
		modelRefresh = nil
		lastErrorIsQuota = false
		authenticated = false
		user = nil
		subscription = nil
		models = []
		conversations = []
		cloudResources = []
		resourcesError = nil
		activeConversationId = nil
		messages = []
		onlineDesktops = []
		ready = true
	}

	private func withAuth<T>(_ op: (String) async throws -> T) async throws -> T {
		let token: String
		if let saved = accessTokenValue, !saved.isEmpty {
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
		guard let refresh = refreshTokenValue, !refresh.isEmpty else { return nil }
		guard let result = try? await api.refresh(serverUrl: serverUrl, refreshToken: refresh) else { return nil }
		cachedAccessToken = result.accessToken.nilIfEmpty
		cachedRefreshToken = result.refreshToken.nilIfEmpty
		secrets.set(Self.accessTokenKey, result.accessToken)
		secrets.set(Self.refreshTokenKey, result.refreshToken)
		return result.accessToken
	}

	private func saveServerUrl(_ url: String) {
		let resolved = CloudOAuthPKCE.normalizeServerURL(url)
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
