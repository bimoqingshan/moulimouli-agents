import Foundation

/// Swift port of `@astravia/remote-control` protocol v2 frames (`types.ts` + `protocol.ts`).
/// The TypeScript package stays the source of truth; `schemas/remote-frame.schema.json`
/// is the language-neutral contract this file must keep matching.
public let remoteProtocolVersion = 2

public enum RemoteRole: String, Sendable {
	case mobile
	case desktop
}

public enum RemoteConnectionState: String, Sendable {
	case idle
	case connecting
	case pendingApproval = "pending_approval"
	case online
	case recovering
	case reconnecting
	case closed
	case failed
}

public struct RemoteCapabilities: Equatable, Sendable {
	public var chat: Bool
	public var sessionRead: Bool
	public var fileRead: Bool?
	public var fileWrite: Bool?
	public var projectManagement: Bool?
	public var fileReferences: Bool?
	public var goalMode: Bool?
	public var knowledgeBatch: Bool?
	public var queueAttachments: Bool?
	public var automationAbort: Bool?
	public var knowledgeRecords: Bool?
	public var messageDeletion: Bool?
	public var sessionTimeline: Bool?
	public var sessionExport: Bool?
	public var sessionExportHtml: Bool?
	public var desktopIntegrations: Bool?
	public var sessionTerminal: Bool?
	public var sessionDiagnostics: Bool?
	public var desktopSsh: Bool?
	public var knowledgeSettings: Bool?
	public var automationNotifications: Bool?
	public var automationBinding: Bool?
	public var sessionAgents: Bool?
	public var automationModels: Bool?
	public var automationCalendar: Bool?
	public var automationAgents: Bool?
	public var automationDedicated: Bool?
	public var automationLatest: Bool?
	public var automationRetarget: Bool?
	public var automationEvents: Bool?
	public var automationProjectHistory: Bool?
	public var automationCron: Bool?
	public var taskOutput: Bool?
	public var fileManagement: Bool?
	public var messageVersions: Bool?
	public var queueEditing: Bool?
	public var teamMembers: Bool?
	public var teamManagement: Bool?
	public var teamAttachments: Bool?
	public var batchCreate: Bool?
	public var batchConfiguration: Bool?
	public var automationManagement: Bool?
	public var toolResult: Bool?
	public var approvals: Bool?
	public var gitDiff: Bool?
	public var terminal: Bool?
	public var screen: Bool?
	public var input: Bool?
	public var automations: Bool?
	public var memory: Bool?
	public var resources: Bool?
	public var activity: Bool?
	public var knowledge: Bool?
	public var teams: Bool?
	public var batchTasks: Bool?
	public var workspaceAdmin: Bool?
	public var chunkedUploads: Bool?
	public var sessionSearch: Bool?
	public var sessionTags: Bool?
	public var advancedSearch: Bool?
	public var sessionQueue: Bool?

	public init(
		chat: Bool,
		sessionRead: Bool,
		fileRead: Bool? = nil,
		fileWrite: Bool? = nil,
		projectManagement: Bool? = nil,
		fileReferences: Bool? = nil,
		goalMode: Bool? = nil,
		knowledgeBatch: Bool? = nil,
		queueAttachments: Bool? = nil,
		automationAbort: Bool? = nil,
		knowledgeRecords: Bool? = nil,
		messageDeletion: Bool? = nil,
		sessionTimeline: Bool? = nil,
		sessionExport: Bool? = nil,
		sessionExportHtml: Bool? = nil,
		desktopIntegrations: Bool? = nil,
		sessionTerminal: Bool? = nil,
		sessionDiagnostics: Bool? = nil,
		desktopSsh: Bool? = nil,
		knowledgeSettings: Bool? = nil,
		automationNotifications: Bool? = nil,
		automationBinding: Bool? = nil,
		sessionAgents: Bool? = nil,
		automationModels: Bool? = nil,
		automationCalendar: Bool? = nil,
		automationAgents: Bool? = nil,
		automationDedicated: Bool? = nil,
		automationLatest: Bool? = nil,
		automationRetarget: Bool? = nil,
		automationEvents: Bool? = nil,
		automationProjectHistory: Bool? = nil,
		automationCron: Bool? = nil,
		taskOutput: Bool? = nil,
		fileManagement: Bool? = nil,
		messageVersions: Bool? = nil,
		queueEditing: Bool? = nil,
		teamMembers: Bool? = nil,
		teamManagement: Bool? = nil,
		teamAttachments: Bool? = nil,
		batchCreate: Bool? = nil,
		batchConfiguration: Bool? = nil,
		automationManagement: Bool? = nil,
		toolResult: Bool? = nil,
		approvals: Bool? = nil,
		gitDiff: Bool? = nil,
		terminal: Bool? = nil,
		screen: Bool? = nil,
		input: Bool? = nil,
		automations: Bool? = nil,
		memory: Bool? = nil,
		resources: Bool? = nil,
		activity: Bool? = nil,
		knowledge: Bool? = nil,
		teams: Bool? = nil,
		batchTasks: Bool? = nil,
		workspaceAdmin: Bool? = nil,
		chunkedUploads: Bool? = nil,
		sessionSearch: Bool? = nil,
		sessionTags: Bool? = nil,
		advancedSearch: Bool? = nil,
		sessionQueue: Bool? = nil
	) {
		self.chat = chat
		self.sessionRead = sessionRead
		self.fileRead = fileRead
		self.fileWrite = fileWrite
		self.projectManagement = projectManagement
		self.fileReferences = fileReferences
		self.goalMode = goalMode
		self.knowledgeBatch = knowledgeBatch
		self.queueAttachments = queueAttachments
		self.automationAbort = automationAbort
		self.knowledgeRecords = knowledgeRecords
		self.messageDeletion = messageDeletion
		self.sessionTimeline = sessionTimeline
		self.sessionExport = sessionExport
		self.sessionExportHtml = sessionExportHtml
		self.desktopIntegrations = desktopIntegrations
		self.sessionTerminal = sessionTerminal
		self.sessionDiagnostics = sessionDiagnostics
		self.desktopSsh = desktopSsh
		self.knowledgeSettings = knowledgeSettings
		self.automationNotifications = automationNotifications
		self.automationBinding = automationBinding
		self.sessionAgents = sessionAgents
		self.automationModels = automationModels
		self.automationCalendar = automationCalendar
		self.automationAgents = automationAgents
		self.automationDedicated = automationDedicated
		self.automationLatest = automationLatest
		self.automationRetarget = automationRetarget
		self.automationEvents = automationEvents
		self.automationProjectHistory = automationProjectHistory
		self.automationCron = automationCron
		self.taskOutput = taskOutput
		self.fileManagement = fileManagement
		self.messageVersions = messageVersions
		self.queueEditing = queueEditing
		self.teamMembers = teamMembers
		self.teamManagement = teamManagement
		self.teamAttachments = teamAttachments
		self.batchCreate = batchCreate
		self.batchConfiguration = batchConfiguration
		self.automationManagement = automationManagement
		self.toolResult = toolResult
		self.approvals = approvals
		self.gitDiff = gitDiff
		self.terminal = terminal
		self.screen = screen
		self.input = input
		self.automations = automations
		self.memory = memory
		self.resources = resources
		self.activity = activity
		self.knowledge = knowledge
		self.teams = teams
		self.batchTasks = batchTasks
		self.workspaceAdmin = workspaceAdmin
		self.chunkedUploads = chunkedUploads
		self.sessionSearch = sessionSearch
		self.sessionTags = sessionTags
		self.advancedSearch = advancedSearch
		self.sessionQueue = sessionQueue
	}
}

public struct RemoteHello: Equatable, Sendable {
	public var role: RemoteRole
	public var deviceId: String
	public var deviceName: String
	public var capabilities: RemoteCapabilities
	public var connectionId: String
	public var identityKey: String
	public var ephemeralKey: String
}

public struct RemoteHelloAck: Equatable, Sendable {
	public var connectionId: String
	public var peerDeviceId: String
	public var peerIdentityKey: String
	public var peerEphemeralKey: String
}

public struct RemotePairingPending: Equatable, Sendable {
	public var connectionId: String
	public var peerDeviceId: String
	public var peerIdentityKey: String
}

public struct RemoteSealed: Equatable, Sendable {
	public var nonce: String
	public var ciphertext: String
}

public enum RemoteRequestMethod: String, Sendable, CaseIterable {
	case projectList = "project.list"
	case sessionList = "session.list"
	case sessionCreate = "session.create"
	case sessionOpen = "session.open"
	case sessionHistory = "session.history"
	case sessionPrompt = "session.prompt"
	case sessionSearch = "session.search"
	case sessionTags = "session.tags"
	case sessionQueue = "session.queue"
	case sessionVersions = "session.versions"
	case sessionVersionsChange = "session.versions.change"
	case sessionQueueDraft = "session.queue.draft"
	case approvalList = "approval.list"
	case pushConfigure = "push.configure"
	case approvalRespond = "approval.respond"
	case sessionUpload = "session.upload"
	case modelList = "model.list"
	case skillList = "skill.list"
	case sessionConfigure = "session.configure"
	case sessionRename = "session.rename"
	case sessionPin = "session.pin"
	case sessionDelete = "session.delete"
	case sessionRespond = "session.respond"
	case sessionAbort = "session.abort"
	case sessionResume = "session.resume"
	case diagnosticsSnapshot = "diagnostics.snapshot"
	case fileList = "file.list"
	case fileStat = "file.stat"
	case fileRead = "file.read"
	case fileReferences = "file.references"
	case sessionGoal = "session.goal"
	case knowledgeBatch = "knowledge.batch"
	case sessionPromptRecalled = "session.prompt.recalled"
	case automationBind = "automation.bind"
	case automationAbort = "automation.abort"
	case knowledgeRecords = "knowledge.records"
	case sessionTimeline = "session.timeline"
	case sessionExport = "session.export"
	case desktopIntegrations = "desktop.integrations"
	case sessionTerminal = "session.terminal"
	case sessionDiagnostics = "session.diagnostics"
	case desktopSsh = "desktop.ssh"
	case knowledgeSettings = "knowledge.settings"
	case automationNotifications = "automation.notifications"
	case sessionAgents = "session.agents"
	case sessionAgentCreate = "session.agent.create"
	case automationModels = "automation.models"
	case automationPreview = "automation.preview"
	case automationDedicate = "automation.dedicate"
	case automationLatest = "automation.latest"
	case automationRetarget = "automation.retarget"
	case sessionTaskOutput = "session.task.output"
	case fileManage = "file.manage"
	case fileEdit = "file.edit"
	case fileSave = "file.save"
	case screenSubscribe = "screen.subscribe"
	/// The plugin tool-call views, their files and calls; only sent to a desktop that declares `pluginViews`.
	case pluginViews = "plugin.views"
	case pluginAsset = "plugin.asset"
	case toolCall = "tool.call"
	case toolResult = "tool.result"
	case pluginCall = "plugin.call"
	case automationList = "automation.list"
	case automationToggle = "automation.toggle"
	case automationRun = "automation.run"
	case automationCreate = "automation.create"
	case automationUpdate = "automation.update"
	case automationHistory = "automation.history"
	case automationProjectHistory = "automation.project.history"
	case automationDelete = "automation.delete"
	case memoryRead = "memory.read"
	case memoryWrite = "memory.write"
	case resourceList = "resource.list"
	case sessionActivity = "session.activity"
	case sessionActivityAction = "session.activity.action"
	case sessionPlanRespond = "session.plan.respond"
	case sessionRetry = "session.retry"
	case sessionCompact = "session.compact"
	case knowledgeList = "knowledge.list"
	case knowledgeDir = "knowledge.dir"
	case knowledgeScan = "knowledge.scan"
	case knowledgeRetry = "knowledge.retry"
	case knowledgeCreate = "knowledge.create"
	case knowledgeRename = "knowledge.rename"
	case knowledgeUpload = "knowledge.upload"
	case knowledgeDelete = "knowledge.delete"
	case knowledgeRead = "knowledge.read"
	case teamCatalog = "team.catalog"
	case teamMembersUpdate = "team.members.update"
	case teamManage = "team.manage"
	case teamSessionUpload = "team.session.upload"
	case teamSessionGet = "team.session.get"
	case teamSessionCreate = "team.session.create"
	case teamSessionSend = "team.session.send"
	case teamSessionAbort = "team.session.abort"
	case teamSessionRename = "team.session.rename"
	case teamSessionDelete = "team.session.delete"
	case batchList = "batch.list"
	case batchCreate = "batch.create"
	case batchOptions = "batch.options"
	case batchUpdate = "batch.update"
	case batchRecover = "batch.recover"
	case batchAction = "batch.action"
	case sessionArchive = "session.archive"
	case sessionArchivedList = "session.archived.list"
	case sessionSpace = "session.space"
	case spaceCreate = "space.create"
	case spaceRename = "space.rename"
	case spaceDelete = "space.delete"
	case skillUninstall = "skill.uninstall"
	case skillToggle = "skill.toggle"
	case skillInstall = "skill.install"
	case projectGitStatus = "project.git.status"
	case projectGitDiff = "project.git.diff"
	case projectCatalog = "project.catalog"
	case projectManage = "project.manage"
	case projectGitBranches = "project.git.branches"
	case projectGitChange = "project.git.change"
}

public struct RemoteRequest: Equatable, Sendable {
	public var requestId: String
	public var method: RemoteRequestMethod
	public var sessionId: String?
	public var payload: JSONValue?
}

public enum RemoteErrorCode: String, Sendable {
	case invalidFrame = "invalid_frame"
	case unsupportedVersion = "unsupported_version"
	case unauthorized
	case approvalRejected = "approval_rejected"
	case notFound = "not_found"
	case busy
	case requestTimeout = "request_timeout"
	case transportClosed = "transport_closed"
	case internalError = "internal_error"
	/// The file lies outside what the phone may read.
	case forbidden
	/// The file is larger than a phone may preview.
	case tooLarge = "too_large"
	/// The file changed between two chunks of one `file.read`, or a `plugin.asset` revision is stale.
	case fileChanged = "file_changed"
}

public struct RemoteError: Equatable, Sendable {
	public var code: RemoteErrorCode
	public var message: String
	public var retryable: Bool

	public init(code: RemoteErrorCode, message: String, retryable: Bool) {
		self.code = code
		self.message = message
		self.retryable = retryable
	}
}

public struct RemoteResponse: Equatable, Sendable {
	public var requestId: String
	public var success: Bool
	public var payload: JSONValue?
	public var error: RemoteError?
}

public enum RemoteEventName: String, Sendable, CaseIterable {
	case deviceStatus = "device.status"
	case devicePaired = "device.paired"
	case deviceRevoked = "device.revoked"
	case sessionList = "session.list"
	case sessionState = "session.state"
	case sessionMessage = "session.message"
	case sessionTool = "session.tool"
	case sessionInput = "session.input"
	case sessionResync = "session.resync"
	case diagnosticsUpdated = "diagnostics.updated"
	/// Sent only to a phone subscribed to the screen.
	case screenStatus = "screen.status"
	/// The desktop's pointer shape, for a phone that draws the pointer itself.
	case screenCursor = "screen.cursor"
	case automationChanged = "automation.changed"
	/// The desktop's plugin view list changed.
	case pluginViews = "plugin.views"
}

public struct RemoteEvent: Equatable, Sendable {
	public var eventId: String
	public var sequence: Int
	public var name: RemoteEventName
	public var sessionId: String?
	public var payload: JSONValue?

	public init(eventId: String, sequence: Int, name: RemoteEventName, sessionId: String? = nil, payload: JSONValue? = nil) {
		self.eventId = eventId
		self.sequence = sequence
		self.name = name
		self.sessionId = sessionId
		self.payload = payload
	}
}

public enum RemoteFrame: Equatable, Sendable {
	case hello(RemoteHello)
	case helloAck(RemoteHelloAck)
	case pairingPending(RemotePairingPending)
	case peerStatus(online: Bool)
	case sealed(RemoteSealed)
	case request(RemoteRequest)
	case response(RemoteResponse)
	case event(RemoteEvent)
	case ack(sequence: Int)
	case resume(lastEventSequence: Int)

	public var typeName: String {
		switch self {
		case .hello: "hello"
		case .helloAck: "hello_ack"
		case .pairingPending: "pairing_pending"
		case .peerStatus: "peer_status"
		case .sealed: "sealed"
		case .request: "request"
		case .response: "response"
		case .event: "event"
		case .ack: "ack"
		case .resume: "resume"
		}
	}

	/// Frames that may travel in clear.
	public var isHandshake: Bool {
		switch self {
		case .hello, .helloAck, .pairingPending, .peerStatus: true
		default: false
		}
	}

	/// Frames that must travel inside a `sealed` envelope.
	public var isSession: Bool {
		if case .sealed = self { return false }
		return !isHandshake
	}
}

public struct RemoteProtocolError: Error, Equatable, CustomStringConvertible {
	public let message: String
	public var code: RemoteErrorCode { .invalidFrame }
	public init(_ message: String) { self.message = message }
	public var description: String { message }
}

// MARK: - Decoding (validates every untrusted frame, mirrors decodeRemoteFrame)

private let publicKeyPattern = try! NSRegularExpression(pattern: "^[A-Za-z0-9_-]{43}$")
private let noncePattern = try! NSRegularExpression(pattern: "^[A-Za-z0-9_-]{32}$")
private let base64UrlPattern = try! NSRegularExpression(pattern: "^[A-Za-z0-9_-]+$")
public let maxSealedCiphertextChars = 1_400_000

func matches(_ regex: NSRegularExpression, _ text: String) -> Bool {
	regex.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)) != nil
}

private func record(_ value: JSONValue?) throws -> [String: JSONValue] {
	guard let fields = value?.objectValue else { throw RemoteProtocolError("frame must be an object") }
	return fields
}

private func requiredString(_ value: JSONValue?, _ field: String, maxLength: Int = 512) throws -> String {
	guard let text = value?.stringValue, !text.isEmpty, text.utf16.count <= maxLength else {
		throw RemoteProtocolError("\(field) must be a non-empty string")
	}
	return text
}

private func optionalString(_ value: JSONValue?, _ field: String, maxLength: Int = 256) throws -> String? {
	guard let value else { return nil }
	return try requiredString(value, field, maxLength: maxLength)
}

private func requiredBoolean(_ value: JSONValue?, _ field: String) throws -> Bool {
	guard let flag = value?.boolValue else { throw RemoteProtocolError("\(field) must be boolean") }
	return flag
}

private func optionalBoolean(_ value: JSONValue?, _ field: String) throws -> Bool? {
	guard let value else { return nil }
	return try requiredBoolean(value, field)
}

private func requiredInteger(_ value: JSONValue?, _ field: String, minimum: Int = 0) throws -> Int {
	guard let number = value?.numberValue, number == number.rounded(), abs(number) <= 9_007_199_254_740_991,
	      number >= Double(minimum)
	else { throw RemoteProtocolError("\(field) must be an integer >= \(minimum)") }
	return Int(number)
}

private func publicKey(_ value: JSONValue?, _ field: String) throws -> String {
	let text = try requiredString(value, field, maxLength: 64)
	guard matches(publicKeyPattern, text) else { throw RemoteProtocolError("\(field) must be a base64url X25519 key") }
	return text
}

private func requiredVersion(_ value: JSONValue?) throws {
	guard value?.numberValue == Double(remoteProtocolVersion) else {
		throw RemoteProtocolError("unsupported protocol version")
	}
}

private func capabilities(_ value: JSONValue?) throws -> RemoteCapabilities {
	let input = try record(value)
	return RemoteCapabilities(
		chat: try requiredBoolean(input["chat"], "capabilities.chat"),
		sessionRead: try requiredBoolean(input["sessionRead"], "capabilities.sessionRead"),
		fileRead: try optionalBoolean(input["fileRead"], "capabilities.fileRead"),
		fileWrite: try optionalBoolean(input["fileWrite"], "capabilities.fileWrite"),
		projectManagement: try optionalBoolean(input["projectManagement"], "capabilities.projectManagement"),
		fileReferences: try optionalBoolean(input["fileReferences"], "capabilities.fileReferences"),
		goalMode: try optionalBoolean(input["goalMode"], "capabilities.goalMode"),
		knowledgeBatch: try optionalBoolean(input["knowledgeBatch"], "capabilities.knowledgeBatch"),
		queueAttachments: try optionalBoolean(input["queueAttachments"], "capabilities.queueAttachments"),
		automationAbort: try optionalBoolean(input["automationAbort"], "capabilities.automationAbort"),
		knowledgeRecords: try optionalBoolean(input["knowledgeRecords"], "capabilities.knowledgeRecords"),
		messageDeletion: try optionalBoolean(input["messageDeletion"], "capabilities.messageDeletion"),
		sessionTimeline: try optionalBoolean(input["sessionTimeline"], "capabilities.sessionTimeline"),
		sessionExport: try optionalBoolean(input["sessionExport"], "capabilities.sessionExport"),
		sessionExportHtml: try optionalBoolean(input["sessionExportHtml"], "capabilities.sessionExportHtml"),
		desktopIntegrations: try optionalBoolean(input["desktopIntegrations"], "capabilities.desktopIntegrations"),
		sessionTerminal: try optionalBoolean(input["sessionTerminal"], "capabilities.sessionTerminal"),
		sessionDiagnostics: try optionalBoolean(input["sessionDiagnostics"], "capabilities.sessionDiagnostics"),
		desktopSsh: try optionalBoolean(input["desktopSsh"], "capabilities.desktopSsh"),
		knowledgeSettings: try optionalBoolean(input["knowledgeSettings"], "capabilities.knowledgeSettings"),
		automationNotifications: try optionalBoolean(input["automationNotifications"], "capabilities.automationNotifications"),
		automationBinding: try optionalBoolean(input["automationBinding"], "capabilities.automationBinding"),
		sessionAgents: try optionalBoolean(input["sessionAgents"], "capabilities.sessionAgents"),
		automationModels: try optionalBoolean(input["automationModels"], "capabilities.automationModels"),
		automationCalendar: try optionalBoolean(input["automationCalendar"], "capabilities.automationCalendar"),
		automationAgents: try optionalBoolean(input["automationAgents"], "capabilities.automationAgents"),
		automationDedicated: try optionalBoolean(input["automationDedicated"], "capabilities.automationDedicated"),
		automationLatest: try optionalBoolean(input["automationLatest"], "capabilities.automationLatest"),
		automationRetarget: try optionalBoolean(input["automationRetarget"], "capabilities.automationRetarget"),
		automationEvents: try optionalBoolean(input["automationEvents"], "capabilities.automationEvents"),
		automationProjectHistory: try optionalBoolean(input["automationProjectHistory"], "capabilities.automationProjectHistory"),
		automationCron: try optionalBoolean(input["automationCron"], "capabilities.automationCron"),
		taskOutput: try optionalBoolean(input["taskOutput"], "capabilities.taskOutput"),
		fileManagement: try optionalBoolean(input["fileManagement"], "capabilities.fileManagement"),
		messageVersions: try optionalBoolean(input["messageVersions"], "capabilities.messageVersions"),
		queueEditing: try optionalBoolean(input["queueEditing"], "capabilities.queueEditing"),
		teamMembers: try optionalBoolean(input["teamMembers"], "capabilities.teamMembers"),
		teamManagement: try optionalBoolean(input["teamManagement"], "capabilities.teamManagement"),
		teamAttachments: try optionalBoolean(input["teamAttachments"], "capabilities.teamAttachments"),
		batchCreate: try optionalBoolean(input["batchCreate"], "capabilities.batchCreate"),
		batchConfiguration: try optionalBoolean(input["batchConfiguration"], "capabilities.batchConfiguration"),
		automationManagement: try optionalBoolean(input["automationManagement"], "capabilities.automationManagement"),
		toolResult: try optionalBoolean(input["toolResult"], "capabilities.toolResult"),
		approvals: try optionalBoolean(input["approvals"], "capabilities.approvals"),
		gitDiff: try optionalBoolean(input["gitDiff"], "capabilities.gitDiff"),
		terminal: try optionalBoolean(input["terminal"], "capabilities.terminal"),
		screen: try optionalBoolean(input["screen"], "capabilities.screen"),
		input: try optionalBoolean(input["input"], "capabilities.input"),
		automations: try optionalBoolean(input["automations"], "capabilities.automations"),
		memory: try optionalBoolean(input["memory"], "capabilities.memory"),
		resources: try optionalBoolean(input["resources"], "capabilities.resources"),
		activity: try optionalBoolean(input["activity"], "capabilities.activity"),
		knowledge: try optionalBoolean(input["knowledge"], "capabilities.knowledge"),
		teams: try optionalBoolean(input["teams"], "capabilities.teams"),
		batchTasks: try optionalBoolean(input["batchTasks"], "capabilities.batchTasks"),
		workspaceAdmin: try optionalBoolean(input["workspaceAdmin"], "capabilities.workspaceAdmin"),
		chunkedUploads: try optionalBoolean(input["chunkedUploads"], "capabilities.chunkedUploads"),
		sessionSearch: try optionalBoolean(input["sessionSearch"], "capabilities.sessionSearch"),
		sessionTags: try optionalBoolean(input["sessionTags"], "capabilities.sessionTags"),
		advancedSearch: try optionalBoolean(input["advancedSearch"], "capabilities.advancedSearch"),
		sessionQueue: try optionalBoolean(input["sessionQueue"], "capabilities.sessionQueue")
	)
}

private func remoteError(_ value: JSONValue?) throws -> RemoteError {
	let input = try record(value)
	let code = try requiredString(input["code"], "error.code")
	guard let parsed = RemoteErrorCode(rawValue: code) else { throw RemoteProtocolError("error.code is unsupported") }
	return RemoteError(
		code: parsed,
		message: try requiredString(input["message"], "error.message"),
		retryable: try requiredBoolean(input["retryable"], "error.retryable")
	)
}

extension RemoteFrame {
	public static func decode(_ value: JSONValue) throws -> RemoteFrame {
		let input = try record(value)
		let type = try requiredString(input["type"], "type")
		switch type {
		case "hello":
			let role = try requiredString(input["role"], "role")
			guard let parsedRole = RemoteRole(rawValue: role) else {
				throw RemoteProtocolError("role must be mobile or desktop")
			}
			try requiredVersion(input["protocolVersion"])
			return .hello(RemoteHello(
				role: parsedRole,
				deviceId: try requiredString(input["deviceId"], "deviceId", maxLength: 256),
				deviceName: try requiredString(input["deviceName"], "deviceName", maxLength: 128),
				capabilities: try capabilities(input["capabilities"]),
				connectionId: try requiredString(input["connectionId"], "connectionId", maxLength: 256),
				identityKey: try publicKey(input["identityKey"], "identityKey"),
				ephemeralKey: try publicKey(input["ephemeralKey"], "ephemeralKey")
			))
		case "hello_ack":
			try requiredVersion(input["protocolVersion"])
			return .helloAck(RemoteHelloAck(
				connectionId: try requiredString(input["connectionId"], "connectionId", maxLength: 256),
				peerDeviceId: try requiredString(input["peerDeviceId"], "peerDeviceId", maxLength: 256),
				peerIdentityKey: try publicKey(input["peerIdentityKey"], "peerIdentityKey"),
				peerEphemeralKey: try publicKey(input["peerEphemeralKey"], "peerEphemeralKey")
			))
		case "pairing_pending":
			return .pairingPending(RemotePairingPending(
				connectionId: try requiredString(input["connectionId"], "connectionId", maxLength: 256),
				peerDeviceId: try requiredString(input["peerDeviceId"], "peerDeviceId", maxLength: 256),
				peerIdentityKey: try publicKey(input["peerIdentityKey"], "peerIdentityKey")
			))
		case "peer_status":
			return .peerStatus(online: try requiredBoolean(input["online"], "online"))
		case "sealed":
			let nonce = try requiredString(input["nonce"], "nonce", maxLength: 64)
			guard matches(noncePattern, nonce) else { throw RemoteProtocolError("nonce must be a base64url 24-byte value") }
			let ciphertext = try requiredString(input["ciphertext"], "ciphertext", maxLength: maxSealedCiphertextChars)
			guard matches(base64UrlPattern, ciphertext) else { throw RemoteProtocolError("ciphertext must be base64url") }
			return .sealed(RemoteSealed(nonce: nonce, ciphertext: ciphertext))
		case "request":
			let method = try requiredString(input["method"], "method")
			guard let parsed = RemoteRequestMethod(rawValue: method) else {
				throw RemoteProtocolError("unsupported request method")
			}
			return .request(RemoteRequest(
				requestId: try requiredString(input["requestId"], "requestId", maxLength: 256),
				method: parsed,
				sessionId: try optionalString(input["sessionId"], "sessionId"),
				payload: input["payload"]
			))
		case "response":
			let success = try requiredBoolean(input["success"], "success")
			let error = input["error"]
			if success, error != nil { throw RemoteProtocolError("successful response must not include error") }
			if !success, error == nil { throw RemoteProtocolError("failed response must include error") }
			return .response(RemoteResponse(
				requestId: try requiredString(input["requestId"], "requestId", maxLength: 256),
				success: success,
				payload: input["payload"],
				error: try error.map(remoteError)
			))
		case "event":
			let name = try requiredString(input["name"], "name")
			guard let parsed = RemoteEventName(rawValue: name) else { throw RemoteProtocolError("unsupported event name") }
			return .event(RemoteEvent(
				eventId: try requiredString(input["eventId"], "eventId", maxLength: 256),
				sequence: try requiredInteger(input["sequence"], "sequence", minimum: 1),
				name: parsed,
				sessionId: try optionalString(input["sessionId"], "sessionId"),
				payload: input["payload"]
			))
		case "ack":
			return .ack(sequence: try requiredInteger(input["sequence"], "sequence", minimum: 1))
		case "resume":
			return .resume(lastEventSequence: try requiredInteger(input["lastEventSequence"], "lastEventSequence"))
		default:
			throw RemoteProtocolError("unsupported frame type: \(type)")
		}
	}

	/// Decodes a frame carried inside a sealed envelope; handshake frames are never valid there.
	public static func decodeSession(_ value: JSONValue) throws -> RemoteFrame {
		let frame = try decode(value)
		guard frame.isSession else { throw RemoteProtocolError("\(frame.typeName) must not be sealed") }
		return frame
	}

	public static func parse(line: String) throws -> RemoteFrame {
		let value: JSONValue
		do {
			value = try JSONValue.parse(line)
		} catch {
			throw RemoteProtocolError("frame is not valid JSON")
		}
		return try decode(value)
	}

	// MARK: Encoding

	public var json: JSONValue {
		var fields: [String: JSONValue] = ["type": .string(typeName)]
		switch self {
		case let .hello(hello):
			fields["protocolVersion"] = .number(Double(remoteProtocolVersion))
			fields["role"] = .string(hello.role.rawValue)
			fields["deviceId"] = .string(hello.deviceId)
			fields["deviceName"] = .string(hello.deviceName)
			var caps: [String: JSONValue] = ["chat": .bool(hello.capabilities.chat), "sessionRead": .bool(hello.capabilities.sessionRead)]
			if let value = hello.capabilities.fileRead { caps["fileRead"] = .bool(value) }
			if let value = hello.capabilities.fileWrite { caps["fileWrite"] = .bool(value) }
			if let value = hello.capabilities.projectManagement { caps["projectManagement"] = .bool(value) }
			if let value = hello.capabilities.fileReferences { caps["fileReferences"] = .bool(value) }
			if let value = hello.capabilities.goalMode { caps["goalMode"] = .bool(value) }
			if let value = hello.capabilities.knowledgeBatch { caps["knowledgeBatch"] = .bool(value) }
			if let value = hello.capabilities.queueAttachments { caps["queueAttachments"] = .bool(value) }
			if let value = hello.capabilities.automationAbort { caps["automationAbort"] = .bool(value) }
			if let value = hello.capabilities.knowledgeRecords { caps["knowledgeRecords"] = .bool(value) }
			if let value = hello.capabilities.messageDeletion { caps["messageDeletion"] = .bool(value) }
			if let value = hello.capabilities.sessionTimeline { caps["sessionTimeline"] = .bool(value) }
			if let value = hello.capabilities.sessionExport { caps["sessionExport"] = .bool(value) }
			if let value = hello.capabilities.sessionExportHtml { caps["sessionExportHtml"] = .bool(value) }
			if let value = hello.capabilities.desktopIntegrations { caps["desktopIntegrations"] = .bool(value) }
			if let value = hello.capabilities.sessionTerminal { caps["sessionTerminal"] = .bool(value) }
			if let value = hello.capabilities.sessionDiagnostics { caps["sessionDiagnostics"] = .bool(value) }
			if let value = hello.capabilities.desktopSsh { caps["desktopSsh"] = .bool(value) }
			if let value = hello.capabilities.knowledgeSettings { caps["knowledgeSettings"] = .bool(value) }
			if let value = hello.capabilities.automationNotifications { caps["automationNotifications"] = .bool(value) }
			if let value = hello.capabilities.automationBinding { caps["automationBinding"] = .bool(value) }
			if let value = hello.capabilities.sessionAgents { caps["sessionAgents"] = .bool(value) }
			if let value = hello.capabilities.automationModels { caps["automationModels"] = .bool(value) }
			if let value = hello.capabilities.automationCalendar { caps["automationCalendar"] = .bool(value) }
			if let value = hello.capabilities.automationAgents { caps["automationAgents"] = .bool(value) }
			if let value = hello.capabilities.automationDedicated { caps["automationDedicated"] = .bool(value) }
			if let value = hello.capabilities.automationLatest { caps["automationLatest"] = .bool(value) }
			if let value = hello.capabilities.automationRetarget { caps["automationRetarget"] = .bool(value) }
			if let value = hello.capabilities.automationEvents { caps["automationEvents"] = .bool(value) }
			if let value = hello.capabilities.automationProjectHistory { caps["automationProjectHistory"] = .bool(value) }
			if let value = hello.capabilities.automationCron { caps["automationCron"] = .bool(value) }
			if let value = hello.capabilities.taskOutput { caps["taskOutput"] = .bool(value) }
			if let value = hello.capabilities.fileManagement { caps["fileManagement"] = .bool(value) }
			if let value = hello.capabilities.messageVersions { caps["messageVersions"] = .bool(value) }
			if let value = hello.capabilities.queueEditing { caps["queueEditing"] = .bool(value) }
			if let value = hello.capabilities.teamMembers { caps["teamMembers"] = .bool(value) }
			if let value = hello.capabilities.teamManagement { caps["teamManagement"] = .bool(value) }
			if let value = hello.capabilities.teamAttachments { caps["teamAttachments"] = .bool(value) }
			if let value = hello.capabilities.batchCreate { caps["batchCreate"] = .bool(value) }
			if let value = hello.capabilities.batchConfiguration { caps["batchConfiguration"] = .bool(value) }
			if let value = hello.capabilities.automationManagement { caps["automationManagement"] = .bool(value) }
			if let value = hello.capabilities.toolResult { caps["toolResult"] = .bool(value) }
			if let value = hello.capabilities.approvals { caps["approvals"] = .bool(value) }
			if let value = hello.capabilities.gitDiff { caps["gitDiff"] = .bool(value) }
			if let value = hello.capabilities.terminal { caps["terminal"] = .bool(value) }
			if let value = hello.capabilities.screen { caps["screen"] = .bool(value) }
			if let value = hello.capabilities.input { caps["input"] = .bool(value) }
			if let value = hello.capabilities.automations { caps["automations"] = .bool(value) }
			if let value = hello.capabilities.memory { caps["memory"] = .bool(value) }
			if let value = hello.capabilities.resources { caps["resources"] = .bool(value) }
			if let value = hello.capabilities.activity { caps["activity"] = .bool(value) }
			if let value = hello.capabilities.knowledge { caps["knowledge"] = .bool(value) }
			if let value = hello.capabilities.teams { caps["teams"] = .bool(value) }
			if let value = hello.capabilities.batchTasks { caps["batchTasks"] = .bool(value) }
			if let value = hello.capabilities.chunkedUploads { caps["chunkedUploads"] = .bool(value) }
			if let value = hello.capabilities.sessionSearch { caps["sessionSearch"] = .bool(value) }
			if let value = hello.capabilities.sessionTags { caps["sessionTags"] = .bool(value) }
			if let value = hello.capabilities.advancedSearch { caps["advancedSearch"] = .bool(value) }
			if let value = hello.capabilities.sessionQueue { caps["sessionQueue"] = .bool(value) }
			if let value = hello.capabilities.workspaceAdmin { caps["workspaceAdmin"] = .bool(value) }
			fields["capabilities"] = .object(caps)
			fields["connectionId"] = .string(hello.connectionId)
			fields["identityKey"] = .string(hello.identityKey)
			fields["ephemeralKey"] = .string(hello.ephemeralKey)
		case let .helloAck(ack):
			fields["protocolVersion"] = .number(Double(remoteProtocolVersion))
			fields["connectionId"] = .string(ack.connectionId)
			fields["peerDeviceId"] = .string(ack.peerDeviceId)
			fields["peerIdentityKey"] = .string(ack.peerIdentityKey)
			fields["peerEphemeralKey"] = .string(ack.peerEphemeralKey)
		case let .pairingPending(pending):
			fields["connectionId"] = .string(pending.connectionId)
			fields["peerDeviceId"] = .string(pending.peerDeviceId)
			fields["peerIdentityKey"] = .string(pending.peerIdentityKey)
		case let .peerStatus(online):
			fields["online"] = .bool(online)
		case let .sealed(sealed):
			fields["nonce"] = .string(sealed.nonce)
			fields["ciphertext"] = .string(sealed.ciphertext)
		case let .request(request):
			fields["requestId"] = .string(request.requestId)
			fields["method"] = .string(request.method.rawValue)
			if let sessionId = request.sessionId { fields["sessionId"] = .string(sessionId) }
			if let payload = request.payload { fields["payload"] = payload }
		case let .response(response):
			fields["requestId"] = .string(response.requestId)
			fields["success"] = .bool(response.success)
			if let payload = response.payload { fields["payload"] = payload }
			if let error = response.error {
				fields["error"] = [
					"code": .string(error.code.rawValue),
					"message": .string(error.message),
					"retryable": .bool(error.retryable),
				]
			}
		case let .event(event):
			fields["eventId"] = .string(event.eventId)
			fields["sequence"] = .number(Double(event.sequence))
			fields["name"] = .string(event.name.rawValue)
			if let sessionId = event.sessionId { fields["sessionId"] = .string(sessionId) }
			if let payload = event.payload { fields["payload"] = payload }
		case let .ack(sequence):
			fields["sequence"] = .number(Double(sequence))
		case let .resume(lastEventSequence):
			fields["lastEventSequence"] = .number(Double(lastEventSequence))
		}
		return .object(fields)
	}

	/// One newline-terminated JSON line, as `encodeRemoteFrame` produces.
	public func encodedLine() -> String {
		json.serialized() + "\n"
	}
}
