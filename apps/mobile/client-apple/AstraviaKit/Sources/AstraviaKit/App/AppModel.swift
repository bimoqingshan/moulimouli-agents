import Foundation
import Observation
import os

private let log = Logger(subsystem: "com.astravia.mobile", category: "app")

public struct Preferences: Equatable, Codable, Sendable {
	public var liveThinking: Bool
	public var haptics: Bool

	public static let defaults = Preferences(liveThinking: true, haptics: true)

	static func decode(_ raw: String?) -> Preferences {
		guard let raw, let value = try? JSONValue.parse(raw), value.isObject else { return .defaults }
		return Preferences(
			liveThinking: value["liveThinking"]?.boolValue != false,
			haptics: value["haptics"]?.boolValue != false
		)
	}
}

/// What the app needs from the device; tests swap in memory stores and fake transports.
public struct AppPlatform {
	public var settings: KeyValueStore
	public var secrets: KeyValueStore
	public var cache: SessionCache
	public var createTransport: TransportFactory
	public var deviceName: String
	public var onTurnStart: (() -> Void)?
	public var onTurnEnd: (() -> Void)?
	public var signals: SessionSignals?
	public var configureManager: ((inout ChannelManagerOptions) -> Void)?
	public var configurePairing: ((inout PairingFlowOptions) -> Void)?
	public var inviteLookup = InviteCodeLookup()
	/// Where the plugin view files fetched from the desktop are kept, so a launch need not fetch them
	/// again. The system may clear it. Nil keeps them in the temporary directory.
	public var pluginAssetsDirectory: URL?


	public init(settings: KeyValueStore, secrets: KeyValueStore, cache: SessionCache, createTransport: @escaping TransportFactory, deviceName: String, onTurnEnd: (() -> Void)? = nil) {
		self.settings = settings
		self.secrets = secrets
		self.cache = cache
		self.createTransport = createTransport
		self.deviceName = deviceName
		self.onTurnEnd = onTurnEnd
	}

	public static func memory(createTransport: @escaping TransportFactory, deviceName: String = "Phone") -> AppPlatform {
		AppPlatform(settings: MemoryKeyValueStore(), secrets: MemoryKeyValueStore(), cache: MemorySessionCache(), createTransport: createTransport, deviceName: deviceName)
	}
}

/// Per-session observable container so streaming events in a background session
/// never invalidate the view currently displaying another session.
@Observable
public final class TranscriptBox {
	public internal(set) var state: TranscriptState
	/// Incremented whenever a full history snapshot (cache or desktop) replaces items.
	public internal(set) var historyGeneration = 0
	/// Every remote invalidation must supersede pending reads, even when the previous refresh is still stale.
	public fileprivate(set) var historyRevision = 0
	/// A pushed snapshot wins over responses to commands started before it.
	@ObservationIgnored fileprivate var queueRevision = 0
	public fileprivate(set) var goalSnapshot: GoalSnapshot?
	@ObservationIgnored fileprivate var goalRevision = 0

	fileprivate func updateGoal(_ snapshot: GoalSnapshot?) {
		goalRevision += 1
		goalSnapshot = snapshot
	}

	init(_ state: TranscriptState = .empty) {
		self.state = state
	}
}

/// The phone's whole state and every user action (port of the zustand `app-store.ts`).
@Observable
public final class AppModel {
	static let preferencesKey = "astravia.preferences"
	static let deviceIdKey = "astravia.device.id"
	static let projectsKeyPrefix = "astravia.projects."
	static let spacesKeyPrefix = "astravia.spaces."
	static let modelsKeyPrefix = "astravia.models."
	static let lastModelKeyPrefix = "astravia.lastModel."
	static let favoriteModelsKey = "astravia.favoriteModels"

	public private(set) var ready = false
	public private(set) var paired = false
	public private(set) var desktop: StoredDesktop?
	/// The same signaling target used by the current link, cleared when it detaches.
	/// A view must not reread Keychain to locate an already authenticated session.
	public private(set) var remoteDesktopTarget: String?
	public private(set) var link: LinkSnapshot = .offline
	public let approvals = ApprovalInbox()
	public private(set) var sessions: [RemoteSessionSummary] = [] {
		didSet { sessionsChanged(from: oldValue) }
	}
	public private(set) var sessionsLoaded = false
	public private(set) var hasMoreSessions = false
	public private(set) var loadingMoreSessions = false
	@ObservationIgnored private var firstPageRevision = 0
	@ObservationIgnored private var receivedSessionPage = false
	@ObservationIgnored private var respondingToPlans = Set<String>()
	/// The desktop's project list, the conversation bucket first. Kept across
	/// launches so filtering by kind works before the link comes up.
	public private(set) var projects: [RemoteProjectSummary] = []
	/// Custom workspaces returned alongside `projects`, excluding Main.
	public private(set) var spaces: [RemoteSpace] = []
	/// Models each opened session may switch to, fetched on demand.
	public private(set) var models: [String: [RemoteModelOption]] = [:]
	/// Models a new session may start with, kept across launches; see `loadNewSessionModels`.
	public private(set) var newSessionModels: [RemoteModelOption] = []
	/// The model and level last used on this desktop, to start or switch a session;
	/// New Session starts on it. Kept across launches.
	public private(set) var lastModelChoice = ModelChoice()
	/// User-starred model keys (`provider/modelId`), kept across launches.
	public private(set) var favoriteModelKeys: Set<String> = []
	/// Skills the composer may reference, per project; "" holds the global ones.
	/// In memory only: `loadSkills` refreshes a list each time the picker opens.
	public private(set) var skillCatalogs: [String: SkillCatalog] = [:]
	public private(set) var transcripts: [String: TranscriptState] = [:]
	/// Sessions opened by `startSession`: the local id the chat opened on → the desktop's id.
	public private(set) var startedSessions: [String: String] = [:]
	public private(set) var startingSessions: Set<String> = []
	/// Chats whose last attempt at an older page failed; the chat offers to try again.
	public private(set) var olderFailed: Set<String> = []
	public private(set) var preferences: Preferences = .defaults
	public private(set) var pairing: PairingPhase = .idle
	public var lastError: String?
	/// What the desktop said about its screen while the remote desktop page is open; nil
	/// otherwise.
	public private(set) var screen: RemoteScreenStatus?
	/// The desktop's pointer shape while the remote desktop is open; nil until it says, or
	/// from a desktop that cannot (the phone then draws a plain arrow).
	public private(set) var screenCursor: RemoteScreenCursor?
	/// The tools whose calls a plugin draws in a web view, and the host page's version.
	/// Empty until the desktop that declares `pluginViews` has answered.
	public private(set) var pluginViews: RemotePluginViews = .empty
	/// Scheduled tasks loaded from the paired desktop when `automations` is declared.
	public private(set) var automations: [RemoteAutomationTask] = []
	public private(set) var automationLoad: AutomationListLoad = .idle
	public private(set) var startingAutomations: Set<String> = []
	public private(set) var automationChanges = 0
	@ObservationIgnored private var automationRevision = 0
	/// Desktop MEMORY.md snapshot loaded on demand.
	public private(set) var memory: RemoteMemorySnapshot?
	public private(set) var loadingMemory = false
	public private(set) var memoryProjectCwd: String?
	@ObservationIgnored private var memoryRevision = 0
	/// Cross-session files aggregated from the paired desktop when `resources` is declared.
	public private(set) var resources: [RemoteResourceItem] = []
	public private(set) var loadingResources = false
	/// Knowledge bases and processing state when `knowledge` is declared.
	public private(set) var knowledgeProcessing = false
	public private(set) var knowledgeBases: [RemoteKnowledgeBase] = []
	public private(set) var loadingKnowledge = false
	/// Agent profiles, teams, and team sessions when `teams` is declared.
	public private(set) var agentProfiles: [RemoteAgentProfileSummary] = []
	public private(set) var agentTeams: [RemoteTeamSummary] = []
	public private(set) var teamSessions: [RemoteTeamSessionSummary] = []
	public private(set) var loadingTeams = false
	/// Batch task projects when `batchTasks` is declared.
	public private(set) var batchProjects: [RemoteBatchProjectSummary] = []
	public private(set) var loadingBatch = false
	/// Archived desktop sessions when `workspaceAdmin` is declared.
	public private(set) var archivedSessions: [RemoteArchivedSession] = []
	public private(set) var loadingArchived = false
	/// Disables plugin.views for desktops that reject the method (e.g. unpatched 0.6.58).
	private var pluginViewsDisabledForKey: String?
	/// What the plugin view web views are served from; replaced with each desktop.
	@ObservationIgnored public private(set) var pluginAssets: PluginAssetCache

	@ObservationIgnored private let platform: AppPlatform
	@ObservationIgnored private let pairingStore: PairingStore
	@ObservationIgnored private var identity: LinkIdentity!
	@ObservationIgnored private var manager: ChannelManager?
	@ObservationIgnored private var desktopKey: String?
	@ObservationIgnored private var flow: PairingFlow?
	@ObservationIgnored private var unsubscribe: [() -> Void] = []
	@ObservationIgnored private var transcriptSave: [String: Task<Void, Never>] = [:]
	@ObservationIgnored private var transcriptBoxes: [String: TranscriptBox] = [:]
	@ObservationIgnored private var active = true
	/// The remote desktop page is open; the desktop captures only while it is and the app is in front.
	@ObservationIgnored private var screenOpen = false
	@ObservationIgnored private var newSessionModelsLoad: Task<Void, Never>?
	/// Sessions `startSession` just sent their first prompt to; see `openSession`.
	@ObservationIgnored private var freshSessions: Set<String> = []
	@ObservationIgnored private var olderLoading: Set<String> = []
	@ObservationIgnored private let fileCache = FileContentCache()
	@ObservationIgnored private var fileRevision = 0
	@ObservationIgnored private var watch = SessionWatch()
	/// Sessions whose latest user message has no reply yet; the first output buzzes once.
	@ObservationIgnored private var awaitingOutput: Set<String> = []

	public init(platform: AppPlatform) {
		self.platform = platform
		pairingStore = PairingStore(settings: platform.settings, secrets: platform.secrets)
		pluginAssets = PluginAssetCache(directory: Self.pluginAssetsDirectory(platform, desktopKey: nil), fetch: { _ in throw PluginViewError.offline })
	}

	public var online: Bool { link.isUsable }

	public var conversationCwd: String? { projects.first(where: \.isConversation)?.cwd }

	public func count(_ group: SessionStatusGroup) -> Int {
		sessions.count { SessionStatusGroup($0.status) == group }
	}

	public func transcript(_ sessionId: String) -> TranscriptState { transcripts[sessionId] ?? .empty }

	/// Observable container scoped to a single session; reading `.state` does not subscribe to
	/// updates in other sessions.
	public func transcriptBox(_ sessionId: String) -> TranscriptBox {
		if let existing = transcriptBoxes[sessionId] { return existing }
		let box = TranscriptBox(_transcripts[sessionId] ?? .empty)
		transcriptBoxes[sessionId] = box
		return box
	}

	private func setTranscript(_ sessionId: String, _ next: TranscriptState, historyLoaded: Bool = false) {
		let previous = _transcripts[sessionId]
		if previous != next {
			transcripts[sessionId] = next
		}
		if let box = transcriptBoxes[sessionId] {
			if box.state != next { box.state = next }
			if historyLoaded { box.historyGeneration += 1 }
		} else if historyLoaded {
			let box = TranscriptBox(next)
			box.historyGeneration = 1
			transcriptBoxes[sessionId] = box
		}
	}

	private func removeTranscript(_ sessionId: String) {
		if openedOutsidePage?.id == sessionId { openedOutsidePage = nil }
		transcripts[sessionId] = nil
		if let box = transcriptBoxes.removeValue(forKey: sessionId) {
			box.state = .empty
		}
	}

	private func resetAllTranscripts() {
		for write in transcriptSave.values { write.cancel() }
		transcriptSave.removeAll()
		openedOutsidePage = nil
		startedSessions.removeAll()
		startingSessions.removeAll()
		freshSessions.removeAll()
		olderFailed.removeAll()
		awaitingOutput.removeAll()
		transcripts = [:]
		for box in transcriptBoxes.values {
			box.state = .empty
		}
		transcriptBoxes.removeAll()
	}

	/// Opening a search result or a scheduled chat must not change the pagination cursor.
	private var openedOutsidePage: RemoteSessionSummary?

	public func session(_ sessionId: String) -> RemoteSessionSummary? {
		sessions.first { $0.id == sessionId } ?? (openedOutsidePage?.id == sessionId ? openedOutsidePage : nil)
	}

	private func prepareOutsidePage(_ summary: RemoteSessionSummary) {
		openedOutsidePage = sessions.contains { $0.id == summary.id } ? nil : summary
	}

	public func prepareSearchHit(_ hit: RemoteSessionSearchHit, from desktopIdentityKey: String?) -> Bool {
		guard let desktopIdentityKey, desktopIdentityKey == desktop?.desktopIdentityKey else { return false }
		prepareOutsidePage(hit.session)
		return true
	}

	public func sessionTags(_ change: SessionTagChange, desktopKey: String, sessionId: String?) async throws -> SessionTags {
		guard let manager, online, desktop?.desktopIdentityKey == desktopKey, link.desktop?.sessionTags == true else { throw LinkOfflineError() }
		let result = try await manager.request(.sessionTags, payload: change.payload, sessionId: sessionId)
		guard self.manager === manager, online, desktop?.desktopIdentityKey == desktopKey, link.desktop?.sessionTags == true else { throw LinkOfflineError() }
		guard let tags = SessionTags(result) else { throw RemoteRequestError("Invalid session.tags response") }
		return tags
	}

	func searchSessionMessages(_ query: String, filters: DesktopSearchFilters, before: String? = nil) async throws -> RemoteSessionSearchResults {
		guard let manager, online, link.desktop?.sessionSearch == true, query.utf16.count <= 200,
		      !query.isEmpty || filters.active, filters.valid,
		      (!filters.active && before == nil) || link.desktop?.advancedSearch == true,
		      filters.tagId == nil || link.desktop?.sessionTags == true else { throw LinkOfflineError() }
		let payload = filters.payload(query: query, before: before)
		let result = try await manager.request(.sessionSearch, payload: payload)
		guard self.manager === manager, online, link.desktop?.sessionSearch == true else { throw LinkOfflineError() }
		guard let hits = RemoteAPI.readSessionSearch(result) else { throw RemoteRequestError("Invalid session.search response") }
		return hits
	}

	public var pushRoute: String? { online ? link.desktop?.pushRoute : nil }

	public func configurePush(route: String, enabled: Bool) async throws {
		guard let manager, pushRoute == route else { throw LinkOfflineError() }
		let language = Bundle.main.preferredLocalizations.first?.hasPrefix("zh") == true ? "zh" : "en"
		let payload: JSONValue = enabled
			? ["enabled": true, "platform": "ios", "language": .string(language)]
			: ["enabled": false]
		let response = try await manager.request(.pushConfigure, payload: payload)
		guard self.manager === manager, pushRoute == route, response?["enabled"]?.boolValue == enabled else {
			throw PushProblem.invalid
		}
	}

	public func isAvailable(_ panel: SessionPanel) -> Bool { panel.isAvailable(on: link.desktop) }

	// MARK: Lifecycle

	public func start() {
		guard !ready else { return }
		pairingStore.load()
		identity = LinkIdentity(identity: pairingStore.getIdentity(), deviceId: loadDeviceId(), deviceName: platform.deviceName)
		preferences = Preferences.decode(platform.settings.get(Self.preferencesKey))
		if let raw = platform.settings.get(Self.favoriteModelsKey),
		   let data = raw.data(using: .utf8),
		   let keys = try? JSONDecoder().decode([String].self, from: data)
		{
			favoriteModelKeys = Set(keys)
		}
		if let current = pairingStore.getCurrent() { attachManager(current) }
		ready = true
	}

	/// Scene became active or inactive.
	public func setActive(_ value: Bool) {
		let wasActive = active
		active = value
		manager?.setForeground(value)
		if value, !wasActive {
			manager?.refresh()
			if link.desktop?.automationEvents == true { automationChanges += 1 }
			Task { await approvals.refresh() }
		}
		if screenOpen, value != wasActive { syncScreen() }
		if value != wasActive { platform.signals?.show(liveDigest, active: value) }
	}

	/// Woken in the background: reconnects, fetches the list and returns once it is
	/// in, or when `timeoutMs` runs out. What changed meanwhile raises its alerts.
	public func refreshInBackground(timeoutMs: Double = 20_000) async {
		guard await reconnect(timeoutMs: timeoutMs) else { return }
		await refreshSessions()
	}

	/// Answers a question from the Live Activity, which may have woken the app in
	/// the background. False when it did not reach the desktop.
	public func answer(_ sessionId: String, requestId: String, question: String, choice: String, timeoutMs: Double = 20_000) async -> Bool {
		start()
		guard await reconnect(timeoutMs: timeoutMs) else { return false }
		return await respond(sessionId, requestId: requestId, answers: [RemoteQuestionAnswer(question: question, answers: [choice])])
	}

	/// Brings the link up if it is down and waits for it, without treating the app as in front.
	private func reconnect(timeoutMs: Double) async -> Bool {
		guard let manager else { return false }
		manager.refresh()
		defer { manager.setForeground(active) }
		let deadline = WallClock.nowMs() + timeoutMs
		while !online, WallClock.nowMs() < deadline {
			try? await Task.sleep(nanoseconds: 200_000_000)
		}
		return online
	}

	private var liveDigest: LiveDigest {
		watch.digest(sessions) { [transcripts] sessionId in transcripts[sessionId]?.pendingQuestion }
	}

	private func loadDeviceId() -> String {
		if let existing = platform.settings.get(Self.deviceIdKey) { return existing }
		let created = "mobile-\(RemoteCrypto.randomToken(bytes: 8))"
		platform.settings.set(Self.deviceIdKey, created)
		return created
	}

	// MARK: Pairing

	/// Pairs with what a QR code or link holds: a whole pairing link, or just a connection
	/// code and password, which is then looked up on the relay.
	public func pairWithCode(_ text: String) async -> Bool {
		if let qr = InviteCode.parseQR(text) {
			return await pairWithInvite(code: qr.code, password: qr.password, relayBaseUrl: qr.relayBaseUrl)
		}
		let flow = startFlow()
		guard let record = await flow.pairWithCode(text) else { return false }
		return finishPairing(record)
	}

	/// Pairs with the desktop whose invite waits on the relay under a connection code
	/// from there it is the same as scanning its QR code. `relayBaseUrl` is
	/// what was typed for a desktop on its own relay, nil for the default one.
	public func pairWithInvite(code: String, password: String, relayBaseUrl: String? = nil) async -> Bool {
		let flow = startFlow()
		pairing = .connecting(via: .relay)
		let found = await platform.inviteLookup.lookup(code: code, password: password, relayBaseUrls: InviteCode.relayBaseUrls(typed: relayBaseUrl))
		// Cancelled, or another pairing started, while the relay was asked.
		guard self.flow === flow else { return false }
		let uri: String
		switch found {
		case let .found(link): uri = link
		case .notFound: pairing = .failed(.inviteNotFound); return false
		case .wrongPassword: pairing = .failed(.inviteWrongPassword); return false
		case .unreachable: pairing = .failed(.inviteUnreachable); return false
		}
		guard let record = await flow.pairWithCode(uri) else { return false }
		return finishPairing(record)
	}

	public func pairManually(_ endpoint: String) async -> Bool {
		let flow = startFlow()
		guard let record = await flow.pairManually(endpoint) else { return false }
		return finishPairing(record)
	}

	public func cancelPairing() {
		flow?.cancel()
		flow = nil
		pairing = .idle
	}

	public func unpair() {
		let key = desktopKey
		pluginViewsDisabledForKey = nil
		detachManager()
		resetWorkspaceTasks()
		if let key {
			pairingStore.revoke(key)
			platform.cache.clearDesktop(key)
			platform.settings.remove(Self.projectsKeyPrefix + key)
			platform.settings.remove(Self.spacesKeyPrefix + key)
			platform.settings.remove(Self.modelsKeyPrefix + key)
			platform.settings.remove(Self.lastModelKeyPrefix + key)
		}
		desktopKey = nil
		paired = false
		desktop = nil
		sessions = []
		sessionsLoaded = false
		hasMoreSessions = false
		projects = []
		spaces = []
		models = [:]
		newSessionModels = []
		skillCatalogs = [:]
		lastModelChoice = ModelChoice()
		resetAllTranscripts()
		fileCache.removeAll()
		pluginViews = .empty
		let assets = pluginAssets
		Task { await assets.removeAll() }
		link = .offline
	}

	private func startFlow() -> PairingFlow {
		flow?.cancel()
		var options = PairingFlowOptions(link: identity, createTransport: platform.createTransport) { [weak self] phase in
			self?.pairing = phase
		}
		platform.configurePairing?(&options)
		let flow = PairingFlow(options: options)
		self.flow = flow
		return flow
	}

	private func finishPairing(_ record: DesktopRecord) -> Bool {
		pairingStore.save(record)
		attachManager(record)
		pairing = .idle
		return true
	}

	// MARK: Link

	public func refreshLink() {
		manager?.refresh()
	}

	/// The phone moved to another network: the link follows at once instead of waiting for a
	/// keepalive to find the old sockets dead.
	public func networkChanged() {
		manager?.networkChanged()
	}

	private func resetWorkspaceTasks() {
		resources = []
		knowledgeBases = []
		knowledgeProcessing = false
		archivedSessions = []
		agentTeams = []
		agentProfiles = []
		teamSessions = []
		batchProjects = []
		automations = []
	}

	private func attachManager(_ record: DesktopRecord) {
		detachManager()
		resetWorkspaceTasks()
		let key = record.desktopIdentityKey
		desktopKey = key
		let cached = platform.cache.loadSessions(key)
		paired = true
		desktop = record.stored
		sessions = cached
		sessionsLoaded = !cached.isEmpty
		receivedSessionPage = false
		hasMoreSessions = false
		projects = loadProjects(key)
		spaces = loadSpaces(key)
		models = [:]
		newSessionModels = cachedNewSessionModels(key)
		skillCatalogs = [:]
		lastModelChoice = platform.settings.get(Self.lastModelKeyPrefix + key)
			.flatMap { try? JSONDecoder().decode(ModelChoice.self, from: Data($0.utf8)) } ?? ModelChoice()
		resetAllTranscripts()
		fileCache.removeAll()
		resetPluginViews(for: key)
		link = .offline
		startManager(record)
	}

	/// Rebuilds only the link; route changes must preserve the open chat and its drafts.
	private func startManager(_ record: DesktopRecord) {
		let key = record.desktopIdentityKey
		var options = ChannelManagerOptions(desktop: record, link: identity, createTransport: platform.createTransport)
		options.onSequence = { [weak self] sequence in
			self?.pairingStore.update(key) {
				$0.lastEventSequence = sequence
				$0.lastSeenAt = WallClock.nowMs()
			}
		}
		options.onLanEndpoints = { [weak self] endpoints in
			self?.pairingStore.update(key) { $0.lanEndpoints = endpoints }
		}
		platform.configureManager?(&options)
		remoteDesktopTarget = options.p2pTarget
		let manager = ChannelManager(options: options)
		self.manager = manager
		unsubscribe.append(manager.subscribe { [weak self, weak manager] next in
			guard let self, let manager else { return }
			let wasOnline = self.link.isUsable
			let couldShowViews = self.canShowPluginViews
			self.link = next
			self.approvals.connect(next, manager: manager)
			if !wasOnline, next.isUsable { Task { await self.refreshSessions() } }
			// The desktop's capabilities arrive after the link is up, so this is also where a phone first learns it may ask.
			if !couldShowViews, self.canShowPluginViews { Task { await self.refreshPluginViews() } }
		})
		unsubscribe.append(manager.onEvent { [weak self] event in self?.handleEvent(event) })
		manager.setForeground(active)
		manager.start()
	}

	private func followRelay(_ relay: String?) {
		guard let relay,
		      let record = pairingStore.getCurrent(), record.desktopIdentityKey == desktopKey,
		      record.relayBaseUrl != relay else { return }
		pairingStore.update(record.desktopIdentityKey) { $0.relayBaseUrl = relay }
		guard let moved = pairingStore.getCurrent() else { return }
		detachManager()
		desktop = moved.stored
		link = .offline
		startManager(moved)
	}

	private func detachManager() {
		approvals.reset()
		startingAutomations.removeAll()
		automationLoad = .idle
		loadingTeams = false
		loadingBatch = false
		loadingResources = false
		loadingKnowledge = false
		loadingArchived = false
		olderLoading.removeAll()
		loadingMoreSessions = false
		respondingToPlans.removeAll()
		memoryRevision += 1
		memory = nil
		memoryProjectCwd = nil
		loadingMemory = false
		for off in unsubscribe { off() }
		unsubscribe.removeAll()
		manager?.stop()
		manager = nil
		remoteDesktopTarget = nil
		screen = nil
		screenCursor = nil
	}

	// MARK: Remote desktop

	/// The remote desktop page opened or closed: the desktop starts or stops capturing.
	public func setScreenOpen(_ open: Bool) {
		guard screenOpen != open else { return }
		screenOpen = open
		syncScreen()
	}

	private func syncScreen() {
		let wanted = screenOpen && active
		if !wanted {
			screen = nil
			screenCursor = nil
		}
		// Only a desktop that captures on demand knows the request; with any other the
		// phone never opens the P2P link that would carry its screen.
		guard let manager, link.desktop?.screen == true, link.isUsable else { return }
		Task {
			do {
				// `cursor`: this phone draws the pointer itself and wants its shape.
				let result = try await manager.request(.screenSubscribe, payload: ["active": .bool(wanted), "cursor": .bool(wanted)])
				// A later open or close has its own answer coming.
				guard self.manager === manager, wanted == (self.screenOpen && self.active) else { return }
				self.screen = wanted ? RemoteAPI.readScreenStatus(result) : nil
			} catch {
				log.error("screen subscription failed: \(String(describing: type(of: error)), privacy: .public)")
			}
		}
	}

	private func requireManager() throws -> ChannelManager {
		guard let manager else { throw LinkOfflineError() }
		return manager
	}

	private func reportError(_ error: Error, _ action: String = #function) {
		// Diagnostic metadata only: never prompts, payloads or credentials.
		log.error("\(action, privacy: .public) failed: \(String(describing: type(of: error)), privacy: .public)")
		if error is SessionAgentUnavailable {
			lastError = L10n.SessionAgent.unavailable
			return
		}
		if error is RecalledDraftError {
			lastError = L10n.Recalled.unavailable
			return
		}
		if (error as? RemoteRequestError)?.code == .fileChanged {
			lastError = L10n.ProjectRefs.changed
			return
		}
		if let failure = error as? RemoteUploadFailure, case .desktopUpdateRequired = failure {
			lastError = L10n.Common.largeFileUpdate
			return
		}
		lastError = error is LinkOfflineError ? L10n.Common.notConnected : L10n.Common.unknownError
	}

	// MARK: Events

	private func dispatch(_ sessionId: String, _ action: TranscriptAction) {
		let current = _transcripts[sessionId] ?? .empty
		let next = TranscriptReducer.reduce(current, action)
		switch action {
		case .queue: transcriptBox(sessionId).queueRevision += 1
		case let .state(snapshot), let .history(_, snapshot, _):
			if snapshot.queue != nil { transcriptBox(sessionId).queueRevision += 1 }
		default: break
		}
		let historyLoaded: Bool = if case .history = action { true } else { false }
		setTranscript(sessionId, next, historyLoaded: historyLoaded)
		scheduleTranscriptSave(sessionId, next)
	}

	/// Matches `historyPage` so restoring from disk never loads 4x more rows than the
	/// desktop's first page, avoiding a sudden height collapse when live history arrives.
	static let cachedItems = historyPage

	private func scheduleTranscriptSave(_ sessionId: String, _ transcript: TranscriptState) {
		guard let key = desktopKey, !transcript.stale, transcript.loaded else { return }
		transcriptSave[sessionId]?.cancel()
		let delayMs: Double = transcript.sessionState.status.isActive ? 1_000 : 400
		transcriptSave[sessionId] = schedule(after: delayMs) { [weak self] in
			self?.transcriptSave[sessionId] = nil
			// The newest page only: what the chat fetched scrolling back is not worth reopening on.
			self?.platform.cache.saveTranscript(key, sessionId, Array(transcript.items.suffix(Self.cachedItems)))
		}
	}

	private func patchSession(_ sessionId: String, _ patch: (inout RemoteSessionSummary) -> Void) {
		if let index = sessions.firstIndex(where: { $0.id == sessionId }) {
			patch(&sessions[index])
		} else if var hit = openedOutsidePage, hit.id == sessionId {
			patch(&hit)
			openedOutsidePage = hit
		}
	}

	private func sessionsChanged(from old: [RemoteSessionSummary]) {
		guard let signals = platform.signals else { return }
		let alerts = watch.update(from: old, to: sessions) { [transcripts] sessionId in
			transcripts[sessionId]?.pendingQuestion?.questions.first?.question
		}
		let waitingNow = Set(sessions.filter { $0.status == .waitingInput }.map(\.id))
		for session in old where session.status == .waitingInput && !waitingNow.contains(session.id) {
			signals.withdraw(session.id)
		}
		if !active { alerts.forEach(signals.alert) }
		signals.show(liveDigest, active: active)
	}

	private func outputStarted(_ sessionId: String) {
		guard awaitingOutput.remove(sessionId) != nil, preferences.haptics, active else { return }
		platform.onTurnStart?()
	}

	private func handleEvent(_ event: RemoteEvent) {
		let sessionId = event.sessionId
		switch event.name {
		case .sessionList:
			firstPageRevision += 1
			applySessionPage(SessionListPage(event.payload), preserveOlder: true)
		case .sessionState:
			guard let sessionId else { return }
			if event.payload?["historyChanged"]?.boolValue == true {
				transcriptBox(sessionId).historyRevision += 1
				transcriptBox(sessionId).updateGoal(nil)
				transcriptSave.removeValue(forKey: sessionId)?.cancel()
				dispatch(sessionId, .resync)
			}
			if link.desktop?.goalMode == true, let snapshot = GoalSnapshot(event.payload?["goal"]) {
				transcriptBox(sessionId).updateGoal(snapshot)
			}
			dispatch(sessionId, .state(RemoteAPI.readSessionState(event.payload)))
			// The reducer keeps a pending question over a plain "running"; the list follows it.
			let state = transcript(sessionId).sessionState
			patchSession(sessionId) {
				$0.status = state.status
				$0.pendingPlanReview = state.pendingPlanReview
				$0.updatedAt = WallClock.nowMs()
			}
		case .sessionMessage:
			guard let sessionId, let message = RemoteAPI.readMessageEvent(event.payload) else { return }
			switch message {
			case .user: awaitingOutput.insert(sessionId)
			case .assistantDelta, .thinkingDelta: outputStarted(sessionId)
			case .turnEnd: awaitingOutput.remove(sessionId)
			}
			if case .thinkingDelta = message, !preferences.liveThinking { return }
			dispatch(sessionId, .message(message))
			if case .turnEnd = message, preferences.haptics, active { platform.onTurnEnd?() }
			if case let .user(text, at, _) = message {
				patchSession(sessionId) {
					$0.preview = text
					$0.updatedAt = at
				}
			}
		case .sessionTool:
			guard let sessionId, let tool = RemoteAPI.readToolEvent(event.payload) else { return }
			outputStarted(sessionId)
			dispatch(sessionId, .tool(tool))
		case .sessionInput:
			guard let sessionId, let payload = event.payload else { return }
			switch payload["kind"]?.stringValue {
			case "question":
				guard let request = RemoteAPI.readQuestionRequest(payload["request"]) else { return }
				dispatch(sessionId, .question(request))
				patchSession(sessionId) {
					$0.status = .waitingInput
					$0.updatedAt = WallClock.nowMs()
				}
			case "resolved":
				guard let requestId = payload["requestId"]?.stringValue else { return }
				dispatch(sessionId, .questionResolved(requestId: requestId))
			default:
				return
			}
		case .sessionResync:
			Task { await approvals.refresh() }
			awaitingOutput.removeAll()
			let resynced = _transcripts.mapValues { TranscriptReducer.reduce($0, .resync) }
			transcripts = resynced
			for (sid, state) in resynced {
				transcriptBoxes[sid]?.historyRevision += 1
				transcriptBoxes[sid]?.updateGoal(nil)
				transcriptBoxes[sid]?.state = state
			}
			Task { await refreshSessions() }
		case .automationChanged:
			if active, link.desktop?.automationEvents == true { automationChanges += 1 }
		case .deviceRevoked:
			unpair()
			lastError = L10n.Settings.revoked
		case .deviceStatus:
			let status = RemoteAPI.readDeviceStatus(event.payload)
			followRelay(status?.relayBaseUrl)
			if active, status?.automationEvents == true { automationChanges += 1 }
			// Sent on every connection: a desktop that lost the phone for a moment forgot it was watching.
			if screenOpen, active { syncScreen() }
		case .pluginViews:
			// A desktop that did not declare the capability is not asked, and what it pushes is not trusted either.
			if link.desktop?.pluginViews == true, let views = RemoteAPI.readPluginViews(event.payload) { adoptPluginViews(views) }
		case .screenStatus:
			if screenOpen, active, let status = RemoteAPI.readScreenStatus(event.payload) { screen = status }
		case .screenCursor:
			if screenOpen, active, let cursor = RemoteAPI.readScreenCursor(event.payload) { screenCursor = cursor }
		default:
			return
		}
	}

	// MARK: Actions

	private func applySessionPage(_ incoming: SessionListPage, preserveOlder: Bool = false) {
		// The offline cache is ordered by recency, not by the desktop's cursor.
		let page = preserveOlder && receivedSessionPage
			? incoming.preservingTail(of: sessions, hadMore: hasMoreSessions) : incoming
		receivedSessionPage = true
		sessions = page.rows
		hasMoreSessions = page.hasMore
		sessionsLoaded = true
		if let key = desktopKey { platform.cache.saveSessions(key, sessions) }
	}

	public func loadMoreSessions() async {
		guard online, hasMoreSessions, !loadingMoreSessions, let manager, let cursor = sessions.last?.id else { return }
		loadingMoreSessions = true
		defer { if self.manager === manager { loadingMoreSessions = false } }
		do {
			let result = try await manager.request(.sessionList, payload: SessionListPage.request(before: cursor))
			guard self.manager === manager, hasMoreSessions, sessions.last?.id == cursor else { return }
			applySessionPage(SessionListPage(result, appendingTo: sessions))
		} catch {
			if self.manager === manager, !(error is LinkOfflineError) { reportError(error) }
		}
	}

	public func refreshSessions(reloadOlder: Bool = false) async {
		guard let manager else { return }
		do {
			firstPageRevision += 1
			let revision = firstPageRevision
			let result = try await manager.request(.sessionList, payload: SessionListPage.request())
			guard self.manager === manager else { return }
			// A pull-to-refresh must also reconcile deletions on older pages.
			// Publish the snapshot once, so a chat in the tail never disappears mid-load.
			var page = SessionListPage(result)
			while reloadOlder, revision == firstPageRevision, page.hasMore, page.rows.count < sessions.count, let cursor = page.rows.last?.id {
				let older = try await manager.request(.sessionList, payload: SessionListPage.request(before: cursor))
				guard self.manager === manager else { return }
				page = SessionListPage(older, appendingTo: page.rows)
			}
			if revision == firstPageRevision {
				applySessionPage(page, preserveOlder: !reloadOlder)
			}
			// Ready before New Session opens. Only when it is cheap or there is nothing yet:
			// borrowing a session that is not open makes the desktop load it.
			if newSessionModels.isEmpty || sessions.contains(where: \.live) { Task { await loadNewSessionModels() } }
			await refreshProjects()
		} catch {
			if self.manager === manager, !(error is LinkOfflineError) { reportError(error) }
		}
	}

	public func refreshProjects() async {
		guard let manager else { return }
		do {
			let result = try await manager.request(.projectList)
			guard self.manager === manager else { return }
			let list = RemoteAPI.readProjectSummaries(result)
			guard !list.isEmpty else { return }
			projects = list
			let nextSpaces = RemoteAPI.readSpaces(result)
			spaces = nextSpaces
			if let key = desktopKey {
				if let data = try? JSONEncoder().encode(list), let text = String(data: data, encoding: .utf8) {
					platform.settings.set(Self.projectsKeyPrefix + key, text)
				}
				if let data = try? JSONEncoder().encode(nextSpaces), let text = String(data: data, encoding: .utf8) {
					platform.settings.set(Self.spacesKeyPrefix + key, text)
				}
			}
		} catch {
			if self.manager === manager, !(error is LinkOfflineError) { reportError(error) }
		}
	}

	private func loadProjects(_ desktopKey: String) -> [RemoteProjectSummary] {
		guard let text = platform.settings.get(Self.projectsKeyPrefix + desktopKey) else { return [] }
		return (try? JSONDecoder().decode([RemoteProjectSummary].self, from: Data(text.utf8))) ?? []
	}

	private func loadSpaces(_ desktopKey: String) -> [RemoteSpace] {
		guard let text = platform.settings.get(Self.spacesKeyPrefix + desktopKey) else { return [] }
		return (try? JSONDecoder().decode([RemoteSpace].self, from: Data(text.utf8))) ?? []
	}

	/// Fetches the session's history, except right after `startSession`: the desktop
	/// accepts a prompt before its agent records it, so history taken then lacks the
	/// prompt and would wipe it off the chat. The chat already has everything then.
	public func openSession(_ sessionId: String) async {
		platform.signals?.withdraw(sessionId)
		guard session(sessionId)?.worktree?.removed != true else { return }
		let owner = manager
		let box = transcriptBox(sessionId)
		let historyRevision = box.historyRevision
		func current() -> Bool {
			owner === manager && transcriptBoxes[sessionId] === box && historyRevision == box.historyRevision
		}
		let fresh = freshSessions.remove(sessionId) != nil && _transcripts[sessionId]?.stale == false
		if _transcripts[sessionId] == nil, let key = desktopKey,
		   let cached = await platform.cache.loadTranscriptAsync(key, sessionId),
		   current(), _transcripts[sessionId] == nil
		{
			var restored = TranscriptState.empty
			restored.items = Array(cached.suffix(Self.cachedItems))
			restored.loaded = true
			restored.stale = true
			setTranscript(sessionId, restored, historyLoaded: true)
		}
		guard let owner, current(), online else { return }
		do {
			let revision = box.queueRevision
			let opened = try await owner.request(.sessionOpen, sessionId: sessionId)
			guard current() else { return }
			let initialQueue = RemoteAPI.readSessionQueue(opened?["state"]?["queue"])
			if link.desktop?.goalMode == true {
				Task { [weak self] in
					guard current() else { return }
					_ = await self?.sessionGoal(sessionId, .read)
				}
			}
			guard !fresh else {
				if revision == box.queueRevision, let initialQueue { dispatch(sessionId, .queue(initialQueue)) }
				patchSession(sessionId) { $0.live = true }
				return
			}
			let history = try await owner.request(.sessionHistory, payload: ["limit": .number(Double(Self.historyPage))], sessionId: sessionId)
			guard current() else { return }
			let entries = RemoteAPI.readTranscriptEntries(history)
			var state = RemoteAPI.readSessionState(history?["state"] ?? opened?["state"])
			state.queue = revision == box.queueRevision ? (state.queue ?? initialQueue) : box.state.sessionState.queue
			olderFailed.remove(sessionId)
			dispatch(sessionId, .history(entries: entries, state: state, hasOlder: history?["hasMore"]?.boolValue == true))
			patchSession(sessionId) {
				$0.status = state.status
				$0.pendingPlanReview = state.pendingPlanReview
				$0.live = true
			}
		} catch {
			if current(), !(error is LinkOfflineError) { reportError(error) }
		}
	}

	/// Entries per history page. A long chat sent whole could outgrow a frame and never
	/// arrive, and laid out whole it took seconds to open.
	static let historyPage = 40

	/// Fetches the page before the oldest item the chat shows, once its history is in;
	/// nil when there is nothing older, a fetch is under way or it failed. The chat puts
	/// it in with `insertOlder` once its scrolling has stopped: inserted while it still
	/// glides, the rows above moved what was on screen away.
	public func fetchOlder(_ sessionId: String) async -> OlderPage? {
		let transcript = transcript(sessionId)
		guard transcript.loaded, !transcript.stale, transcript.hasOlder, !olderLoading.contains(sessionId),
		      let before = transcript.items.first?.id
		else { return nil }
		olderLoading.insert(sessionId)
		let owner = manager
		defer { if manager === owner { olderLoading.remove(sessionId) } }
		olderFailed.remove(sessionId)
		do {
			let payload: JSONValue = ["limit": .number(Double(Self.historyPage)), "before": .string(before)]
			let page = try await requireManager().request(.sessionHistory, payload: payload, sessionId: sessionId)
			guard manager === owner else { return nil }
			return OlderPage(before: before, entries: RemoteAPI.readTranscriptEntries(page), hasOlder: page?["hasMore"]?.boolValue == true)
		} catch {
			guard manager === owner else { return nil }
			olderFailed.insert(sessionId)
			if !(error is LinkOfflineError) { log.info("older history failed: \(String(describing: type(of: error)), privacy: .public)") }
			return nil
		}
	}

	/// Puts a fetched page in above the oldest item, unless a refetch has started the chat over since.
	public func insertOlder(_ sessionId: String, _ page: OlderPage) {
		guard transcript(sessionId).items.first?.id == page.before else { return }
		dispatch(sessionId, .older(entries: page.entries, hasOlder: page.hasOlder))
	}

	public func loadModels(_ sessionId: String) async {
		do {
			let result = try await requireManager().request(.modelList, sessionId: sessionId)
			let options = RemoteAPI.readModelOptions(result)
			models[sessionId] = options
			// Every session reads the same registry, so any list also serves New Session.
			if !options.isEmpty { keepNewSessionModels(options) }
		} catch {
			// An older desktop does not know `model.list`; the title then just shows the model.
			log.info("model.list unavailable: \(String(describing: type(of: error)), privacy: .public)")
		}
	}

	// MARK: Skills

	public func skillCatalog(cwd: String?) -> SkillCatalog { skillCatalogs[skillScope(cwd)] ?? SkillCatalog() }

	/// Fetches the skills a prompt in `cwd` may reference; the last list stays
	/// on screen meanwhile. `cwd` is a project, or nil or the conversation root for global ones.
	public func loadSkills(cwd: String?) async {
		let scope = skillScope(cwd)
		guard skillCatalogs[scope]?.loading != true else { return }
		skillCatalogs[scope, default: SkillCatalog()].loading = true
		skillCatalogs[scope]?.failed = false
		do {
			let payload: JSONValue? = scope.isEmpty ? nil : ["cwd": .string(scope)]
			let result = try await requireManager().request(.skillList, payload: payload)
			skillCatalogs[scope] = SkillCatalog(options: RemoteAPI.readSkillOptions(result))
		} catch {
			skillCatalogs[scope]?.loading = false
			skillCatalogs[scope]?.failed = true
			log.info("skill.list failed: \(String(describing: type(of: error)), privacy: .public)")
		}
	}

	/// The desktop's display name for a referenced skill, when any list has it.
	public func skillName(_ skill: SkillReference) -> String {
		for catalog in skillCatalogs.values {
			if let option = catalog.options?.first(where: { $0.id == skill.id }) { return option.displayName }
		}
		return skill.name
	}

	private func skillScope(_ cwd: String?) -> String {
		guard let cwd, !cwd.isEmpty, cwd != conversationCwd else { return "" }
		return cwd
	}

	/// The desktop lists models per session and every session reads the same
	/// registry, so a new session borrows another one's list. A session the desktop
	/// already has open answers at once; any other one is loaded from disk first,
	/// which takes seconds, so an open one is preferred and the last list is kept
	/// for the next launch. Concurrent calls share one request.
	public func loadNewSessionModels() async {
		if let running = newSessionModelsLoad { return await running.value }
		let load = Task { [weak self] in
			guard let self else { return }
			let recent: (RemoteSessionSummary, RemoteSessionSummary) -> Bool = { $0.updatedAt < $1.updatedAt }
			guard let donor = sessions.filter(\.live).max(by: recent) ?? sessions.max(by: recent) else { return }
			await loadModels(donor.id)
		}
		newSessionModelsLoad = load
		await load.value
		newSessionModelsLoad = nil
	}

	private func keepNewSessionModels(_ options: [RemoteModelOption]) {
		guard options != newSessionModels else { return }
		newSessionModels = options
		if let key = desktopKey, let data = try? JSONEncoder().encode(options), let text = String(data: data, encoding: .utf8) {
			platform.settings.set(Self.modelsKeyPrefix + key, text)
		}
	}

	private func cachedNewSessionModels(_ desktopKey: String) -> [RemoteModelOption] {
		guard let text = platform.settings.get(Self.modelsKeyPrefix + desktopKey) else { return [] }
		return (try? JSONDecoder().decode([RemoteModelOption].self, from: Data(text.utf8))) ?? []
	}

	private func rememberModel(_ choice: ModelChoice) {
		guard choice != lastModelChoice else { return }
		lastModelChoice = choice
		if let key = desktopKey, let data = try? JSONEncoder().encode(choice), let text = String(data: data, encoding: .utf8) {
			platform.settings.set(Self.lastModelKeyPrefix + key, text)
		}
	}

	/// Switches the session's model and/or thinking level on the desktop, and
	/// remembers where it landed for the next New Session.
	@discardableResult
	public func configure(_ sessionId: String, modelKey: String? = nil, thinkingLevel: String? = nil) async -> Bool {
		var payload: [String: JSONValue] = [:]
		if let modelKey { payload["modelKey"] = .string(modelKey) }
		if let thinkingLevel { payload["thinkingLevel"] = .string(thinkingLevel) }
		guard !payload.isEmpty else { return false }
		do {
			let result = try await requireManager().request(.sessionConfigure, payload: .object(payload), sessionId: sessionId)
			let state = RemoteAPI.readSessionState(result?["state"])
			dispatch(sessionId, .state(state))
			rememberModel(ModelChoice(modelKey: state.modelKey ?? modelKey, thinkingLevel: state.thinkingLevel ?? thinkingLevel))
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func projectRequest(_ request: ProjectRequest) async -> ProjectResult {
		guard let manager, online, link.desktop?.projectManagement == true else { return .problem(.unavailable) }
		let (method, payload) = request.wire
		do {
			let reply = try await manager.request(method, payload: payload)
			guard self.manager === manager, link.desktop?.projectManagement == true else { return .problem(.unavailable) }
			let result = request.read(reply)
			switch (request, result) {
			case (_, let .session(chat)):
				sessions = [chat] + sessions.filter { $0.id != chat.id }
			case (.manage, .saved), (.change(_, _, .restore), .saved):
				await refreshSessions(reloadOlder: true)
			default: break
			}
			return result
		} catch { return .problem(.failed) }
	}

	public func fileReferences(_ scope: ProjectReferenceScope, query: String) async -> ProjectReferencePage? {
		guard let manager, online, link.desktop?.fileReferences == true, query.utf16.count <= 200 else { return nil }
		var payload: [String: JSONValue] = ["query": .string(query)]
		var target: String?
		switch scope {
		case let .session(id): target = resolve(id)
		case let .project(cwd): payload["projectCwd"] = .string(cwd)
		}
		do {
			let result = try await manager.request(.fileReferences, payload: .object(payload), sessionId: target)
			guard self.manager === manager, link.desktop?.fileReferences == true else { return nil }
			return ProjectReferencePage(result)
		} catch { return nil }
	}

	private func referencePayload(_ selected: [ProjectReference]) throws -> JSONValue? {
		guard !selected.isEmpty else { return nil }
		guard link.desktop?.fileReferences == true else { throw RemoteRequestError("References unavailable", code: .fileChanged) }
		return .array(selected.map(\.payload))
	}

	@discardableResult
	public func sessionGoal(_ sessionId: String, _ action: GoalAction) async -> GoalResult {
		guard let manager, online, link.desktop?.goalMode == true, let payload = action.payload else { return .failed }
		let target = resolve(sessionId)
		let box = transcriptBox(target)
		if action != .read { box.goalRevision += 1 }
		let revision = box.goalRevision
		let history = box.historyRevision
		do {
			let result = try await manager.request(.sessionGoal, payload: payload, sessionId: target)
			guard self.manager === manager, link.desktop?.goalMode == true, transcriptBoxes[target] === box,
			      history == box.historyRevision else { return .failed }
			if result?["status"] == "busy" { return .busy }
			guard let status = result?["status"]?.stringValue, status == "ok" || status == "conflict",
			      let snapshot = GoalSnapshot(result?["goal"]) else { return .failed }
			if revision == box.goalRevision { box.goalSnapshot = snapshot }
			return status == "ok" ? .ok : .conflict
		} catch {
			return .failed
		}
	}

	public func timeline(_ sessionId: String, query: String, after page: TimelinePage? = nil) async -> TimelinePage? {
		guard let manager, online, link.desktop?.sessionTimeline == true, query.utf16.count <= 200 else { return nil }
		let target = resolve(sessionId)
		let box = transcriptBox(target)
		let revision = box.historyRevision
		var payload: [String: JSONValue] = ["query": .string(query)]
		if let page {
			guard page.query == query, page.hasMore, let last = page.hits.last else { return nil }
			payload["before"] = .string(last.id)
		}
		do {
			let response = try await manager.request(.sessionTimeline, payload: .object(payload), sessionId: target)
			guard !Task.isCancelled, self.manager === manager, online, box.historyRevision == revision else { return nil }
			return TimelinePage(response, query: query, after: page)
		} catch { return nil }
	}

	public func locateMessage(_ sessionId: String, hit: TimelineHit, query: String, viewTools: Set<String> = []) async -> String? {
		guard let manager, online, link.desktop?.sessionTimeline == true else { return nil }
		let target = resolve(sessionId)
		let box = transcriptBox(target)
		let revision = box.historyRevision
		func current() -> Bool {
			!Task.isCancelled && self.manager === manager && box.historyRevision == revision && online
		}
		// Live events use local IDs until the first durable history snapshot.
		if box.state.stale || !box.state.items.contains(where: { $0.id == hit.id }) {
			await openSession(target)
		}
		while current(), !box.state.stale {
			let state = box.state
			if state.items.contains(where: { $0.id == hit.id }) {
				let rows = ChatDisplayRows.build(state.items, waiting: state.sessionState.status.isActive, viewTools: viewTools).rows
				return hit.rowID(in: rows, matching: query)
			}
			guard let page = await fetchOlder(target), current(), !page.entries.isEmpty else { break }
			insertOlder(target, page)
			guard box.state.items.first?.id != page.before else { break }
		}
		return nil
	}

	public func messageVersions(_ sessionId: String, after page: MessageVersions? = nil) async -> MessageVersionResult {
		guard let manager, online, link.desktop?.messageVersions == true, page == nil || page?.cursor != nil else { return .failed }
		do {
			let value = try await manager.request(.sessionVersions, payload: page?.cursor, sessionId: resolve(sessionId))
			guard self.manager === manager else { return .failed }
			return RemoteAPI.versionPage(value, after: page)
		} catch { return .failed }
	}

	public func changeMessageVersion(_ sessionId: String, page: MessageVersions, item: MessageVersion, action: MessageVersionAction) async -> MessageVersionResult {
		guard let manager, online, link.desktop?.messageVersions == true,
		      action != .delete || link.desktop?.messageDeletion == true,
		      var fields = action.payload(for: item, in: page)?.objectValue else { return .failed }
		let target = resolve(sessionId)
		do {
			if case let .revise(_, _, adding) = action, !adding.isEmpty {
				try checkUploadSupport(adding)
				fields["attachments"] = .array(try await uploadAttachments(adding, to: target, using: manager))
				guard self.manager === manager else { return .failed }
			}
			let value = try await manager.request(.sessionVersionsChange, payload: .object(fields), sessionId: target)
			guard self.manager === manager else { return .failed }
			switch value?["status"]?.stringValue {
			case "changed" where action != .fork: return .changed
			case "conflict": return .conflict
			case "busy": return .busy
			case "forked" where action == .fork:
				guard let fork = RemoteAPI.readSessionSummary(value?["session"]) else { return .failed }
				sessions = [fork] + sessions.filter { $0.id != fork.id }
				return .forked(fork)
			default: return .failed
			}
		} catch { return .failed }
	}

	public func isSessionQueueAvailable(_ sessionId: String) -> Bool {
		guard online, link.desktop?.sessionQueue == true else { return false }
		let transcript = transcriptBox(sessionId).state
		let summary = session(sessionId)
		return !transcript.stale && transcript.sessionState.status != .waitingInput && transcript.pendingQuestion == nil &&
			transcript.sessionState.pendingPlanReview != true && summary?.status != .waitingInput && summary?.pendingPlanReview != true
	}

	public func canQueueFollowUp(_ sessionId: String) -> Bool {
		guard isSessionQueueAvailable(sessionId) else { return false }
		let state = transcriptBox(sessionId).state.sessionState
		return state.queue?.paused != true && (state.status == .thinking || state.status == .running)
	}

	/// The desktop owns delivery. Only its user message event may create a
	/// transcript item for a follow-up, including one promoted to guidance.
	public func queueFollowUp(_ sessionId: String, draft: PromptDraft) async -> Bool {
		let target = resolve(sessionId)
		guard let manager, draft.canSend, canQueueFollowUp(target) else { return false }
		do {
			try checkUploadSupport(draft.attachments)
			let uploads = try await uploadAttachments(draft.attachments, to: target, using: manager)
			// A turn may end during upload. The desktop atomically decides
			// whether the follow-up should now be sent as a normal prompt.
			guard self.manager === manager, isSessionQueueAvailable(target) else { return false }
			let box = transcriptBox(target)
			let current = box.state.sessionState
			guard current.queue?.paused != true, current.status != .aborted, current.status != .error else { return false }
			var payload: [String: JSONValue] = ["text": .string(draft.promptText), "streamingBehavior": "followUp"]
			if !uploads.isEmpty { payload["attachments"] = .array(uploads) }
			payload["references"] = try referencePayload(draft.references)
			let revision = box.queueRevision
			let result = try await submitPrompt(manager, target, payload, materials: draft.materials)
			guard self.manager === manager else { return false }
			guard result?["accepted"]?.boolValue == true else { throw RemoteRequestError("Follow-up was not accepted") }
			if revision == box.queueRevision, transcriptBoxes[target] === box {
				if let queue = RemoteAPI.readSessionQueue(result?["queue"]) {
					dispatch(target, .queue(queue))
				} else if result?["queued"]?.boolValue == true {
					Task {
						guard self.manager === manager, box.queueRevision == revision, self.transcriptBoxes[target] === box else { return }
						await self.updateSessionQueue(target, action: .list)
					}
				}
			}
			return true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func recallFollowUp(_ sessionId: String, itemId: String, restore: (PromptDraft) -> Bool) async -> QueueRecall {
		let target = resolve(sessionId)
		guard let manager, isSessionQueueAvailable(target), link.desktop?.queueEditing == true else { return .failed }
		let box = transcriptBox(target)
		guard let entry = box.state.sessionState.queue?.entries.first(where: { $0.id == itemId }), entry.kind == .message else { return .failed }
		do {
			let includesMaterials = link.desktop?.queueAttachments == true
			var payload: [String: JSONValue] = ["itemId": .string(itemId)]
			if includesMaterials { payload["includeAttachments"] = true }
			let draft = try await manager.request(.sessionQueueDraft, payload: .object(payload), sessionId: target)
			guard self.manager === manager, transcriptBoxes[target] === box, isSessionQueueAvailable(target),
			      link.desktop?.queueEditing == true, box.state.sessionState.queue?.entries.contains(entry) == true,
			      draft?["itemId"]?.stringValue == itemId else { return .failed }
			if draft?["desktopOnly"]?.boolValue == true { return .desktopOnly }
			guard let text = draft?["text"]?.stringValue else { return .failed }
			var restored = PromptDraft(text: text)
			if let raw = draft?["materials"] {
				guard includesMaterials, link.desktop?.queueAttachments == true, let materials = RecalledMaterials(raw) else { return .failed }
				restored.materials = materials
			}
			guard !restored.trimmedText.isEmpty || (text.isEmpty && restored.materials != nil) else { return .failed }
			guard restore(restored) else { return .occupied }
			// The draft must already be in the original composer if the removal acknowledgement is lost.
			return await updateSessionQueue(target, action: .remove(itemId), draftId: restored.materials?.id) ? .restored : .uncertain
		} catch { return .failed }
	}

	@discardableResult
	public func updateSessionQueue(_ sessionId: String, action: SessionQueueAction) async -> Bool {
		await updateSessionQueue(sessionId, action: action, draftId: nil)
	}

	private func updateSessionQueue(_ sessionId: String, action: SessionQueueAction, draftId: String?) async -> Bool {
		let target = resolve(sessionId)
		guard let manager, isSessionQueueAvailable(target), var payload = action.payload?.objectValue else { return false }
		if let draftId { payload["draftId"] = .string(draftId) }
		let box = transcriptBox(target)
		let revision = box.queueRevision
		if action != .list {
			guard let current = box.state.sessionState.queue else { return false }
			switch action {
			case .resume: guard current.paused else { return false }
			case let .swap(first, second):
				guard link.desktop?.queueEditing == true, current.canSwap(first, second) else { return false }
			case let .guide(id):
				guard !current.paused, current.entries.contains(where: { $0.id == id && $0.canGuide }) else { return false }
			case let .remove(id): guard current.entries.contains(where: { $0.id == id }) else { return false }
			case .list: break
			}
		}
		do {
			let result = try await manager.request(.sessionQueue, payload: .object(payload), sessionId: target)
			guard self.manager === manager, transcriptBoxes[target] === box, link.desktop?.sessionQueue == true else { return false }
			guard let queue = RemoteAPI.readSessionQueue(result) else { throw RemoteRequestError("Invalid session.queue response") }
			if revision == box.queueRevision { dispatch(target, .queue(queue)) }
			return true
		} catch {
			// The queue sheet provides its own inline error and retry action.
			return false
		}
	}

	/// Sends a prompt; with no session a new one is created first, in `projectCwd`
	/// or, without one, in the desktop's conversations. Attachments finish uploading before sending. `modelKey` and `thinkingLevel` configure a newly created session before the prompt.
	/// Returns the session that received it, or nil when nothing was sent.
	@discardableResult
	public func sendPrompt(_ sessionId: String?, _ text: String, projectCwd: String? = nil, modelKey: String? = nil, thinkingLevel: String? = nil, attachments: [PromptAttachment] = [], references: [ProjectReference] = [], materials: RecalledMaterials? = nil) async -> String? {
		let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
		guard !trimmed.isEmpty else { return nil }
		do {
			if materials != nil, sessionId == nil { throw RecalledDraftError.unavailable }
			try checkUploadSupport(attachments)
			var target = sessionId
			if target == nil {
				rememberModel(ModelChoice(modelKey: modelKey, thinkingLevel: thinkingLevel))
				let created = try await createSession(projectCwd: projectCwd)
				// A failed switch is reported; the prompt still goes out on the default model.
				await configure(created, modelKey: modelKey, thinkingLevel: thinkingLevel)
				target = created
			}
			guard let target else { return sessionId }
			try await deliver(target, trimmed, attachments: attachments, references: references, materials: materials, echo: true)
			return target
		} catch {
			reportError(error)
			return nil
		}
	}

	public func sessionAgents() async -> [RemoteAgentProfileSummary]? {
		guard let manager, online, link.desktop?.sessionAgents == true else { return nil }
		do {
			let result = try await manager.request(.sessionAgents)
			guard !Task.isCancelled, self.manager === manager, online else { return nil }
			return RemoteAPI.readSessionAgents(result)
		} catch { return nil }
	}

	/// Starts a session without waiting on the desktop. The chat opens on the
	/// returned local id with the prompt already in it, while the session is
	/// created, switched to `modelKey` and `thinkingLevel` and sent the attachments and the prompt in
	/// the background; `resolve` then maps the local id to the desktop's.
	/// `onFailure` runs when the prompt did not go out. Nil when there is no text.
	public func startSession(
		_ text: String,
		projectCwd: String? = nil,
		agentProfileId: String? = nil,
		modelKey: String? = nil,
		thinkingLevel: String? = nil,
		attachments: [PromptAttachment] = [],
		references: [ProjectReference] = [],
		asGoal: Bool = false,
		onFailure: @escaping @MainActor () -> Void = {}
	) -> String? {
		let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
		guard !trimmed.isEmpty else { return nil }
		if asGoal && (!online || link.desktop?.goalMode != true || !attachments.isEmpty || !references.isEmpty || trimmed.utf16.count > PromptDraft.maxGoalLength) { return nil }
		let localId = "local-session-\(UUID().uuidString)"
		// Assigned rather than dispatched: a local id has nothing to cache.
		var transcript = TranscriptReducer.reduce(.empty, .history(entries: [], state: RemoteSessionState(status: asGoal ? .idle : .running)))
		if !asGoal {
			transcript = TranscriptReducer.reduce(transcript, .localUser(
				text: trimmed,
				at: WallClock.nowMs(),
				attachments: attachments.map { TranscriptAttachment(kind: $0.kind, name: $0.name) } + references.map(\.attachment)
			))
		}
		setTranscript(localId, transcript, historyLoaded: true)
		startingSessions.insert(localId)
		rememberModel(ModelChoice(modelKey: modelKey, thinkingLevel: thinkingLevel))
		Task {
			defer { startingSessions.remove(localId) }
			guard startingSessions.contains(localId) else { return }
			do {
				try checkUploadSupport(attachments)
				let target = try await createSession(projectCwd: projectCwd, agentProfileId: agentProfileId)
				guard startingSessions.contains(localId) else { return }
				// Hand the chat over before anything is sent, so the desktop's events land in it.
				let handedOver = _transcripts[localId] ?? .empty
				removeTranscript(localId)
				setTranscript(target, handedOver, historyLoaded: true)
				startedSessions[localId] = target
				await configure(target, modelKey: modelKey, thinkingLevel: thinkingLevel)
				guard startingSessions.contains(localId) else { return }
				if asGoal {
					guard await sessionGoal(target, .start(trimmed, replacing: nil)) == .ok else { throw RemoteRequestError("Goal rejected") }
				} else {
					try await deliver(target, trimmed, attachments: attachments, references: references, echo: false)
				}
				if startingSessions.contains(localId) { freshSessions.insert(target) }
			} catch {
				// A reset invalidates the old computer's draft as well as its pending request.
				guard startingSessions.contains(localId) else { return }
				removeTranscript(localId)
				reportError(error)
				onFailure()
			}
		}
		return localId
	}

	/// The desktop's id for a session started with `startSession`, or `sessionId` itself.
	public func resolve(_ sessionId: String) -> String { startedSessions[sessionId] ?? sessionId }

	/// Whether the first prompt of a session started with `startSession` is still on its way.
	public func isStarting(_ sessionId: String) -> Bool { startingSessions.contains(sessionId) }

	private func checkUploadSupport(_ attachments: [PromptAttachment]) throws {
		if link.desktop?.chunkedUploads != true, attachments.contains(where: { $0.data.count > RemoteAPI.maxUploadBytes }) {
			throw RemoteUploadFailure.desktopUpdateRequired
		}
	}

	private struct SessionAgentUnavailable: Error {}

	private func createSession(projectCwd: String?, agentProfileId: String? = nil) async throws -> String {
		let current = try requireManager()
		var fields: [String: JSONValue] = [:]
		if let projectCwd { fields["projectCwd"] = .string(projectCwd) }
		let result: JSONValue?
		if let id = agentProfileId {
			guard link.desktop?.sessionAgents == true, !id.isEmpty else { throw SessionAgentUnavailable() }
			fields["agentProfileId"] = .string(id)
			do {
				result = try await current.request(.sessionAgentCreate, payload: .object(fields))
			} catch let error as RemoteRequestError where error.code == .notFound {
				throw SessionAgentUnavailable()
			}
			guard result?["agentProfileId"]?.stringValue == id else { throw SessionAgentUnavailable() }
		} else {
			result = try await current.request(.sessionCreate, payload: fields.isEmpty ? nil : .object(fields))
		}
		guard manager === current else { throw LinkOfflineError() }
		guard let session = RemoteAPI.readSessionSummary(result?["session"]) else {
			throw RemoteRequestError("Session creation returned no session")
		}
		if agentProfileId != nil, let projectCwd, projectCwd != session.projectCwd { throw SessionAgentUnavailable() }
		sessions = [session] + sessions.filter { $0.id != session.id }
		dispatch(session.id, .history(entries: [], state: RemoteSessionState(status: .idle)))
		return session.id
	}

	private func uploadAttachments(_ attachments: [PromptAttachment], to target: String, using manager: ChannelManager, method: RemoteRequestMethod = .sessionUpload) async throws -> [JSONValue] {
		var uploadIds: [JSONValue] = []
		for attachment in attachments {
			let uploaded = try await RemoteUpload.send(data: attachment.data, fields: attachment.uploadFields,
				chunked: link.desktop?.chunkedUploads == true, channel: { link.channel }) { payload in
				try await manager.request(method, payload: payload, sessionId: target)
			}
			guard let uploadId = uploaded?["uploadId"]?.stringValue else {
				throw RemoteRequestError("session.upload returned no uploadId")
			}
			uploadIds.append(.string(uploadId))
		}
		return uploadIds
	}

	private func submitPrompt(_ manager: ChannelManager, _ target: String, _ payload: [String: JSONValue], materials: RecalledMaterials?) async throws -> JSONValue? {
		guard let materials else { return try await manager.request(.sessionPrompt, payload: .object(payload), sessionId: target) }
		guard link.desktop?.queueAttachments == true else { throw RecalledDraftError.unavailable }
		var recalled = payload
		recalled["draftId"] = .string(materials.id)
		do {
			return try await manager.request(.sessionPromptRecalled, payload: .object(recalled), sessionId: target)
		} catch let error as RemoteRequestError where error.code == .notFound {
			throw RecalledDraftError.unavailable
		}
	}

	/// Normal sends can echo immediately. Queued follow-ups never use this path.
	private func deliver(_ target: String, _ text: String, attachments: [PromptAttachment], references: [ProjectReference], materials: RecalledMaterials? = nil, echo: Bool) async throws {
		let manager = try requireManager()
		let uploadIds = try await uploadAttachments(attachments, to: target, using: manager)
		guard self.manager === manager else { throw LinkOfflineError() }
		let selected = try referencePayload(references)
		let before = transcript(target)
		let summary = session(target)
		let now = WallClock.nowMs()
		if echo {
			let files = (materials?.files ?? []) + attachments.map { TranscriptAttachment(kind: $0.kind, name: $0.name) } + references.map(\.attachment)
			dispatch(target, .localUser(text: text, at: now, attachments: files))
		}
		dispatch(target, .state(RemoteSessionState(status: .running)))
		let title = currentTitle(target, fallback: text)
		patchSession(target) {
			$0.status = .running
			$0.preview = text
			$0.updatedAt = now
			$0.title = title
		}
		var payload: [String: JSONValue] = ["text": .string(text)]
		if !uploadIds.isEmpty { payload["attachments"] = .array(uploadIds) }
		payload["references"] = selected
		let localID = transcript(target).items.last?.id
		do {
			let receipt = try await submitPrompt(manager, target, payload, materials: materials)
			if selected != nil || materials != nil, receipt?["accepted"]?.boolValue != true { throw RemoteRequestError("Prompt rejected") }
		} catch {
			// An echoed or newer message must survive a lost acknowledgement.
			if self.manager === manager, let localID, localID.hasPrefix("local-user"),
			   var current = _transcripts[target], current.items.last?.id == localID {
				current.items.removeLast()
				if current.sessionState == RemoteSessionState(status: .running) {
					current.sessionState = echo ? before.sessionState : RemoteSessionState(status: .idle)
				}
				setTranscript(target, current)
				scheduleTranscriptSave(target, current)
				if let summary { patchSession(target) { if $0.updatedAt == now { $0 = summary } } }
			}
			throw error
		}
	}

	@discardableResult
	public func respond(_ sessionId: String, requestId: String, answers: [RemoteQuestionAnswer], cancelled: Bool = false) async -> Bool {
		do {
			let payload: JSONValue = [
				"requestId": .string(requestId),
				"cancelled": .bool(cancelled),
				"answers": .array(answers.map(\.json)),
			]
			_ = try await requireManager().request(.sessionRespond, payload: payload, sessionId: sessionId)
			dispatch(sessionId, .questionResolved(requestId: requestId))
			// The desktop's next state may already be in, e.g. the turn it ended.
			patchSession(sessionId) { if $0.status == .waitingInput { $0.status = .running } }
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func abort(_ sessionId: String) async {
		do {
			_ = try await requireManager().request(.sessionAbort, sessionId: sessionId)
		} catch {
			reportError(error)
		}
	}

	public func resync(_ sessionId: String) async {
		dispatch(sessionId, .resync)
		await openSession(sessionId)
		await refreshSessions()
	}

	/// Renames the session on the desktop; the sidebar there shows the new title too.
	@discardableResult
	public func rename(_ sessionId: String, to title: String) async -> Bool {
		let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
		guard !trimmed.isEmpty else { return false }
		do {
			let result = try await requireManager().request(.sessionRename, payload: ["title": .string(trimmed)], sessionId: sessionId)
			adopt(result?["session"])
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	/// Pins or unpins the session, the same pin as the desktop sidebar's. The list
	/// moves at once; the desktop's pin time replaces the phone's when it answers.
	@discardableResult
	public func setPinned(_ sessionId: String, _ pinned: Bool) async -> Bool {
		let before = session(sessionId)?.pinnedAt
		patchSession(sessionId) { $0.pinnedAt = pinned ? WallClock.nowMs() : nil }
		do {
			let result = try await requireManager().request(.sessionPin, payload: ["pinned": .bool(pinned)], sessionId: sessionId)
			adopt(result?["session"])
			return true
		} catch {
			patchSession(sessionId) { $0.pinnedAt = before }
			reportError(error)
			return false
		}
	}

	/// Deletes the session on the desktop, and with it everything kept here.
	@discardableResult
	public func deleteSession(_ sessionId: String) async -> Bool {
		guard let manager else { return false }
		do {
			_ = try await manager.request(.sessionDelete, sessionId: sessionId)
			guard self.manager === manager else { return false }
			firstPageRevision += 1
			sessions.removeAll { $0.id == sessionId }
			removeTranscript(sessionId)
			models[sessionId] = nil
			// Saving the list without it drops its cached transcript too.
			if let key = desktopKey { platform.cache.saveSessions(key, sessions) }
			return true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	/// Takes the title and pin from a summary the desktop just returned; the status
	/// stays as the live events left it.
	private func adopt(_ value: JSONValue?) {
		guard let summary = RemoteAPI.readSessionSummary(value) else { return }
		patchSession(summary.id) {
			$0.title = summary.title
			$0.pinnedAt = summary.pinnedAt
		}
		if let key = desktopKey { platform.cache.saveSessions(key, sessions) }
	}

	// MARK: Files

	/// Lists a folder of the session's working directory; `path` is "" for the directory itself
	/// or a path the desktop gave earlier.
	public func listFiles(_ sessionId: String, path: String) async throws(FileViewError) -> FileListing {
		let result = try await fileRequest(.fileList, ["path": .string(path)], sessionId)
		return FileListing(path: result?["path"]?.stringValue ?? path, entries: RemoteAPI.readFileEntries(result))
	}

	/// Describes a file; `path` may be a link exactly as the reply wrote it.
	public func statFile(_ sessionId: String, path: String) async throws(FileViewError) -> RemoteFileInfo {
		let result = try await fileRequest(.fileStat, ["path": .string(path)], sessionId)
		guard let info = RemoteAPI.readFileInfo(result) else { throw .failed }
		return info
	}

	/// The whole file, fetched in chunks, or from memory when it has not changed since.
	public func readFile(_ sessionId: String, _ info: RemoteFileInfo) async throws(FileViewError) -> FileContent {
		guard !info.entry.isDirectory else { throw .notAFile }
		if let cached = fileCache.get(sessionId, info) { return cached }
		do {
			let manager = try requireFileManager()
			let revision = fileRevision
			let content = try await RemoteFileReader.read(path: info.path, chunkBytes: { RemoteFileReader.chunkBytes(on: link.channel) }) { payload in
				try await manager.request(.fileRead, payload: payload, sessionId: sessionId)
			}
			guard self.manager === manager, fileRevision == revision else { throw FileViewError.failed }
			fileCache.put(sessionId, info, content)
			return content
		} catch {
			throw FileViewError.from(error)
		}
	}

	private func fileRequest(_ method: RemoteRequestMethod, _ payload: [String: JSONValue], _ sessionId: String) async throws(FileViewError) -> JSONValue? {
		do {
			let manager = try requireFileManager()
			let result = try await manager.request(method, payload: .object(payload), sessionId: sessionId)
			guard self.manager === manager else { throw FileViewError.offline }
			return result
		} catch {
			throw FileViewError.from(error)
		}
	}

	func manageFile(_ sessionId: String, _ payload: [String: JSONValue]) async -> FileManagementReceipt {
		guard online, let manager, link.desktop?.fileManagement == true else { return .problem(.permission) }
		let inspecting = payload["action"] == "inspect"
		let target = desktopKey
		defer {
			if !inspecting, desktopKey == target {
				fileRevision += 1
				fileCache.removeAll()
			}
		}
		do {
			let result = try await manager.request(.fileManage, payload: .object(payload), sessionId: sessionId)
			guard self.manager === manager else { return .problem(.failed) }
			return FileManagementReceipt.read(result, inspecting: inspecting)
		} catch {
			switch (error as? RemoteRequestError)?.code {
			case .forbidden, .invalidFrame: return .problem(.unavailable)
			case .notFound, .fileChanged: return .problem(.conflict)
			default: return .problem(inspecting ? .readFailed : .failed)
			}
		}
	}

	func editFile(_ sessionId: String, path: String, saving snapshot: RemoteTextSnapshot? = nil) async throws(FileEditError) -> RemoteTextSnapshot {
		guard DesktopTextFile.permitsEditing(path), !sessionId.isEmpty else { throw .access(.forbidden) }
		guard online, let manager else { throw .access(.offline) }
		guard link.desktop?.fileWrite == true else { throw .access(.unsupportedDesktop) }
		var payload: [String: JSONValue] = ["path": .string(path)]
		if let snapshot {
			try DesktopTextFile.validate(snapshot.text)
			payload["version"] = .string(snapshot.version)
			payload["text"] = .string(snapshot.text)
		}
		let target = desktopKey
		defer {
			// Conflicts and missing acknowledgements can both mean new bytes on
			// disk. Invalidate even across channel changes on the same desktop.
			if snapshot != nil, desktopKey == target {
				fileRevision += 1
				fileCache.removeAll()
			}
		}
		let result: JSONValue?
		do {
			result = try await manager.request(snapshot == nil ? .fileEdit : .fileSave, payload: .object(payload), sessionId: sessionId)
		} catch {
			guard self.manager === manager else { throw .changedTarget }
			if (error as? RemoteRequestError)?.code == .fileChanged { throw .conflict }
			let failure = FileViewError.from(error)
			if failure == .tooLarge { throw .tooLarge }
			if failure == .failed, snapshot != nil { throw .saveFailed }
			throw .access(failure)
		}
		guard self.manager === manager else { throw .changedTarget }
		guard let version = RemoteAPI.readFileVersion(result) else {
			throw snapshot == nil ? .access(.failed) : .saveFailed
		}
		if let snapshot { return RemoteTextSnapshot(version: version, text: snapshot.text) }
		guard let text = result?["text"]?.stringValue else { throw .invalidText }
		try DesktopTextFile.validate(text)
		return RemoteTextSnapshot(version: version, text: text)
	}

	public func fetchGitDiff(sessionId: String, path: String) async throws(FileViewError) -> RemoteGitDiff {
		guard online, let manager else { throw .offline }
		guard link.desktop?.gitDiff == true else { throw .unsupportedDesktop }
		guard !sessionId.isEmpty, DesktopTextFile.isProjectPath(path, allowingDotfiles: true) else { throw .forbidden }
		do {
			let result = try await manager.request(.projectGitDiff, payload: ["path": .string(path)], sessionId: resolve(sessionId))
			guard self.manager === manager, !Task.isCancelled, let diff = RemoteAPI.readGitDiff(result, path: path) else {
				throw FileViewError.failed
			}
			return diff
		} catch {
			throw FileViewError.from(error)
		}
	}

	/// An older desktop drops the link on a method it does not know, so nothing is sent unless it said it serves files.
	private func requireFileManager() throws -> ChannelManager {
		let manager = try requireManager()
		guard online else { throw LinkOfflineError() }
		guard isAvailable(.files) else { throw FileViewError.unsupportedDesktop }
		return manager
	}

	// MARK: Plugin views

	/// The desktop declares `pluginViews` and the link is up: the only time the phone sends those requests.
	public var canShowPluginViews: Bool { link.isUsable && link.desktop?.pluginViews == true }

	/// The plugin that draws `toolName`'s calls, if the desktop has one.
	public func pluginView(for toolName: String) -> RemotePluginView? { pluginViews.view(for: toolName) }

	/// Reads the desktop's view list; also the answer to `file_changed`.
	public func refreshPluginViews() async {
		let key = desktopKey
		guard canShowPluginViews, let manager, (key == nil || pluginViewsDisabledForKey != key) else { return }
		do {
			let result = try await manager.request(.pluginViews)
			guard self.manager === manager, let views = RemoteAPI.readPluginViews(result) else { return }
			adoptPluginViews(views)
		} catch {
			if let reqErr = error as? RemoteRequestError,
			   reqErr.code == .transportClosed || reqErr.code == .invalidFrame {
				pluginViewsDisabledForKey = key
			}
			if !(error is LinkOfflineError) { log.error("plugin.views failed: \(String(describing: type(of: error)), privacy: .public)") }
		}
	}

	private func adoptPluginViews(_ views: RemotePluginViews) {
		guard views != pluginViews else { return }
		pluginViews = views
		let assets = pluginAssets
		Task { await assets.retain(views) }
	}

	private func resetPluginViews(for desktopKey: String) {
		pluginViews = .empty
		pluginAssets = PluginAssetCache(
			directory: Self.pluginAssetsDirectory(platform, desktopKey: desktopKey),
			fetch: { [weak self] request in
				guard let self else { throw PluginViewError.offline }
				return try await self.fetchPluginAsset(request)
			},
			onStale: { [weak self] in
				Task { @MainActor in await self?.refreshPluginViews() }
			},
			chunkBytes: { [weak self] in
				await self?.pluginAssetChunkBytes()
			}
		)
	}

	private static func pluginAssetsDirectory(_ platform: AppPlatform, desktopKey: String?) -> URL {
		let root = platform.pluginAssetsDirectory ?? FileManager.default.temporaryDirectory.appending(path: "AstraviaPluginViews", directoryHint: .isDirectory)
		// Each desktop has its own plugins, and a revision means nothing across two of them.
		return root.appending(path: PluginAssetCache.component(String((desktopKey ?? "none").prefix(32))), directoryHint: .isDirectory)
	}

	private func pluginAssetChunkBytes() -> Int? {
		RemoteFileReader.chunkBytes(on: link.channel)
	}

	private func fetchPluginAsset(_ request: RemotePluginAssetRequest) async throws -> RemotePluginAssetChunk {
		let manager = try requirePluginViewManager()
		guard let chunk = RemoteAPI.readPluginAssetChunk(try await manager.request(.pluginAsset, payload: request.json)) else {
			throw PluginViewError.failed("malformed plugin.asset answer")
		}
		return chunk
	}

	public func toolOutput(_ sessionId: String, tool: ToolCard) async throws(ToolOutputProblem) -> ToolOutput {
		guard tool.status == .done || tool.status == .failed else { throw .unavailable }
		return try await readOutput(supported: { self.link.desktop?.toolResult == true }) { manager in
			let value = try await manager.request(.toolResult, payload: ["toolCallId": .string(tool.toolCallId)], sessionId: sessionId)
			guard let output = ToolOutput(value, for: tool) else { throw ToolOutputProblem.unavailable }
			return output
		}
	}

	public func sessionDiagnostics(_ sessionId: String) async throws(DesktopSettingsIssue) -> SessionDiagnostics {
		guard let manager, online, link.desktop?.sessionDiagnostics == true else { throw .unavailable }
		let value: JSONValue?
		do {
			value = try await manager.request(.sessionDiagnostics, payload: .object([:]), sessionId: resolve(sessionId))
		} catch {
			throw .failed
		}
		guard self.manager === manager, online, link.desktop?.sessionDiagnostics == true, !Task.isCancelled else { throw .unavailable }
		guard let value, let report = SessionDiagnostics.parse(value) else { throw .failed }
		return report
	}

	public func sessionTerminal(_ sessionId: String) -> SessionTerminal? {
		guard let manager, online, link.desktop?.allowsSessionTerminal == true else { return nil }
		return SessionTerminal(sessionId: resolve(sessionId), owner: manager)
	}

	func settingsRequest(
		_ method: RemoteRequestMethod, payload: JSONValue, expecting status: String
	) async throws(DesktopSettingsIssue) -> JSONValue {
		func supported() -> Bool {
			guard online, let desktop = link.desktop else { return false }
			switch method {
			case .knowledgeSettings: return desktop.knowledge && desktop.knowledgeSettings == true
			case .automationNotifications: return desktop.automations && desktop.automationNotifications == true
			case .desktopIntegrations: return desktop.desktopIntegrations == true
			case .desktopSsh: return desktop.allowsSSH
			default: return false
			}
		}
		guard let manager, supported(), !Task.isCancelled else { throw .unavailable }
		let result: JSONValue?
		do {
			// Reading a saved notification template can require approval too.
			let approval = status != "ready" || method == .automationNotifications
			result = try await manager.request(method, payload: payload, timeoutMs: approval ? 120_000 : nil)
		} catch {
			throw .failed
		}
		guard self.manager === manager, supported(), !Task.isCancelled else { throw .unavailable }
		guard let result, let reply = result["status"]?.stringValue else { throw .failed }
		switch reply {
		case "cancelled": throw .cancelled
		case "conflict": throw .conflict
		case "duplicate" where method == .desktopSsh: throw .duplicate
		case "inUse" where method == .desktopSsh: throw .inUse
		case status: return result
		default: throw .failed
		}
	}

	public func exportChatHTML(_ sessionId: String) async throws(ToolOutputProblem) -> ChatHTML {
		let id = resolve(sessionId)
		return try await readOutput(supported: { self.link.desktop?.sessionExportHtml == true }) { manager in
			let source = try await PagedText.read(parameters: ["format": "html"]) { payload in
				guard self.manager === manager, self.link.desktop?.sessionExportHtml == true else { throw ToolOutputProblem.unavailable }
				return try await manager.request(.sessionExport, payload: payload, sessionId: id)
			}
			return try await ChatHTML.render(source, image: L10n.Chat.mediaImage)
		}
	}

	public func exportChat(_ sessionId: String) async throws(ToolOutputProblem) -> ChatMarkdown {
		let id = resolve(sessionId)
		return try await readOutput(supported: { self.link.desktop?.sessionExport == true }) { manager in
			let source = try await PagedText.read { payload in
				guard self.manager === manager, self.link.desktop?.sessionExport == true else { throw ToolOutputProblem.unavailable }
				return try await manager.request(.sessionExport, payload: payload, sessionId: id)
			}
			let title = self.session(id)?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
			return try await ChatMarkdown.render(
				source, title: title.isEmpty ? L10n.ChatExport.untitled : title,
				question: L10n.Timeline.question, answer: L10n.Timeline.answer
			)
		}
	}

	public func taskOutput(_ sessionId: String, taskId: String) async throws(ToolOutputProblem) -> ToolOutput {
		let id = resolve(sessionId)
		return try await readOutput(supported: { self.link.desktop?.taskOutput == true }) { manager in
			try await ToolOutput.command(taskId) { payload in
				guard self.manager === manager, self.link.desktop?.taskOutput == true else { throw ToolOutputProblem.unavailable }
				return try await manager.request(.sessionTaskOutput, payload: payload, sessionId: id)
			}
		}
	}

	private func readOutput<Value>(supported: () -> Bool, load: (ChannelManager) async throws -> Value) async throws(ToolOutputProblem) -> Value {
		guard let manager, online, supported() else { throw .unavailable }
		do {
			let output = try await load(manager)
			guard self.manager === manager, online, supported() else { throw ToolOutputProblem.unavailable }
			return output
		} catch {
			switch (error as? RemoteRequestError)?.code {
			case .tooLarge: throw .tooLarge
			case .notFound: throw .missing
			default: throw .unavailable
			}
		}
	}

	/// One call of the session with its whole arguments and result; a view cannot be drawn from the previews the transcript keeps.
	public func toolCall(_ sessionId: String, toolCallId: String) async throws(PluginViewError) -> RemoteToolCall {
		do {
			let manager = try requirePluginViewManager()
			guard let call = RemoteAPI.readToolCall(try await manager.request(.toolCall, payload: ["toolCallId": .string(toolCallId)], sessionId: sessionId)) else {
				throw PluginViewError.failed("malformed tool.call answer")
			}
			return call
		} catch {
			throw PluginViewError.from(error)
		}
	}

	/// A view's call into its plugin's storage, run by the plugin on the desktop with its own permissions.
	public func callPlugin(pluginId: String, method: String, args: [JSONValue]) async throws(PluginViewError) -> JSONValue {
		do {
			// Only the three storage methods are the phone's to send, whatever the page asks for.
			guard RemotePluginCallMethod(rawValue: method) != nil else { throw PluginViewError.failed("method not available on the phone: \(method)") }
			let manager = try requirePluginViewManager()
			let payload: JSONValue = ["pluginId": .string(pluginId), "method": .string(method), "args": .array(args)]
			return try await manager.request(.pluginCall, payload: payload)?["result"] ?? .null
		} catch {
			throw PluginViewError.from(error)
		}
	}

	private func requirePluginViewManager() throws -> ChannelManager {
		let manager = try requireManager()
		guard online else { throw LinkOfflineError() }
		guard link.desktop?.pluginViews == true else { throw PluginViewError.unsupportedDesktop }
		return manager
	}

	public func setPreferences(_ update: (inout Preferences) -> Void) {
		var next = preferences
		update(&next)
		preferences = next
		if let data = try? JSONEncoder().encode(next), let text = String(data: data, encoding: .utf8) {
			platform.settings.set(Self.preferencesKey, text)
		}
	}

	public func toggleFavoriteModel(_ key: String) {
		if favoriteModelKeys.contains(key) {
			favoriteModelKeys.remove(key)
		} else {
			favoriteModelKeys.insert(key)
		}
		if let data = try? JSONEncoder().encode(favoriteModelKeys.sorted()),
		   let text = String(data: data, encoding: .utf8)
		{
			platform.settings.set(Self.favoriteModelsKey, text)
		}
	}

	public func clearError() {
		lastError = nil
	}

	public func refreshAutomations() async {
		guard link.desktop?.automations == true, let manager, online else { return }
		automationRevision += 1
		let revision = automationRevision
		automationLoad = .loading
		defer {
			if self.manager === manager, revision == automationRevision, automationLoad == .loading { automationLoad = .idle }
		}
		do {
			let watch: JSONValue? = link.desktop?.automationEvents == true ? ["watch": true] : nil
			let result = try await manager.request(.automationList, payload: watch)
			guard self.manager === manager, revision == automationRevision, !Task.isCancelled else { return }
			guard let tasks = RemoteAPI.readAutomationTasks(result) else {
				automationLoad = .failed
				return
			}
			automations = tasks
			automationLoad = .ready
		} catch {
			guard self.manager === manager, revision == automationRevision, !Task.isCancelled else { return }
			automationLoad = .failed
			reportError(error)
		}
	}

	public func toggleAutomation(_ id: String, enabled: Bool) async -> Bool {
		do {
			let current = try requireManager()
			let result = try await current.request(.automationToggle, payload: .object(["id": .string(id), "enabled": .bool(enabled)]))
			guard manager === current else { return false }
			guard let updated = RemoteAPI.readAutomationTask(result?["task"], expectingEnabled: enabled), updated.id == id else {
				lastError = L10n.Scheduled.saveFailed
				return false
			}
			automations = automations.map { $0.id == id ? updated : $0 }
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func runAutomation(_ reviewed: RemoteAutomationTask) async -> Bool {
		guard let manager, online, link.desktop?.automations == true,
		      !reviewed.running, automations.contains(reviewed), startingAutomations.insert(reviewed.id).inserted else { return false }
		defer { if self.manager === manager { startingAutomations.remove(reviewed.id) } }
		var payload: [String: JSONValue] = ["id": .string(reviewed.id)]
		if let revision = reviewed.updatedAt { payload["updatedAt"] = .number(revision) }
		let accepted: Bool
		do {
			let reply = try await manager.request(.automationRun, payload: .object(payload))
			accepted = reply?["accepted"]?.boolValue == true
		} catch {
			guard self.manager === manager, !Task.isCancelled else { return false }
			reportError(error)
			accepted = false
		}
		guard self.manager === manager, !Task.isCancelled else { return false }
		await refreshAutomations()
		return accepted && self.manager === manager
	}

	public func latestAutomationSession(_ task: RemoteAutomationTask) async -> AutomationChatResult {
		guard let manager, online, link.desktop?.automations == true, link.desktop?.automationLatest == true else { return .failed }
		do {
			let result = try await manager.request(.automationLatest, payload: ["id": .string(task.id)])
			guard self.manager === manager, online, !Task.isCancelled, let value = result?["session"] else { return .failed }
			if value == .null { return .unavailable }
			guard let summary = RemoteAPI.readSessionSummary(value) else { return .failed }
			guard summary.worktree?.removed != true,
			      task.boundSessionId == nil || task.boundSessionId == summary.id else { return .unavailable }
			prepareOutsidePage(summary)
			return .available(summary.id)
		} catch {
			if self.manager === manager && !Task.isCancelled { reportError(error) }
			return .failed
		}
	}

	public func stopAutomation(_ task: RemoteAutomationTask) async -> AutomationStopResult {
		guard let manager, online, link.desktop?.automations == true, link.desktop?.automationAbort == true,
		      let runId = task.runId else { return .failed }
		guard automations.contains(where: { $0.id == task.id && $0.running && $0.runId == runId }) else { return .changed }
		let outcome: AutomationStopResult
		do {
			let result = try await manager.request(.automationAbort, payload: ["id": .string(task.id), "runId": .string(runId)])
			switch result?["accepted"]?.boolValue {
			case true: outcome = .requested
			case false: outcome = .changed
			case nil: outcome = .failed
			}
		} catch {
			outcome = .failed
		}
		guard self.manager === manager else { return .failed }
		await refreshAutomations()
		return outcome
	}

	public func automationPreview(_ request: RemoteAutomationCreateRequest) async -> AutomationPreviewResult {
		guard let manager, online, link.desktop?.automations == true, link.desktop?.automationCalendar == true,
		      request.canSendTiming(to: link.desktop) else { return .unavailable }
		guard request.timing?.isCalendar == true else { return .invalid }
		do {
			let response = try await manager.request(.automationPreview, payload: .object(request.timingFields))
			guard !Task.isCancelled, self.manager === manager, online, let preview = AutomationPreview(response) else { return .unavailable }
			return .ready(preview)
		} catch let error as RemoteRequestError where error.code == .invalidFrame {
			return .invalid
		} catch {
			return .unavailable
		}
	}

	public func automationModels() async -> [RemoteModelOption]? {
		guard let manager, online, link.desktop?.automations == true, link.desktop?.automationModels == true else { return nil }
		do {
			let value = try await manager.request(.automationModels)
			guard !Task.isCancelled, self.manager === manager, online, let raw = value?["models"]?.arrayValue else { return nil }
			let options = RemoteAPI.readModelOptions(value)
			guard raw.count == options.count, Set(options.map(\.key)).count == options.count else { return nil }
			return options
		} catch { return nil }
	}

	public func canSchedule(in chat: RemoteSessionSummary) -> Bool {
		guard paired, online, link.desktop?.automations == true, link.desktop?.automationBinding == true else { return false }
		return projects.contains { chat.allowsAutomation(in: $0.cwd) }
	}

	public func createAutomation(_ req: RemoteAutomationCreateRequest) async -> Bool {
		guard link.desktop?.automations == true, online, let manager, req.isValid(projects: projects) else { return false }
		guard !req.dedicated || link.desktop?.automationDedicated == true else { return false }
		guard req.agentProfileId == nil || link.desktop?.automationAgents == true else { return false }
		guard req.model == nil || link.desktop?.automationModels == true else { return false }
		guard req.canSendTiming(to: link.desktop) else { return false }
		if let id = req.boundSessionId {
			guard link.desktop?.automationBinding == true,
			      session(id)?.allowsAutomation(in: req.projectCwd) == true else { return false }
		}
		do {
			let method: RemoteRequestMethod = if req.dedicated { .automationDedicate }
				else if req.boundSessionId != nil { .automationBind }
				else { .automationCreate }
			let result = try await manager.request(method, payload: req.json, sessionId: req.boundSessionId)
			guard self.manager === manager else { return false }
			// A missing flag on a legacy read is not proof that a new task was saved paused.
			guard let created = RemoteAPI.readAutomationTask(result?["task"], expectingEnabled: req.enabled ? nil : false) else {
				if !req.enabled { await refreshAutomations() }
				return false
			}
			guard created.model == req.model, created.agentProfileId == req.agentProfileId else { return false }
			guard req.matchesTiming(created) else { return false }
			if req.dedicated {
				guard created.awaitingSession, !created.projectCwd.isEmpty else { return false }
				if let project = req.projectCwd ?? conversationCwd, created.projectCwd != project { return false }
			}
			if let id = req.boundSessionId, created.boundSessionId != id || created.projectCwd != req.projectCwd { return false }
			automations = [created] + automations.filter { $0.id != created.id }
			return true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func updateAutomation(_ original: RemoteAutomationTask, with request: RemoteAutomationCreateRequest) async -> WorkspaceSaveResult {
		guard let manager, online, link.desktop?.automationManagement == true,
		      !request.retarget || link.desktop?.automationRetarget == true,
		      original.agentProfileId == request.savedAgent(for: original) || link.desktop?.automationAgents == true,
		      original.model == request.model || link.desktop?.automationModels == true,
		      request.canSendTiming(to: link.desktop, editing: original),
		      let patch = request.updatePayload(original, projects: projects) else { return .failed }
		if let id = request.boundSessionId, !sessions.contains(where: { $0.id == id && $0.allowsAutomation(in: request.projectCwd) }) {
			return .failed
		}
		do {
			let method: RemoteRequestMethod = request.retarget ? .automationRetarget : .automationUpdate
			let result = try await manager.request(method, payload: patch, sessionId: request.boundSessionId)
			guard self.manager === manager else { return .failed }
			if result?["conflict"]?.boolValue == true { return .conflict }
			guard let saved = RemoteAPI.readAutomationTask(result?["task"]), saved.id == original.id, saved.model == request.model,
			      saved.agentProfileId == request.savedAgent(for: original), request.matchesTarget(saved, replacing: original) else { return .failed }
			guard request.matchesTiming(saved, editing: original) else { return .failed }
			automations = automations.map { $0.id == saved.id ? saved : $0 }
			return .saved
		} catch {
			if self.manager === manager { reportError(error) }
			return .failed
		}
	}

	public func automationHistory(_ id: String, before: String? = nil) async -> RemoteAutomationHistory? {
		await automationHistory(.task(id), before: before)
	}

	public func automationHistory(_ source: AutomationHistorySource, before: String? = nil) async -> RemoteAutomationHistory? {
		guard let manager, online, source.supported(by: link.desktop) else { return nil }
		let method: RemoteRequestMethod
		var payload: [String: JSONValue]
		switch source {
		case .task(let id):
			method = .automationHistory
			payload = ["id": .string(id)]
		case .project(let cwd):
			method = .automationProjectHistory
			payload = ["projectCwd": .string(cwd)]
		}
		if let before { payload["before"] = .string(before) }
		do {
			let result = try await manager.request(method, payload: .object(payload))
			guard self.manager === manager, !Task.isCancelled else { return nil }
			return RemoteAPI.readAutomationHistory(result, project: source.isProject)
		} catch {
			if self.manager === manager, !Task.isCancelled { reportError(error) }
			return nil
		}
	}

	public func deleteAutomation(_ id: String) async -> Bool {
		do {
			_ = try await requireManager().request(.automationDelete, payload: .object(["id": .string(id)]))
			automations.removeAll { $0.id == id }
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func loadMemory(cwd: String? = nil) async {
		memoryRevision += 1
		let revision = memoryRevision
		memory = nil
		memoryProjectCwd = cwd
		guard link.desktop?.memory == true, let manager = try? requireManager(), online else {
			loadingMemory = false
			return
		}
		loadingMemory = true
		defer { if revision == memoryRevision { loadingMemory = false } }
		do {
			let payload: JSONValue? = cwd.flatMap { $0.isEmpty ? nil : .object(["cwd": .string($0)]) }
			let result = try await manager.request(.memoryRead, payload: payload)
			guard revision == memoryRevision, !Task.isCancelled else { return }
			memory = RemoteAPI.readMemorySnapshot(result)
		} catch {
			if revision == memoryRevision, !Task.isCancelled { reportError(error) }
		}
	}

	public func saveMemory(scope: String, content: String, cwd: String? = nil) async -> Bool {
		guard online, link.desktop?.memory == true, !loadingMemory, memory != nil, memoryProjectCwd == cwd else { return false }
		guard (scope == "user" && cwd == nil) || (scope == "project" && cwd?.isEmpty == false && memory?.project != nil) else { return false }
		let revision = memoryRevision
		do {
			var dict: [String: JSONValue] = [
				"scope": .string(scope),
				"content": .string(content),
			]
			if let cwd, !cwd.isEmpty { dict["cwd"] = .string(cwd) }
			_ = try await requireManager().request(.memoryWrite, payload: .object(dict))
			guard revision == memoryRevision else { return false }
			if scope == "user" { memory?.user.content = content } else { memory?.project?.content = content }
			return true
		} catch {
			if revision == memoryRevision { reportError(error) }
			return false
		}
	}

	public func refreshResources(sessionId: String? = nil) async {
		guard link.desktop?.resources == true, let manager = try? requireManager(), online else {
			loadingResources = false
			return
		}
		loadingResources = true
		defer { if self.manager === manager { loadingResources = false } }
		do {
			let payload: JSONValue? = sessionId.flatMap { $0.isEmpty ? nil : .object(["sessionId": .string($0)]) }
			let result = try await manager.request(.resourceList, payload: payload)
			guard self.manager === manager else { return }
			resources = RemoteAPI.readResourceItems(result)
		} catch {
			if self.manager === manager { reportError(error) }
		}
	}

	// MARK: - Activity Panel

	public func fetchSessionActivity(_ sessionId: String) async -> RemoteSessionActivitySnapshot {
		guard link.desktop?.activity == true, let manager = try? requireManager(), online else {
			return .empty
		}
		do {
			let result = try await manager.request(.sessionActivity, sessionId: resolve(sessionId))
			guard self.manager === manager else { return .empty }
			return RemoteAPI.readSessionActivity(result)
		} catch {
			return .empty
		}
	}

	// MARK: - Knowledge Base

	public func refreshKnowledge() async {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else {
			loadingKnowledge = false
			return
		}
		loadingKnowledge = true
		defer { if self.manager === manager { loadingKnowledge = false } }
		do {
			let result = try await manager.request(.knowledgeList)
			guard self.manager === manager else { return }
			let parsed = RemoteAPI.readKnowledgeList(result)
			knowledgeProcessing = parsed.processing
			knowledgeBases = parsed.bases
		} catch {
			if self.manager === manager { reportError(error) }
		}
	}

	public func knowledgeRecord(_ id: String? = nil) async -> KnowledgeRecordResult {
		guard let manager, online, link.desktop?.knowledge == true, link.desktop?.knowledgeRecords == true else { return .failed }
		do {
			let payload: JSONValue = id.map { ["id": .string($0)] } ?? .object([:])
			let result = try await manager.request(.knowledgeRecords, payload: payload)
			guard self.manager === manager, online, link.desktop?.knowledgeRecords == true else { return .failed }
			return KnowledgeRecordResult(result, requested: id)
		} catch { return .failed }
	}

	public func listKnowledgeDir(kbId: String, relPath: String = "") async -> [RemoteKnowledgeEntry]? {
		guard link.desktop?.knowledge == true, let manager, online else { return nil }
		do {
			let result = try await manager.request(.knowledgeDir, payload: .object(["kbId": .string(kbId), "relPath": .string(relPath)]))
			guard self.manager === manager, result?["kbId"]?.stringValue == kbId, result?["relPath"]?.stringValue == relPath,
			      let raw = result?["entries"]?.arrayValue else { return nil }
			let entries = RemoteAPI.readKnowledgeDir(result)
			guard Set(entries.map(\.id)).count == raw.count else { return nil }
			return entries
		} catch { return nil }
	}

	func applyKnowledgeBatch(_ batch: KnowledgeBatch, payload: JSONValue) async -> KnowledgeBatchResult {
		guard let manager, online, link.desktop?.knowledgeBatch == true, link.desktop?.knowledge == true else { return .uncertain }
		do {
			let result = try await manager.request(.knowledgeBatch, payload: payload)
			guard self.manager === manager else { return .uncertain }
			return KnowledgeBatchResult(result, batch: batch)
		} catch let error as RemoteRequestError where error.code == .busy {
			return .busy
		} catch { return .uncertain }
	}

	public func scanKnowledge() async -> Bool {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.knowledgeScan)
			await refreshKnowledge()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func createKnowledgeBase(name: String) async -> Bool {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.knowledgeCreate, payload: .object(["name": .string(name)]))
			await refreshKnowledge()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func deleteKnowledge(kbId: String, relPath: String? = nil) async -> Bool {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else { return false }
		do {
			var dict: [String: JSONValue] = ["kbId": .string(kbId)]
			if let relPath, !relPath.isEmpty { dict["relPath"] = .string(relPath) }
			_ = try await manager.request(.knowledgeDelete, payload: .object(dict))
			await refreshKnowledge()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func readKnowledgeFile(kbId: String, relPath: String, wiki: Bool = false) async -> RemoteKnowledgeReadResponse? {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else { return nil }
		do {
			if link.desktop?.chunkedUploads == true {
				var name = (relPath as NSString).lastPathComponent
				let content = try await RemoteFileReader.read(path: relPath, chunkBytes: { RemoteFileReader.chunkBytes(on: link.channel) }) { payload in
					var body = payload.objectValue ?? [:]
					body.removeValue(forKey: "path")
					body["relPath"] = .string(relPath)
					body["kbId"] = .string(kbId)
					body["wiki"] = .bool(wiki)
					let result = try await manager.request(.knowledgeRead, payload: .object(body))
					if let filename = result?["name"]?.stringValue { name = filename }
					return result
				}
				return RemoteKnowledgeReadResponse(name: name, mimeType: content.mimeType, dataBase64: content.data.base64EncodedString(), size: content.data.count, isWiki: wiki)
			}
			let result = try await manager.request(
				.knowledgeRead,
				payload: .object(["kbId": .string(kbId), "relPath": .string(relPath), "wiki": .bool(wiki)])
			)
			return RemoteAPI.readKnowledgeFile(result)
		} catch {
			reportError(error)
			return nil
		}
	}

	// MARK: - Agent Teams

	public func refreshTeams() async {
		guard link.desktop?.teams == true, let manager = try? requireManager(), online else {
			loadingTeams = false
			return
		}
		loadingTeams = true
		defer { if self.manager === manager { loadingTeams = false } }
		do {
			let result = try await manager.request(.teamCatalog)
			guard self.manager === manager else { return }
			let catalog = RemoteAPI.readTeamCatalog(result)
			agentProfiles = catalog.agents
			agentTeams = catalog.teams
			teamSessions = catalog.sessions
		} catch {
			if self.manager === manager { reportError(error) }
		}
	}

	public func updateTeamMembers(_ draft: TeamMembersDraft) async -> WorkspaceSaveResult {
		let management = link.desktop?.teamManagement == true
		guard management || link.desktop?.teamMembers == true, let payload = draft.payload(management: management) else { return .failed }
		if let team = draft.team, !agentTeams.contains(team) { return .conflict }
		return await sendTeamChange(management ? .teamManage : .teamMembersUpdate, payload)
	}

	public func manageTeam(_ change: TeamChange) async -> WorkspaceSaveResult {
		guard link.desktop?.teamManagement == true, let payload = change.payload else { return .failed }
		if let agent = change.profile, !agentProfiles.contains(agent) { return .conflict }
		if case let .deleteTeam(team) = change, !agentTeams.contains(team) { return .conflict }
		return await sendTeamChange(.teamManage, payload)
	}

	private func sendTeamChange(_ method: RemoteRequestMethod, _ payload: JSONValue) async -> WorkspaceSaveResult {
		guard let manager, online, link.desktop?.teams == true else { return .failed }
		do {
			let result = try await manager.request(method, payload: payload)
			guard self.manager === manager else { return .failed }
			if result?["conflict"]?.boolValue == true {
				await refreshTeams()
				return .conflict
			}
			guard result?["saved"]?.boolValue == true else { return .failed }
			await refreshTeams()
			return .saved
		} catch {
			if self.manager === manager { reportError(error) }
			return .failed
		}
	}

	public func getTeamSession(sessionId: String, coordinationSessionPath: String? = nil) async -> RemoteTeamSessionSnapshot? {
		guard link.desktop?.teams == true, let manager = try? requireManager(), online else { return nil }
		do {
			var dict: [String: JSONValue] = ["sessionId": .string(sessionId)]
			if let coordinationSessionPath, !coordinationSessionPath.isEmpty {
				dict["coordinationSessionPath"] = .string(coordinationSessionPath)
			}
			let result = try await manager.request(.teamSessionGet, payload: .object(dict))
			return RemoteAPI.readTeamSessionSnapshot(result)
		} catch {
			reportError(error)
			return nil
		}
	}

	public func createTeamSession(teamId: String) async -> RemoteTeamSessionSnapshot? {
		guard link.desktop?.teams == true, let manager = try? requireManager(), online else { return nil }
		do {
			let result = try await manager.request(.teamSessionCreate, payload: .object(["teamId": .string(teamId)]))
			let snap = RemoteAPI.readTeamSessionSnapshot(result)
			await refreshTeams()
			return snap
		} catch {
			reportError(error)
			return nil
		}
	}

	public func sendTeamMessage(sessionId: String, text: String, targetMemberIds: [String] = [], memberMentions: [RemoteTeamMessageMention] = [], attachments: [PromptAttachment] = []) async -> Bool {
		guard link.desktop?.teams == true, let manager = try? requireManager(), online else { return false }
		do {
			var dict: [String: JSONValue] = ["sessionId": .string(sessionId), "text": .string(text)]
			if !targetMemberIds.isEmpty {
				dict["targetMemberIds"] = .array(targetMemberIds.map(JSONValue.string))
			}
			if !memberMentions.isEmpty {
				dict["memberMentions"] = .array(memberMentions.map { mention in
				.object([
					"participantId": .string(mention.participantId),
					"handle": .string(mention.handle),
					"start": .number(Double(mention.start)),
					"end": .number(Double(mention.end)),
				])
			})
			}
			if !attachments.isEmpty {
				guard link.desktop?.teamAttachments == true else { return false }
				dict["attachments"] = .array(try await uploadAttachments(attachments, to: sessionId, using: manager, method: .teamSessionUpload))
				guard self.manager === manager else { return false }
			}
			let response = try await manager.request(.teamSessionSend, payload: .object(dict))
			return self.manager === manager && response?["accepted"]?.boolValue == true
		} catch {
			reportError(error)
			return false
		}
	}

	public func abortTeamSession(sessionId: String) async {
		guard link.desktop?.teams == true, let manager = try? requireManager(), online else { return }
		_ = try? await manager.request(.teamSessionAbort, payload: .object(["sessionId": .string(sessionId)]))
	}

	// MARK: - Batch Tasks

	public func refreshBatchProjects() async {
		guard link.desktop?.batchTasks == true, let manager = try? requireManager(), online else {
			loadingBatch = false
			return
		}
		loadingBatch = true
		defer { if self.manager === manager { loadingBatch = false } }
		do {
			let result = try await manager.request(.batchList)
			guard self.manager === manager else { return }
			batchProjects = RemoteAPI.readBatchProjects(result)
		} catch {
			if self.manager === manager { reportError(error) }
		}
	}

	public func loadBatchOptions(for project: RemoteBatchProjectSummary?) async -> BatchOptions? {
		guard link.desktop?.batchTasks == true, link.desktop?.batchConfiguration == true, online,
		      let manager = try? requireManager() else { return nil }
		do {
			let result = try await manager.request(.batchOptions, payload: project.map { .object($0.batchRevision) })
			guard self.manager === manager else { return nil }
			return BatchOptions(result)
		} catch {
			if self.manager === manager { reportError(error) }
			return nil
		}
	}

	public func updateBatchProject(_ project: RemoteBatchProjectSummary, request: RemoteBatchCreateRequest) async -> Bool {
		guard link.desktop?.batchTasks == true, link.desktop?.batchConfiguration == true, online,
		      let manager = try? requireManager(), request.isValid(projects: projects, editing: true),
		      batchProjects.contains(where: { $0.id == project.id && $0.updatedAt == project.updatedAt }) else { return false }
		do {
			let result = try await manager.request(.batchUpdate, payload: request.json(editing: project))
			guard self.manager === manager, result?["projectId"]?.stringValue == project.id,
			      let revision = result?["updatedAt"]?.numberValue, revision > project.updatedAt else { return false }
			await refreshBatchProjects()
			return true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func recoverBatch(_ project: RemoteBatchProjectSummary, action: BatchRecovery) async -> Bool {
		guard link.desktop?.batchTasks == true, link.desktop?.batchConfiguration == true, online,
		      let manager = try? requireManager(), let (payload, expected) = action.payload(for: project),
		      batchProjects.contains(where: { $0.id == project.id && $0.updatedAt == project.updatedAt }) else { return false }
		do {
			let result = try await manager.request(.batchRecover, payload: payload)
			guard self.manager === manager else { return false }
			await refreshBatchProjects()
			return action.accepts(result, expected: expected)
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func createBatchProject(_ request: RemoteBatchCreateRequest) async -> BatchCreationResult {
		guard request.configuration == nil || link.desktop?.batchConfiguration == true else { return .failed }
		guard link.desktop?.batchTasks == true, link.desktop?.batchCreate == true, online,
			  let manager = try? requireManager(), request.isValid(projects: projects) else { return .failed }
		do {
			let result = try await manager.request(.batchCreate, payload: request.json())
			guard self.manager === manager else { return .failed }
			if result?["nameTaken"]?.boolValue == true { return .nameTaken }
			guard let id = result?["projectId"]?.stringValue, !id.isEmpty else { return .failed }
			await refreshBatchProjects()
			return .created
		} catch {
			if self.manager === manager { reportError(error) }
			return .failed
		}
	}

	public func runBatchAction(action: String, projectId: String, taskId: String? = nil) async -> Bool {
		guard link.desktop?.batchTasks == true, let manager = try? requireManager(), online else { return false }
		do {
			var dict: [String: JSONValue] = ["action": .string(action), "projectId": .string(projectId)]
			if let taskId, !taskId.isEmpty { dict["taskId"] = .string(taskId) }
			_ = try await manager.request(.batchAction, payload: .object(dict))
			await refreshBatchProjects()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	// MARK: - Workspace Admin (Archives / Spaces / Skill Uninstall)

	public func refreshArchivedSessions() async {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else {
			loadingArchived = false
			return
		}
		loadingArchived = true
		defer { if self.manager === manager { loadingArchived = false } }
		do {
			let result = try await manager.request(.sessionArchivedList)
			guard self.manager === manager else { return }
			archivedSessions = RemoteAPI.readArchivedSessions(result)
		} catch {
			if self.manager === manager { reportError(error) }
		}
	}

	public func archiveSession(_ sessionId: String, archived: Bool) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			let target = resolve(sessionId)
			_ = try await manager.request(.sessionArchive, payload: .object(["archived": .bool(archived)]), sessionId: target)
			guard self.manager === manager else { return false }
			if archived {
				sessions.removeAll { $0.id == target }
				if let key = desktopKey { platform.cache.saveSessions(key, sessions) }
			}
			await refreshSessions()
			return true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func unarchiveSession(path: String) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.sessionArchive, payload: .object(["archived": .bool(false), "path": .string(path)]))
			guard self.manager === manager else { return false }
			await refreshArchivedSessions()
			guard self.manager === manager else { return false }
			await refreshSessions(reloadOlder: true)
			return true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func moveSessionToSpace(_ sessionId: String, spaceId: String?) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			let val: JSONValue = spaceId.flatMap { $0.isEmpty ? nil : .string($0) } ?? .null
			let target = resolve(sessionId)
			_ = try await manager.request(.sessionSpace, payload: .object(["spaceId": val]), sessionId: target)
			guard self.manager === manager else { return false }
			patchSession(target) { $0.spaceId = val.stringValue }
			await refreshSessions()
			return true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func uninstallSkill(name: String) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.skillUninstall, payload: .object(["name": .string(name)]))
			await loadSkills(cwd: nil)
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func toggleSkill(name: String) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.skillToggle, payload: .object(["name": .string(name)]))
			await loadSkills(cwd: nil)
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func installMarketSkill(slug: String) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.skillInstall, payload: .object(["slug": .string(slug)]))
			await loadSkills(cwd: nil)
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func respondToPlanReview(
		sessionId: String,
		requestId: String,
		decision: String,
		feedback: String? = nil
	) async -> Bool {
		guard link.desktop?.activity == true, let manager = try? requireManager(), online else { return false }
		guard !requestId.isEmpty, respondingToPlans.insert(requestId).inserted else { return false }
		defer { if self.manager === manager { respondingToPlans.remove(requestId) } }
		do {
			var dict: [String: JSONValue] = [
				"requestId": .string(requestId),
				"decision": .string(decision),
			]
			if let feedback, !feedback.isEmpty { dict["feedback"] = .string(feedback) }
			let result = try await manager.request(.sessionPlanRespond, payload: .object(dict), sessionId: resolve(sessionId))
			return self.manager === manager && result?["responded"]?.boolValue == true
		} catch {
			if self.manager === manager { reportError(error) }
			return false
		}
	}

	public func runSessionActivityAction(
		sessionId: String,
		action: String,
		taskId: String? = nil,
		permissionMode: String? = nil
	) async -> Bool {
		guard link.desktop?.activity == true, let manager = try? requireManager(), online else { return false }
		do {
			var dict: [String: JSONValue] = ["action": .string(action)]
			if let taskId, !taskId.isEmpty { dict["taskId"] = .string(taskId) }
			if let permissionMode, !permissionMode.isEmpty { dict["permissionMode"] = .string(permissionMode) }
			_ = try await manager.request(.sessionActivityAction, payload: .object(dict), sessionId: resolve(sessionId))
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func retrySession(_ sessionId: String) async -> Bool {
		guard let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.sessionRetry, sessionId: resolve(sessionId))
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func compactSession(_ sessionId: String) async -> Bool {
		guard let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.sessionCompact, sessionId: resolve(sessionId))
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func retryFailedKnowledge() async -> Bool {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.knowledgeRetry)
			await refreshKnowledge()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func renameKnowledge(kbId: String, newName: String, relPath: String? = nil) async -> Bool {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else { return false }
		do {
			var dict: [String: JSONValue] = ["kbId": .string(kbId), "newName": .string(newName)]
			if let relPath, !relPath.isEmpty { dict["relPath"] = .string(relPath) }
			_ = try await manager.request(.knowledgeRename, payload: .object(dict))
			await refreshKnowledge()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func uploadKnowledgeFile(kbId: String, name: String, data: Data) async -> Bool {
		guard link.desktop?.knowledge == true, let manager = try? requireManager(), online else { return false }
		do {
			let response = try await RemoteUpload.send(data: data, fields: ["kbId": .string(kbId), "name": .string(name)],
				chunked: link.desktop?.chunkedUploads == true, channel: { link.channel }) { payload in
				try await manager.request(.knowledgeUpload, payload: payload)
			}
			guard response?["uploaded"]?.boolValue == true else { throw RemoteUploadFailure.invalidTransfer }
			await refreshKnowledge()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func renameTeamSession(sessionId: String, title: String, coordinationSessionPath: String? = nil) async -> Bool {
		guard link.desktop?.teams == true, let manager = try? requireManager(), online else { return false }
		do {
			var dict: [String: JSONValue] = ["sessionId": .string(sessionId), "title": .string(title)]
			if let coordinationSessionPath, !coordinationSessionPath.isEmpty {
				dict["coordinationSessionPath"] = .string(coordinationSessionPath)
			}
			_ = try await manager.request(.teamSessionRename, payload: .object(dict))
			await refreshTeams()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func deleteTeamSession(sessionId: String, coordinationSessionPath: String? = nil) async -> Bool {
		guard link.desktop?.teams == true, let manager = try? requireManager(), online else { return false }
		do {
			var dict: [String: JSONValue] = ["sessionId": .string(sessionId)]
			if let coordinationSessionPath, !coordinationSessionPath.isEmpty {
				dict["coordinationSessionPath"] = .string(coordinationSessionPath)
			}
			_ = try await manager.request(.teamSessionDelete, payload: .object(dict))
			await refreshTeams()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func createSpace(name: String) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.spaceCreate, payload: .object(["name": .string(name)]))
			await refreshProjects()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func renameSpace(id: String, name: String) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.spaceRename, payload: .object(["id": .string(id), "name": .string(name)]))
			await refreshProjects()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func deleteSpace(id: String) async -> Bool {
		guard link.desktop?.workspaceAdmin == true, let manager = try? requireManager(), online else { return false }
		do {
			_ = try await manager.request(.spaceDelete, payload: .object(["id": .string(id)]))
			await refreshProjects()
			await refreshSessions()
			return true
		} catch {
			reportError(error)
			return false
		}
	}

	public func fetchGitStatus(sessionId: String) async -> RemoteGitStatusResponse {
		guard let manager, online, link.desktop?.activity == true || link.desktop?.gitDiff == true else { return .empty }
		do {
			let result = try await manager.request(.projectGitStatus, sessionId: resolve(sessionId))
			guard self.manager === manager, !Task.isCancelled else { return .empty }
			return RemoteAPI.readGitStatus(result)
		} catch {
			return .empty
		}
	}

	private func currentTitle(_ sessionId: String, fallback: String) -> String {
		if let existing = session(sessionId)?.title, !existing.trimmingCharacters(in: .whitespaces).isEmpty { return existing }
		return String(fallback.prefix(60))
	}
}
