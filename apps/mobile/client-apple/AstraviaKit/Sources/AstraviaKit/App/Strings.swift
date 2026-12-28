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
