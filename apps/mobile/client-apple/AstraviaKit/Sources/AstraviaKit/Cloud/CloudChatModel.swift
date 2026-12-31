import Foundation
import Observation

@Observable
public final class CloudChatModel {
	static let pushRouteKey = "moulimouli.cloud.push_route"
	public private(set) var pushRoute: String?
	public let schedulePush: CloudSchedulePush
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
		let target: UUID
		let workspaceId: String?
		let assistantId: String
		var messages: [CloudMessage]
		var task: Task<Void, Never>?
		var agentStreaming = false

		init(convId: String?, target: UUID, workspaceId: String?, assistantId: String, messages: [CloudMessage]) {
			self.convId = convId
			self.target = target
			self.workspaceId = workspaceId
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
	private var directory = CloudConversationDirectory()
	public var conversations: [CloudConversationSummary] { directory.rows }
	public var workspaces: [CloudWorkspace]? { directory.workspaces }
	public var supportsWorkspaceFiles: Bool { authenticated && directory.workspaceFiles }
	public var supportsWorkspaceGit: Bool { authenticated && directory.workspaceGit }
	public var supportsWorkspaceRun: Bool { authenticated && directory.workspaceRun }
	public var supportsWorkspaceSchedules: Bool { authenticated && directory.workspaceSchedules }
	public var supportsSchedulePush: Bool { authenticated && directory.workspaceSchedulePush }
	public var scheduleEnabled: Bool { authenticated && directory.scheduleEnabled }
	public var scheduleUnread: [String: Int] { authenticated ? directory.scheduleUnread : [:] }
	public var selectedWorkspaceId: String? { directory.filter }
	public var loadingConversations: Bool { directory.request != nil }
	public var hasMoreConversations: Bool { directory.hasMore }
	public var conversationListFailed: Bool { directory.loadFailed }
	public private(set) var workspaceBusy = false
	public private(set) var workspaceError: String?
	public private(set) var accountSession = UUID()
	public private(set) var activeConversation: CloudConversationSummary?
	public private(set) var activeConversationId: String?
	public private(set) var messages: [CloudMessage] = []
	public private(set) var streaming = false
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
	public private(set) var draftTarget = UUID()
	public private(set) var activeWorkspaceId: String?
	private var workspaceDrafts: [String: (text: String, files: [CloudDraftAttachment])] = [:]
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
		self.schedulePush = CloudSchedulePush(settings: settings)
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
			newConversation()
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
			schedulePush.reset()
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
		let session = accountSession
		do {
			let profile = try await withAuth { token in
				try await self.api.fetchMe(serverUrl: self.serverUrl, accessToken: token)
			}
			user = profile
			schedulePush.associate(self)
			if let raw = settings.get(Self.cachedConversationsKey)?.data(using: .utf8),
			   let cached = try? JSONDecoder().decode(CachedCloudConversations.self, from: raw),
			   cached.server == serverUrl, cached.account == profile.id {
				directory.rows = cached.rows
			}
			authenticated = true
			ready = true
			error = nil
			refreshWorkspace()
		} catch is CloudAPIError {
			guard accountSession == session else { return }
			clearSession()
		} catch {
			guard accountSession == session else { return }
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

	public struct ServerChange {
		public let destination: String
		fileprivate let original: String
		fileprivate let account: Int?
		fileprivate let target: UUID
	}

	/// Settings owns the pending confirmation. Dismissing it leaves this session intact.
	public func updateServerUrl(_ url: String) -> ServerChange? {
		let next = CloudOAuthPKCE.normalizeServerURL(url)
		if authenticated, next != serverUrl {
			return ServerChange(destination: next, original: serverUrl, account: user?.id, target: draftTarget)
		}
		saveServerUrl(next)
		return nil
	}

	public func confirmServerChange(_ change: ServerChange) -> Bool {
		guard authenticated, serverUrl == change.original, user?.id == change.account,
		      draftTarget == change.target else { return false }
		signOut()
		saveServerUrl(change.destination)
		return true
	}

	private func applyAuth(accessToken: String, refreshToken: String) async throws {
		if authenticated {
			disconnectSchedulePush()
			clearSession()
		}
		accountSession = UUID()
		settings.remove(Self.cachedConversationsKey)
		cachedAccessToken = accessToken.nilIfEmpty
		secrets.set(Self.accessTokenKey, accessToken)
		if !refreshToken.isEmpty {
			cachedRefreshToken = refreshToken
			secrets.set(Self.refreshTokenKey, refreshToken)
		}
		user = try await withAuth { token in
			try await self.api.fetchMe(serverUrl: self.serverUrl, accessToken: token)
		}
		schedulePush.associate(self)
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
		guard authenticated, !streaming, !preparingDraft, !loadingMessages, !workspaceBusy else { return }
		guard activeConversationId == nil || activeConversation != nil else {
			error = L10n.CloudWorkspace.loadChat
			return
		}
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
		guard activeWorkspaceId == nil else { return }
		if text.isEmpty {
			settings.remove(Self.draftTextKey)
		} else {
			settings.set(Self.draftTextKey, text)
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
		switchDraft(to: selectedWorkspaceId)
		activeConversationId = nil
		activeConversation = nil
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
		activeConversation = conversations.first { $0.id == id }
		if let activeConversation { switchDraft(to: activeConversation.workspaceId) }
		if let running = activeRuns[id] {
			switchDraft(to: running.workspaceId)
			activeConversationId = id
			loadingMessages = false
			messages = running.messages
			streaming = true
			if let convModel = activeConversation?.model, !convModel.isEmpty {
				selectedModelId = convModel
			}
			error = nil
			return
		}
		loadConversation(id)
	}

	private func loadConversation(_ id: String, afterConflict: Bool = false) {
		let target = draftTarget
		activeConversationId = id
		messages = []
		streaming = false
		loadingMessages = true
		error = afterConflict ? L10n.CloudWorkspace.conflict : nil
		Task {
			guard draftTarget == target else { return }
			defer { if draftTarget == target { loadingMessages = false } }
			do {
				let (conv, loaded) = try await withAuth { token in
					try await self.api.getConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id)
				}
				guard draftTarget == target else { return }
				activeConversation = conv
				switchDraft(to: conv.workspaceId)
				if afterConflict {
					if let filter = selectedWorkspaceId, filter != conv.workspaceId { directory.select(conv.workspaceId) }
					refreshConversations()
				}
				if conversations.contains(where: { $0.id == id }) { directory.update(conv) }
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
				if draftTarget == target {
					activeConversation = nil
					self.error = afterConflict ? L10n.CloudWorkspace.conflict + "\n" + L10n.CloudWorkspace.loadChat :
						((error as? CloudWorkspaceIssue)?.message ?? error.localizedDescription)
				}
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
		guard (!text.isEmpty || !attachments.isEmpty), !streaming, authenticated, !workspaceBusy, !loadingMessages else { return false }
		guard activeConversationId == nil || activeConversation != nil else {
			error = L10n.CloudWorkspace.loadChat
			return false
		}
		let workspaceId = activeWorkspaceId
		let account = accountSession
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
		let activeConv = activeConversation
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
		let run = ActiveCloudRun(convId: initialConvId, target: draftTarget, workspaceId: workspaceId, assistantId: assistantId, messages: initialMessages)
		var runKey = initialConvId ?? "pending_\(assistantId)"
		activeRuns[runKey] = run

		messages = initialMessages
		streaming = true
		error = nil
		lastErrorIsQuota = false

		run.task = Task {
			guard accountSession == account else { return }
			var convId = initialConvId
			var contentAcc = ""
			var reasoningAcc = ""
			var generatedAttachments: [CloudAttachment] = []
			var toolCallsAcc: [CloudToolCallRecord] = []
			@MainActor func isViewingThisRun() -> Bool {
				self.viewing(run)
			}
			defer {
				if isViewingThisRun() {
					streaming = false
				}
				if activeRuns[runKey] === run { activeRuns.removeValue(forKey: runKey) }
			}
			do {
				try Task.checkCancellation()
				if convId == nil {
					let created = try await withAuth { token in
						try await self.api.createConversation(serverUrl: self.serverUrl, accessToken: token, model: modelId, title: "", systemPrompt: self.defaultSystemPrompt, workspaceId: workspaceId)
					}
					try Task.checkCancellation()
					let wasViewingPending = isViewingThisRun()
					convId = created.id
					activeRuns.removeValue(forKey: runKey)
					runKey = created.id
					run.convId = created.id
					activeRuns[runKey] = run
					if wasViewingPending {
						activeConversationId = created.id
					}
					updateSummary(created)
				}
				do {
					var streamIssue: CloudAPIError?
					try await withAuth { token in
						try Task.checkCancellation()
						run.agentStreaming = true
						try await self.api.streamCloudAgentRun(
							serverUrl: self.serverUrl,
							accessToken: token,
							conversationId: convId,
							workspaceId: workspaceId,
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
							case let .error(code, message):
								streamIssue = CloudAPIError(statusCode: 0, code: code, message: message)
							case .done:
								break
							}
						}
					}
					run.agentStreaming = false
					try Task.checkCancellation()
					if let streamIssue { throw streamIssue }
					updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: false)
				} catch let apiErr as CloudAPIError where apiErr.statusCode == 404 {
					run.agentStreaming = false
					try Task.checkCancellation()
					// Legacy completions cannot carry workspace context or uploaded file references.
					guard workspaceId == nil, !userMsg.attachments.contains(where: { !$0.assetId.isEmpty }) else { throw apiErr }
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
			} catch where Task.isCancelled || error is CancellationError {
				guard accountSession == account else { return }
				updateRunMessage(run, content: contentAcc, reasoning: reasoningAcc, attachments: generatedAttachments, toolCalls: toolCallsAcc, streaming: false)
				// A detached agent persists its final snapshot. A local prefix could overwrite it.
				if !run.agentStreaming, let convId, (!contentAcc.isEmpty || !generatedAttachments.isEmpty || !toolCallsAcc.isEmpty) {
					let snapshotContent = contentAcc
					let snapshotReasoning = reasoningAcc
					let snapshotAtts = generatedAttachments
					let snapshotTCs = toolCallsAcc
					Task { [self] in
						guard accountSession == account else { return }
						try? await self.persistTurn(conversationId: convId, userMsg: userMsg, assistantId: assistantId, content: snapshotContent, reasoning: snapshotReasoning, modelId: modelId, attachments: snapshotAtts, toolCalls: snapshotTCs)
					}
				}
			} catch {
				let apiError = error as? CloudAPIError
				let conflict = apiError?.statusCode == 409 || apiError?.code == 40900
				if conflict, let convId {
					// A moved chat is absent from the old filter. Only confirmed history may enter its new workspace.
					if isViewingThisRun() {
						invalidateDraftTarget()
						activeConversation = nil
						loadConversation(convId, afterConflict: true)
					}
					return
				}
				let msg = conflict ? L10n.CloudWorkspace.conflict : ((error as? CloudWorkspaceIssue)?.message ?? error.localizedDescription)
				if conflict { refreshConversations() }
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
		guard !streaming, !workspaceBusy, !preparingDraft, !loadingMessages,
		      let idx = messages.firstIndex(where: { $0.id == messageId && $0.role == "user" }),
		      !newText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !messages[idx].attachments.isEmpty else { return }
		let original = messages[idx]
		let target = draftTarget
		let convId = activeConversationId
		error = nil
		lastErrorIsQuota = false
		loadingMessages = true
		Task {
			guard target == draftTarget else { return }
			if let convId {
				do {
					let (fork, branchMessages) = try await withAuth { token in
						try await self.api.forkConversation(
							serverUrl: self.serverUrl,
							accessToken: token,
							conversationId: convId,
							fromMessageId: messageId
						)
					}
					guard target == draftTarget else { return }
					invalidateDraftTarget()
					activeConversation = fork
					activeConversationId = fork.id
					messages = branchMessages
					switchDraft(to: fork.workspaceId)
					if !fork.model.isEmpty { selectedModelId = fork.model }
					updateSummary(fork)
				} catch {
					guard target == draftTarget else { return }
					loadingMessages = false
					self.error = L10n.Cloud.forkFailed
					return
				}
			} else {
				messages = Array(messages[0..<idx])
			}
			loadingMessages = false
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
			updateSummary(updated)
		}
	}

	public func updateConversationSystemPrompt(_ id: String, systemPrompt: String) {
		Task {
			guard let updated = try? await withAuth({ token in
				try await self.api.updateConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id, title: nil, model: nil, systemPrompt: systemPrompt, pinned: nil)
			}) else { return }
			updateSummary(updated)
		}
	}

	public func exportConversationMarkdown() -> String {
		let title = activeConversation?.title.nilIfEmpty ?? "MouliMouli Chat"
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
		updateSummary(updated)
	}

	private func viewing(_ run: ActiveCloudRun) -> Bool {
		if let id = run.convId { return activeConversationId == id && activeRuns[id] === run }
		return activeConversationId == nil && run.target == draftTarget && activeRuns["pending_\(run.assistantId)"] === run
	}

	private func updateRunMessage(_ run: ActiveCloudRun, content: String, reasoning: String, attachments: [CloudAttachment] = [], toolCalls: [CloudToolCallRecord] = [], streaming: Bool) {
		guard let idx = run.messages.firstIndex(where: { $0.id == run.assistantId }) else { return }
		run.messages[idx].content = content
		run.messages[idx].reasoning = reasoning
		if !attachments.isEmpty { run.messages[idx].attachments = attachments }
		if !toolCalls.isEmpty { run.messages[idx].toolCalls = toolCalls }
		run.messages[idx].streaming = streaming
		if viewing(run) {
			messages = run.messages
		}
	}

	public func stopStreaming() {
		guard let run = activeRuns.values.first(where: { viewing($0) }) else { return }
		activeRuns.removeValue(forKey: run.convId ?? "pending_\(run.assistantId)")
		run.task?.cancel()
		streaming = false
		if let index = messages.firstIndex(where: { $0.id == run.assistantId }) {
			messages[index].streaming = false
		}
		guard run.agentStreaming else { return }
		let account = accountSession
		Task { [weak self] in
			guard let self, self.accountSession == account else { return }
			do {
				_ = try await self.withAuth { token in
					try await self.api.cancelCloudAgentRun(serverUrl: self.serverUrl, accessToken: token, assistantMessageId: run.assistantId)
				}
			} catch {
				guard self.accountSession == account, self.messages.last?.id == run.assistantId else { return }
				self.error = L10n.Cloud.stopFailed
			}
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
			updateSummary(updated)
		}
	}

	public func deleteConversation(_ id: String) {
		Task {
			guard (try? await withAuth({ token in
				try await self.api.deleteConversation(serverUrl: self.serverUrl, accessToken: token, conversationId: id)
			})) != nil else { return }
			directory.rows.removeAll { $0.id == id }
			if activeConversationId == id { newConversation() }
			saveCachedConversations()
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

	func schedulePushRequest<T>(_ request: (any CloudAPI, String, String) async throws -> T) async throws -> T {
		guard authenticated, user != nil else { throw PushProblem.invalid }
		return try await withAuth { try await request(self.api, self.serverUrl, $0) }
	}

	@discardableResult
	private func disconnectSchedulePush() -> Task<Void, Never>? {
		let url = serverUrl
		guard let pending = schedulePush.detach(), let access = accessTokenValue else { return nil }
		return Task {
			await pending.write?.value
			do { _ = try await api.removeSchedulePush(serverUrl: url, accessToken: access, route: pending.route) }
			catch { if !authenticated { self.error = L10n.SchedulePush.removeFailed } }
		}
	}

	public func signOut() {
		let access = accessTokenValue
		let refresh = refreshTokenValue
		let url = serverUrl
		let registration = pushRoute
		let scheduleRemoval = disconnectSchedulePush()
		clearSession()
		if let access, !access.isEmpty {
			Task {
				await scheduleRemoval?.value
				if let registration {
					do { try await api.removePush(serverUrl: url, accessToken: access, route: registration) }
					catch { self.error = L10n.Push.removeFailed }
				}
				await api.logout(serverUrl: url, accessToken: access, refreshToken: refresh)
			}
		}
	}

	private func saveCachedConversations() {
		guard selectedWorkspaceId == nil, let account = user?.id else {
			settings.remove(Self.cachedConversationsKey)
			return
		}
		let cached = CachedCloudConversations(server: serverUrl, account: account, rows: Array(conversations.prefix(CloudConversationPage.limit)))
		if let data = try? JSONEncoder().encode(cached), let text = String(data: data, encoding: .utf8) {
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

	public func downloadCloudAssetData(url: String, signed: Bool = false) async throws -> Data {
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
		let token = authenticated && !signed ? accessTokenValue : nil
		return try await api.downloadCloudBytes(url: url, accessToken: token)
	}

	private func clearSession() {
		accountSession = UUID()
		schedulePush.reset()
		stopAllStreaming()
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
		directory = CloudConversationDirectory()
		workspaceBusy = false
		workspaceError = nil
		workspaceDrafts = [:]
		activeWorkspaceId = nil
		activeConversation = nil
		streaming = false
		loadingMessages = false
		cloudResources = []
		resourcesError = nil
		activeConversationId = nil
		messages = []
		onlineDesktops = []
		ready = true
	}

	private func withAuth<T>(retryUnauthorized: Bool = true, _ op: (String) async throws -> T) async throws -> T {
		let session = accountSession
		func perform(_ value: String) async throws -> T {
			guard session == accountSession else { throw CancellationError() }
			let result: T
			do { result = try await op(value) }
			catch {
				guard session == accountSession else { throw CancellationError() }
				throw error
			}
			guard session == accountSession else { throw CancellationError() }
			return result
		}
		let token: String
		if let saved = accessTokenValue, !saved.isEmpty {
			token = saved
		} else if let refreshed = await refreshAccessToken() {
			token = refreshed
		} else {
			throw CloudAPIError(statusCode: 401, code: 40100, message: "Unauthorized")
		}
		do {
			return try await perform(token)
		} catch let apiError as CloudAPIError where apiError.statusCode == 401 && retryUnauthorized {
			guard session == accountSession else { throw CancellationError() }
			guard let refreshed = await refreshAccessToken() else {
				guard session == accountSession else { throw CancellationError() }
				clearSession()
				throw apiError
			}
			return try await perform(refreshed)
		}
	}

	private func refreshAccessToken() async -> String? {
		let session = accountSession
		guard let refresh = refreshTokenValue, !refresh.isEmpty else { return nil }
		guard let result = try? await api.refresh(serverUrl: serverUrl, refreshToken: refresh), session == accountSession else { return nil }
		cachedAccessToken = result.accessToken.nilIfEmpty
		cachedRefreshToken = result.refreshToken.nilIfEmpty
		secrets.set(Self.accessTokenKey, result.accessToken)
		secrets.set(Self.refreshTokenKey, result.refreshToken)
		return result.accessToken
	}

	private func saveServerUrl(_ url: String) {
		let resolved = CloudOAuthPKCE.normalizeServerURL(url)
		if resolved != serverUrl {
			disconnectSchedulePush()
			accountSession = UUID()
			directory = CloudConversationDirectory()
			settings.remove(Self.cachedConversationsKey)
		}
		serverUrl = resolved
		settings.set(Self.serverUrlKey, resolved)
	}

	private func localId(_ prefix: String) -> String {
		"\(prefix)_\(UUID().uuidString.prefix(12))"
	}
}

extension CloudChatModel {
	public func workspace(_ id: String?) -> CloudWorkspace? { workspaces?.first { $0.id == id } }

	public func projectFiles(_ workspaceId: String) -> CloudWorkspaceFiles? {
		guard supportsWorkspaceFiles, let workspace = workspace(workspaceId),
		      workspaceId == selectedWorkspaceId || workspaceId == activeWorkspaceId else { return nil }
		return CloudWorkspaceFiles(workspace: workspace, cloud: self)
	}

	func setScheduleUnread(_ count: Int, workspaceId: String) {
		directory.unreadStamp = UUID()
		directory.scheduleUnread[workspaceId] = count > 0 ? count : nil
	}

	enum ProjectAction { case file, git, run, schedules, activateSchedule }

	func projectFileRequest<T>(
		_ scope: CloudWorkspaceFiles,
		action: ProjectAction = .file,
		_ operation: (any CloudAPI, String, String) async throws -> T
	) async throws(CloudFileIssue) -> T {
		func allowed() -> Bool {
			guard scope.available, !Task.isCancelled else { return false }
			switch action {
			case .file: return true
			case .git: return supportsWorkspaceGit
			case .run: return supportsWorkspaceRun
			case .schedules: return supportsWorkspaceSchedules
			case .activateSchedule: return scheduleEnabled
			}
		}
		guard allowed() else { throw .unavailable }
		do {
			let result = try await withAuth(retryUnauthorized: action == .file || action == .git) { token in
				guard allowed() else { throw CloudFileIssue.unavailable }
				return try await operation(self.api, self.serverUrl, token)
			}
			guard allowed() else { throw CloudFileIssue.unavailable }
			return result
		} catch {
			guard allowed() else { throw .unavailable }
			if action == .run || action == .schedules || action == .activateSchedule, let http = error as? CloudAPIError {
				if http.code == 40906 { throw .scheduleLimit }
				switch http.statusCode {
				case 400, 413: throw .runnerInvalid
				case 401: throw .runnerAuth
				case 409: throw .conflict
				case 429: throw .runnerBusy
				case 503: throw .runnerUnavailable
				default: break
				}
			}
			throw CloudFileIssue.convert(error)
		}
	}

	func addProjectAttachment(_ attachment: CloudAttachment) throws(CloudFileIssue) {
		guard draftAttachments.count < CloudDraftAttachment.maxCount else { throw .full }
		draftAttachments.append(CloudDraftAttachment(prepared: attachment))
	}

	/// Ungrouped text uses the existing persistent draft. Workspace drafts stay in memory.
	private func switchDraft(to id: String?) {
		guard activeWorkspaceId != id else { return }
		let from = activeWorkspaceId ?? ""
		if draftText.isEmpty && draftAttachments.isEmpty { workspaceDrafts.removeValue(forKey: from) }
		else { workspaceDrafts[from] = (draftText, draftAttachments) }
		let next = workspaceDrafts.removeValue(forKey: id ?? "")
		draftText = next?.text ?? ""
		draftAttachments = next?.files ?? []
		activeWorkspaceId = id
	}

	private func updateSummary(_ row: CloudConversationSummary) {
		if row.id == activeConversationId {
			if row.workspaceId != activeWorkspaceId {
				invalidateDraftTarget()
				switchDraft(to: row.workspaceId)
			}
			activeConversation = row
		}
		directory.update(row)
		saveCachedConversations()
	}

	public func selectWorkspace(_ id: String?) {
		guard !workspaceBusy, workspaces != nil, id == nil || workspace(id) != nil else { return }
		workspaceError = nil
		directory.select(id)
		newConversation()
		refreshConversations()
	}

	public func refreshConversations() { loadConversations(appending: false) }

	/// Poll only the counts while the cloud chat is visible, preserving the current page and chat.
	public func refreshScheduleUnread() async throws {
		guard supportsWorkspaceSchedules, !loadingConversations else { return }
		let stamp = directory.unreadStamp
		let target = draftTarget
		let reminders = try await withAuth {
			try await self.api.fetchScheduleReminders(serverUrl: self.serverUrl, accessToken: $0)
		}
		guard !Task.isCancelled, draftTarget == target, stamp == directory.unreadStamp,
		      supportsWorkspaceSchedules, !loadingConversations else { return }
		directory.scheduleUnread = reminders.scheduleUnread
		directory.scheduleEnabled = reminders.scheduleEnabled
		directory.workspaceSchedules = reminders.workspaceSchedules
	}

	public func loadMoreConversations() {
		guard hasMoreConversations, !loadingConversations else { return }
		loadConversations(appending: true)
	}

	private func loadConversations(appending: Bool) {
		guard authenticated else { return }
		let filter = selectedWorkspaceId
		let offset = appending ? conversations.count : 0
		let unreadStamp = directory.unreadStamp
		let request = UUID()
		directory.request = request
		directory.loadFailed = false
		Task {
			guard directory.request == request else { return }
			defer { if directory.request == request { directory.request = nil } }
			do {
				let page = try await withAuth { token in
					try await self.api.listConversations(serverUrl: self.serverUrl, accessToken: token, workspaceId: filter, offset: offset)
				}
				guard directory.request == request else { return }
				directory.apply(page, appending: appending, unreadAtRequest: unreadStamp)
				if let filter, workspace(filter) == nil {
					removeWorkspace(filter)
					refreshConversations()
					return
				}
				if let row = page.conversations.first(where: { $0.id == activeConversation?.id }), !loadingMessages, !streaming {
					updateSummary(row)
				} else if filter == nil { saveCachedConversations() }
			} catch {
				guard directory.request == request else { return }
				if let filter, (error as? CloudAPIError)?.statusCode == 404 {
					removeWorkspace(filter)
					workspaceError = L10n.CloudWorkspace.conflict
					refreshConversations()
				} else { directory.loadFailed = true }
			}
		}
	}

	public func canMove(_ chat: CloudConversationSummary) -> Bool {
		!workspaceBusy && activeRuns[chat.id] == nil && !(activeConversationId == chat.id && (preparingDraft || loadingMessages))
	}

	public func canDelete(_ item: CloudWorkspace) -> Bool {
		!workspaceBusy && !activeRuns.values.contains { $0.workspaceId == item.id } &&
			!(activeWorkspaceId == item.id && (preparingDraft || loadingMessages))
	}

	public func saveWorkspace(_ item: CloudWorkspace?, draft: CloudWorkspaceDraft) async -> Bool {
		guard draft.valid else { return false }
		return await changeWorkspace { token in
			if let item, self.workspace(item.id) != item { throw CloudWorkspaceIssue.conflict }
			let saved = try await self.api.saveWorkspace(serverUrl: self.serverUrl, accessToken: token, workspace: item, draft: draft)
			return {
				self.directory.workspaces?.removeAll { $0.id == saved.id }
				self.directory.workspaces?.insert(saved, at: 0)
				if item == nil {
					self.directory.select(saved.id)
					self.newConversation()
				}
			}
		}
	}

	public func deleteWorkspace(_ item: CloudWorkspace, deleteFiles: Bool = false, deleteGit: Bool = false) async -> Bool {
		guard canDelete(item) else { return false }
		return await changeWorkspace { token in
			guard self.workspace(item.id) == item else { throw CloudWorkspaceIssue.conflict }
			try await self.api.deleteWorkspace(
				serverUrl: self.serverUrl, accessToken: token, workspace: item,
				deleteFiles: deleteFiles && self.supportsWorkspaceFiles, deleteGit: deleteFiles && deleteGit && self.supportsWorkspaceGit
			)
			return { self.removeWorkspace(item.id) }
		}
	}

	private func removeWorkspace(_ id: String) {
		setScheduleUnread(0, workspaceId: id)
		directory.workspaces?.removeAll { $0.id == id }
		if selectedWorkspaceId == id { directory.select(nil) }
		for index in directory.rows.indices where directory.rows[index].workspaceId == id {
			directory.rows[index].workspaceId = nil
		}
		if activeWorkspaceId == id {
			if !loadingMessages { invalidateDraftTarget() }
			activeConversation?.workspaceId = nil
			switchDraft(to: nil)
		}
		workspaceDrafts.removeValue(forKey: id)
		saveCachedConversations()
	}

	public func moveConversation(_ chat: CloudConversationSummary, to id: String?) async -> Bool {
		guard canMove(chat), chat.workspaceId != id else { return false }
		return await changeWorkspace { token in
			guard id == nil || self.workspace(id) != nil else { throw CloudWorkspaceIssue.conflict }
			let updated = try await self.api.moveConversation(serverUrl: self.serverUrl, accessToken: token, conversation: chat, to: id)
			return {
				if self.activeConversationId == chat.id && self.selectedWorkspaceId != nil { self.directory.select(id) }
				self.updateSummary(updated)
			}
		}
	}

	/// Apply the server's result only after withAuth has verified the original login.
	private func changeWorkspace(_ action: (String) async throws -> () -> Void) async -> Bool {
		guard authenticated, !workspaceBusy, workspaces != nil else { return false }
		let session = accountSession
		workspaceBusy = true
		workspaceError = nil
		defer { if session == accountSession { workspaceBusy = false } }
		do {
			let apply = try await withAuth(action)
			apply()
			refreshConversations()
			return true
		} catch {
			guard session == accountSession else { return false }
			let status = (error as? CloudAPIError)?.statusCode
			if status == 404 || status == 409 || error as? CloudWorkspaceIssue == .conflict {
				switch (error as? CloudAPIError)?.code {
				case 40904: workspaceError = L10n.CloudGit.deleteConflict
				case 40905: workspaceError = L10n.CloudSchedules.deleteConflict
				default: workspaceError = L10n.CloudWorkspace.conflict
				}
				refreshConversations()
			} else { workspaceError = L10n.CloudWorkspace.failed }
			return false
		}
	}
}

private extension String {
	var nilIfEmpty: String? { isEmpty ? nil : self }
}
