import CoreTransferable
import UniformTypeIdentifiers
import SwiftUI
import AstraviaKit

private enum SessionUtility: String, Identifiable {
	case terminal, diagnostics
	var id: Self { self }
}

struct SessionView: View {
	let sessionId: String
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(Router.self) private var router
	@Environment(\.slotWidth) private var slotWidth
	let composer: ComposerController
	@State private var pageWidth: CGFloat = 0
	@State private var renaming = false
	@State private var newTitle = ""
	/// Set when the user sends a prompt so the transcript scrolls to the new message once appended.
	@State private var scrollToBottomPending = false
	/// The panel the More menu opened.
	@State private var panel: SessionPanel?
	@State private var showGoal = false
	@State private var showQueue = false
	@State private var showVersions = false
	@State private var showTags = false
	@State private var showTimeline = false
	@State private var exportFormat: ChatExportFormat?
	@State private var utility: SessionUtility?
	@State private var scheduling: RemoteSessionSummary?
	@State private var timelineTarget: String?
	@State private var submittingFollowUp = false
	/// A desktop file a reply linked to, being previewed, and the link action that opens it.
	@State private var links = ReplyLinks()
	/// Caches `ChatLines` + block-expanded `ChatDisplayRow`s across unrelated view updates.
	@State private var displayCache = SessionDisplayCache()
	/// Reads each reply aloud as it is written.
	@AppStorage(ReadAloud.autoReadKey) private var autoRead = true
	/// How much of the latest reply has gone to the reader.
	@State private var speechFeed = SpeechFeed()

	private var effectivePageWidth: CGFloat { slotWidth > 0 ? slotWidth : pageWidth }

	/// Keeps the reading column centered on wide iPad panes via padding rather than
	/// wrapping `LazyVStack` in `.frame(...)`, which breaks `.scrollPosition` virtualization.
	private var horizontalInset: CGFloat {
		let width = effectivePageWidth
		guard width > 0 else { return 20 }
		return max(20, ((width - CGFloat(AdaptiveLayout.contentMaxWidth)) / 2).rounded())
	}

	/// The desktop's id; a chat opened by New Session starts on a local one.
	private var id: String { model.resolve(sessionId) }
	/// The first prompt of a new session is still on its way to the desktop.
	private var starting: Bool { model.isStarting(sessionId) }
	/// Per-session observable box so streaming in another session never invalidates this view.
	private var box: TranscriptBox { model.transcriptBox(id) }
	/// New Session from here starts in this chat's project; `nil` is the conversations.
	private var newSessionCwd: String? {
		guard let cwd = model.session(id)?.projectCwd, cwd != model.conversationCwd else { return nil }
		return cwd
	}
	/// Tool names the desktop draws with a plugin view (ADR-0173).
	private var viewTools: Set<String> { model.canShowPluginViews ? model.pluginViews.toolNames : [] }

	private var pendingReview: Bool {
		let pending = model.session(id).map { $0.pendingPlanReview == true } ?? (box.state.sessionState.pendingPlanReview == true)
		return pending && model.online && model.isAvailable(.plan) && !starting
	}

	private var queueAvailable: Bool {
		!starting && model.isSessionQueueAvailable(id)
	}

	private func openPendingReview() {
		guard pendingReview, box.state.pendingQuestion == nil, panel == nil, links.file == nil, !showGoal, !showVersions, !showTimeline, !showTags, exportFormat == nil, utility == nil, !showQueue, scheduling == nil else { return }
		panel = .plan
	}

	private func sendFollowUp(_ draft: PromptDraft) {
		guard !submittingFollowUp else { return }
		submittingFollowUp = true
		let target = id
		dismissKeyboard()
		Task {
			defer { submittingFollowUp = false }
			if await model.queueFollowUp(target, draft: draft) { composer.accepted(draft) }
		}
	}

	var body: some View {
		let transcript = box.state
		let active = transcript.sessionState.status.isActive
		let built = displayCache.resolve(
			items: transcript.items,
			waiting: active,
			viewTools: viewTools,
			hasOlder: transcript.hasOlder
		)
		let rows = built.rows
		let speechSource = SpeechSource.latest(built.lines)

		Group {
			if rows.isEmpty {
				VStack {
					Text(transcript.loaded ? (model.session(id)?.title ?? "") : L10n.Chat.loadingHistory)
						.font(.system(size: 13))
						.foregroundStyle(Theme.dim)
						.frame(maxWidth: .infinity)
						.padding(.vertical, 64)
					Spacer(minLength: 0)
				}
				.frame(maxWidth: .infinity, maxHeight: .infinity)
				.contentShape(Rectangle())
				.onTapGesture { dismissKeyboard() }
			} else {
				ChatTranscriptView(
					sessionId: id,
					rows: rows,
					hasOlder: transcript.hasOlder,
					olderFailed: model.olderFailed.contains(id),
					oldestItemId: transcript.items.first?.id ?? "",
					historyGeneration: box.historyGeneration,
					liveDetail: transcript.sessionState.detail,
					horizontalInset: horizontalInset,
					links: links,
					scrollToBottomPending: $scrollToBottomPending,
					timelineTarget: $timelineTarget,
					fetchOlder: { await model.fetchOlder(id) },
					insertOlder: { page, currentTop in
						insertOlder(page, currentTop: currentTop, transcript: transcript, active: active, viewTools: viewTools)
					}
				)
			}
		}
		.environment(\.toolOutputSession, model.online && model.link.desktop?.toolResult == true && !starting ? id : nil)
		.background(Theme.page)
		.onGeometryChange(for: CGFloat.self, of: \.size.width) { pageWidth = $0 }
		// A bar, not a plain inset: the conversation fades out under the composer like it
		// does under the title, instead of running into it.
		.safeAreaBar(edge: .bottom) {
			// While the agent waits on an answer, the question takes the composer's place.
			Group {
				if let request = transcript.pendingQuestion {
					QuestionPanel(
						request: request,
						onSubmit: { answers in Task { await model.respond(id, requestId: request.requestId, answers: answers) } },
						onCancel: { Task { await model.respond(id, requestId: request.requestId, answers: [], cancelled: true) } }
					)
					.id(request.requestId)
				} else if pendingReview {
					Button(L10n.MouliUI.reviewPlan, systemImage: "list.clipboard", action: openPendingReview)
						.buttonStyle(.borderedProminent)
						.accessibilityIdentifier("chat.reviewPlan")
						.padding(.vertical, 8)
				} else {
					composerArea(active: active)
				}
			}
			.frame(maxWidth: CGFloat(AdaptiveLayout.contentMaxWidth))
			.frame(maxWidth: .infinity)
		}
		.animation(.snappy, value: transcript.pendingQuestion?.requestId)
		.onChange(of: queueAvailable) { _, available in
			if !available { showQueue = false }
		}
		.onChange(of: pendingReview, initial: true) { _, _ in openPendingReview() }
		.onChange(of: router.sessionRequest) { _, _ in openPendingReview() }
		// The feed moves on even with reading off, so turning it on does not read out a backlog.
		.onChange(of: speechSource, initial: true) { _, source in
			guard let source else { return }
			let lines = speechFeed.next(source)
			if autoRead { ReadAloud.shared.enqueue(lines, turnId: source.turnId, rate: cloud.voiceRate) }
		}
		.onChange(of: autoRead) { _, on in
			if !on { ReadAloud.shared.stop() }
		}
		.onDisappear { ReadAloud.shared.stop() }
		.navigationBarTitleDisplayMode(.inline)
		// The composer takes the bottom edge; a tab bar under it would stack two glass bars.
		.toolbar {
			ToolbarItem(placement: .topBarLeading) { DrawerButton() }
			// Beside the drawer button rather than centred, so a long title gets the width the buttons leave.
			ToolbarItem(placement: .topBarLeading) {
				ModelMenu(sessionId: id, busy: active || starting, pageWidth: effectivePageWidth)
			}
			.sharedBackgroundVisibility(.hidden)
			ToolbarItemGroup(placement: .topBarTrailing) {
				Button { router.startNewSession(in: newSessionCwd) } label: {
					Image(systemName: "square.and.pencil")
				}
				.accessibilityLabel(L10n.NewSession.title)
				.accessibilityIdentifier("chat.newSession")
				Menu {
					// The desktop's activity panel tabs, one entry each as the phone gains them.
					Section(L10n.Files.panels) {
						ForEach(SessionPanel.allCases.filter { $0 != .git || model.isAvailable(.git) }) { item in
							let available = model.isAvailable(item)
							Button { panel = item } label: {
								Label(item.title, systemImage: item.systemImage)
								// Said only once the desktop's status is in, so a slow link does not claim it is old.
								if !available, model.link.desktop != nil { Text(L10n.Files.needsDesktopUpdate) }
							}
							.disabled(!available || !model.online)
							.accessibilityIdentifier("chat.panel.\(item.id)")
						}
					}
					if !starting, let chat = model.session(id) {
						SessionAutomationButton(chat: chat, selection: $scheduling)
					}
					if !starting, model.link.desktop?.allowsSessionTerminal == true {
						Button(L10n.Terminal.title, systemImage: "terminal") { utility = .terminal }
							.disabled(!model.online)
							.accessibilityIdentifier("chat.terminal")
					}
					if !starting, model.link.desktop?.sessionDiagnostics == true {
						Button(L10n.Diagnostics.title, systemImage: "ladybug") { utility = .diagnostics }
							.disabled(!model.online)
							.accessibilityIdentifier("chat.diagnostics")
					}
					if !starting, model.link.desktop?.sessionTags == true {
						Button(L10n.SessionTags.title, systemImage: "tag") { showTags = true }
							.disabled(!model.online)
							.accessibilityIdentifier("chat.tags")
					}
					if !starting, model.link.desktop?.sessionTimeline == true {
						Button(L10n.Timeline.title, systemImage: "magnifyingglass") { showTimeline = true }
							.disabled(!model.online)
							.accessibilityIdentifier("chat.timeline")
					}
					if !starting, model.link.desktop?.sessionExport == true {
						Button(L10n.ChatExport.title, systemImage: "square.and.arrow.up") { exportFormat = .markdown }
							.disabled(!model.online)
							.accessibilityIdentifier("chat.export")
					}
					if !starting, model.link.desktop?.sessionExportHtml == true {
						Button(L10n.ChatExport.htmlTitle, systemImage: "doc.richtext") { exportFormat = .html }
							.disabled(!model.online)
							.accessibilityIdentifier("chat.exportHTML")
					}
					if model.link.desktop?.messageVersions == true {
						Button(L10n.Versions.title, systemImage: "clock.arrow.circlepath") { showVersions = true }
							.disabled(!model.online)
							.accessibilityIdentifier("chat.versions")
					}
					if queueAvailable {
						Button(L10n.MouliUI.queueTitle, systemImage: "list.bullet") { showQueue = true }
							.accessibilityIdentifier("chat.queueMenu")
					}
					Toggle(L10n.Chat.autoRead, systemImage: "speaker.wave.2", isOn: $autoRead)
					Button(L10n.Chat.resync, systemImage: "arrow.clockwise") { Task { await model.resync(id) } }
					Button(L10n.MouliUI.sessionRetry, systemImage: "arrow.counterclockwise") {
						Task { _ = await model.retrySession(id) }
					}
					.disabled(!model.online || active)
					Button(L10n.MouliUI.sessionCompact, systemImage: "arrow.down.right.and.arrow.up.left") {
						Task { _ = await model.compactSession(id) }
					}
					.disabled(!model.online)
					// The desktop's own sidebar actions, so it shows the same title and pin.
					Button(L10n.Session.rename, systemImage: "pencil") {
						newTitle = model.session(id)?.title ?? ""
						renaming = true
					}
					.disabled(!model.online)
					let pinned = model.session(id)?.pinned == true
					Button(pinned ? L10n.Session.unpin : L10n.Session.pin, systemImage: pinned ? "pin.slash" : "pin") {
						Task { await model.setPinned(id, !pinned) }
					}
					.disabled(!model.online)
				} label: {
					Image(systemName: "square.grid.2x2")
				}
				.accessibilityLabel(L10n.Chat.more)
				.accessibilityIdentifier("chat.more")
				// A chat New Session is still starting has no desktop session to act on yet.
				.disabled(starting)
			}
		}
		.sheet(isPresented: $showGoal, onDismiss: openPendingReview) {
			GoalModeSheet(composer: composer, target: .session(id))
		}
		.sessionAutomationEditor($scheduling, model: model, onDismiss: openPendingReview)
		.sheet(item: $utility, onDismiss: openPendingReview) { item in
			switch item {
			case .terminal: SessionTerminalSheet(sessionId: id)
			case .diagnostics: SessionDiagnosticsSheet(sessionId: id)
			}
		}
		.sheet(item: $exportFormat, onDismiss: openPendingReview) { format in
			ChatExportSheet(sessionId: id, format: format)
		}
		.sheet(isPresented: $showTags, onDismiss: openPendingReview) {
			if let key = model.desktop?.desktopIdentityKey { SessionTagsView(sessionId: id, desktopKey: key) }
		}
		.sheet(isPresented: $showTimeline, onDismiss: openPendingReview) {
			SessionTimelineSheet(sessionId: id, viewTools: viewTools) { timelineTarget = $0 }
		}
		.sheet(isPresented: $showVersions, onDismiss: openPendingReview) {
			MessageVersionsView(sessionId: id) { router.show($0) }
		}
		.sheet(isPresented: $showQueue, onDismiss: openPendingReview) {
			SessionQueuePanel(sessionId: id, composer: composer)
		}
		.sheet(item: $panel) { panel in
			SessionPanelSheet(panel: panel, sessionId: id)
		}
		.sheet(item: $links.file) { file in
			NavigationStack {
				FilePreviewScreen(sessionId: id, path: file.href, title: file.title)
			}
			.presentationDetents([.large])
			.presentationDragIndicator(.visible)
		}
		.alert(L10n.Session.renameTitle, isPresented: $renaming) {
			TextField(L10n.Session.renameTitle, text: $newTitle)
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Common.save) { Task { await model.rename(id, to: newTitle) } }
				.disabled(newTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
		}
		// A new session is opened once its prompt is out; `openSession` then skips the history, which may still lack it.
		.task(id: "\(id) \(starting) \(model.online)") {
			guard !starting else { return }
			await model.openSession(id)
			guard !Task.isCancelled, model.online else { return }
			await model.loadModels(id)
		}
		// A branch can change again before its first page returns.
		.onChange(of: box.historyRevision) { _, _ in
			if !starting, model.online { Task { await model.openSession(id) } }
		}
	}

	/// Computes the surviving top anchor row before prepending an older page so a turn
	/// split across the page boundary keeps the viewport anchored in place.
	private func insertOlder(
		_ page: OlderPage,
		currentTop: String?,
		transcript: TranscriptState,
		active: Bool,
		viewTools: Set<String>
	) -> String? {
		let before = ChatDisplayRows.build(
			transcript.items,
			waiting: active,
			viewTools: viewTools,
			hideLeadingTimestamp: transcript.hasOlder
		).rows.map(\.id)
		let merged = TranscriptReducer.reduce(transcript, .older(entries: page.entries, hasOlder: page.hasOlder))
		let after = Set(ChatDisplayRows.build(
			merged.items,
			waiting: active,
			viewTools: viewTools,
			hideLeadingTimestamp: merged.hasOlder
		).rows.map(\.id))
		let anchor = ChatPagination.survivingTopAnchor(currentTop: currentTop, before: before, after: after)
		model.insertOlder(id, page)
		return anchor
	}

	private func composerArea(active: Bool) -> some View {
		let canFollowUp = queueAvailable && model.canQueueFollowUp(id)
		return VStack(spacing: 6) {
			if submittingFollowUp {
				ProgressView(L10n.MouliUI.queueLoading).controlSize(.small)
			}
			ScrollView(.horizontal, showsIndicators: false) {
				HStack(spacing: 8) {
					if queueAvailable, let queue = box.state.sessionState.queue, !queue.entries.isEmpty || queue.paused || queue.hasMore {
						Button(queue.paused ? L10n.MouliUI.queuePaused : L10n.MouliUI.queueCount(queue.entries.count), systemImage: "list.bullet") {
							showQueue = true
						}
						.font(.caption.weight(.semibold))
						.buttonStyle(.bordered)
						.accessibilityIdentifier("chat.queue")
					}
					if model.link.desktop?.goalMode == true, !starting {
						GoalModeButton(goal: box.goalSnapshot?.goal) { showGoal = true }
							.disabled(!model.online || submittingFollowUp)
					}
					sessionQuickChip("photo.badge.plus", L10n.Chat.quickImage, L10n.Chat.quickImageDraft)
					sessionQuickChip("film", L10n.Chat.quickVideo, L10n.Chat.quickVideoDraft)
					sessionQuickChip("rectangle.stack", L10n.Chat.quickPpt, L10n.Chat.quickPptDraft)
				}
				.padding(.horizontal, 14)
			}
			ChatInputBar(
				composer: composer,
				placeholder: canFollowUp ? L10n.MouliUI.queuePlaceholder : L10n.Chat.composerPlaceholder,
				skillScope: model.session(id)?.projectCwd,
				referenceScope: starting ? nil : .session(id),
				sendDisabled: !model.online || starting || submittingFollowUp,
				busy: active,
				allowsFollowUp: canFollowUp,
				onStop: { if !starting { Task { await model.abort(id) } } },
				onSend: { sent in
					if canFollowUp {
						sendFollowUp(sent)
						return
					}
					dismissKeyboard()
					scrollToBottomPending = true
					if sent.materials != nil { submittingFollowUp = true }
					Task {
						defer { if sent.materials != nil { submittingFollowUp = false } }
						let accepted = await model.sendPrompt(id, sent.promptText, attachments: sent.attachments, references: sent.references, materials: sent.materials)
						if accepted == nil {
							if sent.materials == nil { composer.restoreIfEmpty(sent) }
							scrollToBottomPending = false
						} else if sent.materials != nil {
							composer.accepted(sent)
						}
					}
				}
			)
		}
	}

	private func sessionQuickChip(_ symbol: String, _ title: String, _ prefix: String) -> some View {
		Button {
			let current = composer.draft.text.trimmingCharacters(in: .whitespacesAndNewlines)
			composer.draft.text = current.isEmpty ? prefix : "\(prefix)\(current)"
		} label: {
			HStack(spacing: 4) {
				Image(systemName: symbol)
					.font(.caption.weight(.semibold))
				Text(title)
					.font(.caption.weight(.medium))
			}
			.foregroundStyle(Theme.ink)
			.padding(.horizontal, 10)
			.padding(.vertical, 6)
			.background(Theme.card2, in: .capsule)
		}
		.buttonStyle(.plain)
	}
}

private struct SessionQueuePanel: View {
	let sessionId: String
	let composer: ComposerController
	@State private var hint: String?
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var updating = false
	@State private var failed = false

	var body: some View {
		let queue = model.transcriptBox(sessionId).state.sessionState.queue
		NavigationStack {
			List {
				if let hint { Text(hint).foregroundStyle(Theme.dim) }
				if failed {
					Text(L10n.MouliUI.queueFailed).foregroundStyle(Theme.red)
					Button(L10n.Common.retry) { Task { await update(.list) } }
				}
				if let queue {
					if queue.paused {
						Section(L10n.MouliUI.queuePaused) {
							Button(L10n.MouliUI.queueResume, systemImage: "play.fill") { Task { await update(.resume) } }
								.accessibilityIdentifier("queue.resume")
						}
					}
					ForEach(Array(queue.entries.enumerated()), id: \.element.id) { index, entry in
						VStack(alignment: .leading, spacing: 8) {
							if entry.behavior == .steer {
								Label(L10n.MouliUI.queueSteering, systemImage: "arrow.turn.up.right").font(.caption).foregroundStyle(Theme.blue)
							}
							Text(entry.kind == .contextCompaction ? L10n.MouliUI.queueCompaction : entry.displayText)
								.lineLimit(5)
							if model.link.desktop?.queueEditing == true && entry.kind == .message {
								HStack {
									if index > 0, queue.canSwap(queue.entries[index - 1].id, entry.id) {
										let previous = queue.entries[index - 1].id
										Button(L10n.FollowUp.earlier, systemImage: "arrow.up") {
											Task { await update(.swap(previous, entry.id)) }
										}
										.accessibilityIdentifier("queue.up.\(entry.id)")
									}
									if index + 1 < queue.entries.count, queue.canSwap(entry.id, queue.entries[index + 1].id) {
										let next = queue.entries[index + 1].id
										Button(L10n.FollowUp.later, systemImage: "arrow.down") {
											Task { await update(.swap(entry.id, next)) }
										}
										.accessibilityIdentifier("queue.down.\(entry.id)")
									}
									Spacer()
									Button(L10n.FollowUp.recall) { Task { await recall(entry.id) } }
										.accessibilityIdentifier("queue.recall.\(entry.id)")
								}
								.buttonStyle(.borderless)
								.font(.subheadline)
							}
							HStack {
								if entry.canGuide && !queue.paused {
									Button(L10n.MouliUI.queueGuide) { Task { await update(.guide(entry.id)) } }
										.accessibilityIdentifier("queue.guide.\(entry.id)")
								}
								Spacer()
								Button(L10n.MouliUI.queueRemove, role: .destructive) { Task { await update(.remove(entry.id)) } }
									.accessibilityIdentifier("queue.remove.\(entry.id)")
							}
							.buttonStyle(.borderless)
							.font(.subheadline)
						}
					}
					if queue.hasMore { Text(L10n.MouliUI.queueMore).foregroundStyle(Theme.dim) }
					else if queue.entries.isEmpty && !failed { Text(L10n.MouliUI.queueEmpty).foregroundStyle(Theme.dim) }
				}
			}
			.disabled(updating)
			.interactiveDismissDisabled(updating)
			.overlay { if updating { ProgressView() } }
			.refreshable { await update(.list) }
			.task { await update(.list) }
			.navigationTitle(L10n.MouliUI.queueTitle)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarTrailing) {
					Button(L10n.Common.close, systemImage: "xmark") { dismiss() }
						.disabled(updating)
						.accessibilityIdentifier("queue.close")
				}
			}
		}
		.presentationDetents([.medium, .large])
		.presentationDragIndicator(.visible)
	}

	private func recall(_ id: String) async {
		guard !updating else { return }
		guard composer.draft == PromptDraft() else { hint = L10n.FollowUp.occupied; return }
		updating = true
		defer { updating = false }
		failed = false
		hint = nil
		let outcome = await model.recallFollowUp(sessionId, itemId: id) { draft in
			guard composer.draft == PromptDraft() else { return false }
			composer.draft = draft
			return true
		}
		switch outcome {
		case .restored: dismiss()
		case .occupied: hint = L10n.FollowUp.occupied
		case .desktopOnly: hint = L10n.FollowUp.desktop
		case .uncertain: hint = L10n.FollowUp.uncertain
		case .failed: failed = true
		}
	}

	private func update(_ action: SessionQueueAction) async {
		guard !updating else { return }
		updating = true
		defer { updating = false }
		hint = nil
		failed = await !model.updateSessionQueue(sessionId, action: action)
	}
}

/// Isolated scrollable transcript view so scroll position writes and scroll-phase transitions
/// never re-evaluate `SessionView`, `ChatInputBar`, `ModelMenu`, or `ChatDisplayRows.build`.
private struct ChatTranscriptView: View {
	let sessionId: String
	let rows: [ChatDisplayRow]
	let hasOlder: Bool
	let olderFailed: Bool
	let oldestItemId: String
	let historyGeneration: Int
	let liveDetail: String?
	let horizontalInset: CGFloat
	let links: ReplyLinks
	@Binding var scrollToBottomPending: Bool
	@Binding var timelineTarget: String?
	@State private var highlighted: String?
	let fetchOlder: () async -> OlderPage?
	let insertOlder: (OlderPage, String?) -> String?

	/// Starts anchored at the bottom edge so entering a long session lays out from the
	/// newest blocks upward without estimating or materializing earlier pages.
	@State private var scrollPosition = ScrollPosition(idType: String.self, edge: .bottom)
	/// Visible height of the scroll viewport (excluding bars), used to bottom-align short chats
	/// without out-of-range scroll offsets that make the scroll view bounce.
	@State private var visibleHeight: CGFloat = 0
	/// Far enough from the end to offer a jump there.
	@State private var farFromEnd = false
	/// Older history waits for the user to scroll up manually.
	@State private var userScrolled = false
	/// An older page that arrived while the chat was actively scrolling.
	@State private var heldPage: OlderPage?
	/// Prevents overlapping older-history fetches while scrolling up rapidly.
	@State private var loadingOlder = false
	/// Read only by live streaming text so starting/stopping scroll touches zero settled rows.
	@State private var scrollActivity = ScrollActivity()

	var body: some View {
		let prefetch = ChatPagination.prefetchRowId(in: rows, hasOlder: hasOlder, depth: 10)
		ScrollView {
			LazyVStack(alignment: .leading, spacing: 0) {
				if hasOlder {
					OlderHistoryRow(failed: olderFailed) { loadOlder() }
						.padding(.horizontal, horizontalInset)
						.task(id: "\(oldestItemId) \(userScrolled)") { if userScrolled { loadOlder() } }
				}
				ForEach(rows) { row in
					chatRow(row)
						.padding(.horizontal, horizontalInset)
						.background(highlighted == row.id ? Theme.blue.opacity(0.12) : Color.clear)
						.onAppear {
							if row.id == prefetch, userScrolled { loadOlder() }
						}
				}
			}
			.scrollTargetLayout()
			// At least as tall as the viewport so short chats sit above the composer and the
			// bottom scroll position stays in range; out-of-range offsets bounce endlessly.
			.frame(minHeight: max(0, visibleHeight - 24), alignment: .bottom)
			.padding(.top, 8)
			.padding(.bottom, 16)
			.environment(\.scrollActivity, scrollActivity)
			// Tapping the conversation puts the keyboard away; buttons inside keep their own taps.
			.contentShape(Rectangle())
			.onTapGesture { dismissKeyboard() }
		}
		// Opens on the newest line, while streaming never hijacks the user's scroll position.
		.scrollPosition($scrollPosition, anchor: .top)
		.onScrollGeometryChange(for: ScrollMetrics.self, of: { g in
			ScrollMetrics(
				offsetY: g.contentOffset.y,
				contentHeight: g.contentSize.height,
				visibleHeight: g.containerSize.height,
				farFromEnd: ChatViewport.farFromEnd(g)
			)
		}) { _, metrics in
			if abs(metrics.visibleHeight - visibleHeight) > 0.5 { visibleHeight = metrics.visibleHeight }
			// A flag, not the distance, so scrolling only touches view state when the threshold flips.
			if metrics.farFromEnd != farFromEnd {
				withAnimation(.snappy) { farFromEnd = metrics.farFromEnd }
			}
		}
		.onScrollPhaseChange { _, phase in
			let activeScroll = phase.isScrolling
			if scrollActivity.scrolling != activeScroll {
				scrollActivity.scrolling = activeScroll
			}
			if phase == .interacting {
				userScrolled = true
				highlighted = nil
			}
			if !activeScroll, let page = heldPage {
				heldPage = nil
				applyOlder(page)
			}
		}
		.scrollDismissesKeyboard(.interactively)
		// Floats just above the composer, which the safe area already keeps clear.
		.overlay(alignment: .bottom) {
			if farFromEnd || highlighted != nil {
				Button {
					highlighted = nil
					userScrolled = false
					withAnimation(.smooth(duration: 0.3)) { scrollPosition.scrollTo(edge: .bottom) }
				} label: {
					Image(systemName: "arrow.down")
						.font(.system(size: 17, weight: .semibold))
						.frame(width: 44, height: 44)
						.glassEffect(.regular.interactive(), in: .circle)
				}
				.buttonStyle(.plain)
				.accessibilityLabel(L10n.Chat.scrollToBottom)
				.accessibilityIdentifier("chat.scrollToBottom")
				.padding(.bottom, 12)
				.transition(.scale(scale: 0.6).combined(with: .opacity))
			}
		}
		.onChange(of: timelineTarget, initial: true) { _, id in
			guard let id else { return }
			timelineTarget = nil
			userScrolled = true
			highlighted = id
			scrollPosition.scrollTo(id: id, anchor: .top)
		}
		// When live history replaces a cached snapshot before the user has scrolled away,
		// keep the viewport anchored to the bottom instead of stranding it on stale offsets.
		.onChange(of: historyGeneration) { _, _ in
			guard !userScrolled else { return }
			scrollPosition.scrollTo(edge: .bottom)
		}
		// After sending a message, scroll smoothly to the bottom once the new row lands.
		.onChange(of: rows.last?.id) { _, _ in
			guard scrollToBottomPending else { return }
			scrollToBottomPending = false
			userScrolled = false
			highlighted = nil
			withAnimation(.smooth(duration: 0.25)) {
				scrollPosition.scrollTo(edge: .bottom)
			}
		}
	}

	private func loadOlder() {
		guard heldPage == nil, !loadingOlder else { return }
		loadingOlder = true
		Task {
			defer { loadingOlder = false }
			guard let page = await fetchOlder() else { return }
			if scrollActivity.scrolling { heldPage = page } else { applyOlder(page) }
		}
	}

	private func applyOlder(_ page: OlderPage) {
		let boundTop = scrollPosition.viewID(type: String.self)
		let currentTop = boundTop ?? rows.first?.id
		let surviving = insertOlder(page, currentTop)
		// Without an id bound to the scroll position (the top was a transient row), pin the
		// surviving row explicitly so prepending never jumps to the top of the new page.
		if let surviving, boundTop == nil || surviving != currentTop {
			var transaction = Transaction()
			transaction.disablesAnimations = true
			withTransaction(transaction) {
				scrollPosition.scrollTo(id: surviving, anchor: .top)
			}
		}
	}

	private func chatRow(_ row: ChatDisplayRow) -> some View {
		let note: String? = row.isStreamingHead ? (liveDetail ?? "") : nil
		return ChatRowBox(row: row, note: note, links: links) { rowView(row) }
			.equatable()
	}

	@ViewBuilder
	private func rowView(_ row: ChatDisplayRow) -> some View {
		switch row {
		case let .timestamp(at):
			MarkerRow(text: TimeFormat.clock(at))
		case let .user(_, text, attachments):
			UserBubble(text: text, attachments: attachments)
		case let .marker(_, text):
			MarkerRow(text: text.isEmpty ? L10n.Chat.compacted : text)
		case let .head(id, startedAt, streaming, empty, ends):
			TurnHeader(id: id, startedAt: startedAt, streaming: streaming, empty: empty, note: streaming ? L10n.Chat.activity(liveDetail) : nil)
				.padding(.bottom, ends ? 20 : 10)
				.frame(maxWidth: .infinity, alignment: .leading)
		case let .work(_, steps, live, ends, activity):
			WorkGroupView(steps: steps, live: live, activity: activity)
				.padding(.bottom, ends ? 20 : 10)
				.frame(maxWidth: .infinity, alignment: .leading)
		case let .pluginView(card, ends):
			PluginViewCard(tool: card, sessionId: sessionId)
				.padding(.bottom, ends ? 20 : 10)
				.frame(maxWidth: .infinity, alignment: .leading)
		case let .liveText(_, text, ends):
			StreamingMarkdown(text: text, live: true)
				.padding(.bottom, ends ? 20 : 10)
				.frame(maxWidth: .infinity, alignment: .leading)
		case let .markdownBlock(_, block, bottomSpacing):
			MarkdownBlockView(block: block)
				.padding(.bottom, bottomSpacing)
				.frame(maxWidth: .infinity, alignment: .leading)
		case let .error(_, message, count, ends):
			TurnPieceView(segment: .error(id: row.id, message: message, count: count), live: false, activity: nil)
				.padding(.bottom, ends ? 20 : 10)
				.frame(maxWidth: .infinity, alignment: .leading)
		case let .foot(id, conclusion):
			// The first icon lines up with the text above it.
			HStack(spacing: 4) {
				TurnCopyButton(conclusion: conclusion)
				TurnReadButton(turnId: id, conclusion: conclusion)
			}
			.padding(.leading, -7)
			.padding(.bottom, 20)
			.frame(maxWidth: .infinity, alignment: .leading)
		}
	}
}

/// Memoizes `ChatDisplayRows.build` inside `SessionView` so unrelated updates (toolbar,
/// sheets, width changes, etc.) never re-walk the transcript array.
private final class SessionDisplayCache {
	private var lastItems: [TranscriptItem] = []
	private var lastWaiting = false
	private var lastViewTools: Set<String> = []
	private var lastHasOlder = false
	private var hasValue = false
	private var cached: (lines: [ChatLine], rows: [ChatDisplayRow]) = ([], [])

	func resolve(
		items: [TranscriptItem],
		waiting: Bool,
		viewTools: Set<String>,
		hasOlder: Bool
	) -> (lines: [ChatLine], rows: [ChatDisplayRow]) {
		if hasValue,
		   lastWaiting == waiting,
		   lastHasOlder == hasOlder,
		   lastViewTools == viewTools,
		   lastItems == items
		{
			return cached
		}
		let built = ChatDisplayRows.build(
			items,
			waiting: waiting,
			viewTools: viewTools,
			hideLeadingTimestamp: hasOlder
		)
		lastItems = items
		lastWaiting = waiting
		lastViewTools = viewTools
		lastHasOlder = hasOlder
		hasValue = true
		cached = built
		return built
	}
}

/// Geometry values the chat updates from a single observer: viewport height for bottom-aligning
/// short chats, and whether the end of the chat is out of reach. Offset and content height make
/// every layout change a distinct value, so the observer never latches a transient reading.
private struct ScrollMetrics: Equatable {
	let offsetY: CGFloat
	let contentHeight: CGFloat
	let visibleHeight: CGFloat
	let farFromEnd: Bool
}

/// Runs on SwiftUI's render thread on device, so it must stay nonisolated.
private enum ChatViewport {
	nonisolated static func farFromEnd(_ geometry: ScrollGeometry) -> Bool {
		ChatScroll.offersJump(below: geometry.contentSize.height - geometry.visibleRect.maxY, viewport: geometry.containerSize.height)
	}
}

/// Where older history is fetched, at the top of the chat.
private struct OlderHistoryRow: View {
	var failed: Bool
	var retry: () -> Void

	var body: some View {
		Group {
			if failed {
				Button(L10n.Common.retry, systemImage: "arrow.clockwise", action: retry)
					.font(.system(size: 13))
					.foregroundStyle(Theme.dim)
			} else {
				ProgressView()
					.accessibilityLabel(L10n.Chat.loadingHistory)
			}
		}
		.frame(maxWidth: .infinity, minHeight: 44)
		.padding(.bottom, 8)
	}
}

/// One chat row, compared by what it shows; its content is only built when that changes.
private struct ChatRowBox<Content: View>: View, Equatable {
	let row: ChatDisplayRow
	let note: String?
	let links: ReplyLinks
	@ViewBuilder let content: () -> Content

	// Set per row rather than on the chat: set there, it counted as changed on every
	// update of the chat, and every text on screen then updated with each streamed word.
	var body: some View { content().environment(\.openURL, links.action) }

	static func == (lhs: Self, rhs: Self) -> Bool {
		lhs.row == rhs.row && lhs.note == rhs.note
	}
}

/// Opens a reply's link to a desktop file in the chat; web links still go to Safari.
@Observable
private final class ReplyLinks {
	var file: LinkedFile?
	@ObservationIgnored private(set) var action = OpenURLAction { _ in .systemAction }

	init() {
		action = OpenURLAction { [weak self] url in
			guard case let .desktopFile(href) = ReplyLink.classify(url) else { return .systemAction }
			self?.file = LinkedFile(href: href)
			return .handled
		}
	}
}

/// A reply's link to a desktop file, kept as written for the desktop to resolve.
private struct LinkedFile: Identifiable {
	let href: String
	var id: String { href }
	var title: String { (href.removingPercentEncoding ?? href).split(separator: "/").last.map(String.init) ?? href }
}

/// The chat's title: what the session is about, with the model and thinking
/// level underneath. Tapping it opens the model sheet, which switches either
/// one on the desktop.
private struct ModelMenu: View {
	let sessionId: String
	var busy: Bool
	var pageWidth: CGFloat
	@Environment(AppModel.self) private var model
	@State private var picking = false

	var body: some View {
		let state = model.transcriptBox(sessionId).state.sessionState
		let options = model.models[sessionId] ?? []
		let current = options.first { $0.key == state.modelKey }
		Button { picking = true } label: {
			ModelTitle(title: title, detail: detail(state: state, current: current), online: model.online, picks: !options.isEmpty)
			// A toolbar item only gets its ideal width; cap at 420pt so sidebar expand keeps this width constant.
			.frame(width: CGFloat(AdaptiveLayout.toolbarTitleWidth(pageWidth: pageWidth, hasDrawerButton: true, trailingSlots: 2)), alignment: .leading)
		}
		.buttonStyle(.plain)
		// Switching mid-turn would change the model under a running reply.
		.disabled(options.isEmpty || busy || !model.online)
		.accessibilityIdentifier("chat.modelMenu")
		.sheet(isPresented: $picking) {
			ModelSheet(options: options, choice: ModelChoice(modelKey: state.modelKey, thinkingLevel: state.thinkingLevel)) { next in
				apply(next, over: state)
			}
		}
	}

	/// Sends what changed. A new model is sent with the level the sheet kept for it,
	/// so the desktop does not fall back to that model's default under the sheet.
	private func apply(_ next: ModelChoice, over state: RemoteSessionState) {
		let modelChanged = next.modelKey != state.modelKey
		let modelKey = modelChanged ? next.modelKey : nil
		let level = modelChanged || next.thinkingLevel != state.thinkingLevel ? next.thinkingLevel : nil
		Task { await model.configure(sessionId, modelKey: modelKey, thinkingLevel: level) }
	}

	private var title: String {
		guard let session = model.session(sessionId) else {
			// A session New Session is still starting is titled by its prompt.
			if case let .user(_, text, _, _)? = model.transcriptBox(sessionId).state.items.first { return text }
			return L10n.Home.untitled
		}
		let title = session.title.trimmingCharacters(in: .whitespaces)
		return title.isEmpty ? L10n.Home.untitled : title
	}

	private func detail(state: RemoteSessionState, current: RemoteModelOption?) -> String {
		let modelName = current?.name ?? state.model ?? model.desktop?.desktopName ?? ""
		let name = [model.session(sessionId)?.worktreeLabel, modelName].compactMap { $0 }.joined(separator: " · ")
		guard let level = state.thinkingLevel, let current, !current.thinkingLevels.isEmpty else { return name }
		return "\(name) · \(L10n.Chat.level(level))"
	}
}

private enum ChatExportFormat: String, Identifiable {
	case markdown, html
	var id: Self { self }
}

private nonisolated struct HTMLShare: Transferable {
	let html: String
	let name: String

	static var transferRepresentation: some TransferRepresentation {
		DataRepresentation(exportedContentType: .html) { item in Data(item.html.utf8) }
			.suggestedFileName { $0.name }
	}
}

private nonisolated struct MarkdownShare: Transferable {
	let markdown: String
	let name: String

	static var transferRepresentation: some TransferRepresentation {
		DataRepresentation(exportedContentType: UTType(filenameExtension: "md") ?? .plainText) { item in
			Data(item.markdown.utf8)
		}
		.suggestedFileName { $0.name }
	}
}

private struct ChatExportSheet: View {
	let sessionId: String
	let format: ChatExportFormat
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var document: (source: String, preview: [String])?
	@State private var problem: String?
	@State private var attempt = 0

	private var shareLabel: some View {
		Label(L10n.ChatExport.share, systemImage: "square.and.arrow.up").frame(maxWidth: .infinity)
	}

	var body: some View {
		NavigationStack {
			VStack(alignment: .leading, spacing: 16) {
				Text(format == .html ? L10n.ChatExport.htmlDescription : L10n.ChatExport.description)
					.font(.footnote).foregroundStyle(Theme.dim)
				if let document, !document.source.isEmpty {
					ScrollView {
						LazyVStack(alignment: .leading, spacing: 0) {
							ForEach(document.preview.indices, id: \.self) { index in
								Text(verbatim: document.preview[index])
									.font(.system(.footnote, design: .monospaced))
									.frame(maxWidth: .infinity, alignment: .leading)
							}
						}
					}
					.accessibilityIdentifier("export.preview")
					Group {
						if format == .html {
							ShareLink(
								item: HTMLShare(html: document.source, name: L10n.ChatExport.htmlFile),
								preview: SharePreview(L10n.ChatExport.htmlFile)
							) { shareLabel }
						} else {
							ShareLink(
								item: MarkdownShare(markdown: document.source, name: L10n.ChatExport.file),
								preview: SharePreview(L10n.ChatExport.file)
							) { shareLabel }
						}
					}
					.buttonStyle(.borderedProminent)
					.accessibilityIdentifier("export.share")
				} else if let problem {
					Text(problem).foregroundStyle(Theme.red)
					Button(L10n.Common.retry) { attempt += 1 }
				} else if document != nil {
					Text(L10n.ChatExport.empty).foregroundStyle(Theme.dim)
				} else {
					ProgressView(L10n.ChatExport.loading).frame(maxWidth: .infinity)
				}
			}
			.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
			.padding()
			.navigationTitle(format == .html ? L10n.ChatExport.htmlTitle : L10n.ChatExport.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { dismiss() }
				}
			}
			.task(id: attempt) {
				problem = nil
				do {
					switch format {
					case .html:
						let chat = try await model.exportChatHTML(sessionId)
						if !Task.isCancelled { document = (chat.html, chat.preview) }
					case .markdown:
						let chat = try await model.exportChat(sessionId)
						if !Task.isCancelled { document = (chat.markdown, chat.preview) }
					}
				} catch {
					if !Task.isCancelled {
						problem = (error as? ToolOutputProblem) == .tooLarge ? L10n.ChatExport.tooLarge : L10n.ChatExport.failed
					}
				}
			}
			.onChange(of: model.desktop?.pairingId) { _, _ in dismiss() }
		}
	}
}

private struct SessionTimelineSheet: View {
	let sessionId: String
	let viewTools: Set<String>
	let jump: (String) -> Void
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var query = ""
	@State private var page: TimelinePage?
	@State private var next: TimelinePage?
	@State private var refresh = 0
	@State private var selected: TimelineHit?
	@State private var loading = false
	@State private var problem: String?

	private var term: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

	var body: some View {
		NavigationStack {
			List {
				if term.utf16.count > 200 {
					Text(L10n.Timeline.limit).foregroundStyle(Theme.red)
				} else if let problem {
					Text(problem).foregroundStyle(Theme.red)
					Button(L10n.Common.retry) { refresh += 1 }
				}
				if selected != nil {
					ProgressView(L10n.Timeline.locating)
				} else if loading {
					ProgressView()
				}
				if let page, page.query == term {
					if page.hits.isEmpty { Text(L10n.Timeline.empty) }
					if term.isEmpty && !page.hits.isEmpty { Text(L10n.Timeline.recent).font(.caption).foregroundStyle(Theme.dim) }
					ForEach(page.hits) { hit in
						Button { selected = hit } label: {
							VStack(alignment: .leading, spacing: 6) {
								HStack {
									Text(hit.kind == .user ? L10n.Timeline.question : L10n.Timeline.answer)
									Spacer()
									if let at = hit.at { Text(TimeFormat.relative(at)) }
								}
								.font(.caption).foregroundStyle(Theme.dim)
								Text(verbatim: hit.snippet).lineLimit(4).foregroundStyle(.primary)
							}
						}
						.accessibilityIdentifier("timeline.hit.\(hit.id)")
					}
					if page.hasMore {
						Button(L10n.Timeline.more) { next = page }
							.accessibilityIdentifier("timeline.more")
					}
				}
			}
			.disabled(loading || selected != nil)
			.navigationTitle(L10n.Timeline.title)
			.navigationBarTitleDisplayMode(.inline)
			.searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: L10n.Timeline.placeholder)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { dismiss() }
				}
			}
			.task(id: "\(refresh):\(term)") {
				selected = nil
				next = nil
				page = nil
				problem = nil
				loading = false
				guard term.utf16.count <= 200 else { return }
				if !term.isEmpty {
					do { try await Task.sleep(for: .milliseconds(250)) } catch { return }
				}
				await load(after: nil)
			}
			.task(id: next?.hits.last?.id) {
				guard let next, next.query == term else { return }
				await load(after: next)
				if !Task.isCancelled { self.next = nil }
			}
			.task(id: selected?.id) {
				guard let selected else { return }
				let target = await model.locateMessage(sessionId, hit: selected, query: term, viewTools: viewTools)
				guard !Task.isCancelled else { return }
				if let target {
					jump(target)
					dismiss()
				} else {
					self.selected = nil
					problem = L10n.Timeline.missing
				}
			}
			.onChange(of: model.desktop?.pairingId) { _, _ in dismiss() }
		}
	}

	private func load(after previous: TimelinePage?) async {
		loading = true
		problem = nil
		let result = await model.timeline(sessionId, query: term, after: previous)
		guard !Task.isCancelled else { return }
		loading = false
		if let result { page = result } else { problem = L10n.Timeline.failed }
	}
}
