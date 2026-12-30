import SwiftUI
import AstraviaKit

private extension SessionGoal.Status {
	var title: String {
		switch self {
		case .active: L10n.GoalMode.active
		case .paused: L10n.GoalMode.paused
		case .blocked: L10n.GoalMode.blocked
		case .usageLimited: L10n.GoalMode.usageLimited
		case .complete: L10n.GoalMode.complete
		}
	}
}

private extension SessionGoal {
	var explanation: String? {
		switch reason {
		case .restored: L10n.GoalMode.restored
		case .executionFailed: L10n.GoalMode.executionFailed
		case .noProgress: L10n.GoalMode.noProgress
		case .sessionStartFailed: L10n.GoalMode.sessionStartFailed
		case .sessionResumeFailed: L10n.GoalMode.sessionResumeFailed
		case nil: detail
		}
	}
}

struct GoalModeButton: View {
	var goal: SessionGoal?
	var open: () -> Void

	var body: some View {
		Button(goal?.status.title ?? L10n.GoalMode.title, systemImage: "target", action: open)
			.font(.caption.weight(.semibold))
			.buttonStyle(.bordered)
			.accessibilityLabel(L10n.GoalMode.title)
			.accessibilityValue(goal?.status.title ?? "")
			.accessibilityIdentifier("chat.goal")
	}
}

struct GoalModeSheet: View {
	enum Target {
		case session(String)
		case newSession((PromptDraft) -> Bool)
	}

	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@Bindable var composer: ComposerController
	let target: Target
	@State private var busy = false
	@State private var error: String?
	@State private var clearing: SessionGoal?

	private var sessionId: String? {
		if case let .session(id) = target { return id }
		return nil
	}

	var body: some View {
		let snapshot = sessionId.flatMap { model.transcriptBox($0).goalSnapshot }
		NavigationStack {
			Form {
				if let goal = snapshot?.goal {
					summary(goal)
					controls(goal)
				}
				if sessionId == nil || (snapshot != nil && (snapshot?.goal == nil || snapshot?.goal?.status == .complete)) {
					editor(replacing: snapshot?.goal)
				}
				if busy {
					ProgressView()
				} else if let error {
					Text(error).foregroundStyle(.red).accessibilityIdentifier("goal.error")
				}
			}
			.disabled(busy || !model.online)
			.navigationTitle(L10n.GoalMode.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.done) { dismiss() }.disabled(busy)
				}
				if sessionId != nil {
					ToolbarItem(placement: .primaryAction) {
						Button(L10n.ProjectTools.refresh, systemImage: "arrow.clockwise") { run(.read) }
							.disabled(busy || !model.online)
					}
				}
			}
		}
		.task {
			if sessionId != nil, snapshot == nil { run(.read) }
		}
		.alert(L10n.GoalMode.clear, isPresented: Binding(get: { clearing != nil }, set: { if !$0 { clearing = nil } }), presenting: clearing) { goal in
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.GoalMode.clear, role: .destructive) { run(.clear(goal)) }
		} message: { _ in Text(L10n.GoalMode.confirmClear) }
		.interactiveDismissDisabled(busy)
	}

	private func summary(_ goal: SessionGoal) -> some View {
		Section(goal.status.title) {
			Text(goal.objective).textSelection(.enabled)
			if let detail = goal.explanation { Text(detail).foregroundStyle(.secondary) }
			if goal.truncated { Text(L10n.GoalMode.truncated).font(.footnote) }
			LabeledContent(L10n.GoalMode.tokens, value: goal.tokensUsed.formatted())
			LabeledContent(L10n.GoalMode.seconds, value: goal.timeUsedSeconds.formatted(.number.precision(.fractionLength(0...1))))
			LabeledContent(L10n.GoalMode.continuations, value: goal.continuationCount.formatted())
		}
	}

	private func controls(_ goal: SessionGoal) -> some View {
		Section {
			if goal.status == .active {
				Button(L10n.GoalMode.pause, systemImage: "pause") { run(.pause(goal)) }
					.accessibilityIdentifier("goal.pause")
			} else if goal.status != .complete {
				Text(L10n.GoalMode.cost).font(.footnote).foregroundStyle(.secondary)
				Button(L10n.GoalMode.resume, systemImage: "play") { run(.resume(goal)) }
					.accessibilityIdentifier("goal.resume")
			}
			Button(L10n.GoalMode.clear, role: .destructive) { clearing = goal }
				.accessibilityIdentifier("goal.clear")
		}
	}

	private func editor(replacing previous: SessionGoal?) -> some View {
		Section {
			if composer.draft.isPlainText {
				TextField(L10n.GoalMode.objective, text: $composer.draft.text, axis: .vertical)
					.lineLimit(3...8)
					.accessibilityIdentifier("goal.objective")
				let tooLong = composer.draft.trimmedText.utf16.count > PromptDraft.maxGoalLength
				Text(tooLong ? L10n.GoalMode.limit : L10n.GoalMode.cost)
					.font(.footnote).foregroundStyle(.secondary)
				Button(L10n.GoalMode.start, systemImage: "target") {
					let sent = composer.draft
					switch target {
					case .session: run(.start(sent.trimmedText, replacing: previous), sent: sent)
					case let .newSession(start):
						guard start(sent) else { error = L10n.GoalMode.failed; return }
						if composer.draft == sent { composer.draft.clear() }
						dismiss()
					}
				}
				.disabled(!composer.draft.canStartGoal)
				.accessibilityIdentifier("goal.start")
			} else {
				Text(L10n.GoalMode.textOnly)
			}
		}
	}

	private func run(_ action: GoalAction, sent: PromptDraft? = nil) {
		guard let sessionId, !busy else { return }
		error = nil
		busy = true
		Task {
			defer { busy = false }
			switch await model.sessionGoal(sessionId, action) {
			case .ok:
				if let sent, sent == composer.draft { composer.draft.clear() }
			case .failed: error = L10n.GoalMode.failed
			case .busy: error = L10n.GoalMode.busy
			case .conflict: error = L10n.GoalMode.conflict
			}
		}
	}
}
