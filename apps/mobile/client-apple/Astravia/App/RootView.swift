import SwiftUI
import AstraviaKit

typealias Slot = ComputerDrafts.Target

/// Pages inside the Home drawer.
enum Route: Hashable {
	case project(String)
	case settings
	case account
	case automations
	case abilities
	case memory
	case resources
	case knowledge
	case teams
	case batchTasks
	case projectManagement
	case archivedSessions
	case globalSearch
	case appearance
	case voiceSettings
	case computerSettings
}

/// Navigation state shared by every screen: the session in the root slot, and
/// Home as a drawer over it with its own stack.
@Observable
final class Router {
	private let cloud: CloudChatModel
	private(set) var sessionRequest = 0

	init(cloud: CloudChatModel) {
		self.cloud = cloud
	}

	private(set) var drafts = ComputerDrafts()
	var slot: Slot { drafts.target }
	/// Home's pages, kept while the drawer is closed so it reopens where it was left.
	var path: [Route] = []
	var drawerOpen = false
	/// Updated by `HomeDrawer` when the window is wide enough to pin Home beside the slot.
	var homeBeside = false
	/// Whether the pinned sidebar is currently visible on wide windows; defaults to pinned.
	var sidebarVisible = true
	/// The pairing screen, opened on purpose from an empty state or Settings.
	var showPairing = false
	/// The cloud account sign-in / register / 2FA sheet.
	var showCloudAuth = false
	/// The task board, a sheet over whatever is showing.
	var showBoard = false
	var showApprovals = false
	/// Settings as a sheet on wide iPad windows, matching the task board.
	var showSettings = false
	/// Active modal feature page opened from the unified drawer.
	var activeFeature: Route?
	/// The computer's screen, full screen over everything.
	var showRemote = false
	/// Wait for the current sheet to dismiss before a destination opens another one.
	private var afterSheet: (() -> Void)?

	/// What New Session had when its start failed, put back when it reopens.
	var failedStart: NewSessionStart?

	func openDrawer() {
		if homeBeside {
			withAnimation(.snappy) { sidebarVisible = true }
			return
		}
		dismissKeyboard()
		withAnimation(.snappy) { drawerOpen = true }
	}

	func toggleSidebar() {
		guard homeBeside else { return }
		withAnimation(.snappy) { sidebarVisible.toggle() }
	}

	func closeDrawer() {
		guard drawerOpen else { return }
		withAnimation(.snappy) { drawerOpen = false }
	}

	func openSettings() {
		dismissKeyboard()
		showBoard = false
		showSettings = true
	}

	func openFeature(_ route: Route) {
		dismissKeyboard()
		showBoard = false
		activeFeature = route
	}

	private func afterCurrentSheet(_ action: @escaping () -> Void) {
		guard showSettings || showApprovals || activeFeature != nil || showBoard || showCloudAuth || showPairing || showRemote || afterSheet != nil else {
			action()
			return
		}
		closePresentations()
		afterSheet = action
	}

	func sheetDismissed() {
		let next = afterSheet
		afterSheet = nil
		next?()
	}

	func openCloudAuth() {
		dismissKeyboard()
		afterCurrentSheet { [weak self] in self?.showCloudAuth = true }
	}

	func openPairing() {
		dismissKeyboard()
		afterCurrentSheet { [weak self] in self?.showPairing = true }
	}

	func openApprovals() {
		dismissKeyboard()
		afterCurrentSheet { [weak self] in self?.showApprovals = true }
	}

	func openBoard() {
		dismissKeyboard()
		afterCurrentSheet { [weak self] in self?.showBoard = true }
	}

	func openRemote() {
		dismissKeyboard()
		afterCurrentSheet { [weak self] in self?.showRemote = true }
	}

	/// From the board to Home's whole list.
	func showAllSessions() {
		showBoard = false
		withoutAnimation { path.removeAll() }
		openDrawer()
	}

	/// Opening the computer workspace from cloud chat resumes a pending project draft.
	func openComputerWorkspace() {
		if cloud.mode == .cloud, drafts.composer.draft != PromptDraft() {
			cloud.setMode(.computer)
		} else {
			startNewSession()
		}
	}

	func startNewSession(in projectCwd: String? = nil) {
		fill(.newSession(projectCwd: projectCwd))
	}

	/// Puts `sessionId`'s chat in the slot.
	func show(_ sessionId: String) {
		afterCurrentSheet { [weak self] in
			guard let self else { return }
			sessionRequest += 1
			fill(.session(sessionId))
		}
	}

	/// A deletion arriving in the background must not pull the user out of a cloud chat.
	func clearDeletedSession(_ id: String) {
		withoutAnimation { drafts.forgetSession(id) }
	}

	/// Back to New Session with what was typed, unless the user already left `sessionId`'s chat.
	func returnToNewSession(_ start: NewSessionStart, from sessionId: String) {
		guard slot == .session(sessionId) else { return }
		failedStart = start
		withoutAnimation {
			drafts.open(.newSession(projectCwd: start.projectCwd))
			drafts.composer.draft = start.draft
		}
	}

	/// Unpaired: nothing of the old desktop stays on screen.
	func reset() {
		withoutAnimation {
			drafts = ComputerDrafts()
			path.removeAll()
			drawerOpen = false
			closePresentations()
		}
	}

	private func closePresentations() {
		afterSheet = nil
		failedStart = nil
		activeFeature = nil
		showPairing = false
		showCloudAuth = false
		showRemote = false
		showApprovals = false
		showBoard = false
		showSettings = false
	}

	/// The slot changes at once, under the drawer as it slides away.
	private func fill(_ next: Slot) {
		cloud.setMode(.computer)
		withoutAnimation { drafts.open(next) }
		closePresentations()
		closeDrawer()
	}

	private func withoutAnimation(_ change: () -> Void) {
		var transaction = Transaction()
		transaction.disablesAnimations = true
		withTransaction(transaction, change)
	}
}

struct RootView: View {
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(SessionNotifier.self) private var notifier
	@State private var router: Router
	let sharedInbox: SharedDraftInbox?

	init(cloud: CloudChatModel, sharedInbox: SharedDraftInbox?) {
		self.sharedInbox = sharedInbox
		_router = State(initialValue: Router(cloud: cloud))
	}

	private var showCloudChat: Bool { cloud.mode == .cloud && cloud.authenticated }

	var body: some View {
		HomeDrawer(enabled: showCloudChat || cloud.authenticated || model.paired) {
			NavigationStack {
				if showCloudChat {
					CloudChatView()
				} else {
					switch router.slot {
					case let .newSession(projectCwd):
						NewSessionView(projectCwd: projectCwd, composer: router.drafts.composer).id(ObjectIdentifier(router.drafts.composer))
					case let .session(id):
						if let session = model.session(model.resolve(id)), session.worktree?.removed == true {
							RemovedWorktreeView(session: session).id(id)
						} else {
							SessionView(sessionId: id, composer: router.drafts.composer).id(id)
						}
					}
				}
			}
		} drawer: {
			CloudDrawerView().id(model.desktop?.desktopIdentityKey)
		}
		.safeAreaInset(edge: .top, spacing: 0) {
			if !model.approvals.items.isEmpty || model.approvals.problem != nil {
				Button(action: router.openApprovals) {
					HStack {
						Label(L10n.Approvals.title, systemImage: "checkmark.shield")
						Spacer()
						if model.approvals.problem != nil { Image(systemName: "exclamationmark.circle") }
						else { Text(model.approvals.items.count, format: .number) }
						Image(systemName: "chevron.right")
					}
					.font(.subheadline.weight(.medium))
					.padding(.horizontal)
					.frame(minHeight: 44)
					.background(Theme.blue.opacity(0.1))
				}
				.accessibilityIdentifier("approval-inbox")
			}
		}
		.tint(Theme.ink)
		.preferredColorScheme(preferredScheme)
		.environment(\.chatFontScale, CGFloat(cloud.textScale.factor))
		.environment(router)
		.modifier(DesktopPushRouting(router: router))
		.modifier(SchedulePushRouting(router: router))
		.modifier(IncomingShare(router: router, inbox: sharedInbox))
		.background {
			if model.paired {
				Group {
					Button("") { router.startNewSession() }
						.keyboardShortcut("n", modifiers: .command)
					Button("") { router.openSettings() }
						.keyboardShortcut(",", modifiers: .command)
					Button("") { router.toggleSidebar() }
						.keyboardShortcut("s", modifiers: [.command, .control])
				}
				.opacity(0)
				.allowsHitTesting(false)
				.accessibilityHidden(true)
			}
		}
		.sheet(isPresented: $router.showPairing, onDismiss: { model.cancelPairing(); router.sheetDismissed() }) {
			PairView()
				.environment(router)
		}
		.sheet(isPresented: $router.showCloudAuth, onDismiss: { router.sheetDismissed() }) {
			CloudAuthView {
				router.showCloudAuth = false
				cloud.setMode(.cloud)
			}
		}
		.sheet(isPresented: $router.showApprovals, onDismiss: { router.sheetDismissed() }) {
			ApprovalInboxView().id(model.desktop?.desktopIdentityKey)
		}
		.sheet(isPresented: $router.showBoard, onDismiss: { router.sheetDismissed() }) {
			TaskBoardSheet()
				.environment(router)
		}
		.sheet(isPresented: $router.showSettings, onDismiss: { router.sheetDismissed() }) {
			SettingsSheet()
				.environment(router)
		}
		.sheet(item: Binding(
			get: { router.activeFeature.map(FeatureSheetID.init) },
			set: { router.activeFeature = $0?.route }
		), onDismiss: { router.sheetDismissed() }) { item in
			NavigationStack {
				featureDestination(for: item.route)
					.toolbar {
						ToolbarItem(placement: .topBarTrailing) {
							Button(L10n.Common.close, systemImage: "xmark") { router.activeFeature = nil }
						}
					}
			}
			.id(item.route == .projectManagement && model.online && model.link.desktop?.projectManagement == true)
			.environment(router)
			.presentationDragIndicator(.visible)
			.presentationSizing(.page)
		}
		.fullScreenCover(isPresented: $router.showRemote, onDismiss: { router.sheetDismissed() }) {
			RemoteDesktopScreen()
		}
		// Content fades out under every bar, as on iOS 26; iOS 27 otherwise draws a hard edge.
		// Outside the sheet above so it reaches every page, sheets included.
		.scrollEdgeEffectStyle(.soft, for: .all)
		.alert(model.lastError ?? "", isPresented: Binding(get: { model.lastError != nil }, set: { if !$0 { model.clearError() } })) {
			Button(L10n.Common.confirm, role: .cancel) { model.clearError() }
		}
		.onChange(of: model.desktop?.desktopIdentityKey) { previous, _ in
			if previous != nil { router.reset() }
			QuickActions.update(paired: model.paired)
		}
		// The icon's menu asked for the screen; pairing comes first without a computer.
		.onChange(of: QuickActions.shared.remoteRequested, initial: true) { _, requested in
			guard requested, model.ready else { return }
			QuickActions.shared.remoteRequested = false
			if model.paired { router.openRemote() } else { router.showPairing = true }
		}
		.onChange(of: model.ready) { _, ready in
			guard ready else { return }
			cloud.ensureValidStartupMode(paired: model.paired)
			openRequestedSession()
			QuickActions.update(paired: model.paired)
			if QuickActions.shared.remoteRequested {
				QuickActions.shared.remoteRequested = false
				if model.paired { router.openRemote() } else { router.showPairing = true }
			}
		}
		.onChange(of: model.startedSessions) { old, new in
			for (local, id) in new where old[local] != id { router.drafts.resolveSession(local, as: id) }
		}
		// The chat in the slot was deleted, here or on the desktop.
		.onChange(of: model.sessions.map(\.id)) { old, new in
			guard case let .session(slotted) = router.slot else { return }
			let id = model.resolve(slotted)
			if old.contains(id), !new.contains(id) { router.clearDeletedSession(slotted) }
		}
		#if DEBUG
		// Screenshots of a chat without driving the UI: `-AstraviaOpenSession <id>` opens it once paired;
		// `-AstraviaOpenSession new` keeps New Session.
		.task(id: model.sessionsLoaded) {
			let arguments = ProcessInfo.processInfo.arguments
			guard model.sessionsLoaded, router.slot == .newSession(),
			      let index = arguments.firstIndex(of: "-AstraviaOpenSession"), index + 1 < arguments.count
			else { return }
			let target = arguments[index + 1]
			if target != "new" { router.show(target) }
		}
		#endif
		// A notification or the Live Activity was tapped.
		.onChange(of: notifier.requestedSession, initial: true) { _, _ in
			openRequestedSession()
		}
		.onOpenURL { url in
			if url.scheme?.lowercased() == "astravia", url.host?.lowercased() == "oauth" {
				Task {
					if (try? await cloud.completeBrowserOAuth(callbackURL: url)) == true {
						router.showCloudAuth = false
						cloud.setMode(.cloud)
					}
				}
				return
			}
			if let sessionId = SessionLink.sessionId(url) {
				notifier.requestedSession = sessionId
				return
			}
			// Case-blind: a code-only QR code is upper case.
			guard url.scheme?.lowercased() == PairingURI.scheme, url.host?.lowercased() == PairingURI.host else { return }
			Task {
				if await model.pairWithCode(url.absoluteString) {
					router.showPairing = false
					model.refreshLink()
				}
			}
		}
	}

	private func openRequestedSession() {
		guard model.ready, let sessionId = notifier.requestedSession else { return }
		notifier.requestedSession = nil
		if model.paired { router.show(sessionId) }
	}

	private var preferredScheme: ColorScheme? {
		switch cloud.themeMode {
		case .system: nil
		case .light: .light
		case .dark: .dark
		}
	}

	@ViewBuilder
	private func featureDestination(for route: Route) -> some View {
		switch route {
		case .account: AccountSettingsView()
		case .automations: AutomationsView()
		case .abilities: AbilitiesView()
		case .memory: MemoryView()
		case .resources: ResourceLibraryView()
		case .knowledge: KnowledgeBaseView().id(model.desktop?.pairingId)
		case .teams: AgentTeamsView().id(model.desktop?.pairingId)
		case .batchTasks: BatchTasksView()
		case .projectManagement: ProjectManagementView()
		case .archivedSessions: ArchivedSessionsView()
		case .globalSearch: GlobalSearchView()
		case .appearance: AppearanceSettingsView()
		case .voiceSettings: VoiceSettingsView()
		case .computerSettings: ComputerSettingsView()
		case let .project(cwd): ProjectView(cwd: cwd)
		case .settings: SettingsView()
		}
	}
}

private struct FeatureSheetID: Identifiable {
	let route: Route
	var id: String { String(describing: route) }
}
