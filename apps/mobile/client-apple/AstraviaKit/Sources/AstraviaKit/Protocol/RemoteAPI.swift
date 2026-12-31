import Foundation

/// Payload contracts carried inside requests, responses and events (port of `api.ts`).
/// Readers are tolerant: unknown fields are dropped and malformed entries skipped.
public enum RemoteSessionStatus: String, Codable, Sendable, CaseIterable {
	case idle
	case running
	case thinking
	case waitingInput = "waiting_input"
	case completed
	case error
	case aborted

	public var isActive: Bool { self == .running || self == .thinking || self == .waitingInput }
}

public struct RemoteProjectSummary: Equatable, Codable, Sendable {
	public var cwd: String
	public var name: String
	/// "conversation" for the desktop's project-less chats, otherwise "project".
	public var kind: String
	public var sessionCount: Double

	public init(cwd: String, name: String, kind: String, sessionCount: Double) {
		self.cwd = cwd
		self.name = name
		self.kind = kind
		self.sessionCount = sessionCount
	}

	public var isConversation: Bool { kind == "conversation" }
}

/// Custom workspace icon (`kind` is `"solar"` or `"emoji"`).
public struct RemoteSpaceIcon: Equatable, Codable, Sendable {
	public var kind: String
	public var value: String

	public init(kind: String, value: String) {
		self.kind = kind
		self.value = value
	}
}

/// One custom workspace returned in `project.list`'s `spaces` array.
public struct RemoteSpace: Equatable, Codable, Sendable, Identifiable {
	public var id: String
	public var name: String
	public var icon: RemoteSpaceIcon?

	public init(id: String, name: String, icon: RemoteSpaceIcon? = nil) {
		self.id = id
		self.name = name
		self.icon = icon
	}
}

public struct RemoteSessionWorktree: Equatable, Codable, Sendable {
	public let branch: String?
	public let removed: Bool
}

public struct RemoteSessionSummary: Equatable, Codable, Sendable, Identifiable {
	public var id: String
	public var projectCwd: String
	public var projectName: String
	public var title: String
	public var preview: String?
	public var updatedAt: Double
	public var status: RemoteSessionStatus
	/// True when the desktop currently holds a live runtime instance for it.
	public var live: Bool
	public var pendingPlanReview: Bool?
	/// Set while pinned, shared with the desktop sidebar; newer pins sort first.
	public var pinnedAt: Double?
	/// Custom workspace id if the session belongs to a non-main space.
	public var spaceId: String?

	public var worktree: RemoteSessionWorktree?
	public var canBindAutomation: Bool?

	public var pinned: Bool { pinnedAt != nil }

	public init(id: String, projectCwd: String, projectName: String, title: String, preview: String? = nil, updatedAt: Double, status: RemoteSessionStatus, live: Bool, pinnedAt: Double? = nil, spaceId: String? = nil, pendingPlanReview: Bool? = nil, worktree: RemoteSessionWorktree? = nil, canBindAutomation: Bool? = nil) {
		self.id = id
		self.projectCwd = projectCwd
		self.projectName = projectName
		self.title = title
		self.preview = preview
		self.updatedAt = updatedAt
		self.status = status
		self.live = live
		self.pendingPlanReview = pendingPlanReview
		self.pinnedAt = pinnedAt
		self.spaceId = spaceId
		self.worktree = worktree
		self.canBindAutomation = canBindAutomation
	}
}

public struct RemoteQuestionOption: Equatable, Codable, Sendable {
	public var label: String
	public var description: String
}

public struct RemoteQuestionItem: Equatable, Codable, Sendable {
	public var question: String
	public var header: String
	public var options: [RemoteQuestionOption]
	public var multiSelect: Bool
}

public struct RemoteQuestionRequest: Equatable, Codable, Sendable {
	public var requestId: String
	public var questions: [RemoteQuestionItem]
}

public struct RemoteQuestionAnswer: Equatable, Sendable {
	public var question: String
	public var answers: [String]

	public init(question: String, answers: [String]) {
		self.question = question
		self.answers = answers
	}

	var json: JSONValue { ["question": .string(question), "answers": .array(answers.map(JSONValue.string))] }
}

public struct RemoteSessionError: Equatable, Codable, Sendable {
	public var code: String
	public var message: String
}

public struct RemoteSessionState: Equatable, Codable, Sendable {
	public var status: RemoteSessionStatus
	public var detail: String?
	/// Display name of the session's model.
	public var model: String?
	/// `provider/modelId`, as `session.configure` takes it.
	public var modelKey: String?
	public var thinkingLevel: String?
	public var contextPercent: Double?
	public var error: RemoteSessionError?
	/// Present while the desktop waits for an answer that the phone may give.
	public var pendingQuestion: RemoteQuestionRequest?
	public var pendingPlanReview: Bool?
	public var queue: RemoteSessionQueue?

	public init(status: RemoteSessionStatus, detail: String? = nil, model: String? = nil, modelKey: String? = nil, thinkingLevel: String? = nil, contextPercent: Double? = nil, error: RemoteSessionError? = nil, pendingQuestion: RemoteQuestionRequest? = nil, pendingPlanReview: Bool? = nil, queue: RemoteSessionQueue? = nil) {
		self.status = status
		self.detail = detail
		self.model = model
		self.modelKey = modelKey
		self.thinkingLevel = thinkingLevel
		self.contextPercent = contextPercent
		self.error = error
		self.pendingQuestion = pendingQuestion
		self.pendingPlanReview = pendingPlanReview
		self.queue = queue
	}
}

/// A skill or scene the prompt may reference, as the desktop composer's picker lists it.
public struct RemoteSkillOption: Equatable, Codable, Sendable, Identifiable {
	public enum Kind: String, Codable, Sendable {
		case skill, scene
	}

	/// What the `@skill:` / `@scene:` token carries.
	public var name: String
	/// The desktop's display name, when it differs from `name`.
	public var alias: String?
	public var description: String
	public var kind: Kind
	/// Where it was installed: `builtin`, `plugin`, `user`, `project`…
	public var source: String
	/// False when installed but currently disabled on the desktop.
	public var enabled: Bool

	public var id: String { reference.id }
	public var displayName: String { alias ?? name }
	public var reference: SkillReference { SkillReference(kind: kind, name: name) }

	public init(name: String, alias: String? = nil, description: String, kind: Kind, source: String, enabled: Bool = true) {
		self.name = name
		self.alias = alias
		self.description = description
		self.kind = kind
		self.source = source
		self.enabled = enabled
	}
}

/// A model the session can switch to, with the thinking levels it accepts.
public struct RemoteModelOption: Equatable, Codable, Sendable, Identifiable {
	/// `provider/modelId`.
	public var key: String
	public var name: String
	public var provider: String
	/// Empty when the model has no thinking control; otherwise starts with "off" or "none".
	public var thinkingLevels: [String]
	public var defaultThinkingLevel: String?
	public var supportsImage: Bool

	public var id: String { key }

	public init(key: String, name: String, provider: String, thinkingLevels: [String], defaultThinkingLevel: String? = nil, supportsImage: Bool) {
		self.key = key
		self.name = name
		self.provider = provider
		self.thinkingLevels = thinkingLevels
		self.defaultThinkingLevel = defaultThinkingLevel
		self.supportsImage = supportsImage
	}
}

public enum RemoteToolPhase: String, Sendable {
	case generating, started, updated, phase, completed, failed
}

/// A rich image, video, or Office/PDF output extracted from a desktop tool call result.
public nonisolated struct RemoteToolMedia: Equatable, Codable, Sendable, Identifiable {
	public enum Kind: String, Codable, Sendable {
		case image, video, file
	}

	public var kind: Kind
	public var path: String
	public var name: String
	public var mimeType: String
	public var title: String?
	public var width: Double?
	public var height: Double?
	public var durationSeconds: Double?

	public var id: String { path }

	public init(kind: Kind, path: String, name: String, mimeType: String = "application/octet-stream", title: String? = nil, width: Double? = nil, height: Double? = nil, durationSeconds: Double? = nil) {
		self.kind = kind
		self.path = path
		self.name = name
		self.mimeType = mimeType
		self.title = title
		self.width = width
		self.height = height
		self.durationSeconds = durationSeconds
	}
}

public struct RemoteToolEvent: Equatable, Sendable {
	public var toolCallId: String
	public var toolName: String
	public var phase: RemoteToolPhase
	public var args: String?
	public var result: String?
	public var label: String?
	public var durationMs: Double?
	public var media: [RemoteToolMedia]

	public init(toolCallId: String, toolName: String, phase: RemoteToolPhase, args: String? = nil, result: String? = nil, label: String? = nil, durationMs: Double? = nil, media: [RemoteToolMedia] = []) {
		self.toolCallId = toolCallId
		self.toolName = toolName
		self.phase = phase
		self.args = args
		self.result = result
		self.label = label
		self.durationMs = durationMs
		self.media = media
	}
}

public enum RemoteMessageEvent: Equatable, Sendable {
	case user(text: String, at: Double, materials: [VersionMaterial]? = nil)
	case assistantDelta(String)
	case thinkingDelta(String)
	case turnEnd(at: Double)
}

public struct RemoteToolCallSummary: Equatable, Sendable {
	public var toolCallId: String
	public var toolName: String
	public var args: String?
	public var result: String?
	public var isError: Bool
	public var durationMs: Double?
	public var media: [RemoteToolMedia]

	public init(toolCallId: String, toolName: String, args: String? = nil, result: String? = nil, isError: Bool = false, durationMs: Double? = nil, media: [RemoteToolMedia] = []) {
		self.toolCallId = toolCallId
		self.toolName = toolName
		self.args = args
		self.result = result
		self.isError = isError
		self.durationMs = durationMs
		self.media = media
	}
}

public enum RemoteTranscriptEntry: Equatable, Sendable {
	case user(id: String, text: String, at: Double?, materials: [VersionMaterial]? = nil)
	case assistant(id: String, text: String, thinking: String?, toolCalls: [RemoteToolCallSummary], at: Double?, error: String?)
	case marker(id: String, text: String, at: Double?)
}

public struct RemoteDeviceStatus: Equatable, Sendable {
	public var deviceName: String
	public var osLabel: String?
	public var lanEndpoints: [String]
	public var relayEnabled: Bool
	public var runningSessionCount: Double
	/// Whether the desktop answers `file.*` requests. Older desktops leave it
	/// out and drop the link on those methods, so nothing may send them unless it is set.
	public var fileRead: Bool = false
	public var toolResult: Bool = false
	/// Missing on older desktops, false when this phone has not been granted permission.
	public var fileWrite: Bool? = nil
	public var projectManagement: Bool? = nil
	public var fileReferences: Bool? = nil
	public var goalMode: Bool? = nil
	public var knowledgeBatch: Bool? = nil
	public var queueAttachments: Bool? = nil
	public var automationAbort: Bool? = nil
	public var knowledgeRecords: Bool? = nil
	public var messageDeletion: Bool? = nil
	public var sessionTimeline: Bool? = nil
	public var sessionExport: Bool? = nil
	public var sessionExportHtml: Bool? = nil
	public var desktopIntegrations: Bool? = nil
	public var sessionTerminal: Bool? = nil
	public var sessionDiagnostics: Bool? = nil
	public var desktopSsh: Bool? = nil
	public var knowledgeSettings: Bool? = nil
	public var automationNotifications: Bool? = nil
	public var automationBinding: Bool? = nil
	public var sessionAgents: Bool? = nil
	public var automationModels: Bool? = nil
	public var automationCalendar: Bool? = nil
	public var automationAgents: Bool? = nil
	public var automationDedicated: Bool? = nil
	public var automationLatest: Bool? = nil
	public var automationRetarget: Bool? = nil
	public var automationEvents: Bool? = nil
	public var automationProjectHistory: Bool? = nil
	public var automationCron: Bool? = nil
	public var taskOutput: Bool? = nil
	public var fileManagement: Bool? = nil
	public var messageVersions: Bool? = nil
	public var queueEditing: Bool? = nil
	public var teamMembers: Bool? = nil
	public var teamManagement: Bool? = nil
	public var teamAttachments: Bool? = nil
	public var batchCreate: Bool? = nil
	public var batchConfiguration: Bool? = nil
	public var automationManagement: Bool? = nil
	public var approvals: Bool? = nil
	public var approvalRevision: Double? = nil
	public var pushRoute: String? = nil
	public var pushEnabled: Bool? = nil
	public var gitDiff: Bool = false
	/// Whether this phone may view and operate the desktop's screen; nil from desktops
	/// that let every phone view.
	public var desktopControl: Bool? = nil
	/// Whether the desktop answers `screen.subscribe` and captures only while a phone
	/// subscribes. The phone opens no P2P link to a desktop without it: that
	/// desktop would stream its screen for as long as the link is up.
	public var screen: Bool = false
	/// The relay currently announced by the desktop; absent on older versions.
	public var relayBaseUrl: String? = nil
	/// Whether the desktop answers `plugin.views`, `plugin.asset`, `tool.call` and `plugin.call`.
	/// Older desktops drop the link on those methods, so nothing sends them unless it is set.
	public var pluginViews: Bool = false
	/// Whether the desktop answers `automation.*` scheduled task requests.
	public var automations: Bool = false
	/// Whether the desktop answers `memory.read` and `memory.write` requests.
	public var memory: Bool = false
	/// Whether the desktop answers `resource.list` requests.
	public var resources: Bool = false
	/// Whether the desktop answers `session.activity`.
	public var activity: Bool = false
	/// Whether the desktop answers `knowledge.*`.
	public var knowledge: Bool = false
	/// Whether the desktop answers `team.*`.
	public var teams: Bool = false
	/// Whether the desktop answers `batch.*`.
	public var batchTasks: Bool = false
	/// Whether the desktop answers `session.archive`, `session.archived.list`, `session.space`, `skill.uninstall`.
	public var workspaceAdmin: Bool = false
	public var chunkedUploads: Bool = false
	public var sessionSearch: Bool = false
	public var sessionTags: Bool = false
	public var advancedSearch: Bool = false
	public var sessionQueue: Bool = false
}

public struct RemoteResourceItem: Equatable, Codable, Sendable, Identifiable {
	public var id: String
	public var sessionId: String
	public var sessionTitle: String
	public var projectCwd: String
	public var projectName: String
	public var path: String
	public var displayPath: String
	public var name: String
	public var mimeType: String
	public var category: String
	public var origin: String
	public var size: Double
	public var modifiedAt: Double

	public init(
		id: String,
		sessionId: String,
		sessionTitle: String = "",
		projectCwd: String = "",
		projectName: String = "",
		path: String,
		displayPath: String = "",
		name: String,
		mimeType: String = "application/octet-stream",
		category: String = "other",
		origin: String = "tool_file",
		size: Double = 0,
		modifiedAt: Double = 0
	) {
		self.id = id
		self.sessionId = sessionId
		self.sessionTitle = sessionTitle
		self.projectCwd = projectCwd
		self.projectName = projectName
		self.path = path
		self.displayPath = displayPath.isEmpty ? path : displayPath
		self.name = name
		self.mimeType = mimeType
		self.category = category
		self.origin = origin
		self.size = size
		self.modifiedAt = modifiedAt
	}
}

public struct RemoteAutomationTask: Equatable, Codable, Sendable, Identifiable {
	public var id: String
	public var name: String
	public var prompt: String
	public var enabled: Bool
	public var scheduleKind: String
	public var scheduleSummary: String
	public var projectCwd: String
	public var projectName: String
	public var running: Bool
	public var runId: String?
	public var lastRunAt: Double?
	public var lastStatus: String?
	public var nextRunAt: Double?
	public var suspendedReason: String?
	public var updatedAt: Double?
	public var targetMode: String?
	public var agentProfileId: String?
	public var agentName: String?
	public var boundSessionId: String?
	public var model: RemoteAutomationModel?
	public var timing: RemoteAutomationTiming?
	public var policy: RemoteAutomationPolicy?
	public var createdAt: Double?
	public var awaitingSession: Bool { targetMode == "same-session" && boundSessionId == nil }

	public init(
		id: String,
		name: String,
		prompt: String = "",
		enabled: Bool = false,
		scheduleKind: String = "custom",
		scheduleSummary: String = "",
		projectCwd: String = "",
		projectName: String = "",
		running: Bool = false,
		runId: String? = nil,
		lastRunAt: Double? = nil,
		lastStatus: String? = nil,
		nextRunAt: Double? = nil,
		suspendedReason: String? = nil,
		updatedAt: Double? = nil,
		targetMode: String? = nil,
		agentProfileId: String? = nil,
		agentName: String? = nil,
		boundSessionId: String? = nil,
		model: RemoteAutomationModel? = nil,
		timing: RemoteAutomationTiming? = nil,
		policy: RemoteAutomationPolicy? = nil,
		createdAt: Double? = nil
	) {
		self.id = id
		self.name = name
		self.prompt = prompt
		self.enabled = enabled
		self.scheduleKind = scheduleKind
		self.scheduleSummary = scheduleSummary
		self.projectCwd = projectCwd
		self.projectName = projectName
		self.running = running
		self.runId = running ? runId : nil
		self.lastRunAt = lastRunAt
		self.lastStatus = lastStatus
		self.nextRunAt = nextRunAt
		self.suspendedReason = suspendedReason
		self.updatedAt = updatedAt
		self.targetMode = targetMode
		self.agentProfileId = agentProfileId
		self.agentName = agentProfileId == nil ? nil : agentName
		self.boundSessionId = targetMode == "same-session" ? boundSessionId : nil
		self.model = model
		self.timing = timing
		self.policy = policy
		self.createdAt = createdAt
	}
}

public struct RemoteAutomationCreateRequest: Equatable, Sendable {
	public var retarget: Bool
	public var dedicated: Bool
	public var agentProfileId: String?
	public var name: String
	public var prompt: String
	public var scheduleKind: String
	public var hour: Int
	public var minute: Int
	public var weekdays: [Int]
	public var monthDays: [Int]
	public var lastDay: Bool
	public var everyMinutes: Int
	public var at: Double?
	public var cron: String
	public var projectCwd: String?
	public var enabled: Bool
	public var boundSessionId: String?
	public var model: RemoteAutomationModel?

	public init(
		name: String,
		prompt: String,
		scheduleKind: String = "daily",
		cron: String = "",
		hour: Int = 9,
		minute: Int = 0,
		weekdays: [Int] = [1],
		monthDays: [Int] = [],
		lastDay: Bool = false,
		everyMinutes: Int = 60,
		at: Double? = nil,
		projectCwd: String? = nil,
		enabled: Bool = true,
		boundSessionId: String? = nil,
		model: RemoteAutomationModel? = nil,
		agentProfileId: String? = nil,
		dedicated: Bool = false,
		retarget: Bool = false
	) {
		self.retarget = retarget
		self.dedicated = dedicated
		self.name = name
		self.prompt = prompt
		self.scheduleKind = scheduleKind
		self.hour = hour
		self.cron = cron
		self.minute = minute
		self.weekdays = weekdays
		self.monthDays = monthDays
		self.lastDay = lastDay
		self.everyMinutes = everyMinutes
		self.at = at
		self.projectCwd = projectCwd
		self.enabled = enabled
		self.boundSessionId = boundSessionId
		self.agentProfileId = agentProfileId
		self.model = model
	}

	public func isValid(projects: [RemoteProjectSummary], editing: RemoteAutomationTask? = nil, now: Double = WallClock.nowMs()) -> Bool {
		guard !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, name.utf16.count <= 200,
		      !prompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return false }
		if let projectCwd, !projects.contains(where: { $0.cwd == projectCwd }) { return false }
		if let agentProfileId, agentProfileId.isEmpty || agentProfileId.trimmingCharacters(in: .whitespacesAndNewlines) != agentProfileId || boundSessionId != nil { return false }
		if retarget, editing == nil || projectCwd == nil { return false }
		if !retarget, let editing, editing.boundSessionId != nil, editing.agentProfileId != agentProfileId { return false }
		if model?.isValid == false { return false }
		if dedicated, (editing != nil && !retarget) || boundSessionId != nil { return false }
		if let boundSessionId, (editing != nil && !retarget) || projectCwd == nil || boundSessionId.isEmpty { return false }
		if let editing, editing.timing == nil { return editing.scheduleKind == scheduleKind }
		guard let timing else { return false }
		return timing.at.map { $0 > now || timing == editing?.timing } ?? true
	}

	public var timing: RemoteAutomationTiming? { RemoteAutomationTiming(.object(timingFields)) }

	public func needsCalendarSupport(editing: RemoteAutomationTask? = nil) -> Bool {
		guard scheduleKind == "hourly" || scheduleKind == "monthly" || scheduleKind == "custom" else { return false }
		guard let editing else { return true }
		return editing.timing != nil && editing.timing != timing
	}

	public func canSendTiming(to desktop: RemoteDeviceStatus?, editing: RemoteAutomationTask? = nil) -> Bool {
		!needsCalendarSupport(editing: editing) ||
			(desktop?.automationCalendar == true && (scheduleKind != "custom" || desktop?.automationCron == true))
	}

	func matchesTiming(_ saved: RemoteAutomationTask, editing: RemoteAutomationTask? = nil) -> Bool {
		guard needsCalendarSupport(editing: editing) || editing?.timing?.cron != nil else { return true }
		return saved.scheduleKind == scheduleKind && saved.timing == timing
	}

	var timingFields: [String: JSONValue] {
		var fields: [String: JSONValue] = ["scheduleKind": .string(scheduleKind)]
		switch scheduleKind {
		case "custom":
			fields["cron"] = .string(cron)
		case "once":
			if let at { fields["at"] = .number(at) }
		case "interval":
			fields["everyMinutes"] = .number(Double(everyMinutes))
		case "hourly":
			fields["minute"] = .number(Double(minute))
		case "daily", "weekly", "monthly":
			fields["hour"] = .number(Double(hour))
			fields["minute"] = .number(Double(minute))
			if scheduleKind == "weekly" {
				fields["weekdays"] = .array(weekdays.map { .number(Double($0)) })
			} else if scheduleKind == "monthly" {
				fields["monthDays"] = .array(monthDays.map { .number(Double($0)) })
				fields["lastDay"] = .bool(lastDay)
			}
		default: break
		}
		return fields
	}

	public var json: JSONValue {
		var dict = timingFields
		dict["name"] = .string(name)
		dict["prompt"] = .string(prompt)
		dict["enabled"] = .bool(enabled)
		if let agentProfileId { dict["agentProfileId"] = .string(agentProfileId) }
		if let model { dict["model"] = model.json }
		if let projectCwd, !projectCwd.isEmpty {
			dict["projectCwd"] = .string(projectCwd)
		}
		return .object(dict)
	}
}

public struct RemoteMemoryFile: Equatable, Codable, Sendable {
	public var content: String
	public var exists: Bool
	public var label: String?

	public init(content: String = "", exists: Bool = false, label: String? = nil) {
		self.content = content
		self.exists = exists
		self.label = label
	}
}

public struct RemoteMemorySnapshot: Equatable, Codable, Sendable {
	public var user: RemoteMemoryFile
	public var project: RemoteMemoryFile?

	public init(user: RemoteMemoryFile, project: RemoteMemoryFile? = nil) {
		self.user = user
		self.project = project
	}
}

/// Why frames or taps might not reach the phone.
public enum RemoteScreenState: String, Equatable, Sendable {
	case stopped
	case streaming
	/// macOS withholds Screen Recording: say so instead of showing black.
	case permissionDenied = "permission_denied"
	case unavailable
}

public enum RemoteInputState: String, Equatable, Sendable {
	case ready
	/// macOS withholds Accessibility: the picture shows, taps and keys do nothing.
	case permissionDenied = "permission_denied"
	case unsupported
}

/// The pointer as the desktop shows it now (arrow, I-beam, hand…), in the desktop's points.
public struct RemoteScreenCursor: Equatable, Sendable {
	/// PNG.
	public var image: Data
	public var width: Double
	public var height: Double
	/// The point of the image that is the pointer's position, from its top-left.
	public var hotspotX: Double
	public var hotspotY: Double
	/// The desktop display's width in points, to scale the pointer with the picture.
	public var screenWidth: Double

	public init(image: Data, width: Double, height: Double, hotspotX: Double, hotspotY: Double, screenWidth: Double) {
		self.image = image
		self.width = width
		self.height = height
		self.hotspotX = hotspotX
		self.hotspotY = hotspotY
		self.screenWidth = screenWidth
	}
}

public extension RemoteScreenCursor {
	/// The pointer's height on the phone stays between these, however small the picture is
	/// shown or however far it is zoomed: readable, never in the way.
	static let minShownHeight = 18.0
	static let maxShownHeight = 30.0

	/// How much to scale the desktop's pointer when its screen is shown `shownWidth` points wide.
	func scale(shownWidth: Double) -> Double {
		let natural = height * shownWidth / screenWidth
		return min(max(natural, Self.minShownHeight), Self.maxShownHeight) / height
	}
}

/// The answer to `screen.subscribe`, and the payload of `screen.status`.
public struct RemoteScreenStatus: Equatable, Sendable {
	public var screen: RemoteScreenState
	public var input: RemoteInputState

	public init(screen: RemoteScreenState, input: RemoteInputState) {
		self.screen = screen
		self.input = input
	}
}

/// Sealed follow-up to a manual pairing approval; carries the long-lived credential.
public struct RemoteDevicePaired: Equatable, Sendable {
	public var pairingId: String
	public var mobileSecret: String
	public var desktopName: String
	public var lanEndpoints: [String]
	public var relayBaseUrl: String?
}

public enum RemoteAPI {
	public static func readSessionStatus(_ value: JSONValue?) -> RemoteSessionStatus {
		value?.stringValue.flatMap(RemoteSessionStatus.init(rawValue:)) ?? .idle
	}

	public static func readSessionSummary(_ value: JSONValue?) -> RemoteSessionSummary? {
		guard let value, value.isObject,
		      let id = nonEmpty(value["id"]?.stringValue),
		      let projectCwd = nonEmpty(value["projectCwd"]?.stringValue)
		else { return nil }
		return RemoteSessionSummary(
			id: id,
			projectCwd: projectCwd,
			projectName: value["projectName"]?.stringValue ?? projectCwd,
			title: value["title"]?.stringValue ?? "",
			preview: value["preview"]?.stringValue,
			updatedAt: value["updatedAt"]?.numberValue ?? 0,
			status: readSessionStatus(value["status"]),
			live: value["live"]?.boolValue == true,
			pinnedAt: value["pinnedAt"]?.numberValue,
			spaceId: nonEmpty(value["spaceId"]?.stringValue),
			pendingPlanReview: value["pendingPlanReview"]?.boolValue,
			worktree: value["worktree"]?.objectValue.map { tree in
				RemoteSessionWorktree(branch: nonEmpty(tree["branch"]?.stringValue), removed: tree["removed"]?.boolValue == true)
			},
			canBindAutomation: value["canBindAutomation"]?.boolValue
		)
	}

	public static func readSessionSummaries(_ value: JSONValue?) -> [RemoteSessionSummary] {
		(value?["sessions"]?.arrayValue ?? []).compactMap(readSessionSummary)
	}

	public static func readQuestionRequest(_ value: JSONValue?) -> RemoteQuestionRequest? {
		guard let value, value.isObject, let requestId = nonEmpty(value["requestId"]?.stringValue),
		      let list = value["questions"]?.arrayValue
		else { return nil }
		let questions = list.filter(\.isObject).compactMap { item -> RemoteQuestionItem? in
			guard let question = nonEmpty(item["question"]?.stringValue) else { return nil }
			let options = (item["options"]?.arrayValue ?? []).filter(\.isObject).compactMap { option -> RemoteQuestionOption? in
				guard let label = nonEmpty(option["label"]?.stringValue) else { return nil }
				return RemoteQuestionOption(label: label, description: option["description"]?.stringValue ?? "")
			}
			return RemoteQuestionItem(
				question: question,
				header: item["header"]?.stringValue ?? "",
				options: options,
				multiSelect: item["multiSelect"]?.boolValue == true
			)
		}
		return RemoteQuestionRequest(requestId: requestId, questions: questions)
	}

	public static func readSessionState(_ value: JSONValue?) -> RemoteSessionState {
		guard let value, value.isObject else { return RemoteSessionState(status: .idle) }
		let error = value["error"].flatMap { error -> RemoteSessionError? in
			guard error.isObject else { return nil }
			return RemoteSessionError(
				code: error["code"]?.stringValue ?? "internal_error",
				message: error["message"]?.stringValue ?? ""
			)
		}
		return RemoteSessionState(
			status: readSessionStatus(value["status"]),
			detail: value["detail"]?.stringValue,
			model: value["model"]?.stringValue,
			modelKey: value["modelKey"]?.stringValue,
			thinkingLevel: value["thinkingLevel"]?.stringValue,
			contextPercent: value["contextPercent"]?.numberValue,
			error: error,
			pendingQuestion: readQuestionRequest(value["pendingQuestion"]),
			pendingPlanReview: value["pendingPlanReview"]?.boolValue,
			queue: readSessionQueue(value["queue"])
		)
	}

	public static func readToolMedia(_ value: JSONValue?) -> [RemoteToolMedia] {
		(value?.arrayValue ?? []).filter(\.isObject).compactMap { item -> RemoteToolMedia? in
			guard let path = nonEmpty(item["path"]?.stringValue),
			      let name = nonEmpty(item["name"]?.stringValue)
			else { return nil }
			let kind = item["kind"]?.stringValue.flatMap(RemoteToolMedia.Kind.init(rawValue:)) ?? .file
			return RemoteToolMedia(
				kind: kind,
				path: path,
				name: name,
				mimeType: nonEmpty(item["mimeType"]?.stringValue) ?? "application/octet-stream",
				title: nonEmpty(item["title"]?.stringValue),
				width: item["width"]?.numberValue,
				height: item["height"]?.numberValue,
				durationSeconds: item["durationSeconds"]?.numberValue
			)
		}
	}

	public static func readToolEvent(_ value: JSONValue?) -> RemoteToolEvent? {
		guard let value, value.isObject,
		      let toolCallId = nonEmpty(value["toolCallId"]?.stringValue),
		      let toolName = nonEmpty(value["toolName"]?.stringValue),
		      let phase = value["phase"]?.stringValue.flatMap(RemoteToolPhase.init(rawValue:))
		else { return nil }
		return RemoteToolEvent(
			toolCallId: toolCallId,
			toolName: toolName,
			phase: phase,
			args: value["args"]?.stringValue,
			result: value["result"]?.stringValue,
			label: value["label"]?.stringValue,
			durationMs: value["durationMs"]?.numberValue,
			media: readToolMedia(value["media"])
		)
	}

	private static func readUserMessage(_ value: JSONValue, defaultText: String? = nil) -> (text: String, materials: [VersionMaterial]?)? {
		guard let text = value["text"]?.stringValue ?? defaultText else { return nil }
		guard let field = value["materials"] else { return (text, nil) }
		guard let materials = VersionMaterial.readList(field) else { return nil }
		return (text, materials)
	}

	public static func readMessageEvent(_ value: JSONValue?, now: () -> Double = WallClock.nowMs) -> RemoteMessageEvent? {
		guard let value, value.isObject else { return nil }
		switch value["kind"]?.stringValue {
		case "user":
			guard let message = readUserMessage(value) else { return nil }
			return .user(text: message.text, at: value["at"]?.numberValue ?? now(), materials: message.materials)
		case "assistant_delta":
			return value["text"]?.stringValue.map(RemoteMessageEvent.assistantDelta)
		case "thinking_delta":
			return value["text"]?.stringValue.map(RemoteMessageEvent.thinkingDelta)
		case "turn_end":
			return .turnEnd(at: value["at"]?.numberValue ?? now())
		default:
			return nil
		}
	}

	public static func readTranscriptEntries(_ value: JSONValue?) -> [RemoteTranscriptEntry] {
		(value?["entries"]?.arrayValue ?? []).compactMap { entry -> RemoteTranscriptEntry? in
			guard entry.isObject, let id = nonEmpty(entry["id"]?.stringValue) else { return nil }
			switch entry["kind"]?.stringValue {
			case "user":
				guard let message = readUserMessage(entry, defaultText: "") else { return nil }
				return .user(id: id, text: message.text, at: entry["at"]?.numberValue, materials: message.materials)
			case "assistant":
				let calls = (entry["toolCalls"]?.arrayValue ?? []).filter(\.isObject).compactMap { call -> RemoteToolCallSummary? in
					guard let toolCallId = nonEmpty(call["toolCallId"]?.stringValue),
					      let toolName = nonEmpty(call["toolName"]?.stringValue)
					else { return nil }
					return RemoteToolCallSummary(
						toolCallId: toolCallId,
						toolName: toolName,
						args: call["args"]?.stringValue,
						result: call["result"]?.stringValue,
						isError: call["isError"]?.boolValue == true,
						durationMs: call["durationMs"]?.numberValue,
						media: readToolMedia(call["media"])
					)
				}
				return .assistant(
					id: id,
					text: entry["text"]?.stringValue ?? "",
					thinking: entry["thinking"]?.stringValue,
					toolCalls: calls,
					at: entry["at"]?.numberValue,
					error: entry["error"]?.stringValue
				)
			case "marker":
				return .marker(id: id, text: entry["text"]?.stringValue ?? "", at: entry["at"]?.numberValue)
			default:
				return nil
			}
		}
	}

	public static func readDeviceStatus(_ value: JSONValue?) -> RemoteDeviceStatus? {
		guard let value, value.isObject, let deviceName = nonEmpty(value["deviceName"]?.stringValue) else { return nil }
		return RemoteDeviceStatus(
			deviceName: deviceName,
			osLabel: value["osLabel"]?.stringValue,
			lanEndpoints: (value["lanEndpoints"]?.arrayValue ?? []).compactMap(\.stringValue),
			relayEnabled: value["relayEnabled"]?.boolValue == true,
			runningSessionCount: value["runningSessionCount"]?.numberValue ?? 0,
			fileRead: value["fileRead"]?.boolValue == true,
			toolResult: value["toolResult"]?.boolValue == true,
			fileWrite: value["fileWrite"]?.boolValue,
			projectManagement: value["projectManagement"]?.boolValue,
			fileReferences: value["fileReferences"]?.boolValue,
			goalMode: value["goalMode"]?.boolValue,
			knowledgeBatch: value["knowledgeBatch"]?.boolValue,
			queueAttachments: value["queueAttachments"]?.boolValue,
			automationAbort: value["automationAbort"]?.boolValue,
			knowledgeRecords: value["knowledgeRecords"]?.boolValue,
			messageDeletion: value["messageDeletion"]?.boolValue,
			sessionTimeline: value["sessionTimeline"]?.boolValue,
			sessionExport: value["sessionExport"]?.boolValue,
			sessionExportHtml: value["sessionExportHtml"]?.boolValue,
			desktopIntegrations: value["desktopIntegrations"]?.boolValue,
			sessionTerminal: value["sessionTerminal"]?.boolValue,
			sessionDiagnostics: value["sessionDiagnostics"]?.boolValue,
			desktopSsh: value["desktopSsh"]?.boolValue,
			knowledgeSettings: value["knowledgeSettings"]?.boolValue,
			automationNotifications: value["automationNotifications"]?.boolValue,
			automationBinding: value["automationBinding"]?.boolValue,
			sessionAgents: value["sessionAgents"]?.boolValue,
			automationModels: value["automationModels"]?.boolValue,
			automationCalendar: value["automationCalendar"]?.boolValue,
			automationAgents: value["automationAgents"]?.boolValue,
			automationDedicated: value["automationDedicated"]?.boolValue,
			automationLatest: value["automationLatest"]?.boolValue,
			automationRetarget: value["automationRetarget"]?.boolValue,
			automationEvents: value["automationEvents"]?.boolValue,
			automationProjectHistory: value["automationProjectHistory"]?.boolValue,
			automationCron: value["automationCron"]?.boolValue,
			taskOutput: value["taskOutput"]?.boolValue,
			fileManagement: value["fileManagement"]?.boolValue,
			messageVersions: value["messageVersions"]?.boolValue,
			queueEditing: value["queueEditing"]?.boolValue,
			teamMembers: value["teamMembers"]?.boolValue,
			teamManagement: value["teamManagement"]?.boolValue,
			teamAttachments: value["teamAttachments"]?.boolValue,
			batchCreate: value["batchCreate"]?.boolValue,
			batchConfiguration: value["batchConfiguration"]?.boolValue,
			automationManagement: value["automationManagement"]?.boolValue,
			approvals: value["approvals"]?.boolValue,
			approvalRevision: value["approvalRevision"]?.numberValue,
			pushRoute: value["pushRoute"]?.stringValue.flatMap(RemotePush.validRoute),
			pushEnabled: value["pushEnabled"]?.boolValue,
			gitDiff: value["gitDiff"]?.boolValue == true,
			desktopControl: value["desktopControl"]?.boolValue,
			screen: value["screen"]?.boolValue == true,
			relayBaseUrl: PairingURI.normalizeRelayBaseUrl(value["relayBaseUrl"]?.stringValue),
			pluginViews: value["pluginViews"]?.boolValue == true,
			automations: value["automations"]?.boolValue == true,
			memory: value["memory"]?.boolValue == true,
			resources: value["resources"]?.boolValue == true,
			activity: value["activity"]?.boolValue == true,
			knowledge: value["knowledge"]?.boolValue == true,
			teams: value["teams"]?.boolValue == true,
			batchTasks: value["batchTasks"]?.boolValue == true,
			workspaceAdmin: value["workspaceAdmin"]?.boolValue == true,
			chunkedUploads: value["chunkedUploads"]?.boolValue == true,
			sessionSearch: value["sessionSearch"]?.boolValue == true,
			sessionTags: value["sessionTags"]?.boolValue == true,
			advancedSearch: value["advancedSearch"]?.boolValue == true,
			sessionQueue: value["sessionQueue"]?.boolValue == true
		)
	}

	public static func readScreenCursor(_ value: JSONValue?) -> RemoteScreenCursor? {
		guard let value, value.isObject,
		      let encoded = value["image"]?.stringValue, let image = Data(base64Encoded: encoded), !image.isEmpty,
		      let width = value["width"]?.numberValue, width > 0,
		      let height = value["height"]?.numberValue, height > 0,
		      let screenWidth = value["screenWidth"]?.numberValue, screenWidth > 0 else { return nil }
		return RemoteScreenCursor(
			image: image, width: width, height: height,
			hotspotX: min(max(value["hotspotX"]?.numberValue ?? 0, 0), width),
			hotspotY: min(max(value["hotspotY"]?.numberValue ?? 0, 0), height),
			screenWidth: screenWidth
		)
	}

	/// A state from a newer desktop reads as unavailable or unsupported.
	public static func readScreenStatus(_ value: JSONValue?) -> RemoteScreenStatus? {
		guard let value, value.isObject, let screen = value["screen"]?.stringValue, let input = value["input"]?.stringValue else { return nil }
		return RemoteScreenStatus(
			screen: RemoteScreenState(rawValue: screen) ?? .unavailable,
			input: RemoteInputState(rawValue: input) ?? .unsupported
		)
	}

	public static func readDevicePaired(_ value: JSONValue?) -> RemoteDevicePaired? {
		guard let value, value.isObject,
		      let pairingId = nonEmpty(value["pairingId"]?.stringValue),
		      let mobileSecret = nonEmpty(value["mobileSecret"]?.stringValue),
		      let desktopName = nonEmpty(value["desktopName"]?.stringValue)
		else { return nil }
		return RemoteDevicePaired(
			pairingId: pairingId,
			mobileSecret: mobileSecret,
			desktopName: desktopName,
			lanEndpoints: (value["lanEndpoints"]?.arrayValue ?? []).compactMap(\.stringValue),
			relayBaseUrl: value["relayBaseUrl"]?.stringValue
		)
	}

	public static func readProjectSummaries(_ value: JSONValue?) -> [RemoteProjectSummary] {
		(value?["projects"]?.arrayValue ?? []).compactMap { entry -> RemoteProjectSummary? in
			guard entry.isObject, let cwd = nonEmpty(entry["cwd"]?.stringValue) else { return nil }
			return RemoteProjectSummary(
				cwd: cwd,
				name: entry["name"]?.stringValue ?? cwd,
				kind: entry["kind"]?.stringValue == "conversation" ? "conversation" : "project",
				sessionCount: entry["sessionCount"]?.numberValue ?? 0
			)
		}
	}

	/// Custom workspaces in `project.list`'s `spaces` array; empty for older desktops.
	public static func readSpaces(_ value: JSONValue?) -> [RemoteSpace] {
		(value?["spaces"]?.arrayValue ?? []).compactMap { entry -> RemoteSpace? in
			guard entry.isObject,
			      let id = nonEmpty(entry["id"]?.stringValue),
			      let name = nonEmpty(entry["name"]?.stringValue)
			else { return nil }
			let icon: RemoteSpaceIcon? = entry["icon"].flatMap { raw in
				guard raw.isObject,
				      let kind = nonEmpty(raw["kind"]?.stringValue),
				      kind == "solar" || kind == "emoji",
				      let iconVal = nonEmpty(raw["value"]?.stringValue)
				else { return nil }
				return RemoteSpaceIcon(kind: kind, value: iconVal)
			}
			return RemoteSpace(id: id, name: name, icon: icon)
		}
	}

	/// Raw bytes per sealed upload frame, also the whole-file limit on older desktops.
	public static let maxUploadBytes = 700 * 1024

	public static func readModelOptions(_ value: JSONValue?) -> [RemoteModelOption] {
		(value?["models"]?.arrayValue ?? []).compactMap { entry -> RemoteModelOption? in
			guard entry.isObject, let key = nonEmpty(entry["key"]?.stringValue) else { return nil }
			return RemoteModelOption(
				key: key,
				name: nonEmpty(entry["name"]?.stringValue) ?? key,
				provider: entry["provider"]?.stringValue ?? String(key.split(separator: "/").first ?? ""),
				thinkingLevels: (entry["thinkingLevels"]?.arrayValue ?? []).compactMap { nonEmpty($0.stringValue) },
				defaultThinkingLevel: entry["defaultThinkingLevel"]?.stringValue,
				supportsImage: entry["supportsImage"]?.boolValue == true
			)
		}
	}

	/// In the desktop's order; entries without a name or of an unknown kind are dropped.
	public static func readSkillOptions(_ value: JSONValue?) -> [RemoteSkillOption] {
		var seen = Set<String>()
		return (value?["skills"]?.arrayValue ?? []).compactMap { entry -> RemoteSkillOption? in
			guard entry.isObject,
			      let name = nonEmpty(entry["name"]?.stringValue),
			      let kind = entry["type"]?.stringValue.flatMap(RemoteSkillOption.Kind.init(rawValue:))
			else { return nil }
			let option = RemoteSkillOption(
				name: name,
				alias: nonEmpty(entry["alias"]?.stringValue).flatMap { $0 == name ? nil : $0 },
				description: entry["description"]?.stringValue ?? "",
				kind: kind,
				source: entry["source"]?.stringValue ?? "",
				enabled: entry["enabled"]?.boolValue ?? true
			)
			return seen.insert(option.id).inserted ? option : nil
		}
	}

	/// JS truthiness for strings: empty strings count as missing.
	public static func readAutomationTask(_ value: JSONValue?, expectingEnabled: Bool? = nil) -> RemoteAutomationTask? {
		guard let value, value.isObject,
		      let id = nonEmpty(value["id"]?.stringValue),
		      let name = nonEmpty(value["name"]?.stringValue)
		else { return nil }
		let agentProfileId = nonEmpty(value["agentProfileId"]?.stringValue)
		if value["agentProfileId"] != nil {
			guard let agentProfileId, agentProfileId.trimmingCharacters(in: .whitespacesAndNewlines) == agentProfileId else { return nil }
		}
		let model = RemoteAutomationModel(value["model"])
		guard value["model"] == nil || model != nil else { return nil }
		let policy = RemoteAutomationPolicy(value["policy"])
		guard value["policy"] == nil || policy != nil else { return nil }
		let enabled = value["enabled"]?.boolValue
		if let expectingEnabled, enabled != expectingEnabled { return nil }
		return RemoteAutomationTask(
			id: id,
			name: name,
			prompt: value["prompt"]?.stringValue ?? "",
			enabled: enabled == true,
			scheduleKind: value["scheduleKind"]?.stringValue ?? "custom",
			scheduleSummary: value["scheduleSummary"]?.stringValue ?? "",
			projectCwd: value["projectCwd"]?.stringValue ?? "",
			projectName: value["projectName"]?.stringValue ?? "",
			running: value["running"]?.boolValue == true,
			runId: nonEmpty(value["runId"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines)),
			lastRunAt: value["lastRunAt"]?.numberValue,
			lastStatus: value["lastStatus"]?.stringValue,
			nextRunAt: value["nextRunAt"]?.numberValue,
			suspendedReason: value["suspendedReason"]?.stringValue,
			updatedAt: value["updatedAt"]?.numberValue,
			targetMode: value["targetMode"]?.stringValue,
			agentProfileId: agentProfileId,
			agentName: nonEmpty(value["agentName"]?.stringValue),
			boundSessionId: nonEmpty(value["boundSessionId"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines)),
			model: model,
			timing: RemoteAutomationTiming(value["timing"]),
			policy: policy,
			createdAt: value["createdAt"]?.numberValue.flatMap { ms in
				(0...8_640_000_000_000_000).contains(ms) && ms.rounded() == ms ? ms : nil
			}
		)
	}

	public static func readAutomationTasks(_ value: JSONValue?) -> [RemoteAutomationTask]? {
		value?["tasks"]?.arrayValue?.compactMap { readAutomationTask($0) }
	}

	private static func readMemoryFile(_ value: JSONValue?) -> RemoteMemoryFile? {
		guard let value, value.isObject else { return nil }
		return RemoteMemoryFile(
			content: value["content"]?.stringValue ?? "",
			exists: value["exists"]?.boolValue == true,
			label: value["label"]?.stringValue
		)
	}

	public static func readMemorySnapshot(_ value: JSONValue?) -> RemoteMemorySnapshot? {
		guard let value, value.isObject, let user = readMemoryFile(value["user"]) else { return nil }
		return RemoteMemorySnapshot(user: user, project: readMemoryFile(value["project"]))
	}

	public static func readResourceItem(_ value: JSONValue?) -> RemoteResourceItem? {
		guard let value, value.isObject,
		      let id = nonEmpty(value["id"]?.stringValue),
		      let sessionId = nonEmpty(value["sessionId"]?.stringValue),
		      let path = nonEmpty(value["path"]?.stringValue),
		      let name = nonEmpty(value["name"]?.stringValue)
		else { return nil }
		return RemoteResourceItem(
			id: id,
			sessionId: sessionId,
			sessionTitle: value["sessionTitle"]?.stringValue ?? "",
			projectCwd: value["projectCwd"]?.stringValue ?? "",
			projectName: value["projectName"]?.stringValue ?? "",
			path: path,
			displayPath: value["displayPath"]?.stringValue ?? path,
			name: name,
			mimeType: nonEmpty(value["mimeType"]?.stringValue) ?? "application/octet-stream",
			category: nonEmpty(value["category"]?.stringValue) ?? "other",
			origin: nonEmpty(value["origin"]?.stringValue) ?? "tool_file",
			size: value["size"]?.numberValue ?? 0,
			modifiedAt: value["modifiedAt"]?.numberValue ?? 0
		)
	}

	public static func readResourceItems(_ value: JSONValue?) -> [RemoteResourceItem] {
		(value?["items"]?.arrayValue ?? []).compactMap(readResourceItem)
	}

	private static func nonEmpty(_ text: String?) -> String? {
		guard let text, !text.isEmpty else { return nil }
		return text
	}
}
