import SwiftUI
import AstraviaKit

func automationStatus(_ state: String) -> String {
	switch state {
	case "running": L10n.MouliUI.automationsRunning
	case "success": L10n.Scheduled.success
	case "failed": L10n.Scheduled.failed
	case "aborted": L10n.Scheduled.aborted
	case "skipped": L10n.Scheduled.skipped
	case "missed": L10n.Scheduled.missed
	default: L10n.Scheduled.unknown
	}
}

struct AutomationHistoryView: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	let source: AutomationHistorySource
	let title: String
	let openSession: (String) -> Void
	@State private var history = AutomationHistoryList()

	private var refreshKey: Int? {
		model.online && source.supported(by: model.link.desktop) ? model.automationChanges : nil
	}

	var body: some View {
		NavigationStack {
			List {
				Section(title) {
					if source.isProject {
						Text(L10n.TaskScopeHistory.hint).font(.caption).foregroundStyle(Theme.dim)
					}
					ForEach(history.records) { row in
						VStack(alignment: .leading, spacing: 6) {
							if let taskName = row.taskName {
								Text(taskName).font(.headline)
									.accessibilityIdentifier("automation.historyTask.\(row.id)")
							}
							HStack {
								Text(automationStatus(row.status)).font(.headline)
								Spacer()
								Text(Date(timeIntervalSince1970: row.startedAt / 1000).formatted(date: .abbreviated, time: .shortened))
									.font(.caption).foregroundStyle(Theme.dim)
							}
							if let duration = row.durationMs {
								Text(verbatim: "\(L10n.TaskRun.duration) · \(elapsed(duration))")
									.font(.subheadline).accessibilityIdentifier("automation.elapsed.\(row.id)")
							}
							if let reason = reason(row.reason) { Text(reason).font(.subheadline) }
							if let count = row.missedCount, count > 1 {
								Text(L10n.Scheduled.missedCount(count))
								if let until = row.missedUntil {
									let last = Date(timeIntervalSince1970: until / 1000).formatted(date: .abbreviated, time: .shortened)
									Text(verbatim: "\(L10n.TaskRun.lastMissed) · \(last)")
										.font(.subheadline).accessibilityIdentifier("automation.lastMissed.\(row.id)")
								}
							}
							if row.notificationFailed {
								Label(L10n.TaskRun.deliveryFailed, systemImage: "bell.slash")
									.font(.subheadline).foregroundStyle(Theme.red)
									.accessibilityIdentifier("automation.delivery.\(row.id)")
							}
							if let error = row.error { Text(error).foregroundStyle(Theme.red).textSelection(.enabled) }
							if let preview = row.preview { Text(preview).font(.subheadline).textSelection(.enabled) }
							if let id = row.sessionId {
								Button(L10n.Scheduled.openSession, systemImage: "bubble.left") { openSession(id) }
									.buttonStyle(.borderless)
							}
						}
						.padding(.vertical, 6)
					}
					if history.loading {
						ProgressView()
					} else if history.failed {
						Text(L10n.Scheduled.historyFailed)
						Button(L10n.Common.retry) { Task { await load(older: history.retryOlder) } }
					} else if history.hasMore {
						Button(L10n.Scheduled.more) { Task { await load(older: true) } }
							.accessibilityIdentifier("automation.moreHistory")
					} else if history.records.isEmpty {
						Text(L10n.Scheduled.noHistory)
					}
				}
			}
			.navigationTitle(source.isProject ? L10n.TaskScopeHistory.title : L10n.Scheduled.history)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .confirmationAction) { Button(L10n.Common.close) { dismiss() } }
			}
			.refreshable { await load() }
			.task { if refreshKey != nil { await load() } }
			.onChange(of: refreshKey) { _, next in
				if next != nil { Task { await load() } }
			}
		}
	}

	private func elapsed(_ ms: Int) -> String {
		if ms < 1000 { return "\(ms) \(L10n.TaskRun.milliseconds)" }
		let tenths = (ms + 50) / 100
		if tenths < 600 { return "\((Double(tenths) / 10).formatted()) \(L10n.TaskRun.seconds)" }
		let seconds = (ms + 500) / 1000
		return "\(seconds / 60) \(L10n.TaskRun.minutes) \(seconds % 60) \(L10n.TaskRun.seconds)"
	}

	private func reason(_ code: String?) -> String? {
		switch code {
		case "previous-running": L10n.Scheduled.prior
		case "precheck-failed": L10n.Scheduled.checkFailed
		case "system-sleep": L10n.Scheduled.sleep
		case "app-not-running": L10n.Scheduled.offline
		default: nil
		}
	}

	private func load(older: Bool = false) async {
		await history.load(older: older) { before in
			await model.automationHistory(source, before: before)
		}
	}
}
