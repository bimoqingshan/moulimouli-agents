import AstraviaKit
import SwiftUI
import UIKit
import UserNotifications

final class SchedulePushRegistration {
	static let shared = SchedulePushRegistration()
	private weak var cloud: CloudChatModel?

	func enable(_ model: CloudChatModel, restoring: Bool = false) async {
		cloud = model
		await model.schedulePush.enable(restoring: restoring) {
			try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
		} register: {
			UIApplication.shared.registerForRemoteNotifications()
		}
	}

	func receive(_ data: Data) {
		let token = data.map { String(format: "%02x", $0) }.joined()
		let language = Bundle.main.preferredLocalizations.first?.hasPrefix("zh") == true ? "zh" : "en"
		cloud?.schedulePush.receive(token, language: language)
	}

	func registrationFailed() {
		guard cloud?.schedulePush.busy == true else { return }
		cloud?.schedulePush.registrationFailed()
	}

	func releaseIfUnused(_ model: CloudChatModel) {
		guard !model.schedulePush.wantsNotifications, model.pushRoute == nil,
		      !DesktopPush.shared.wantsNotifications else { return }
		UIApplication.shared.unregisterForRemoteNotifications()
	}
}

struct SchedulePushSetting: View {
	@Environment(CloudChatModel.self) private var cloud

	var body: some View {
		let push = cloud.schedulePush
		if push.visible {
			VStack(alignment: .leading, spacing: 6) {
				Toggle(isOn: Binding(get: { push.wantsNotifications }, set: { on in
					Task {
						if on { await SchedulePushRegistration.shared.enable(cloud) }
						else { await push.disable() }
					}
				})) {
					Label(L10n.SchedulePush.title, systemImage: "bell")
				}
				.disabled(push.removalPending || (!cloud.supportsSchedulePush && !push.wantsNotifications))
				.accessibilityIdentifier("cloudSchedules.push")
				Text(push.busy ? L10n.Push.pending : (push.problem ?? (cloud.supportsSchedulePush ? L10n.SchedulePush.detail : L10n.SchedulePush.unavailable)))
					.font(.footnote).foregroundStyle(.secondary)
				if !push.busy && push.removalPending {
					Button(L10n.SchedulePush.removeAgain) { Task { await push.disable() } }.buttonStyle(.borderless)
				} else if push.problem != nil && push.route != nil && cloud.supportsSchedulePush && !push.busy {
					Button(L10n.Common.retry) { Task { await SchedulePushRegistration.shared.enable(cloud) } }
						.buttonStyle(.borderless)
				}
			}
		}
	}
}

struct SchedulePushRouting: ViewModifier {
	let router: Router
	@Environment(CloudChatModel.self) private var cloud
	@Environment(SessionNotifier.self) private var notifier
	@Environment(\.scenePhase) private var phase
	@State private var selected: CloudScheduleAlert?
	@State private var foreground: CloudScheduleAlert?

	private struct Connection: Equatable {
		let ready: Bool
		let user: Int?
		let account: UUID
		let supported: Bool
	}

	private var presenting: Bool {
		router.showSettings || router.showApprovals || router.activeFeature != nil || router.showBoard ||
			router.showCloudAuth || router.showPairing || router.showRemote || selected != nil
	}

	func body(content: Content) -> some View {
		let connection = Connection(ready: cloud.ready, user: cloud.user?.id, account: cloud.accountSession,
		                            supported: cloud.supportsSchedulePush)
		content
			.onChange(of: connection, initial: true) { _, _ in
				restore()
				route()
			}
			.onChange(of: phase) { _, next in if next == .active { restore(); route() } }
			.onChange(of: cloud.schedulePush.wantsNotifications) { _, active in
				if !active { SchedulePushRegistration.shared.releaseIfUnused(cloud) }
			}
			.onChange(of: notifier.requestedSchedule) { _, _ in route() }
			.onChange(of: notifier.foregroundSchedule) { _, _ in route() }
			.onChange(of: presenting) { _, busy in if !busy { route() } }
			.sheet(item: $selected) { alert in SchedulePushResult(alert: alert) }
			.alert(L10n.SchedulePush.title, isPresented: Binding(
				get: { foreground != nil }, set: { if !$0 { foreground = nil } }
			), presenting: foreground) { item in
				Button(L10n.Common.close, role: .cancel) {}
				Button(L10n.SchedulePush.view) { notifier.requestedSchedule = item }
			} message: { item in
				Text(item.kind == .completed ? L10n.SchedulePush.completed : L10n.SchedulePush.failedTask)
			}
	}

	private func restore() {
		guard cloud.ready, cloud.schedulePush.route != nil, cloud.supportsSchedulePush else { return }
		Task { await SchedulePushRegistration.shared.enable(cloud, restoring: true) }
	}

	private func route() {
		guard !presenting, cloud.ready else { return }
		if let item = notifier.requestedSchedule {
			notifier.requestedSchedule = nil
			let action = cloud.scheduleAction(item)
			if action == .open || action == .offline { selected = item }
		} else if let item = notifier.foregroundSchedule {
			notifier.foregroundSchedule = nil
			if cloud.scheduleAction(item) == .open { foreground = item }
		}
	}
}

private struct SchedulePushResult: View {
	let alert: CloudScheduleAlert
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.dismiss) private var dismiss
	@State private var run: CloudScheduleRun?
	@State private var issue: CloudFileIssue?
	@State private var loading = false

	var body: some View {
		NavigationStack {
			List {
				if loading { ProgressView(L10n.Files.loading) }
				if let issue {
					Text(run != nil ? L10n.CloudSchedules.readFailed :
						(issue == .missing ? L10n.SchedulePush.missing : L10n.SchedulePush.offline))
						.foregroundStyle(Theme.red)
					Button(L10n.Common.retry) { Task { await load() } }
				}
				if let run, cloud.scheduleAction(alert) == .open { CloudScheduleResultSections(run: run) }
			}
			.navigationTitle(L10n.CloudSchedules.history)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { dismiss() }
				}
			}
			.task { await load() }
			.onChange(of: cloud.scheduleAction(alert)) { _, action in if action == .ignore { dismiss() } }
		}
	}

	private func load() async {
		guard !loading else { return }
		loading = true
		issue = nil
		run = nil
		defer { loading = false }
		do {
			let current = try await cloud.scheduleResult(alert)
			run = current
			try await cloud.markScheduleAlertRead(alert, run: current)
		} catch { issue = error }
	}
}

