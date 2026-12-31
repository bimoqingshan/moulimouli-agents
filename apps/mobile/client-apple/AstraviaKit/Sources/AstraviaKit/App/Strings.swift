import Foundation

/// All user-visible copy. The text lives in `Resources/Localizable.xcstrings`
/// (English and Simplified Chinese) and follows the system language; every
/// accessor here is only a key into that catalog.
public enum L10n {
	public static let appName = "MouliMouli"

	/// Where lookups resolve, and the locale that picks plural forms. Tests pin
	/// one language with `pin(language:)`.
	static var bundle = Bundle.module
	static var locale = Locale.current

	/// Forces one `.lproj` (e.g. "en", "zh-Hans"); `nil` goes back to the system language.
	static func pin(language: String?) {
		bundle = language
			.flatMap { Bundle.module.path(forResource: $0, ofType: "lproj") }
			.flatMap(Bundle.init(path:)) ?? .module
		locale = language.map(Locale.init(identifier:)) ?? .current
	}

	public enum DesktopSettings {
		public static var unavailable: String { tr("desktopSettings.unavailable") }
		public static var cancelled: String { tr("desktopSettings.cancelled") }
		public static var conflict: String { tr("desktopSettings.conflict") }
		public static var failed: String { tr("desktopSettings.failed") }
		public static var invalid: String { tr("desktopSettings.invalid") }
		public static var reload: String { tr("desktopSettings.reload") }
		public static var approval: String { tr("desktopSettings.approval") }
		public static var loading: String { tr("desktopSettings.loading") }
		public static var wait: String { tr("desktopSettings.wait") }
	}

	public enum KnowledgeSettings {
		public static var title: String { tr("knowledgeSettings.title") }
		public static var enable: String { tr("knowledgeSettings.enable") }
		public static var interval: String { tr("knowledgeSettings.interval") }
		public static var manual: String { tr("knowledgeSettings.manual") }
		public static var minutes: String { tr("knowledgeSettings.minutes") }
		public static var concurrency: String { tr("knowledgeSettings.concurrency") }
		public static var scope: String { tr("knowledgeSettings.scope") }
		public static var model: String { tr("knowledgeSettings.model") }
		public static var none: String { tr("knowledgeSettings.none") }
		public static var reasoning: String { tr("knowledgeSettings.reasoning") }
		public static var automatic: String { tr("knowledgeSettings.automatic") }
		public static var unavailable: String { tr("knowledgeSettings.unavailable") }
		public static var test: String { tr("knowledgeSettings.test") }
		public static var cost: String { tr("knowledgeSettings.cost") }
		public static var passed: String { tr("knowledgeSettings.passed") }
		public static var failed: String { tr("knowledgeSettings.failed") }
	}

	public enum TaskNotifications {
		public static var destinations: String { tr("taskNotifications.destinations") }
		public static var useTemplate: String { tr("taskNotifications.useTemplate") }
		public static var defaultTemplate: String { tr("taskNotifications.defaultTemplate") }
		public static var loading: String { tr("taskNotifications.loading") }
		public static var title: String { tr("taskNotifications.title") }
		public static var editHint: String { tr("taskNotifications.editHint") }
		public static var disabled: String { tr("taskNotifications.disabled") }
		public static var empty: String { tr("taskNotifications.empty") }
		public static var removeMissing: String { tr("taskNotifications.removeMissing") }
		public static var delivery: String { tr("taskNotifications.delivery") }
		public static var event: String { tr("taskNotifications.event") }
		public static var template: String { tr("taskNotifications.template") }
		public static var limit: String { tr("taskNotifications.limit") }
		public static var variables: String { tr("taskNotifications.variables") }
	}

	public enum Integrations {
		public static var title: String { tr("integrations.title") }
		public static var plugins: String { tr("integrations.plugins") }
		public static var mcp: String { tr("integrations.mcp") }
		public static var providers: String { tr("integrations.providers") }
		public static var reload: String { tr("integrations.reload") }
		public static var discover: String { tr("integrations.discover") }
		public static var test: String { tr("integrations.test") }
		public static var install: String { tr("integrations.install") }
		public static var addMCP: String { tr("integrations.addMCP") }
		public static var addProvider: String { tr("integrations.addProvider") }
		public static var configure: String { tr("integrations.configure") }
		public static var approval: String { tr("integrations.approval") }
		public static var empty: String { tr("integrations.empty") }
		public static var refresh: String { tr("integrations.refresh") }
		public static var remove: String { tr("integrations.remove") }
		public static var removeWarning: String { tr("integrations.removeWarning") }
		public static var current: String { tr("integrations.current") }
		public static var enabled: String { tr("integrations.enabled") }
		public static var setDefault: String { tr("integrations.setDefault") }
		public static var actions: String { tr("integrations.actions") }
		public static var opened: String { tr("integrations.opened") }
		public static var failed: String { tr("integrations.failed") }
		public static var reloaded: String { tr("integrations.reloaded") }
		public static var tools: String { tr("integrations.tools") }
		public static var discovered: String { tr("integrations.discovered") }
		public static var reachable: String { tr("integrations.reachable") }
		public static var identifier: String { tr("integrations.identifier") }
		public static var name: String { tr("integrations.name") }
		public static var type: String { tr("integrations.type") }
		public static var url: String { tr("integrations.url") }
		public static var keepURL: String { tr("integrations.keepURL") }
		public static var urlHint: String { tr("integrations.urlHint") }
		public static var locked: String { tr("integrations.locked") }
		public static var models: String { tr("integrations.models") }
		public static var clearsDefault: String { tr("integrations.clearsDefault") }
		public static var timeout: String { tr("integrations.timeout") }
		public static var mcpID: String { tr("integrations.mcpID") }
		public static var providerID: String { tr("integrations.providerID") }
		public static var nameHint: String { tr("integrations.nameHint") }
		public static var timeoutHint: String { tr("integrations.timeoutHint") }
		public static var modelsHint: String { tr("integrations.modelsHint") }
	}

	public enum Terminal {
		public static var title: String { tr("terminal.title") }
		public static var warning: String { tr("terminal.warning") }
		public static var open: String { tr("terminal.open") }
		public static var waiting: String { tr("terminal.waiting") }
		public static var closing: String { tr("terminal.closing") }
		public static var end: String { tr("terminal.end") }
		public static var endWarning: String { tr("terminal.endWarning") }
		public static var closed: String { tr("terminal.closed") }
		public static var busy: String { tr("terminal.busy") }
		public static var failed: String { tr("terminal.failed") }
		public static var disconnected: String { tr("terminal.disconnected") }
		public static var exited: String { tr("terminal.exited") }
		public static var columns: String { tr("terminal.columns") }
		public static var fixed: String { tr("terminal.fixed") }
		public static var truncated: String { tr("terminal.truncated") }
		public static var interrupt: String { tr("terminal.interrupt") }
		public static var tab: String { tr("terminal.tab") }
		public static var up: String { tr("terminal.up") }
		public static var down: String { tr("terminal.down") }
		public static var backspace: String { tr("terminal.backspace") }
		public static var input: String { tr("terminal.input") }
		public static var raw: String { tr("terminal.raw") }
		public static var enter: String { tr("terminal.enter") }
		public static var limit: String { tr("terminal.limit") }
		public static var local: String { tr("terminal.local") }
		public static var helper: String { tr("terminal.helper") }
		public static var tty: String { tr("terminal.tty") }
	}

	public enum Diagnostics {
		public static var length: String { tr("diagnostics.length") }
		public static var called: String { tr("diagnostics.called") }
		public static var queued: String { tr("diagnostics.queued") }
		public static var title: String { tr("diagnostics.title") }
		public static var requests: String { tr("diagnostics.requests") }
		public static var tools: String { tr("diagnostics.tools") }
		public static var workflows: String { tr("diagnostics.workflows") }
		public static var pending: String { tr("diagnostics.pending") }
		public static var ok: String { tr("diagnostics.ok") }
		public static var error: String { tr("diagnostics.error") }
		public static var total: String { tr("diagnostics.total") }
		public static var recent: String { tr("diagnostics.recent") }
		public static var history: String { tr("diagnostics.history") }
		public static var live: String { tr("diagnostics.live") }
		public static var empty: String { tr("diagnostics.empty") }
		public static var failed: String { tr("diagnostics.failed") }
		public static var stopFailed: String { tr("diagnostics.stopFailed") }
		public static var interrupt: String { tr("diagnostics.interrupt") }
		public static var input: String { tr("diagnostics.input") }
		public static var output: String { tr("diagnostics.output") }
		public static var cacheRead: String { tr("diagnostics.cacheRead") }
		public static var cacheWrite: String { tr("diagnostics.cacheWrite") }
		public static var stop: String { tr("diagnostics.stop") }
		public static var filter: String { tr("diagnostics.filter") }
		public static var noMatches: String { tr("diagnostics.noMatches") }
		public static var ms: String { tr("diagnostics.ms") }
		public static var progress: String { tr("diagnostics.progress") }
		public static var unavailable: String { tr("diagnostics.unavailable") }
	}

	public enum SSH {
		public static var connected: String { tr("ssh.connected") }
		public static var disconnected: String { tr("ssh.disconnected") }
		public static var unverifiable: String { tr("ssh.unverifiable") }
		public static var active: String { tr("ssh.active") }
		public static var reconnecting: String { tr("ssh.reconnecting") }
		public static var failed: String { tr("ssh.failed") }
		public static var addHost: String { tr("ssh.addHost") }
		public static var editHost: String { tr("ssh.editHost") }
		public static var addProject: String { tr("ssh.addProject") }
		public static var openForward: String { tr("ssh.openForward") }
		public static var security: String { tr("ssh.security") }
		public static var empty: String { tr("ssh.empty") }
		public static var bound: String { tr("ssh.bound") }
		public static var remove: String { tr("ssh.remove") }
		public static var removeWarning: String { tr("ssh.removeWarning") }
		public static var stop: String { tr("ssh.stop") }
		public static var projects: String { tr("ssh.projects") }
		public static var test: String { tr("ssh.test") }
		public static var plugin: String { tr("ssh.plugin") }
		public static var success: String { tr("ssh.success") }
		public static var failure: String { tr("ssh.failure") }
		public static var label: String { tr("ssh.label") }
		public static var target: String { tr("ssh.target") }
		public static var port: String { tr("ssh.port") }
		public static var locked: String { tr("ssh.locked") }
		public static var hostHint: String { tr("ssh.hostHint") }
		public static var path: String { tr("ssh.path") }
		public static var optionalLabel: String { tr("ssh.optionalLabel") }
		public static var pathHint: String { tr("ssh.pathHint") }
		public static var remotePort: String { tr("ssh.remotePort") }
		public static var localPort: String { tr("ssh.localPort") }
		public static var forwardHint: String { tr("ssh.forwardHint") }
		public static var title: String { tr("ssh.title") }
		public static var duplicate: String { tr("ssh.duplicate") }
		public static var inUse: String { tr("ssh.inUse") }
	}

	public enum CloudWorkspace {
		public static var title: String { tr("cloudWorkspace.title") }
		public static var all: String { tr("cloudWorkspace.all") }
		public static var create: String { tr("cloudWorkspace.create") }
		public static var edit: String { tr("cloudWorkspace.edit") }
		public static var remove: String { tr("cloudWorkspace.remove") }
		public static var removeWarning: String { tr("cloudWorkspace.removeWarning") }
		public static var name: String { tr("cloudWorkspace.name") }
		public static var instructions: String { tr("cloudWorkspace.instructions") }
		public static var limits: String { tr("cloudWorkspace.limits") }
		public static var hint: String { tr("cloudWorkspace.hint") }
		public static var move: String { tr("cloudWorkspace.move") }
		public static var moveOut: String { tr("cloudWorkspace.moveOut") }
		public static var moveHint: String { tr("cloudWorkspace.moveHint") }
		public static var ungrouped: String { tr("cloudWorkspace.ungrouped") }
		public static var unknown: String { tr("cloudWorkspace.unknown") }
		public static var more: String { tr("cloudWorkspace.more") }
		public static var loadFailed: String { tr("cloudWorkspace.loadFailed") }
		public static var loadChat: String { tr("cloudWorkspace.loadChat") }
		public static var failed: String { tr("cloudWorkspace.failed") }
		public static var conflict: String { tr("cloudWorkspace.conflict") }
		public static var confirm: String { tr("cloudWorkspace.confirm") }
		public static var change: String { tr("cloudWorkspace.change") }
		public static var unavailable: String { tr("cloudWorkspace.unavailable") }
	}

	public enum ProjectFiles {
		public static var title: String { tr("projectFiles.title") }
		public static var create: String { tr("projectFiles.create") }
		public static var add: String { tr("projectFiles.add") }
		public static var importFile: String { tr("projectFiles.importFile") }
		public static var chooseAsset: String { tr("projectFiles.chooseAsset") }
		public static var assetSearch: String { tr("projectFiles.assetSearch") }
		public static var noAssets: String { tr("projectFiles.noAssets") }
		public static var moreAssets: String { tr("projectFiles.moreAssets") }
		public static var search: String { tr("projectFiles.search") }
		public static var noMatches: String { tr("projectFiles.noMatches") }
		public static var noFiles: String { tr("projectFiles.noFiles") }
		public static var path: String { tr("projectFiles.path") }
		public static var pathHint: String { tr("projectFiles.pathHint") }
		public static var invalidPath: String { tr("projectFiles.invalidPath") }
		public static var text: String { tr("projectFiles.text") }
		public static var asset: String { tr("projectFiles.asset") }
		public static var textHint: String { tr("projectFiles.textHint") }
		public static var emptyText: String { tr("projectFiles.emptyText") }
		public static var open: String { tr("projectFiles.open") }
		public static var editPath: String { tr("projectFiles.editPath") }
		public static var remove: String { tr("projectFiles.remove") }
		public static var removeText: String { tr("projectFiles.removeText") }
		public static var removeAsset: String { tr("projectFiles.removeAsset") }
		public static var removeWorkspace: String { tr("projectFiles.removeWorkspace") }
		public static var attach: String { tr("projectFiles.attach") }
		public static var attachHint: String { tr("projectFiles.attachHint") }
		public static var wrongChat: String { tr("projectFiles.wrongChat") }
		public static var uploadHint: String { tr("projectFiles.uploadHint") }
		public static var linkHint: String { tr("projectFiles.linkHint") }
		public static var importFailed: String { tr("projectFiles.importFailed") }
		public static var unavailable: String { tr("projectFiles.unavailable") }
		public static var missing: String { tr("projectFiles.missing") }
		public static var conflict: String { tr("projectFiles.conflict") }
		public static var duplicate: String { tr("projectFiles.duplicate") }
		public static var copy: String { tr("projectFiles.copy") }
		public static var invalid: String { tr("projectFiles.invalid") }
		public static var failed: String { tr("projectFiles.failed") }
		public static var changed: String { tr("projectFiles.changed") }
	}

	public enum CloudGit {
		public static var blockedPath: String { tr("cloudGit.blockedPath") }
		public static var blockedSize: String { tr("cloudGit.blockedSize") }
		public static var title: String { tr("cloudGit.title") }
		public static var changes: String { tr("cloudGit.changes") }
		public static var clean: String { tr("cloudGit.clean") }
		public static var assets: String { tr("cloudGit.assets") }
		public static var history: String { tr("cloudGit.history") }
		public static var noHistory: String { tr("cloudGit.noHistory") }
		public static var commit: String { tr("cloudGit.commit") }
		public static var message: String { tr("cloudGit.message") }
		public static var invalidMessage: String { tr("cloudGit.invalidMessage") }
		public static var warning: String { tr("cloudGit.warning") }
		public static var committed: String { tr("cloudGit.committed") }
		public static var exportBundle: String { tr("cloudGit.exportBundle") }
		public static var exportWarning: String { tr("cloudGit.exportWarning") }
		public static var shareBundle: String { tr("cloudGit.shareBundle") }
		public static var added: String { tr("cloudGit.added") }
		public static var modified: String { tr("cloudGit.modified") }
		public static var deleted: String { tr("cloudGit.deleted") }
		public static var before: String { tr("cloudGit.before") }
		public static var after: String { tr("cloudGit.after") }
		public static var empty: String { tr("cloudGit.empty") }
		public static var copy: String { tr("cloudGit.copy") }
		public static var copyHint: String { tr("cloudGit.copyHint") }
		public static var restored: String { tr("cloudGit.restored") }
		public static var invalid: String { tr("cloudGit.invalid") }
		public static var tooLarge: String { tr("cloudGit.tooLarge") }
		public static var stale: String { tr("cloudGit.stale") }
		public static var failed: String { tr("cloudGit.failed") }
		public static var removeWorkspace: String { tr("cloudGit.removeWorkspace") }
		public static var deleteConflict: String { tr("cloudGit.deleteConflict") }
	}

	public enum CloudScript {
		public static var auth: String { tr("cloudScript.auth") }
		public static var invalid: String { tr("cloudScript.invalid") }
		public static var title: String { tr("cloudScript.title") }
		public static var run: String { tr("cloudScript.run") }
		public static var rerun: String { tr("cloudScript.rerun") }
		public static var running: String { tr("cloudScript.running") }
		public static var stop: String { tr("cloudScript.stop") }
		public static var stopped: String { tr("cloudScript.stopped") }
		public static var version: String { tr("cloudScript.version") }
		public static var limits: String { tr("cloudScript.limits") }
		public static var input: String { tr("cloudScript.input") }
		public static var invalidInput: String { tr("cloudScript.invalidInput") }
		public static var inputs: String { tr("cloudScript.inputs") }
		public static var choose: String { tr("cloudScript.choose") }
		public static var noFiles: String { tr("cloudScript.noFiles") }
		public static var example: String { tr("cloudScript.example") }
		public static var exampleCode: String { tr("cloudScript.exampleCode") }
		public static var confirm: String { tr("cloudScript.confirm") }
		public static var ok: String { tr("cloudScript.ok") }
		public static var compileError: String { tr("cloudScript.compileError") }
		public static var runtimeError: String { tr("cloudScript.runtimeError") }
		public static var timeout: String { tr("cloudScript.timeout") }
		public static var memoryLimit: String { tr("cloudScript.memoryLimit") }
		public static var stdout: String { tr("cloudScript.stdout") }
		public static var stderr: String { tr("cloudScript.stderr") }
		public static var empty: String { tr("cloudScript.empty") }
		public static var truncated: String { tr("cloudScript.truncated") }
		public static var save: String { tr("cloudScript.save") }
		public static var saved: String { tr("cloudScript.saved") }
		public static var nul: String { tr("cloudScript.nul") }
		public static var conflict: String { tr("cloudScript.conflict") }
		public static var busy: String { tr("cloudScript.busy") }
		public static var unavailable: String { tr("cloudScript.unavailable") }
		public static var failed: String { tr("cloudScript.failed") }
	}

	public enum CloudSchedules {
		public static var title: String { tr("cloudSchedules.title") }
		public static var unread: String { tr("cloudSchedules.unread") }
		public static var schedule: String { tr("cloudSchedules.schedule") }
		public static var create: String { tr("cloudSchedules.create") }
		public static var created: String { tr("cloudSchedules.created") }
		public static var name: String { tr("cloudSchedules.name") }
		public static var invalidName: String { tr("cloudSchedules.invalidName") }
		public static var start: String { tr("cloudSchedules.start") }
		public static var future: String { tr("cloudSchedules.future") }
		public static var repeatCycle: String { tr("cloudSchedules.repeatCycle") }
		public static var once: String { tr("cloudSchedules.once") }
		public static var daily: String { tr("cloudSchedules.daily") }
		public static var weekly: String { tr("cloudSchedules.weekly") }
		public static var confirmation: String { tr("cloudSchedules.confirmation") }
		public static var note: String { tr("cloudSchedules.note") }
		public static var empty: String { tr("cloudSchedules.empty") }
		public static var paused: String { tr("cloudSchedules.paused") }
		public static var completed: String { tr("cloudSchedules.completed") }
		public static var active: String { tr("cloudSchedules.active") }
		public static var running: String { tr("cloudSchedules.running") }
		public static var pause: String { tr("cloudSchedules.pause") }
		public static var resume: String { tr("cloudSchedules.resume") }
		public static var reschedule: String { tr("cloudSchedules.reschedule") }
		public static var deleteTask: String { tr("cloudSchedules.deleteTask") }
		public static var deleteConfirm: String { tr("cloudSchedules.deleteConfirm") }
		public static var deleteConflict: String { tr("cloudSchedules.deleteConflict") }
		public static var disabled: String { tr("cloudSchedules.disabled") }
		public static var limit: String { tr("cloudSchedules.limit") }
		public static var conflict: String { tr("cloudSchedules.conflict") }
		public static var unavailable: String { tr("cloudSchedules.unavailable") }
		public static var auth: String { tr("cloudSchedules.auth") }
		public static var invalid: String { tr("cloudSchedules.invalid") }
		public static var failed: String { tr("cloudSchedules.failed") }
		public static var history: String { tr("cloudSchedules.history") }
		public static var noHistory: String { tr("cloudSchedules.noHistory") }
		public static var noInput: String { tr("cloudSchedules.noInput") }
		public static var scheduled: String { tr("cloudSchedules.scheduled") }
		public static var next: String { tr("cloudSchedules.next") }
		public static var started: String { tr("cloudSchedules.started") }
		public static var stale: String { tr("cloudSchedules.stale") }
		public static var interrupted: String { tr("cloudSchedules.interrupted") }
		public static var busy: String { tr("cloudSchedules.busy") }
		public static var unavailableRun: String { tr("cloudSchedules.unavailableRun") }
		public static var readFailed: String { tr("cloudSchedules.readFailed") }
	}

	public enum SchedulePush {
		public static var removed: String { tr("schedulePush.removed") }
		public static var title: String { tr("schedulePush.title") }
		public static var detail: String { tr("schedulePush.detail") }
		public static var permission: String { tr("schedulePush.permission") }
		public static var unavailable: String { tr("schedulePush.unavailable") }
		public static var failed: String { tr("schedulePush.failed") }
		public static var limit: String { tr("schedulePush.limit") }
		public static var removeFailed: String { tr("schedulePush.removeFailed") }
		public static var removeAgain: String { tr("schedulePush.removeAgain") }
		public static var completed: String { tr("schedulePush.completed") }
		public static var failedTask: String { tr("schedulePush.failedTask") }
		public static var view: String { tr("schedulePush.view") }
		public static var missing: String { tr("schedulePush.missing") }
		public static var offline: String { tr("schedulePush.offline") }
	}

	public enum IncomingShare {
		public static var title: String { tr("incomingShare.title") }
		public static var explain: String { tr("incomingShare.explain") }
		public static var save: String { tr("incomingShare.save") }
		public static var failed: String { tr("incomingShare.failed") }
		public static var loadError: String { tr("incomingShare.loadError") }
		public static var removeError: String { tr("incomingShare.removeError") }
		public static var retryRemoval: String { tr("incomingShare.retryRemoval") }
		public static var offline: String { tr("incomingShare.offline") }
		public static var cloud: String { tr("incomingShare.cloud") }
		public static var computer: String { tr("incomingShare.computer") }
		public static var later: String { tr("incomingShare.later") }
		public static var discard: String { tr("incomingShare.discard") }
		public static var connect: String { tr("incomingShare.connect") }
		public static var busy: String { tr("incomingShare.busy") }
	}

	public enum Approvals {
		public static var title: String { tr("approvals.title") }
		public static var sandbox: String { tr("approvals.sandbox") }
		public static var action: String { tr("approvals.action") }
		public static var mcp: String { tr("approvals.mcp") }
		public static var desktopOnly: String { tr("approvals.desktopOnly") }
		public static var scope: String { tr("approvals.scope") }
		public static var target: String { tr("approvals.target") }
		public static var approve: String { tr("approvals.approve") }
		public static var submit: String { tr("approvals.submit") }
		public static var deny: String { tr("approvals.deny") }
		public static var empty: String { tr("approvals.empty") }
		public static var invalid: String { tr("approvals.invalid") }
		public static var loadError: String { tr("approvals.loadError") }
		public static var sendError: String { tr("approvals.sendError") }
		public static var required: String { tr("approvals.required") }
		public static var yes: String { tr("approvals.yes") }
		public static var no: String { tr("approvals.no") }
		public static var unset: String { tr("approvals.unset") }
		public static var safety: String { tr("approvals.safety") }
		public static var expires: String { tr("approvals.expires") }
		public static var range: String { tr("approvals.range") }
		public static var setup: String { tr("approvals.setup") }
	}

	public enum Push {
		public static var title: String { tr("push.title") }
		public static var detail: String { tr("push.detail") }
		public static var permission: String { tr("push.permission") }
		public static var unavailable: String { tr("push.unavailable") }
		public static var connect: String { tr("push.connect") }
		public static var failed: String { tr("push.failed") }
		public static var removeFailed: String { tr("push.removeFailed") }
		public static var pending: String { tr("push.pending") }
		public static var waiting: String { tr("push.waiting") }
		public static var approval: String { tr("push.approval") }
		public static var completed: String { tr("push.completed") }
		public static var failedTask: String { tr("push.failedTask") }
	}

	public enum ToolOutput {
		public static var open: String { tr("toolOutput.open") }
		public static var search: String { tr("toolOutput.search") }
		public static var copy: String { tr("toolOutput.copy") }
		public static var empty: String { tr("toolOutput.empty") }
		public static var none: String { tr("toolOutput.none") }
		public static var tooLarge: String { tr("toolOutput.tooLarge") }
		public static var missing: String { tr("toolOutput.missing") }
		public static var error: String { tr("toolOutput.error") }
		public static var copyError: String { tr("toolOutput.copyError") }
	}

	public enum CloudDocument {
		public static func read(_ count: Int) -> String { tr("cloudDocument.read \(count)") }
		public static func partial(_ count: Int) -> String { tr("cloudDocument.partial \(count)") }
		public static var noText: String { tr("cloudDocument.noText") }
		public static var unreadable: String { tr("cloudDocument.unreadable") }
		public static var tooLarge: String { tr("cloudDocument.tooLarge") }
		public static var busy: String { tr("cloudDocument.busy") }
		public static var unsupported: String { tr("cloudDocument.unsupported") }
		public static var unavailable: String { tr("cloudDocument.unavailable") }
		public static var preview: String { tr("cloudDocument.preview") }
	}

	public enum Scheduled {
		public static func missedCount(_ count: Int) -> String { tr("scheduled.missedCount \(count)") }
		public static var edit: String { tr("scheduled.edit") }
		public static var history: String { tr("scheduled.history") }
		public static var noHistory: String { tr("scheduled.noHistory") }
		public static var more: String { tr("scheduled.more") }
		public static var historyFailed: String { tr("scheduled.historyFailed") }
		public static var conflict: String { tr("scheduled.conflict") }
		public static var keepSchedule: String { tr("scheduled.keepSchedule") }
		public static var keepProject: String { tr("scheduled.keepProject") }
		public static var success: String { tr("scheduled.success") }
		public static var failed: String { tr("scheduled.failed") }
		public static var aborted: String { tr("scheduled.aborted") }
		public static var skipped: String { tr("scheduled.skipped") }
		public static var missed: String { tr("scheduled.missed") }
		public static var prior: String { tr("scheduled.prior") }
		public static var checkFailed: String { tr("scheduled.checkFailed") }
		public static var sleep: String { tr("scheduled.sleep") }
		public static var offline: String { tr("scheduled.offline") }
		public static var unknown: String { tr("scheduled.unknown") }
		public static var openSession: String { tr("scheduled.openSession") }
		public static var once: String { tr("scheduled.once") }
		public static var project: String { tr("scheduled.project") }
		public static var missing: String { tr("scheduled.missing") }
		public static var localTime: String { tr("scheduled.localTime") }
		public static var desktopTime: String { tr("scheduled.desktopTime") }
		public static var permission: String { tr("scheduled.permission") }
		public static var saveFailed: String { tr("scheduled.saveFailed") }
		public static var invalidTime: String { tr("scheduled.invalidTime") }
		public static var intervalRange: String { tr("scheduled.intervalRange") }
		public static var nameLimit: String { tr("scheduled.nameLimit") }
		public static var schedule: String { tr("scheduled.schedule") }
		public static var invalidDate: String { tr("scheduled.invalidDate") }
	}

	public enum BatchEditor {
		public static var edit: String { tr("batchEditor.edit") }
		public static var append: String { tr("batchEditor.append") }
		public static var editHint: String { tr("batchEditor.editHint") }
		public static var timeout: String { tr("batchEditor.timeout") }
		public static var patterns: String { tr("batchEditor.patterns") }
		public static var patternHint: String { tr("batchEditor.patternHint") }
		public static var notify: String { tr("batchEditor.notify") }
		public static var skills: String { tr("batchEditor.skills") }
		public static var model: String { tr("batchEditor.model") }
		public static var defaultModel: String { tr("batchEditor.defaultModel") }
		public static var inherit: String { tr("batchEditor.inherit") }
		public static var optionsFailed: String { tr("batchEditor.optionsFailed") }
		public static var updateFailed: String { tr("batchEditor.updateFailed") }
		public static var retryFailed: String { tr("batchEditor.retryFailed") }
		public static var resetFailed: String { tr("batchEditor.resetFailed") }
		public static var retryWarning: String { tr("batchEditor.retryWarning") }
		public static var resetWarning: String { tr("batchEditor.resetWarning") }
		public static var resumeText: String { tr("batchEditor.resumeText") }
		public static var instructions: String { tr("batchEditor.instructions") }
		public static var recoverFailed: String { tr("batchEditor.recoverFailed") }
		public static var title: String { tr("batchEditor.title") }
		public static var create: String { tr("batchEditor.create") }
		public static var name: String { tr("batchEditor.name") }
		public static var invalidName: String { tr("batchEditor.invalidName") }
		public static var folders: String { tr("batchEditor.folders") }
		public static var empty: String { tr("batchEditor.empty") }
		public static var intro: String { tr("batchEditor.intro") }
		public static var parallel: String { tr("batchEditor.parallel") }
		public static var sandbox: String { tr("batchEditor.sandbox") }
		public static var full: String { tr("batchEditor.full") }
		public static var warning: String { tr("batchEditor.warning") }
		public static var taken: String { tr("batchEditor.taken") }
		public static var failed: String { tr("batchEditor.failed") }
	}

	public enum TeamEditor {
		public static var createTeam: String { tr("teamEditor.createTeam") }
		public static var manageTeam: String { tr("teamEditor.manageTeam") }
		public static var createAgent: String { tr("teamEditor.createAgent") }
		public static var editAgent: String { tr("teamEditor.editAgent") }
		public static var agentHint: String { tr("teamEditor.agentHint") }
		public static var name: String { tr("teamEditor.name") }
		public static var handle: String { tr("teamEditor.handle") }
		public static var details: String { tr("teamEditor.details") }
		public static var retries: String { tr("teamEditor.retries") }
		public static var deleteTeam: String { tr("teamEditor.deleteTeam") }
		public static var teamWarning: String { tr("teamEditor.teamWarning") }
		public static var deleteAgent: String { tr("teamEditor.deleteAgent") }
		public static var agentWarning: String { tr("teamEditor.agentWarning") }
		public static var willDelete: String { tr("teamEditor.willDelete") }
		public static var newLeader: String { tr("teamEditor.newLeader") }
		public static var sendFailed: String { tr("teamEditor.sendFailed") }
		public static var title: String { tr("teamEditor.title") }
		public static var add: String { tr("teamEditor.add") }
		public static var empty: String { tr("teamEditor.empty") }
		public static var remove: String { tr("teamEditor.remove") }
		public static var responsibility: String { tr("teamEditor.responsibility") }
		public static var hint: String { tr("teamEditor.hint") }
		public static var lead: String { tr("teamEditor.lead") }
		public static var missing: String { tr("teamEditor.missing") }
		public static var copy: String { tr("teamEditor.copy") }
		public static var reference: String { tr("teamEditor.reference") }
		public static var copyHint: String { tr("teamEditor.copyHint") }
		public static var confirm: String { tr("teamEditor.confirm") }
		public static var confirmAction: String { tr("teamEditor.confirmAction") }
		public static var removal: String { tr("teamEditor.removal") }
		public static var deletesCopy: String { tr("teamEditor.deletesCopy") }
		public static var conflict: String { tr("teamEditor.conflict") }
		public static var failed: String { tr("teamEditor.failed") }
	}

	public enum FollowUp {
		public static var earlier: String { tr("followUp.earlier") }
		public static var later: String { tr("followUp.later") }
		public static var recall: String { tr("followUp.recall") }
		public static var occupied: String { tr("followUp.occupied") }
		public static var desktop: String { tr("followUp.desktop") }
		public static var uncertain: String { tr("followUp.uncertain") }
	}

	public enum Versions {
		public static var title: String { tr("versions.title") }
		public static var caption: String { tr("versions.caption") }
		public static var empty: String { tr("versions.empty") }
		public static var older: String { tr("versions.older") }
		public static var edit: String { tr("versions.edit") }
		public static var fork: String { tr("versions.fork") }
		public static var previous: String { tr("versions.previous") }
		public static var next: String { tr("versions.next") }
		public static var editor: String { tr("versions.editor") }
		public static var send: String { tr("versions.send") }
		public static var keep: String { tr("versions.keep") }
		public static var protected: String { tr("versions.protected") }
		public static var busy: String { tr("versions.busy") }
		public static var conflict: String { tr("versions.conflict") }
		public static var failed: String { tr("versions.failed") }
		public static var refresh: String { tr("versions.refresh") }
		public static var limit: String { tr("versions.limit") }
	}

	public enum ProjectTools {
		public static func missingSources(_ count: Int) -> String { tr("projectTools.missingSources \(count)") }
		public static var choose: String { tr("projectTools.choose") }
		public static var chooseHint: String { tr("projectTools.chooseHint") }
		public static var importZip: String { tr("projectTools.importZip") }
		public static var importHint: String { tr("projectTools.importHint") }
		public static var exportZip: String { tr("projectTools.exportZip") }
		public static var exportHint: String { tr("projectTools.exportHint") }
		public static var pr: String { tr("projectTools.pr") }
		public static var prNumber: String { tr("projectTools.prNumber") }
		public static var prHint: String { tr("projectTools.prHint") }
		public static var working: String { tr("projectTools.working") }
		public static var finished: String { tr("projectTools.finished") }
		public static var stopped: String { tr("projectTools.stopped") }
		public static func applied(_ count: Int) -> String { tr("projectTools.applied \(count)") }
		public static func unresolved(_ count: Int) -> String { tr("projectTools.unresolved \(count)") }
		public static var title: String { tr("projectTools.title") }
		public static var access: String { tr("projectTools.access") }
		public static var offline: String { tr("projectTools.offline") }
		public static var refresh: String { tr("projectTools.refresh") }
		public static var active: String { tr("projectTools.active") }
		public static var archived: String { tr("projectTools.archived") }
		public static var empty: String { tr("projectTools.empty") }
		public static var add: String { tr("projectTools.add") }
		public static var create: String { tr("projectTools.create") }
		public static var open: String { tr("projectTools.open") }
		public static var clone: String { tr("projectTools.clone") }
		public static var folder: String { tr("projectTools.folder") }
		public static var relative: String { tr("projectTools.relative") }
		public static var url: String { tr("projectTools.url") }
		public static var cloneHint: String { tr("projectTools.cloneHint") }
		public static var confirming: String { tr("projectTools.confirming") }
		public static var running: String { tr("projectTools.running") }
		public static var done: String { tr("projectTools.done") }
		public static var declined: String { tr("projectTools.declined") }
		public static var cloneFailed: String { tr("projectTools.cloneFailed") }
		public static var cancelled: String { tr("projectTools.cancelled") }
		public static var cancelClone: String { tr("projectTools.cancelClone") }
		public static var actions: String { tr("projectTools.actions") }
		public static var rename: String { tr("projectTools.rename") }
		public static var name: String { tr("projectTools.name") }
		public static var renameHint: String { tr("projectTools.renameHint") }
		public static var archive: String { tr("projectTools.archive") }
		public static var archiveHint: String { tr("projectTools.archiveHint") }
		public static var unarchive: String { tr("projectTools.unarchive") }
		public static var remove: String { tr("projectTools.remove") }
		public static var removeHint: String { tr("projectTools.removeHint") }
		public static var chat: String { tr("projectTools.chat") }
		public static var git: String { tr("projectTools.git") }
		public static var branch: String { tr("projectTools.branch") }
		public static var switchBranch: String { tr("projectTools.switchBranch") }
		public static var newBranch: String { tr("projectTools.newBranch") }
		public static var branchName: String { tr("projectTools.branchName") }
		public static var switchHint: String { tr("projectTools.switchHint") }
		public static var detached: String { tr("projectTools.detached") }
		public static var unborn: String { tr("projectTools.unborn") }
		public static var clean: String { tr("projectTools.clean") }
		public static var modified: String { tr("projectTools.modified") }
		public static var hidden: String { tr("projectTools.hidden") }
		public static var limited: String { tr("projectTools.limited") }
		public static var changes: String { tr("projectTools.changes") }
		public static var preview: String { tr("projectTools.preview") }
		public static var stage: String { tr("projectTools.stage") }
		public static var unstage: String { tr("projectTools.unstage") }
		public static var commit: String { tr("projectTools.commit") }
		public static var commitMessage: String { tr("projectTools.commitMessage") }
		public static var commitHint: String { tr("projectTools.commitHint") }
		public static var indexBlocked: String { tr("projectTools.indexBlocked") }
		public static var worktrees: String { tr("projectTools.worktrees") }
		public static var newTree: String { tr("projectTools.newTree") }
		public static var treeHint: String { tr("projectTools.treeHint") }
		public static var snapshot: String { tr("projectTools.snapshot") }
		public static var restore: String { tr("projectTools.restore") }
		public static var restoreHint: String { tr("projectTools.restoreHint") }
		public static var apply: String { tr("projectTools.apply") }
		public static var applyHint: String { tr("projectTools.applyHint") }
		public static var undo: String { tr("projectTools.undo") }
		public static var undoHint: String { tr("projectTools.undoHint") }
		public static var saved: String { tr("projectTools.saved") }
		public static var busy: String { tr("projectTools.busy") }
		public static var conflict: String { tr("projectTools.conflict") }
		public static var dirty: String { tr("projectTools.dirty") }
		public static var exists: String { tr("projectTools.exists") }
		public static var missing: String { tr("projectTools.missing") }
		public static var invalid: String { tr("projectTools.invalid") }
		public static var notRepo: String { tr("projectTools.notRepo") }
		public static var unavailable: String { tr("projectTools.unavailable") }
		public static var failed: String { tr("projectTools.failed") }
	}

	public enum ProjectRefs {
		public static var title: String { tr("projectRefs.title") }
		public static var hint: String { tr("projectRefs.hint") }
		public static var search: String { tr("projectRefs.search") }
		public static var empty: String { tr("projectRefs.empty") }
		public static var failed: String { tr("projectRefs.failed") }
		public static var limit: String { tr("projectRefs.limit") }
		public static var more: String { tr("projectRefs.more") }
		public static var changed: String { tr("projectRefs.changed") }
		public static var file: String { tr("projectRefs.file") }
		public static var folder: String { tr("projectRefs.folder") }
		public static var remove: String { tr("projectRefs.remove") }
	}

	public enum GoalMode {
		public static var title: String { tr("goalMode.title") }
		public static var objective: String { tr("goalMode.objective") }
		public static var cost: String { tr("goalMode.cost") }
		public static var textOnly: String { tr("goalMode.textOnly") }
		public static var limit: String { tr("goalMode.limit") }
		public static var start: String { tr("goalMode.start") }
		public static var pause: String { tr("goalMode.pause") }
		public static var resume: String { tr("goalMode.resume") }
		public static var clear: String { tr("goalMode.clear") }
		public static var confirmClear: String { tr("goalMode.confirmClear") }
		public static var active: String { tr("goalMode.active") }
		public static var paused: String { tr("goalMode.paused") }
		public static var blocked: String { tr("goalMode.blocked") }
		public static var usageLimited: String { tr("goalMode.usageLimited") }
		public static var complete: String { tr("goalMode.complete") }
		public static var tokens: String { tr("goalMode.tokens") }
		public static var seconds: String { tr("goalMode.seconds") }
		public static var continuations: String { tr("goalMode.continuations") }
		public static var truncated: String { tr("goalMode.truncated") }
		public static var restored: String { tr("goalMode.restored") }
		public static var executionFailed: String { tr("goalMode.executionFailed") }
		public static var noProgress: String { tr("goalMode.noProgress") }
		public static var sessionStartFailed: String { tr("goalMode.sessionStartFailed") }
		public static var sessionResumeFailed: String { tr("goalMode.sessionResumeFailed") }
		public static var busy: String { tr("goalMode.busy") }
		public static var conflict: String { tr("goalMode.conflict") }
		public static var failed: String { tr("goalMode.failed") }
	}

	public enum FileTools {
		public static var done: String { tr("fileTools.done") }
		public static var trashed: String { tr("fileTools.trashed") }
		public static var title: String { tr("fileTools.title") }
		public static var actions: String { tr("fileTools.actions") }
		public static var permission: String { tr("fileTools.permission") }
		public static var createFile: String { tr("fileTools.createFile") }
		public static var createFolder: String { tr("fileTools.createFolder") }
		public static var rename: String { tr("fileTools.rename") }
		public static var move: String { tr("fileTools.move") }
		public static var copy: String { tr("fileTools.copy") }
		public static var trash: String { tr("fileTools.trash") }
		public static var confirmTrash: String { tr("fileTools.confirmTrash") }
		public static var name: String { tr("fileTools.name") }
		public static var invalid: String { tr("fileTools.invalid") }
		public static var same: String { tr("fileTools.same") }
		public static var destination: String { tr("fileTools.destination") }
		public static var up: String { tr("fileTools.up") }
		public static var source: String { tr("fileTools.source") }
		public static var count: String { tr("fileTools.count") }
		public static var size: String { tr("fileTools.size") }
		public static var exists: String { tr("fileTools.exists") }
		public static var conflict: String { tr("fileTools.conflict") }
		public static var unsupported: String { tr("fileTools.unsupported") }
		public static var busy: String { tr("fileTools.busy") }
		public static var tooLarge: String { tr("fileTools.tooLarge") }
		public static var failed: String { tr("fileTools.failed") }
		public static var readFailed: String { tr("fileTools.readFailed") }
		public static var trashFailed: String { tr("fileTools.trashFailed") }
	}

	public enum AutomationStop {
		public static var incomplete: String { tr("automationStop.incomplete") }
		public static var action: String { tr("automationStop.action") }
		public static var warning: String { tr("automationStop.warning") }
		public static var requested: String { tr("automationStop.requested") }
		public static var changed: String { tr("automationStop.changed") }
		public static var failed: String { tr("automationStop.failed") }
	}

	public enum KnowledgeRecords {
		public static var title: String { tr("knowledgeRecords.title") }
		public static var scope: String { tr("knowledgeRecords.scope") }
		public static var empty: String { tr("knowledgeRecords.empty") }
		public static var noDetails: String { tr("knowledgeRecords.noDetails") }
		public static var failed: String { tr("knowledgeRecords.failed") }
		public static var latest: String { tr("knowledgeRecords.latest") }
		public static var older: String { tr("knowledgeRecords.older") }
		public static var newer: String { tr("knowledgeRecords.newer") }
		public static var truncated: String { tr("knowledgeRecords.truncated") }
		public static var reply: String { tr("knowledgeRecords.reply") }
		public static var tool: String { tr("knowledgeRecords.tool") }
		public static var auth: String { tr("knowledgeRecords.auth") }
		public static var billing: String { tr("knowledgeRecords.billing") }
		public static var rate: String { tr("knowledgeRecords.rate") }
		public static var context: String { tr("knowledgeRecords.context") }
		public static var model: String { tr("knowledgeRecords.model") }
		public static var network: String { tr("knowledgeRecords.network") }
		public static var timeout: String { tr("knowledgeRecords.timeout") }
		public static var aborted: String { tr("knowledgeRecords.aborted") }
		public static var error: String { tr("knowledgeRecords.error") }
	}

	public enum MessageDelete {
		public static var action: String { tr("messageDelete.action") }
		public static var title: String { tr("messageDelete.title") }
		public static var warning: String { tr("messageDelete.warning") }
	}

	public enum Timeline {
		public static var title: String { tr("timeline.title") }
		public static var placeholder: String { tr("timeline.placeholder") }
		public static var question: String { tr("timeline.question") }
		public static var answer: String { tr("timeline.answer") }
		public static var empty: String { tr("timeline.empty") }
		public static var recent: String { tr("timeline.recent") }
		public static var more: String { tr("timeline.more") }
		public static var failed: String { tr("timeline.failed") }
		public static var missing: String { tr("timeline.missing") }
		public static var limit: String { tr("timeline.limit") }
		public static var locating: String { tr("timeline.locating") }
	}

	public enum ChatExport {
		public static var htmlTitle: String { tr("chatExport.htmlTitle") }
		public static var htmlDescription: String { tr("chatExport.htmlDescription") }
		public static var htmlFile: String { tr("chatExport.htmlFile") }
		public static var title: String { tr("chatExport.title") }
		public static var description: String { tr("chatExport.description") }
		public static var untitled: String { tr("chatExport.untitled") }
		public static var file: String { tr("chatExport.file") }
		public static var share: String { tr("chatExport.share") }
		public static var loading: String { tr("chatExport.loading") }
		public static var empty: String { tr("chatExport.empty") }
		public static var tooLarge: String { tr("chatExport.tooLarge") }
		public static var failed: String { tr("chatExport.failed") }
		public static var shareFailed: String { tr("chatExport.shareFailed") }
	}

	public enum AutomationTarget {
		public static var reuse: String { tr("automationTarget.reuse") }
		public static var select: String { tr("automationTarget.select") }
		public static var newChat: String { tr("automationTarget.newChat") }
		public static var context: String { tr("automationTarget.context") }
		public static var search: String { tr("automationTarget.search") }
		public static var none: String { tr("automationTarget.none") }
		public static var more: String { tr("automationTarget.more") }
		public static var review: String { tr("automationTarget.review") }
		public static var confirm: String { tr("automationTarget.confirm") }
		public static var unavailable: String { tr("automationTarget.unavailable") }
		public static var failed: String { tr("automationTarget.failed") }
		public static var open: String { tr("automationTarget.open") }
		public static var sameSession: String { tr("automationTarget.sameSession") }
	}

	public enum SessionTags {
		public static var title: String { tr("sessionTags.title") }
		public static var newTag: String { tr("sessionTags.newTag") }
		public static var name: String { tr("sessionTags.name") }
		public static var color: String { tr("sessionTags.color") }
		public static var edit: String { tr("sessionTags.edit") }
		public static var remove: String { tr("sessionTags.remove") }
		public static var failed: String { tr("sessionTags.failed") }
		public static var filter: String { tr("sessionTags.filter") }
		public static var clear: String { tr("sessionTags.clear") }
		public static var all: String { tr("sessionTags.all") }
		public static var source: String { tr("sessionTags.source") }
		public static var project: String { tr("sessionTags.project") }
		public static var conversation: String { tr("sessionTags.conversation") }
		public static var batch: String { tr("sessionTags.batch") }
		public static var claw: String { tr("sessionTags.claw") }
		public static var fromDate: String { tr("sessionTags.fromDate") }
		public static var toDate: String { tr("sessionTags.toDate") }
		public static var invalidDate: String { tr("sessionTags.invalidDate") }
		public static var more: String { tr("sessionTags.more") }
		public static var searchFailed: String { tr("sessionTags.searchFailed") }
		public static var reload: String { tr("sessionTags.reload") }
		public static var apply: String { tr("sessionTags.apply") }
	}

	public enum SessionAgent {
		public static var select: String { tr("sessionAgent.select") }
		public static var plain: String { tr("sessionAgent.plain") }
		public static var search: String { tr("sessionAgent.search") }
		public static var empty: String { tr("sessionAgent.empty") }
		public static var noMatch: String { tr("sessionAgent.noMatch") }
		public static var failed: String { tr("sessionAgent.failed") }
		public static var unavailable: String { tr("sessionAgent.unavailable") }
	}

	public enum TaskModel {
		public static var title: String { tr("taskModel.title") }
		public static var follow: String { tr("taskModel.follow") }
		public static var hint: String { tr("taskModel.hint") }
		public static var unavailable: String { tr("taskModel.unavailable") }
		public static var empty: String { tr("taskModel.empty") }
		public static var failed: String { tr("taskModel.failed") }
	}

	public enum CalendarPlan {
		public static var hourly: String { tr("calendarPlan.hourly") }
		public static var monthly: String { tr("calendarPlan.monthly") }
		public static var minute: String { tr("calendarPlan.minute") }
		public static var invalidMinute: String { tr("calendarPlan.invalidMinute") }
		public static var days: String { tr("calendarPlan.days") }
		public static var last: String { tr("calendarPlan.last") }
		public static var choose: String { tr("calendarPlan.choose") }
		public static var hint: String { tr("calendarPlan.hint") }
		public static var next: String { tr("calendarPlan.next") }
		public static var loading: String { tr("calendarPlan.loading") }
		public static var failed: String { tr("calendarPlan.failed") }
	}

	public enum TaskAgent {
		public static var title: String { tr("taskAgent.title") }
		public static var unavailable: String { tr("taskAgent.unavailable") }
		public static var hint: String { tr("taskAgent.hint") }
		public static var inherit: String { tr("taskAgent.inherit") }
	}

	public enum DedicatedTask {
		public static var mode: String { tr("dedicatedTask.mode") }
		public static var title: String { tr("dedicatedTask.title") }
		public static var hint: String { tr("dedicatedTask.hint") }
		public static var review: String { tr("dedicatedTask.review") }
		public static var pending: String { tr("dedicatedTask.pending") }
		public static var failed: String { tr("dedicatedTask.failed") }
	}

	public enum TaskRun {
		public static var duration: String { tr("taskRun.duration") }
		public static var milliseconds: String { tr("taskRun.milliseconds") }
		public static var seconds: String { tr("taskRun.seconds") }
		public static var minutes: String { tr("taskRun.minutes") }
		public static var lastMissed: String { tr("taskRun.lastMissed") }
		public static var deliveryFailed: String { tr("taskRun.deliveryFailed") }
	}

	public enum LatestRun {
		public static var open: String { tr("latestRun.open") }
		public static var looking: String { tr("latestRun.looking") }
		public static var missing: String { tr("latestRun.missing") }
		public static var failed: String { tr("latestRun.failed") }
	}

	public enum RetargetTask {
		public static var keep: String { tr("retargetTask.keep") }
		public static var review: String { tr("retargetTask.review") }
		public static var confirm: String { tr("retargetTask.confirm") }
		public static var hint: String { tr("retargetTask.hint") }
		public static var failed: String { tr("retargetTask.failed") }
	}

	public enum TaskSkill {
		public static var title: String { tr("taskSkill.title") }
		public static var choose: String { tr("taskSkill.choose") }
		public static var remove: String { tr("taskSkill.remove") }
		public static var review: String { tr("taskSkill.review") }
	}

	public enum TaskFilter {
		public static var search: String { tr("taskFilter.search") }
		public static var clear: String { tr("taskFilter.clear") }
		public static var status: String { tr("taskFilter.status") }
		public static var enabled: String { tr("taskFilter.enabled") }
		public static var paused: String { tr("taskFilter.paused") }
		public static var done: String { tr("taskFilter.done") }
		public static var projectRemoved: String { tr("taskFilter.projectRemoved") }
		public static var sessionDeleted: String { tr("taskFilter.sessionDeleted") }
		public static var noMatch: String { tr("taskFilter.noMatch") }
		public static var reset: String { tr("taskFilter.reset") }
	}

	public enum TaskPolicy {
		public static var title: String { tr("taskPolicy.title") }
		public static var timeout: String { tr("taskPolicy.timeout") }
		public static var destinations: String { tr("taskPolicy.destinations") }
		public static var always: String { tr("taskPolicy.always") }
		public static var success: String { tr("taskPolicy.success") }
		public static var failure: String { tr("taskPolicy.failure") }
		public static var claw: String { tr("taskPolicy.claw") }
		public static var noCheck: String { tr("taskPolicy.noCheck") }
		public static var noAlerts: String { tr("taskPolicy.noAlerts") }
		public static var unavailable: String { tr("taskPolicy.unavailable") }
		public static var hint: String { tr("taskPolicy.hint") }
	}

	public enum TaskTime {
		public static var last: String { tr("taskTime.last") }
		public static var next: String { tr("taskTime.next") }
	}

	public enum TaskScope {
		public static var all: String { tr("taskScope.all") }
	}

	public enum TaskScopeHistory {
		public static var title: String { tr("taskScopeHistory.title") }
		public static var hint: String { tr("taskScopeHistory.hint") }
	}

	public enum TaskStart {
		public static var warning: String { tr("taskStart.warning") }
		public static var sending: String { tr("taskStart.sending") }
		public static var accepted: String { tr("taskStart.accepted") }
		public static var unconfirmed: String { tr("taskStart.unconfirmed") }
	}

	public enum TaskOverview {
		public static var total: String { tr("taskOverview.total") }
		public static var running: String { tr("taskOverview.running") }
		public static var incomplete: String { tr("taskOverview.incomplete") }
		public static var loading: String { tr("taskOverview.loading") }
		public static var failed: String { tr("taskOverview.failed") }
		public static var empty: String { tr("taskOverview.empty") }
		public static var retry: String { tr("taskOverview.retry") }
	}

	public enum TaskCron {
		public static var title: String { tr("taskCron.title") }
		public static var expression: String { tr("taskCron.expression") }
		public static var hint: String { tr("taskCron.hint") }
		public static var example: String { tr("taskCron.example") }
		public static var fields: String { tr("taskCron.fields") }
		public static var invalid: String { tr("taskCron.invalid") }
	}

	public enum TaskActivation {
		public static var enabled: String { tr("taskActivation.enabled") }
		public static var paused: String { tr("taskActivation.paused") }
		public static var create: String { tr("taskActivation.create") }
		public static var failed: String { tr("taskActivation.failed") }
	}

	public enum TaskTemplate {
		public static var menu: String { tr("taskTemplate.menu") }
		public static var apply: String { tr("taskTemplate.apply") }
		public static var hint: String { tr("taskTemplate.hint") }
		public static var morningBriefName: String { tr("taskTemplate.morningBriefName") }
		public static var morningBriefPrompt: String { tr("taskTemplate.morningBriefPrompt") }
		public static var morningBriefSchedule: String { tr("taskTemplate.morningBriefSchedule") }
		public static var dailySummaryName: String { tr("taskTemplate.dailySummaryName") }
		public static var dailySummaryPrompt: String { tr("taskTemplate.dailySummaryPrompt") }
		public static var dailySummarySchedule: String { tr("taskTemplate.dailySummarySchedule") }
		public static var weeklyReviewName: String { tr("taskTemplate.weeklyReviewName") }
		public static var weeklyReviewPrompt: String { tr("taskTemplate.weeklyReviewPrompt") }
		public static var weeklyReviewSchedule: String { tr("taskTemplate.weeklyReviewSchedule") }
	}

	public enum CronPicker {
		public static var minute: String { tr("cronPicker.minute") }
		public static var hour: String { tr("cronPicker.hour") }
		public static var day: String { tr("cronPicker.day") }
		public static var month: String { tr("cronPicker.month") }
		public static var weekday: String { tr("cronPicker.weekday") }
		public static var any: String { tr("cronPicker.any") }
		public static var textOnly: String { tr("cronPicker.textOnly") }
		public static var start: String { tr("cronPicker.start") }
		public static var hint: String { tr("cronPicker.hint") }
		public static var either: String { tr("cronPicker.either") }
		public static var everyMinute: String { tr("cronPicker.everyMinute") }
	}

	public enum SessionTask {
		public static var create: String { tr("sessionTask.create") }
	}

	public enum ProjectTask {
		public static var detail: String { tr("projectTask.detail") }
		public static var all: String { tr("projectTask.all") }
		public static var never: String { tr("projectTask.never") }
		public static var missing: String { tr("projectTask.missing") }
	}

	public enum TaskPrompt {
		public static var expand: String { tr("taskPrompt.expand") }
		public static var openPreview: String { tr("taskPrompt.openPreview") }
		public static var edit: String { tr("taskPrompt.edit") }
		public static var preview: String { tr("taskPrompt.preview") }
		public static var empty: String { tr("taskPrompt.empty") }
	}

	public enum TaskShortcut {
		public static var hint: String { tr("taskShortcut.hint") }
		public static var dismiss: String { tr("taskShortcut.dismiss") }
		public static var noMatch: String { tr("taskShortcut.noMatch") }
	}

	public enum TaskCountdown {
		public static func minutes(_ count: Int) -> String { tr("taskCountdown.minutes \(count)") }
		public static func hours(_ count: Int) -> String { tr("taskCountdown.hours \(count)") }
		public static func days(_ count: Int) -> String { tr("taskCountdown.days \(count)") }
	}

	public enum TaskOutput {
		public static var open: String { tr("taskOutput.open") }
		public static var title: String { tr("taskOutput.title") }
		public static var empty: String { tr("taskOutput.empty") }
		public static var refresh: String { tr("taskOutput.refresh") }
		public static var stale: String { tr("taskOutput.stale") }
	}

	public enum Recalled {
		public static var title: String { tr("recalled.title") }
		public static var addPrompt: String { tr("recalled.addPrompt") }
		public static var details: String { tr("recalled.details") }
		public static var remove: String { tr("recalled.remove") }
		public static var images: String { tr("recalled.images") }
		public static var context: String { tr("recalled.context") }
		public static var resources: String { tr("recalled.resources") }
		public static var unavailable: String { tr("recalled.unavailable") }
	}

	public enum KnowledgeBatch {
		public static func selected(_ count: Int) -> String { tr("knowledgeBatch.selected \(count)") }
		public static func confirmWiki(_ count: Int) -> String { tr("knowledgeBatch.confirmWiki \(count)") }
		public static func confirmSources(_ count: Int) -> String { tr("knowledgeBatch.confirmSources \(count)") }
		public static func applied(_ count: Int) -> String { tr("knowledgeBatch.applied \(count)") }
		public static func failed(_ count: Int) -> String { tr("knowledgeBatch.failed \(count)") }
		public static var select: String { tr("knowledgeBatch.select") }
		public static var all: String { tr("knowledgeBatch.all") }
		public static var clear: String { tr("knowledgeBatch.clear") }
		public static var wiki: String { tr("knowledgeBatch.wiki") }
		public static var sources: String { tr("knowledgeBatch.sources") }
		public static var deleteWarning: String { tr("knowledgeBatch.deleteWarning") }
		public static var wikiWarning: String { tr("knowledgeBatch.wikiWarning") }
		public static var limit: String { tr("knowledgeBatch.limit") }
		public static var busy: String { tr("knowledgeBatch.busy") }
		public static var uncertain: String { tr("knowledgeBatch.uncertain") }
		public static var loadFailed: String { tr("knowledgeBatch.loadFailed") }
		public static var refresh: String { tr("knowledgeBatch.refresh") }
	}

	public enum Common {
		public static var back: String { tr("common.back") }
		public static var close: String { tr("common.close") }
		public static var cancel: String { tr("common.cancel") }
		public static var confirm: String { tr("common.confirm") }
		public static var done: String { tr("common.done") }
		public static var save: String { tr("common.save") }
		public static var retry: String { tr("common.retry") }
		public static var offline: String { tr("common.offline") }
		public static var connecting: String { tr("common.connecting") }
		public static var online: String { tr("common.online") }
		public static var justNow: String { tr("common.justNow") }
		public static func minutesAgo(_ n: Int) -> String { tr("common.minutesAgo \(n)") }
		public static func hoursAgo(_ n: Int) -> String { tr("common.hoursAgo \(n)") }
		public static var halfHourAgo: String { tr("common.halfHourAgo") }
		public static func daysAgo(_ n: Int) -> String { tr("common.daysAgo \(n)") }
		public static var today: String { tr("common.today") }
		public static var largeFileUpdate: String { tr("common.largeFileUpdate") }
		public static var unknownError: String { tr("common.unknownError") }
		public static var notConnected: String { tr("common.notConnected") }
	}

	public enum Home {
		public static var title: String { tr("home.title") }
		public static var filterStatus: String { tr("home.filterStatus") }
		public static var statusAll: String { tr("home.statusAll") }
		public static var groupWaiting: String { tr("home.groupWaiting") }
		public static var groupProcessing: String { tr("home.groupProcessing") }
		public static var groupDone: String { tr("home.groupDone") }
		public static var kindProject: String { tr("home.kindProject") }
		public static var conversation: String { tr("home.conversation") }
		public static var empty: String { tr("home.empty") }
		public static var emptyDescription: String { tr("home.emptyDescription") }
		public static var emptyFiltered: String { tr("home.emptyFiltered") }
		public static var emptyFilteredDescription: String { tr("home.emptyFilteredDescription") }
		public static var clearFilters: String { tr("home.clearFilters") }
		public static var statusRunning: String { tr("home.statusRunning") }
		public static var statusThinking: String { tr("home.statusThinking") }
		public static var statusWaiting: String { tr("home.statusWaiting") }
		public static var statusDone: String { tr("home.statusDone") }
		public static var statusError: String { tr("home.statusError") }
		public static var statusAborted: String { tr("home.statusAborted") }
		public static var untitled: String { tr("home.untitled") }
		public static var unpairedTitle: String { tr("home.unpairedTitle") }
		public static var unpairedDescription: String { tr("home.unpairedDescription") }
		public static var unpairedScan: String { tr("home.unpairedScan") }
		public static var search: String { tr("home.search") }
		public static var taskBoard: String { tr("home.taskBoard") }
		public static var connectComputer: String { tr("home.connectComputer") }
		public static var tasks: String { tr("home.tasks") }
		public static var pickProject: String { tr("home.pickProject") }
		public static var allSessions: String { tr("home.allSessions") }
		public static var searchPlaceholder: String { tr("home.searchPlaceholder") }
		public static func sessionCount(_ n: Int) -> String { tr("home.sessionCount \(n)") }
		public static func updated(_ time: String) -> String { tr("home.updated \(time)") }
		public static var noProjects: String { tr("home.noProjects") }
		public static var noProjectsDescription: String { tr("home.noProjectsDescription") }

		public static func group(_ group: SessionStatusGroup) -> String {
			switch group {
			case .waiting: groupWaiting
			case .processing: groupProcessing
			case .done: groupDone
			}
		}
	}

	/// The desktop's workspaces in the project picker.
	public enum Space {
		public static var main: String { tr("space.main") }
		public static var title: String { tr("space.title") }
		public static var allInSpace: String { tr("space.allInSpace") }

		/// A workspace's name; the main one has none of its own.
		public static func name(_ workspace: Workspace) -> String { workspace.name ?? main }

		/// "Work · Conversation": a workspace's conversations, named once there is more than one workspace.
		public static func conversations(in workspace: Workspace) -> String { "\(name(workspace)) · \(Home.conversation)" }
	}

	/// The task board and its summary on New Session.
	public enum Board {
		public static var empty: String { tr("board.empty") }
		public static var emptyDescription: String { tr("board.emptyDescription") }
		public static var stale: String { tr("board.stale") }
		public static func more(_ n: Int) -> String { tr("board.more \(n)") }
		public static var viewAll: String { tr("board.viewAll") }
	}

	public enum Link {
		public static var status: String { tr("link.status") }
		public static var connected: String { tr("link.connected") }
		public static var connecting: String { tr("link.connecting") }
		public static func reconnecting(_ attempt: Int) -> String { tr("link.reconnecting \(attempt)") }
		public static var reconnect: String { tr("link.reconnect") }
		public static func latency(_ ms: Int) -> String { tr("link.latency \(ms)") }
	}

	public enum NewSession {
		public static var title: String { tr("newSession.title") }
		public static var greeting: String { tr("newSession.greeting") }
		public static var subtitle: String { tr("newSession.subtitle") }
		public static var defaultModel: String { tr("newSession.defaultModel") }
		public static var defaultModelHint: String { tr("newSession.defaultModelHint") }
		public static var location: String { tr("newSession.location") }
	}

	/// What can be done to a session, from the chat's More menu and the list's swipe.
	public enum Session {
		public static var rename: String { tr("session.rename") }
		public static var renameTitle: String { tr("session.renameTitle") }
		public static var pin: String { tr("session.pin") }
		public static var unpin: String { tr("session.unpin") }
		public static var pinned: String { tr("session.pinned") }
		public static var delete: String { tr("session.delete") }
		public static var deleteTitle: String { tr("session.deleteTitle") }
		public static var deleteMessage: String { tr("session.deleteMessage") }
		public static func worktree(_ branch: String) -> String { tr("session.worktree \(branch)") }
		public static var worktreeRemoved: String { tr("session.worktreeRemoved") }
		public static var worktreeRemovedMessage: String { tr("session.worktreeRemovedMessage") }
	}

	public enum Skills {
		public static var title: String { tr("skills.title") }
		public static var search: String { tr("skills.search") }
		public static var empty: String { tr("skills.empty") }
		public static var noMatch: String { tr("skills.noMatch") }
		public static var loadFailed: String { tr("skills.loadFailed") }
		public static var retry: String { tr("skills.retry") }
		public static var scene: String { tr("skills.scene") }
		public static var added: String { tr("skills.added") }
		public static var sceneReplaces: String { tr("skills.sceneReplaces") }

		/// Where the desktop installed it, grouped the way its picker ranks sources; nil when unknown.
		public static func source(_ source: String) -> String? {
			switch source {
			case "builtin": tr("skills.source.builtin")
			case "plugin": tr("skills.source.plugin")
			case "project": tr("skills.source.project")
			case "user", "market", "scene": tr("skills.source.user")
			case "agents-user", "agents-project": tr("skills.source.shared")
			default: nil
			}
		}
	}

	public enum Files {
		public static var title: String { tr("files.title") }
		public static var panels: String { tr("files.panels") }
		public static var root: String { tr("files.root") }
		public static var empty: String { tr("files.empty") }
		public static var emptyDescription: String { tr("files.emptyDescription") }
		public static var loading: String { tr("files.loading") }
		public static var needsDesktopUpdate: String { tr("files.needsDesktopUpdate") }
		public static var forbidden: String { tr("files.forbidden") }
		public static var notFound: String { tr("files.notFound") }
		public static var tooLarge: String { tr("files.tooLarge") }
		public static var notAFile: String { tr("files.notAFile") }
		public static var loadFailed: String { tr("files.loadFailed") }
		public static var unsupported: String { tr("files.unsupported") }
		public static var updated: String { tr("files.updated") }
		public static var edit: String { tr("files.edit") }
		public static var reload: String { tr("files.reload") }
		public static var conflict: String { tr("files.conflict") }
		public static var editTooLarge: String { tr("files.editTooLarge") }
		public static var editUnavailable: String { tr("files.editUnavailable") }
		public static var editPermission: String { tr("files.editPermission") }
		public static var invalidText: String { tr("files.invalidText") }
		public static var saveFailed: String { tr("files.saveFailed") }
		public static var changedTarget: String { tr("files.changedTarget") }
		public static var discard: String { tr("files.discard") }
		public static var discardConfirm: String { tr("files.discardConfirm") }
		public static var reloadConfirm: String { tr("files.reloadConfirm") }
		public static var gitChanges: String { tr("files.gitChanges") }
		public static var gitStaged: String { tr("files.gitStaged") }
		public static var gitUnstaged: String { tr("files.gitUnstaged") }
		public static var gitOpenFile: String { tr("files.gitOpenFile") }
		public static var gitBinary: String { tr("files.gitBinary") }
		public static var gitTruncated: String { tr("files.gitTruncated") }
		public static var gitStatusTruncated: String { tr("files.gitStatusTruncated") }
		public static var gitEmpty: String { tr("files.gitEmpty") }
		public static var share: String { tr("files.share") }
	}

	public enum Chat {
		public static var composerPlaceholder: String { tr("chat.composerPlaceholder") }
		public static var thinking: String { tr("chat.thinking") }
		public static var thinkingLive: String { tr("chat.thinkingLive") }
		public static var toolDone: String { tr("chat.toolDone") }
		public static var toolFailed: String { tr("chat.toolFailed") }
		public static var toolRunning: String { tr("chat.toolRunning") }
		public static var toolGenerating: String { tr("chat.toolGenerating") }
		public static var stop: String { tr("chat.stop") }
		public static var send: String { tr("chat.send") }
		public static var resync: String { tr("chat.resync") }
		public static var more: String { tr("chat.more") }
		public static var working: String { tr("chat.working") }
		public static var waitingModel: String { tr("chat.waitingModel") }
		public static func retrying(_ attempt: Int, _ total: Int) -> String { tr("chat.retrying \(attempt) \(total)") }
		public static var compacting: String { tr("chat.compacting") }
		public static var pluginViewGenerating: String { tr("chat.pluginView.generating") }
		public static var pluginViewLoading: String { tr("chat.pluginView.loading") }
		public static var pluginViewUnavailable: String { tr("chat.pluginView.unavailable") }
		public static var pluginViewShowRaw: String { tr("chat.pluginView.showRaw") }
		public static var pluginViewRetry: String { tr("chat.pluginView.retry") }
		public static var pluginViewArguments: String { tr("chat.pluginView.arguments") }
		public static var pluginViewResult: String { tr("chat.pluginView.result") }
		public static var mediaOpen: String { tr("chat.media.open") }
		public static var mediaImage: String { tr("chat.media.image") }
		public static var mediaVideo: String { tr("chat.media.video") }
		public static var mediaDocument: String { tr("chat.media.document") }
		public static var quickImage: String { tr("chat.quick.image") }
		public static var quickVideo: String { tr("chat.quick.video") }
		public static var quickPpt: String { tr("chat.quick.ppt") }
		public static var quickImageDraft: String { tr("chat.quick.imageDraft") }
		public static var quickVideoDraft: String { tr("chat.quick.videoDraft") }
		public static var quickPptDraft: String { tr("chat.quick.pptDraft") }

		/// The desktop's `session.state.detail` ("retry 1/3", "compacting") in the phone's language.
		public static func activity(_ detail: String?) -> String? {
			guard let detail else { return nil }
			if detail == "compacting" { return compacting }
			if let match = detail.wholeMatch(of: /retry (\d+)\/(\d+)/), let attempt = Int(match.1), let total = Int(match.2) {
				return retrying(attempt, total)
			}
			return nil
		}
		public static func stepsDone(_ n: Int) -> String { tr("chat.stepsDone \(n)") }
		public static func thinkingActivity(_ text: String) -> String { tr("chat.thinkingActivity \(text)") }
		public static var copy: String { tr("chat.copy") }
		public static var copied: String { tr("chat.copied") }
		public static var readAloud: String { tr("chat.readAloud") }
		public static var stopReading: String { tr("chat.stopReading") }
		public static var autoRead: String { tr("chat.autoRead") }
		public static var questionTitle: String { tr("chat.questionTitle") }
		public static var attach: String { tr("chat.attach") }
		public static var scrollToBottom: String { tr("chat.scrollToBottom") }
		public static var attachPhotos: String { tr("chat.attachPhotos") }
		public static var attachFiles: String { tr("chat.attachFiles") }
		public static var attachCamera: String { tr("chat.attachCamera") }
		public static var attachFilesHint: String { tr("chat.attachFilesHint") }
		public static var attachSkills: String { tr("chat.attachSkills") }
		public static var attachSkillsHint: String { tr("chat.attachSkillsHint") }
		public static var attachRecent: String { tr("chat.attachRecent") }
		public static var cameraUnavailable: String { tr("chat.cameraUnavailable") }
		public static var dictate: String { tr("chat.dictate") }
		public static var dictationDone: String { tr("chat.dictationDone") }
		public static var dictationListening: String { tr("chat.dictationListening") }
		public static var dictationDenied: String { tr("chat.dictationDenied") }
		public static var dictationUnavailable: String { tr("chat.dictationUnavailable") }
		public static func attachTooLarge(_ name: String) -> String { tr("chat.attachTooLarge \(name)") }
		public static func attachTooMany(_ n: Int) -> String { tr("chat.attachTooMany \(n)") }
		public static func removeAttachment(_ name: String) -> String { tr("chat.removeAttachment \(name)") }
		public static var model: String { tr("chat.model") }
		public static var modelsLoading: String { tr("chat.modelsLoading") }
		public static var modelFavorites: String { tr("chat.modelFavorites") }
		public static var modelFavoritesEmpty: String { tr("chat.modelFavoritesEmpty") }
		public static var modelFavoriteAdd: String { tr("chat.modelFavoriteAdd") }
		public static var modelFavoriteRemove: String { tr("chat.modelFavoriteRemove") }
		public static var modelSearch: String { tr("chat.modelSearch") }
		public static var thinkingLevel: String { tr("chat.thinkingLevel") }

		/// Known provider effort values get a name; anything else shows as the desktop sent it.
		public static func level(_ value: String) -> String {
			switch value {
			case "off": tr("chat.level.off")
			case "none": tr("chat.level.none")
			case "minimal": tr("chat.level.minimal")
			case "low": tr("chat.level.low")
			case "medium": tr("chat.level.medium")
			case "high": tr("chat.level.high")
			case "xhigh": tr("chat.level.xhigh")
			case "max": tr("chat.level.max")
			default: value
			}
		}

		public static var questionNext: String { tr("chat.questionNext") }
		public static var questionMultiHint: String { tr("chat.questionMultiHint") }
		public static var questionOther: String { tr("chat.questionOther") }
		public static var questionOtherPlaceholder: String { tr("chat.questionOtherPlaceholder") }
		public static func questionTab(_ n: Int) -> String { tr("chat.questionTab \(n)") }
		public static var questionSubmit: String { tr("chat.questionSubmit") }
		public static var loadingHistory: String { tr("chat.loadingHistory") }
		public static var errorPrefix: String { tr("chat.errorPrefix") }
		public static var compacted: String { tr("chat.compacted") }
	}

	public enum Notify {
		public static var needsInput: String { tr("notify.needsInput") }
		public static func needsInputDetail(_ question: String) -> String { tr("notify.needsInputDetail \(question)") }
		public static var finished: String { tr("notify.finished") }
		public static var failed: String { tr("notify.failed") }
	}

	public enum Activity {
		public static var waiting: String { tr("activity.waiting") }
		public static var running: String { tr("activity.running") }
		public static func others(_ n: Int) -> String { tr("activity.others \(n)") }
		public static var allDone: String { tr("activity.allDone") }
		public static var stale: String { tr("activity.stale") }
		public static var openToAnswer: String { tr("activity.openToAnswer") }
		public static func answering(_ choice: String) -> String { tr("activity.answering \(choice)") }
	}

	/// The paired computer's screen, seen and operated from the phone (ADR-0140).
	public enum Remote {
		public static var title: String { tr("remote.title") }
		public static var hint: String { tr("remote.hint") }
		public static var notAllowed: String { tr("remote.notAllowed") }
		public static var offline: String { tr("remote.offline") }
		public static var noRelay: String { tr("remote.noRelay") }
		public static var updateDesktop: String { tr("remote.updateDesktop") }
		public static var connecting: String { tr("remote.connecting") }
		public static var noDirectRoute: String { tr("remote.noDirectRoute") }
		public static var screenPermission: String { tr("remote.screenPermission") }
		public static var inputPermission: String { tr("remote.inputPermission") }
		public static var inputUnsupported: String { tr("remote.inputUnsupported") }
		public static var unavailable: String { tr("remote.unavailable") }
		public static var keyboard: String { tr("remote.keyboard") }
		public static var hideKeyboard: String { tr("remote.hideKeyboard") }
		public static var rotate: String { tr("remote.rotate") }
		public static var modifierOn: String { tr("remote.modifierOn") }
		public static var modifierLocked: String { tr("remote.modifierLocked") }
		public static var details: String { tr("remote.details") }
		public static var routeLan: String { tr("remote.routeLan") }
		public static var routeInternet: String { tr("remote.routeInternet") }
		public static var routeRelayed: String { tr("remote.routeRelayed") }
		public static var routeVpn: String { tr("remote.routeVpn") }
		public static var routeDirect: String { tr("remote.routeDirect") }
		public static func roundTrip(_ ms: Int) -> String { tr("remote.roundTrip \(ms)") }
		public static func pictureDelay(_ ms: Int) -> String { tr("remote.pictureDelay \(ms)") }
		public static func framesPerSecond(_ fps: Int) -> String { tr("remote.framesPerSecond \(fps)") }
	}

	public enum Settings {
		public static var title: String { tr("settings.title") }
		public static var rescan: String { tr("settings.rescan") }
		public static var scanToConnect: String { tr("settings.scanToConnect") }
		public static var latency: String { tr("settings.latency") }
		public static var viaLan: String { tr("settings.viaLan") }
		public static var viaRelay: String { tr("settings.viaRelay") }
		public static var viaP2p: String { tr("settings.viaP2p") }
		public static var load: String { tr("settings.load") }
		public static func loadValue(_ n: Int) -> String { tr("settings.loadValue \(n)") }
		public static var loadIdle: String { tr("settings.loadIdle") }
		public static var liveThinking: String { tr("settings.liveThinking") }
		public static var haptics: String { tr("settings.haptics") }
		public static var revoked: String { tr("settings.revoked") }
		public static var unpair: String { tr("settings.unpair") }
		public static var unpairHint: String { tr("settings.unpairHint") }
		public static var unpairConfirm: String { tr("settings.unpairConfirm") }
	}

	public enum Pair {
		public static var title: String { tr("pair.title") }
		public static var scanHint: String { tr("pair.scanHint") }
		public static var scanDescription: String { tr("pair.scanDescription") }
		public static var listening: String { tr("pair.listening") }
		public static var manual: String { tr("pair.manual") }
		public static var invite: String { tr("pair.invite") }
		public static var inviteCodeTitle: String { tr("pair.inviteCodeTitle") }
		public static var inviteCodeHint: String { tr("pair.inviteCodeHint") }
		public static var invitePasswordTitle: String { tr("pair.invitePasswordTitle") }
		public static var invitePasswordHint: String { tr("pair.invitePasswordHint") }
		public static var inviteCode: String { tr("pair.inviteCode") }
		public static var invitePassword: String { tr("pair.invitePassword") }
		public static var inviteNext: String { tr("pair.inviteNext") }
		public static var inviteEditCode: String { tr("pair.inviteEditCode") }
		public static var invitePaste: String { tr("pair.invitePaste") }
		public static var inviteOwnRelay: String { tr("pair.inviteOwnRelay") }
		public static var inviteRelay: String { tr("pair.inviteRelay") }
		public static var inviteNotFound: String { tr("pair.inviteNotFound") }
		public static var inviteWrongPassword: String { tr("pair.inviteWrongPassword") }
		public static var inviteUnreachable: String { tr("pair.inviteUnreachable") }
		public static var troubleshoot: String { tr("pair.troubleshoot") }
		public static var cameraDenied: String { tr("pair.cameraDenied") }
		public static var cameraUnavailable: String { tr("pair.cameraUnavailable") }
		public static var grantCamera: String { tr("pair.grantCamera") }
		public static var invalidCode: String { tr("pair.invalidCode") }
		public static var connecting: String { tr("pair.connecting") }
		public static var waitingApproval: String { tr("pair.waitingApproval") }
		public static var verificationCode: String { tr("pair.verificationCode") }
		public static var codeHint: String { tr("pair.codeHint") }
		public static var manualTitle: String { tr("pair.manualTitle") }
		public static var manualHint: String { tr("pair.manualHint") }
		public static var manualPlaceholder: String { tr("pair.manualPlaceholder") }
		public static var manualInvalid: String { tr("pair.manualInvalid") }
		public static var connect: String { tr("pair.connect") }
		public static var rejected: String { tr("pair.rejected") }
		public static var unauthorized: String { tr("pair.unauthorized") }
		public static var failed: String { tr("pair.failed") }
		public static var troubleshootTitle: String { tr("pair.troubleshootTitle") }
		public static var troubleshootItems: [String] {
			[
				tr("pair.troubleshoot.sameWifi"),
				tr("pair.troubleshoot.localNetwork"),
				tr("pair.troubleshoot.firewall"),
				tr("pair.troubleshoot.relay"),
			]
		}

		public static func describe(_ failure: PairingFailure) -> String {
			switch failure {
			case .invalidCode: invalidCode
			case .rejected: rejected
			case .unauthorized: unauthorized
			case .invalidEndpoint: manualInvalid
			case .unreachable: failed
			case .inviteNotFound: inviteNotFound
			case .inviteWrongPassword: inviteWrongPassword
			case .inviteUnreachable: inviteUnreachable
			}
		}
	}

	public enum Cloud {
		public static var authTitleLogin: String { tr("cloud.auth.titleLogin") }
		public static var authTitleRegister: String { tr("cloud.auth.titleRegister") }
		public static var authTitle2FA: String { tr("cloud.auth.title2FA") }
		public static var authTabLogin: String { tr("cloud.auth.tabLogin") }
		public static var authTabRegister: String { tr("cloud.auth.tabRegister") }
		public static var authUsername: String { tr("cloud.auth.username") }
		public static var authPassword: String { tr("cloud.auth.password") }
		public static var authNickname: String { tr("cloud.auth.nickname") }
		public static var auth2FACode: String { tr("cloud.auth.twoFactorCode") }
		public static var auth2FAHint: String { tr("cloud.auth.twoFactorHint") }
		public static var authServer: String { tr("cloud.auth.server") }
		public static var authServerToggle: String { tr("cloud.auth.serverToggle") }
		public static var authSubmitLogin: String { tr("cloud.auth.submitLogin") }
		public static var authSubmitRegister: String { tr("cloud.auth.submitRegister") }
		public static var authSubmitVerify: String { tr("cloud.auth.submitVerify") }
		public static var authQuickBrowser: String { tr("cloud.auth.quickBrowser") }
		public static var authQuickStateMismatch: String { tr("cloud.auth.quickStateMismatch") }
		public static var authOrPassword: String { tr("cloud.auth.orPassword") }
		public static var authRequired: String { tr("cloud.auth.required") }
		public static var authPasswordShort: String { tr("cloud.auth.passwordShort") }
		public static var authCodeRequired: String { tr("cloud.auth.codeRequired") }
		public static var authSignOut: String { tr("cloud.auth.signOut") }
		public static var authSignOutConfirm: String { tr("cloud.auth.signOutConfirm") }
		public static var accountSection: String { tr("cloud.account.section") }
		public static var accountSignInCta: String { tr("cloud.account.signInCta") }
		public static var modeCloud: String { tr("cloud.mode.cloud") }
		public static var modeComputer: String { tr("cloud.mode.computer") }
		public static var newChat: String { tr("cloud.chat.newChat") }
		public static var placeholder: String { tr("cloud.chat.placeholder") }
		public static var greeting: String { tr("cloud.chat.greeting") }
		public static var subtitle: String { tr("cloud.chat.subtitle") }
		public static var prompt1: String { tr("cloud.chat.prompt1") }
		public static var prompt2: String { tr("cloud.chat.prompt2") }
		public static var prompt3: String { tr("cloud.chat.prompt3") }
		public static var selectModel: String { tr("cloud.chat.selectModel") }
		public static var forkFailed: String { tr("cloud.chat.forkFailed") }
		public static var stopFailed: String { tr("cloud.chat.stopFailed") }
		public static var noModels: String { tr("cloud.chat.noModels") }
		public static var thinking: String { tr("cloud.chat.thinking") }
		public static var streaming: String { tr("cloud.chat.streaming") }
		public static var stop: String { tr("cloud.chat.stop") }
		public static var send: String { tr("cloud.chat.send") }
		public static var copy: String { tr("cloud.chat.copy") }
		public static var emptyHistory: String { tr("cloud.chat.emptyHistory") }
		public static var pin: String { tr("cloud.chat.pin") }
		public static var unpin: String { tr("cloud.chat.unpin") }
		public static var delete: String { tr("cloud.chat.delete") }
		public static var deleteConfirm: String { tr("cloud.chat.deleteConfirm") }
		public static var untitled: String { tr("cloud.chat.untitled") }
		public static var switchComputer: String { tr("cloud.chat.switchComputer") }
		public static var switchCloud: String { tr("cloud.chat.switchCloud") }
		public static var drawerHistory: String { tr("cloud.drawer.history") }
		public static var drawerComputers: String { tr("cloud.drawer.computers") }
		public static var drawerNoComputers: String { tr("cloud.drawer.noComputers") }
		public static var drawerConnect: String { tr("cloud.drawer.connect") }
		public static var drawerConnecting: String { tr("cloud.drawer.connecting") }
		public static func drawerSessionsRunning(_ n: Int) -> String { tr("cloud.drawer.sessionsRunning \(n)") }
		public static var drawerPairQR: String { tr("cloud.drawer.pairQR") }
		public static var drawerRefresh: String { tr("cloud.drawer.refresh") }
		public static var drawerSettings: String { tr("cloud.drawer.settings") }
		public static var backToChat: String { tr("cloud.chat.backToChat") }
		public static var unpairedOnlineHint: String { tr("cloud.unpaired.onlineHint") }
		public static func drawerQuotaRemaining(_ value: String) -> String { tr("cloud.drawer.quotaRemaining \(value)") }
		public static var welcomeTitle: String { tr("cloud.welcome.title") }
		public static var welcomeDescription: String { tr("cloud.welcome.description") }
		public static var welcomeSignIn: String { tr("cloud.welcome.signIn") }
		public static var welcomePair: String { tr("cloud.welcome.pair") }
		public static var settingsAccountTitle: String { tr("cloud.settings.accountTitle") }
		public static var settingsAccountSubtitle: String { tr("cloud.settings.accountSubtitle") }
		public static var settingsAgentTitle: String { tr("cloud.settings.agentTitle") }
		public static var settingsAgentSubtitle: String { tr("cloud.settings.agentSubtitle") }
		public static var settingsComputersHeader: String { tr("cloud.settings.computersHeader") }
		public static var settingsGeneralHeader: String { tr("cloud.settings.generalHeader") }
		public static var accountProfileHeader: String { tr("cloud.account.profileHeader") }
		public static var accountUsername: String { tr("cloud.account.username") }
		public static var accountEmail: String { tr("cloud.account.email") }
		public static var accountNickname: String { tr("cloud.account.nickname") }
		public static var accountEditNickname: String { tr("cloud.account.editNickname") }
		public static var accountNicknameSaved: String { tr("cloud.account.nicknameSaved") }
		public static var accountSubscriptionHeader: String { tr("cloud.account.subscriptionHeader") }
		public static var accountNoSubscription: String { tr("cloud.account.noSubscription") }
		public static func accountQuotaUsed(_ used: String, _ limit: String) -> String { tr("cloud.account.quotaUsed \(used) \(limit)") }
		public static func accountResetAt(_ value: String) -> String { tr("cloud.account.resetAt \(value)") }
		public static func accountExpiresAt(_ value: String) -> String { tr("cloud.account.expiresAt \(value)") }
		public static var accountOpenWallet: String { tr("cloud.account.openWallet") }
		public static var accountRedeemHeader: String { tr("cloud.account.redeemHeader") }
		public static var accountRedeemHint: String { tr("cloud.account.redeemHint") }
		public static var accountRedeemAction: String { tr("cloud.account.redeemAction") }
		public static func accountRedeemSuccess(_ tokens: String) -> String { tr("cloud.account.redeemSuccess \(tokens)") }
		public static var accountUsageHeader: String { tr("cloud.account.usageHeader") }
		public static var accountUsage7d: String { tr("cloud.account.usage7d") }
		public static var accountUsage30d: String { tr("cloud.account.usage30d") }
		public static var accountUsageRequests: String { tr("cloud.account.usageRequests") }
		public static var accountUsageTokens: String { tr("cloud.account.usageTokens") }
		public static var accountUsageCredits: String { tr("cloud.account.usageCredits") }
		public static var accountUsageEmpty: String { tr("cloud.account.usageEmpty") }
		public static var accountSecurityHeader: String { tr("cloud.account.securityHeader") }
		public static var accountChangePassword: String { tr("cloud.account.changePassword") }
		public static var accountOldPassword: String { tr("cloud.account.oldPassword") }
		public static var accountNewPassword: String { tr("cloud.account.newPassword") }
		public static var accountConfirmPassword: String { tr("cloud.account.confirmPassword") }
		public static var accountPasswordMismatch: String { tr("cloud.account.passwordMismatch") }
		public static var accountPasswordUpdated: String { tr("cloud.account.passwordUpdated") }
		public static var accountAnnouncementsHeader: String { tr("cloud.account.announcementsHeader") }
		public static var accountNoAnnouncements: String { tr("cloud.account.noAnnouncements") }
		public static var agentDefaultModel: String { tr("cloud.agent.defaultModel") }
		public static var agentDefaultModelsHeader: String { tr("cloud.agent.defaultModelsHeader") }
		public static var agentDefaultChatModel: String { tr("cloud.agent.defaultChatModel") }
		public static var agentDefaultImageModel: String { tr("cloud.agent.defaultImageModel") }
		public static var agentDefaultVideoModel: String { tr("cloud.agent.defaultVideoModel") }
		public static var agentDefaultModelsHint: String { tr("cloud.agent.defaultModelsHint") }
		public static var modelSearchHint: String { tr("cloud.model.searchHint") }
		public static var modelVendorOther: String { tr("cloud.model.vendorOther") }
		public static var modelDefaultBadge: String { tr("cloud.model.defaultBadge") }
		public static var modelAutoSelected: String { tr("cloud.model.autoSelected") }
		public static var agentReasoningHeader: String { tr("cloud.agent.reasoningHeader") }
		public static var agentEffortAuto: String { tr("cloud.agent.effortAuto") }
		public static var agentEffortLow: String { tr("cloud.agent.effortLow") }
		public static var agentEffortMedium: String { tr("cloud.agent.effortMedium") }
		public static var agentEffortHigh: String { tr("cloud.agent.effortHigh") }
		public static var agentAutoExpandThinking: String { tr("cloud.agent.autoExpandThinking") }
		public static var agentSystemPromptHeader: String { tr("cloud.agent.systemPromptHeader") }
		public static var agentSystemPromptHint: String { tr("cloud.agent.systemPromptHint") }
		public static var agentPresetGeneral: String { tr("cloud.agent.presetGeneral") }
		public static var agentPresetGeneralPrompt: String { tr("cloud.agent.presetGeneralPrompt") }
		public static var agentPresetCoding: String { tr("cloud.agent.presetCoding") }
		public static var agentPresetCodingPrompt: String { tr("cloud.agent.presetCodingPrompt") }
		public static var agentPresetWriting: String { tr("cloud.agent.presetWriting") }
		public static var agentPresetWritingPrompt: String { tr("cloud.agent.presetWritingPrompt") }
		public static var agentPresetTranslate: String { tr("cloud.agent.presetTranslate") }
		public static var agentPresetTranslatePrompt: String { tr("cloud.agent.presetTranslatePrompt") }
		public static var agentServerHeader: String { tr("cloud.agent.serverHeader") }
		public static var agentServerReset: String { tr("cloud.agent.serverReset") }
		public static var agentServerChange: String { tr("cloud.agent.serverChange") }
		public static var agentServerWarning: String { tr("cloud.agent.serverWarning") }
		public static var agentServerApply: String { tr("cloud.agent.serverApply") }
		public static var agentSaved: String { tr("cloud.agent.saved") }
		public static var save: String { tr("cloud.common.save") }
		public static var searchHint: String { tr("cloud.chat.searchHint") }
		public static var settingsTitle: String { tr("cloud.chat.settingsTitle") }
		public static var titleLabel: String { tr("cloud.chat.titleLabel") }
		public static var systemPromptLabel: String { tr("cloud.chat.systemPromptLabel") }
		public static var exportMarkdown: String { tr("cloud.chat.exportMarkdown") }
		public static var regenerate: String { tr("cloud.chat.regenerate") }
		public static var editResend: String { tr("cloud.chat.editResend") }
		public static var editTitle: String { tr("cloud.chat.editTitle") }
		public static var attach: String { tr("cloud.chat.attach") }
		public static var attachPhotos: String { tr("cloud.chat.attachPhotos") }
		public static var attachFiles: String { tr("cloud.chat.attachFiles") }
		public static var voice: String { tr("cloud.chat.voice") }
		public static var voiceStop: String { tr("cloud.chat.voiceStop") }
		public static var readAloud: String { tr("cloud.chat.readAloud") }
		public static var renameTitle: String { tr("cloud.chat.renameTitle") }
		public static var rename: String { tr("cloud.chat.rename") }
		public static var noSearchResults: String { tr("cloud.chat.noSearchResults") }
		public static var quotaCta: String { tr("cloud.chat.quotaCta") }
		public static var imageTag: String { tr("cloud.chat.imageTag") }
		public static var imageGenerated: String { tr("cloud.chat.imageGenerated") }
		public static var generatingImage: String { tr("cloud.chat.generatingImage") }
		public static var marketSkills: String { tr("cloud.chat.marketSkills") }
		public static var scrollBottom: String { tr("cloud.chat.scrollBottom") }
		public static var videoTag: String { tr("cloud.chat.videoTag") }
		public static var modelGroupText: String { tr("cloud.chat.modelGroupText") }
		public static var modelGroupImage: String { tr("cloud.chat.modelGroupImage") }
		public static var modelGroupVideo: String { tr("cloud.chat.modelGroupVideo") }
		public static var modeQuickImage: String { tr("cloud.chat.modeQuickImage") }
		public static var modeQuickVideo: String { tr("cloud.chat.modeQuickVideo") }
		public static var modeQuickSlides: String { tr("cloud.chat.modeQuickSlides") }
		public static var modeWebSearch: String { tr("cloud.chat.modeWebSearch") }
		public static var mediaAspectRatio: String { tr("cloud.chat.mediaAspectRatio") }
		public static var mediaDuration: String { tr("cloud.chat.mediaDuration") }
		public static var mediaRefHint: String { tr("cloud.chat.mediaRefHint") }
		public static var toolWebSearch: String { tr("cloud.chat.toolWebSearch") }
		public static var toolWebFetch: String { tr("cloud.chat.toolWebFetch") }
		public static var toolImageGen: String { tr("cloud.chat.toolImageGen") }
		public static var toolImageEdit: String { tr("cloud.chat.toolImageEdit") }
		public static var toolVideoGen: String { tr("cloud.chat.toolVideoGen") }
		public static var toolRenderArtifact: String { tr("cloud.chat.toolRenderArtifact") }
		public static var toolFailed: String { tr("cloud.chat.toolFailed") }
		public static var videoGenerating: String { tr("cloud.chat.videoGenerating") }
		public static var videoReady: String { tr("cloud.chat.videoReady") }
		public static var videoFailed: String { tr("cloud.chat.videoFailed") }
		public static var videoPlay: String { tr("cloud.chat.videoPlay") }
		public static var artifactSlides: String { tr("cloud.chat.artifactSlides") }
		public static var artifactChart: String { tr("cloud.chat.artifactChart") }
		public static var artifactSvg: String { tr("cloud.chat.artifactSvg") }
		public static var artifactHtml: String { tr("cloud.chat.artifactHtml") }
		public static var artifactPreview: String { tr("cloud.chat.artifactPreview") }
		public static var artifactExport: String { tr("cloud.chat.artifactExport") }
		public static var toolCreatePptx: String { tr("cloud.chat.toolCreatePptx") }
		public static var toolCreateDocx: String { tr("cloud.chat.toolCreateDocx") }
		public static var toolCreateXlsx: String { tr("cloud.chat.toolCreateXlsx") }
		public static var toolCreatePdf: String { tr("cloud.chat.toolCreatePdf") }
		public static var docPptx: String { tr("cloud.chat.docPptx") }
		public static var docDocx: String { tr("cloud.chat.docDocx") }
		public static var docXlsx: String { tr("cloud.chat.docXlsx") }
		public static var docPdf: String { tr("cloud.chat.docPdf") }
		public static func docPages(_ count: Int) -> String { tr("cloud.chat.docPages \(count)") }
		public static var docPreview: String { tr("cloud.chat.docPreview") }
		public static var docDownloadShare: String { tr("cloud.chat.docDownloadShare") }
		public static var docDownloading: String { tr("cloud.chat.docDownloading") }
	}

	public enum MouliUI {
		public static var loadMoreSessions: String { tr("session.loadMore") }
		public static var reviewPlan: String { tr("session.reviewPlan") }
		public static var queueTitle: String { tr("session.queue.title") }
		public static func queueCount(_ count: Int) -> String { tr("session.queue.count \(count)") }
		public static var queueFollowUp: String { tr("session.queue.send") }
		public static var queuePlaceholder: String { tr("session.queue.placeholder") }
		public static var queuePaused: String { tr("session.queue.paused") }
		public static var queueResume: String { tr("session.queue.resume") }
		public static var queueRemove: String { tr("session.queue.remove") }
		public static var queueGuide: String { tr("session.queue.guide") }
		public static var queueSteering: String { tr("session.queue.steering") }
		public static var queueCompaction: String { tr("session.queue.compaction") }
		public static var queueEmpty: String { tr("session.queue.empty") }
		public static var queueMore: String { tr("session.queue.more") }
		public static var queueFailed: String { tr("session.queue.failed") }
		public static var queueLoading: String { tr("session.queue.loading") }
		public static var automationWeekdays: String { tr("automations.weekdays") }
		public static var weekdayNames: [String] {
			[
				tr("automations.weekday.sunday"),
				tr("automations.weekday.monday"),
				tr("automations.weekday.tuesday"),
				tr("automations.weekday.wednesday"),
				tr("automations.weekday.thursday"),
				tr("automations.weekday.friday"),
				tr("automations.weekday.saturday"),
			]
		}
		public static var authHeroBadge: String { tr("auth.hero.badge") }
		public static var authHeroGreeting: String { tr("auth.hero.greeting") }
		public static var authQuickLoginCta: String { tr("auth.quickLogin.cta") }
		public static var authPasswordLoginCta: String { tr("auth.passwordLogin.cta") }
		public static var authPairComputerCta: String { tr("auth.pairComputer.cta") }
		public static var authTermsPrefix: String { tr("auth.terms.prefix") }
		public static var authTermsLinks: String { tr("auth.terms.links") }
		public static var authTermsRequired: String { tr("auth.terms.required") }
		public static var authHelpServer: String { tr("auth.help.server") }
		public static var drawerMainChat: String { tr("drawer.mainChat") }
		public static var drawerNewChat: String { tr("drawer.newChat") }
		public static var drawerComputerWorkspace: String { tr("drawer.computerWorkspace") }
		public static var drawerAutomations: String { tr("drawer.automations") }
		public static var drawerAbilities: String { tr("drawer.abilities") }
		public static var drawerMemory: String { tr("drawer.memory") }
		public static var drawerMore: String { tr("drawer.more") }
		public static var drawerLess: String { tr("drawer.less") }
		public static var drawerRecent: String { tr("drawer.recent") }
		public static var drawerFilterAll: String { tr("drawer.filter.all") }
		public static var drawerFilterCloud: String { tr("drawer.filter.cloud") }
		public static var drawerFilterComputer: String { tr("drawer.filter.computer") }
		public static var drawerSignIn: String { tr("drawer.signIn") }
		public static var drawerRemoteDesktop: String { tr("drawer.remoteDesktop") }
		public static var drawerTaskBoard: String { tr("drawer.taskBoard") }
		public static var drawerAnnouncements: String { tr("drawer.announcements") }
		public static var settingsManage: String { tr("settings.manage") }
		public static var settingsSubscribeCta: String { tr("settings.subscribe.cta") }
		public static var settingsSubscribeHint: String { tr("settings.subscribe.hint") }
		public static var settingsQuotaManage: String { tr("settings.quotaManage") }
		public static var settingsPersonaModels: String { tr("settings.personaModels") }
		public static var settingsVoice: String { tr("settings.voice") }
		public static var settingsAppearanceFont: String { tr("settings.appearanceFont") }
		public static var settingsMemory: String { tr("settings.memory") }
		public static var settingsMemoryOn: String { tr("settings.memory.on") }
		public static var settingsMemoryOff: String { tr("settings.memory.off") }
		public static var settingsNotifications: String { tr("settings.notifications") }
		public static var settingsComputerRemote: String { tr("settings.computerRemote") }
		public static var settingsSearchChat: String { tr("settings.searchChat") }
		public static var settingsOpenNewChatLaunch: String { tr("settings.openNewChatLaunch") }
		public static var settingsDefaultLaunchMode: String { tr("settings.defaultLaunchMode") }
		public static var automationsTitle: String { tr("automations.title") }
		public static var automationsNew: String { tr("automations.new") }
		public static var automationsEmpty: String { tr("automations.empty") }
		public static var automationsEmptyHint: String { tr("automations.emptyHint") }
		public static var automationsNotConnected: String { tr("automations.notConnected") }
		public static var automationsUnsupportedDesktop: String { tr("automations.unsupportedDesktop") }
		public static var automationsRunNow: String { tr("automations.runNow") }
		public static var automationsRunning: String { tr("automations.running") }
		public static var automationsDeleteConfirm: String { tr("automations.deleteConfirm") }
		public static var automationsNameLabel: String { tr("automations.nameLabel") }
		public static var automationsPromptLabel: String { tr("automations.promptLabel") }
		public static var automationsScheduleDaily: String { tr("automations.schedule.daily") }
		public static var automationsScheduleWeekly: String { tr("automations.schedule.weekly") }
		public static var automationsScheduleInterval: String { tr("automations.schedule.interval") }
		public static var automationsTimeLabel: String { tr("automations.timeLabel") }
		public static var automationsIntervalLabel: String { tr("automations.intervalLabel") }
		public static var automationsCreateAction: String { tr("automations.createAction") }
		public static var abilitiesTitle: String { tr("abilities.title") }
		public static var abilitiesTabMarket: String { tr("abilities.tab.market") }
		public static var abilitiesTabComputer: String { tr("abilities.tab.computer") }
		public static var abilitiesFilterAll: String { tr("abilities.filter.all") }
		public static var abilitiesFilterSkill: String { tr("abilities.filter.skill") }
		public static var abilitiesFilterPlugin: String { tr("abilities.filter.plugin") }
		public static var abilitiesFilterMcp: String { tr("abilities.filter.mcp") }
		public static var abilitiesFilterBundle: String { tr("abilities.filter.bundle") }
		public static var abilitiesSearchHint: String { tr("abilities.searchHint") }
		public static var abilitiesUseNow: String { tr("abilities.useNow") }
		public static var abilitiesEmpty: String { tr("abilities.empty") }
		public static var abilitiesComputerOffline: String { tr("abilities.computerOffline") }
		public static var memoryTitle: String { tr("memory.title") }
		public static var memoryCloudSection: String { tr("memory.cloud.section") }
		public static var memoryCloudEnable: String { tr("memory.cloud.enable") }
		public static var memoryCloudHint: String { tr("memory.cloud.hint") }
		public static var memoryCloudPlaceholder: String { tr("memory.cloud.placeholder") }
		public static var memoryDesktopSection: String { tr("memory.desktop.section") }
		public static var memoryScopeUser: String { tr("memory.scope.user") }
		public static var memoryScopeProject: String { tr("memory.scope.project") }
		public static var memorySaved: String { tr("memory.saved") }
		public static var memorySaveFailed: String { tr("memory.saveFailed") }
		public static var memoryDesktopOffline: String { tr("memory.desktopOffline") }
		public static var searchTitle: String { tr("search.title") }
		public static var searchPlaceholder: String { tr("search.placeholder") }
		public static var searchTabAll: String { tr("search.tab.all") }
		public static var searchTabCloud: String { tr("search.tab.cloud") }
		public static var searchTabComputer: String { tr("search.tab.computer") }
		public static var searchTabProjects: String { tr("search.tab.projects") }
		public static var searchEmptyPrompt: String { tr("search.emptyPrompt") }
		public static var searchMessages: String { tr("search.messages") }
		public static var searchLoading: String { tr("search.loading") }
		public static var searchFailed: String { tr("search.failed") }
		public static var searchLimit: String { tr("search.limit") }
		public static var searchTooLong: String { tr("search.tooLong") }
		public static var searchNoResults: String { tr("search.noResults") }
		public static var appearanceTitle: String { tr("appearance.title") }
		public static var appearancePreviewHeader: String { tr("appearance.previewHeader") }
		public static var appearancePreviewUser: String { tr("appearance.previewUser") }
		public static var appearancePreviewAssistant: String { tr("appearance.previewAssistant") }
		public static var appearanceFontSize: String { tr("appearance.fontSize") }
		public static var appearanceFontSmall: String { tr("appearance.font.small") }
		public static var appearanceFontStandard: String { tr("appearance.font.standard") }
		public static var appearanceFontLarge: String { tr("appearance.font.large") }
		public static var appearanceFontXLarge: String { tr("appearance.font.xlarge") }
		public static var appearanceThemeSystem: String { tr("appearance.theme.system") }
		public static var appearanceThemeLight: String { tr("appearance.theme.light") }
		public static var appearanceThemeDark: String { tr("appearance.theme.dark") }
		public static var voiceTitle: String { tr("voice.title") }
		public static var voiceAutoRead: String { tr("voice.autoRead") }
		public static var voiceAutoReadHint: String { tr("voice.autoReadHint") }
		public static var voiceRateHeader: String { tr("voice.rateHeader") }
		public static var voiceTestButton: String { tr("voice.testButton") }
		public static var voiceTestStop: String { tr("voice.testStop") }
		public static var voiceSampleText: String { tr("voice.sampleText") }
		public static var chatReadAloud: String { tr("chat.readAloud") }
		public static var chatReadStop: String { tr("chat.readStop") }
		public static var computerSettingsTitle: String { tr("computerSettings.title") }
		public static var drawerResources: String { tr("drawer.resources") }
		public static var resourcesTitle: String { tr("resources.title") }
		public static var resourcesSearchPlaceholder: String { tr("resources.searchPlaceholder") }
		public static var resourcesSourceAll: String { tr("resources.source.all") }
		public static var resourcesSourceCloud: String { tr("resources.source.cloud") }
		public static var resourcesSourceComputer: String { tr("resources.source.computer") }
		public static var resourcesCategoryAll: String { tr("resources.category.all") }
		public static var resourcesCategoryImage: String { tr("resources.category.image") }
		public static var resourcesCategoryVideo: String { tr("resources.category.video") }
		public static var resourcesCategoryDocument: String { tr("resources.category.document") }
		public static var resourcesCategoryCode: String { tr("resources.category.code") }
		public static var resourcesCategoryOther: String { tr("resources.category.other") }
		public static var resourcesGroupTimeline: String { tr("resources.group.timeline") }
		public static var resourcesGroupConversation: String { tr("resources.group.conversation") }
		public static var resourcesOpenConversation: String { tr("resources.openConversation") }
		public static var resourcesDelete: String { tr("resources.delete") }
		public static var resourcesDeleteConfirm: String { tr("resources.deleteConfirm") }
		public static var resourcesEmpty: String { tr("resources.empty") }
		public static var resourcesEmptyHint: String { tr("resources.emptyHint") }
		public static var resourcesComputerOfflineHint: String { tr("resources.computerOfflineHint") }
		public static var resourcesComputerUnsupportedHint: String { tr("resources.computerUnsupportedHint") }
		public static var resourcesOriginUpload: String { tr("resources.origin.upload") }
		public static var resourcesOriginGenerated: String { tr("resources.origin.generated") }
		public static var resourcesOriginFile: String { tr("resources.origin.file") }
		public static var resourcesShare: String { tr("resources.share") }
		public static func resourcesItemsCount(_ count: Int) -> String {
			tr("resources.itemsCount \(count)")
		}
		public static var panelTabFiles: String { tr("panel.tab.files") }
		public static var panelTabPlan: String { tr("panel.tab.plan") }
		public static var panelTabTodo: String { tr("panel.tab.todo") }
		public static var panelTabTasks: String { tr("panel.tab.tasks") }
		public static var panelPlanEmpty: String { tr("panel.plan.empty") }
		public static var panelTodoEmpty: String { tr("panel.todo.empty") }
		public static var panelTasksEmpty: String { tr("panel.tasks.empty") }
		public static var drawerKnowledge: String { tr("drawer.knowledge") }
		public static var drawerTeams: String { tr("drawer.teams") }
		public static var drawerBatchTasks: String { tr("drawer.batchTasks") }
		public static var drawerArchived: String { tr("drawer.archived") }
		public static var knowledgeTitle: String { tr("knowledge.title") }
		public static var knowledgeScan: String { tr("knowledge.scan") }
		public static var knowledgeScanning: String { tr("knowledge.scanning") }
		public static var knowledgeNewBase: String { tr("knowledge.newBase") }
		public static var knowledgeBaseName: String { tr("knowledge.baseName") }
		public static var knowledgeEmpty: String { tr("knowledge.empty") }
		public static var knowledgeOffline: String { tr("knowledge.offline") }
		public static var knowledgeViewWiki: String { tr("knowledge.viewWiki") }
		public static var knowledgeViewRaw: String { tr("knowledge.viewRaw") }
		public static var knowledgeDeleteConfirm: String { tr("knowledge.deleteConfirm") }
		public static var knowledgeStatusProcessed: String { tr("knowledge.status.processed") }
		public static var knowledgeStatusStale: String { tr("knowledge.status.stale") }
		public static var knowledgeStatusFailed: String { tr("knowledge.status.failed") }
		public static var knowledgeStatusUnprocessed: String { tr("knowledge.status.unprocessed") }
		public static var teamsTitle: String { tr("teams.title") }
		public static var teamsTabTeams: String { tr("teams.tab.teams") }
		public static var teamsTabSessions: String { tr("teams.tab.sessions") }
		public static var teamsTabAgents: String { tr("teams.tab.agents") }
		public static var teamsNewSession: String { tr("teams.newSession") }
		public static var teamsEmpty: String { tr("teams.empty") }
		public static var teamsOffline: String { tr("teams.offline") }
		public static var teamsMessagePlaceholder: String { tr("teams.messagePlaceholder") }
		public static var teamsSend: String { tr("teams.send") }
		public static var teamsStop: String { tr("teams.stop") }
		public static var teamsLeader: String { tr("teams.leader") }
		public static var batchTitle: String { tr("batch.title") }
		public static var batchEmpty: String { tr("batch.empty") }
		public static var batchOffline: String { tr("batch.offline") }
		public static var batchStart: String { tr("batch.start") }
		public static var batchStop: String { tr("batch.stop") }
		public static var batchReset: String { tr("batch.reset") }
		public static var batchRetry: String { tr("batch.retry") }
		public static var batchRun: String { tr("batch.run") }
		public static var archivedTitle: String { tr("archived.title") }
		public static var archivedEmpty: String { tr("archived.empty") }
		public static var archivedOffline: String { tr("archived.offline") }
		public static var archivedAction: String { tr("archived.action") }
		public static var archivedRestore: String { tr("archived.restore") }
		public static var spaceMoveTo: String { tr("space.moveTo") }
		public static var spaceMain: String { tr("space.main") }
		public static var skillUninstall: String { tr("skill.uninstall") }
		public static var skillUninstallConfirm: String { tr("skill.uninstallConfirm") }
		public static var skillInstallToComputer: String { tr("skill.installToComputer") }
		public static var skillInstalled: String { tr("skill.installed") }
		public static var skillEnabled: String { tr("skill.enabled") }
		public static var skillDisabled: String { tr("skill.disabled") }
		public static var panelTabGit: String { tr("panel.tab.git") }
		public static var panelGitEmpty: String { tr("panel.git.empty") }
		public static var panelGitNotRepo: String { tr("panel.git.notRepo") }
		public static var panelPlanApprove: String { tr("panel.plan.approve") }
		public static var panelPlanRevise: String { tr("panel.plan.revise") }
		public static var panelPlanFeedbackPlaceholder: String { tr("panel.plan.feedbackPlaceholder") }
		public static var panelPlanPendingReview: String { tr("panel.plan.pendingReview") }
		public static var panelModeDefault: String { tr("panel.mode.default") }
		public static var panelModePlan: String { tr("panel.mode.plan") }
		public static var panelTodoClear: String { tr("panel.todo.clear") }
		public static var panelTasksClearFinished: String { tr("panel.tasks.clearFinished") }
		public static var panelTasksStop: String { tr("panel.tasks.stop") }
		public static var sessionRetry: String { tr("session.retry") }
		public static var sessionCompact: String { tr("session.compact") }
		public static var knowledgeRetryFailed: String { tr("knowledge.retryFailed") }
		public static var knowledgeUpload: String { tr("knowledge.upload") }
		public static var knowledgeRename: String { tr("knowledge.rename") }
		public static var knowledgeUploadTooLarge: String { tr("knowledge.uploadTooLarge") }
		public static var teamsRenameSession: String { tr("teams.renameSession") }
		public static var teamsDeleteSession: String { tr("teams.deleteSession") }
		public static var teamsDeleteConfirm: String { tr("teams.deleteConfirm") }
		public static var batchResume: String { tr("batch.resume") }
		public static var batchOpenSession: String { tr("batch.openSession") }
		public static var batchDeleteTask: String { tr("batch.deleteTask") }
		public static var batchDeleteProject: String { tr("batch.deleteProject") }
		public static var batchDeleteConfirm: String { tr("batch.deleteConfirm") }
		public static func batchProgressSummary(_ done: Int, _ total: Int, _ running: Int, _ failed: Int) -> String {
			tr("batch.progressSummary \(done) \(total) \(running) \(failed)")
		}
		public static var spaceCreate: String { tr("space.create") }
		public static var spaceRename: String { tr("space.rename") }
		public static var spaceDelete: String { tr("space.delete") }
		public static var spaceNameLabel: String { tr("space.nameLabel") }
		public static var spaceDeleteConfirm: String { tr("space.deleteConfirm") }
		public static var spaceManage: String { tr("space.manage") }
		public static var commonRename: String { tr("common.rename") }
		public static var authTermsUserAgreement: String { tr("auth.terms.userAgreement") }
		public static var authTermsAnd: String { tr("auth.terms.and") }
		public static var authTermsPrivacyPolicy: String { tr("auth.terms.privacyPolicy") }
		public static var legalSectionTitle: String { tr("settings.legal.title") }
		public static var legalUserAgreement: String { tr("settings.legal.userAgreement") }
		public static var legalPrivacyPolicy: String { tr("settings.legal.privacyPolicy") }
		public static var legalFeedback: String { tr("settings.legal.feedback") }
		public static var feedbackTitle: String { tr("feedback.title") }
		public static var feedbackPlaceholder: String { tr("feedback.placeholder") }
		public static var feedbackSubmit: String { tr("feedback.submit") }
		public static var feedbackSent: String { tr("feedback.sent") }
		public static var accountDeleteAction: String { tr("account.delete.action") }
		public static var accountDeleteTitle: String { tr("account.delete.title") }
		public static var accountDeleteMessage: String { tr("account.delete.message") }
		public static var accountDeletePasswordHint: String { tr("account.delete.passwordHint") }
		public static var accountDeleteConfirm: String { tr("account.delete.confirm") }
		public static var reportAction: String { tr("report.action") }
		public static var reportTitle: String { tr("report.title") }
		public static var reportReasonInappropriate: String { tr("report.reason.inappropriate") }
		public static var reportReasonIllegal: String { tr("report.reason.illegal") }
		public static var reportReasonMisinformation: String { tr("report.reason.misinformation") }
		public static var reportReasonCopyright: String { tr("report.reason.copyright") }
		public static var reportReasonOther: String { tr("report.reason.other") }
		public static var reportDetailHint: String { tr("report.detailHint") }
		public static var reportSubmitted: String { tr("report.submitted") }
		public static var cloudAttachCamera: String { tr("cloud.attach.camera") }
		public static var cloudFileInvalid: String { tr("cloud.upload.invalid") }
		public static var cloudUploadBudget: String { tr("cloud.upload.budget") }
		public static var cloudUploadOriginal: String { tr("cloud.upload.original") }
		public static var cloudPreparing: String { tr("cloud.upload.preparing") }
		public static var cloudUploadFailed: String { tr("cloud.upload.failed") }
	}
}

private func tr(_ key: String.LocalizationValue) -> String {
	String(localized: key, bundle: L10n.bundle, locale: L10n.locale)
}

public enum TimeFormat {
	public static func relative(_ timestamp: Double, now: Double = WallClock.nowMs()) -> String {
		let diff = max(0, now - timestamp)
		let minutes = Int(diff / 60_000)
		if minutes < 1 { return L10n.Common.justNow }
		if minutes < 25 { return L10n.Common.minutesAgo(minutes) }
		if minutes < 45 { return L10n.Common.halfHourAgo }
		let hours = minutes / 60
		if hours < 1 { return L10n.Common.minutesAgo(minutes) }
		if hours < 24 { return L10n.Common.hoursAgo(hours) }
		return L10n.Common.daysAgo(hours / 24)
	}

	public static func clock(_ timestamp: Double) -> String {
		let date = Date(timeIntervalSince1970: timestamp / 1000)
		let parts = Calendar.current.dateComponents([.hour, .minute], from: date)
		return String(format: "%@ %02d:%02d", L10n.Common.today, parts.hour ?? 0, parts.minute ?? 0)
	}
}
