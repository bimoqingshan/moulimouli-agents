import AstraviaKit
import SwiftUI
import UIKit
import UserNotifications

@Observable
final class DesktopPush {
	static let shared = DesktopPush()
	private(set) var active = false
	private(set) var busy = false
	private(set) var problem: String?
	private var requestedRoute: String?
	var wantsNotifications: Bool { requestedRoute != nil || busy || active }
	@ObservationIgnored private var token: String?
	@ObservationIgnored private weak var model: AppModel?
	@ObservationIgnored private weak var cloud: CloudChatModel?

	func restore(model: AppModel, cloud: CloudChatModel) async {
		self.model = model
		self.cloud = cloud
		guard model.ready, cloud.ready else { return }
		guard cloud.authenticated, let route = cloud.pushRoute else {
			if active || (!cloud.authenticated && requestedRoute != nil) { reset() }
			return
		}
		guard !busy else { return }
		guard model.paired, model.pushRoute == nil || model.pushRoute == route else {
			await disable(model: model, cloud: cloud)
			return
		}
		if model.pushRoute == route, cloud.user != nil {
			await enable(model: model, cloud: cloud)
		}
	}

	func enable(model: AppModel, cloud: CloudChatModel) async {
		guard !busy, let route = model.pushRoute, cloud.authenticated else { return }
		self.model = model
		self.cloud = cloud
		busy = true
		problem = nil
		requestedRoute = nil
		do {
			guard try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) else {
				busy = false
				problem = L10n.Push.permission
				return
			}
			guard route == model.pushRoute, cloud.authenticated else { fail(); return }
			requestedRoute = route
			UIApplication.shared.registerForRemoteNotifications()
		} catch { fail() }
	}

	func receive(_ data: Data) {
		guard requestedRoute != nil else { return }
		let value = data.map { String(format: "%02x", $0) }.joined()
		let wasRegistering = busy
		guard !wasRegistering || token == nil else { token = value; return }
		busy = true
		token = value
		Task { await sync() }
	}

	private func sync() async {
		defer { busy = false; token = nil }
		guard let model, let cloud, let route = requestedRoute, model.pushRoute == route else {
			problem = L10n.Push.connect
			return
		}
		do {
			while let value = token {
				try await cloud.enablePush(route: route, token: value) {
					try await model.configurePush(route: route, enabled: true)
				}
				guard cloud.pushRoute == route, route == model.pushRoute else { throw PushProblem.invalid }
				if token == value { break }
			}
			active = true
			problem = nil
		} catch {
			active = false
			problem = switch error {
			case PushProblem.unavailable: L10n.Push.unavailable
			case PushProblem.removal: L10n.Push.removeFailed
			default: L10n.Push.failed
			}
		}
	}

	func registrationFailed() {
		guard busy, requestedRoute != nil, token == nil else { return }
		fail()
	}

	private func fail() {
		requestedRoute = nil
		busy = false
		active = false
		problem = L10n.Push.unavailable
	}

	private func reset() {
		requestedRoute = nil
		token = nil
		active = false
		busy = false
		problem = nil
		if cloud?.schedulePush.wantsNotifications != true { UIApplication.shared.unregisterForRemoteNotifications() }
	}

	func disable(model: AppModel, cloud: CloudChatModel) async {
		guard !busy else { return }
		let route = cloud.pushRoute
		reset()
		busy = true
		defer { busy = false }
		do {
			try await cloud.removePush()
			if let route, route == model.pushRoute { try await model.configurePush(route: route, enabled: false) }
		} catch {
			problem = cloud.pushRoute == nil ? L10n.Push.failed : L10n.Push.removeFailed
		}
	}
}

struct DesktopPushSetting: View {
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	private let push = DesktopPush.shared

	var body: some View {
		let enabled = cloud.pushRoute != nil
		let ready = model.pushRoute != nil && cloud.authenticated && cloud.user != nil
		VStack(alignment: .leading, spacing: 6) {
			Toggle(isOn: Binding(get: { enabled }, set: { on in
				Task {
					if on { await push.enable(model: model, cloud: cloud) }
					else { await push.disable(model: model, cloud: cloud) }
				}
			})) {
				Label(L10n.Push.title, systemImage: "bell.badge")
			}
			.disabled(push.busy || (!enabled && !ready))
			.accessibilityIdentifier("settings.push")
			Text(push.busy ? L10n.Push.pending : (push.problem ?? (enabled || ready ? L10n.Push.detail : L10n.Push.connect)))
				.font(.footnote)
				.foregroundStyle(.secondary)
			if push.problem != nil, enabled, ready, !push.busy {
				Button(L10n.Common.retry) { Task { await push.enable(model: model, cloud: cloud) } }
					.buttonStyle(.borderless)
			}
		}
	}
}

struct DesktopPushRouting: ViewModifier {
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(SessionNotifier.self) private var notifier
	@Environment(\.scenePhase) private var phase
	let router: Router

	private struct Connection: Equatable {
		let ready, paired, authenticated: Bool
		let user: Int?
		let route: String?
	}

	func body(content: Content) -> some View {
		let connection = Connection(ready: model.ready && cloud.ready, paired: model.paired,
		                            authenticated: cloud.authenticated, user: cloud.user?.id, route: model.pushRoute)
		content
			.onChange(of: connection, initial: true) { _, _ in
				Task { await DesktopPush.shared.restore(model: model, cloud: cloud) }
				openPush()
			}
			.onChange(of: phase) { _, next in
				if next == .active { Task { await DesktopPush.shared.restore(model: model, cloud: cloud) } }
			}
			.onChange(of: cloud.pushRoute) { _, _ in openPush() }
			.onChange(of: notifier.requestedPush) { _, _ in openPush() }
	}

	private func openPush() {
		guard let push = notifier.requestedPush, model.ready, cloud.ready else { return }
		let action = push.navigation(paired: model.paired, registered: cloud.authenticated ? cloud.pushRoute : nil,
		                             desktop: model.online ? model.link.desktop : nil)
		guard action != .waitForDesktop else { return }
		notifier.requestedPush = nil
		guard action == .open else { return }
		if let session = push.sessionId {
			// SessionView opens a live snapshot including the latest question and plan.
			router.show(session)
		} else {
			Task { await model.approvals.refresh() }
			router.openApprovals()
		}
	}
}
