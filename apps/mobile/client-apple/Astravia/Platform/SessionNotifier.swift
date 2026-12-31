import Foundation
import UserNotifications
import AstraviaKit

/// Local notifications remain available without remote delivery. Badges and Live Activities
/// always follow the connected desktop.
@Observable
final class SessionNotifier: NSObject, SessionSignals {
	/// A session the user tapped a notification or the Live Activity for; the root view opens it.
	var requestedSession: String?
	var requestedPush: RemotePush?
	var requestedSchedule: CloudScheduleAlert?
	var foregroundSchedule: CloudScheduleAlert?

	@ObservationIgnored private let center = UNUserNotificationCenter.current()
	@ObservationIgnored private let activity = LiveActivityController()
	@ObservationIgnored private var badge: Int?

	override init() {
		super.init()
		// Before launch finishes, so a tap that launched the app is delivered.
		center.delegate = self
	}

	/// Asks once; iOS remembers the answer and later calls return it silently.
	func requestAuthorization() async {
		_ = try? await center.requestAuthorization(options: [.alert, .sound, .badge])
	}

	func alert(_ alert: SessionAlert) {
		guard !DesktopPush.shared.active else { return }
		let content = UNMutableNotificationContent()
		content.title = alert.title
		switch alert.kind {
		case .needsInput: content.body = alert.detail.map(L10n.Notify.needsInputDetail) ?? L10n.Notify.needsInput
		case .planReview: content.body = L10n.MouliUI.reviewPlan
		case .finished: content.body = L10n.Notify.finished
		case .failed: content.body = L10n.Notify.failed
		}
		content.sound = .default
		content.threadIdentifier = alert.sessionId
		content.userInfo = [Self.sessionKey: alert.sessionId]
		// One per session: news about it replaces what was said before.
		center.add(UNNotificationRequest(identifier: Self.identifier(alert.sessionId), content: content, trigger: nil))
	}

	func withdraw(_ sessionId: String) {
		center.removeDeliveredNotifications(withIdentifiers: [Self.identifier(sessionId)])
	}

	func show(_ digest: LiveDigest, active: Bool) {
		if badge != digest.waiting {
			badge = digest.waiting
			center.setBadgeCount(digest.waiting)
		}
		activity.show(digest, active: active)
	}

	/// A choice was tapped on the Live Activity; see `LiveActivityController.answering`.
	func answering(_ sessionId: String, choice: String) {
		activity.answering(sessionId, choice: choice)
	}

	func answerFailed() {
		activity.answerFailed()
	}

	private nonisolated static let sessionKey = "sessionId"

	private static func identifier(_ sessionId: String) -> String { "session.\(sessionId)" }
}

extension SessionNotifier: UNUserNotificationCenterDelegate {
	// Called off the main thread, so neither method may inherit the main actor.
	nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
		let info = response.notification.request.content.userInfo
		if let raw = info["cloudSchedule"] {
			guard let fields = raw as? [String: String], let item = CloudScheduleAlert(fields) else { return }
			await MainActor.run { requestedSchedule = item }
			return
		}
		if let data = info["remote"] as? [String: String], let push = RemotePush(data) {
			await MainActor.run { requestedPush = push }
			return
		}
		guard let sessionId = info[Self.sessionKey] as? String else { return }
		await MainActor.run { requestedSession = sessionId }
	}

	/// Foreground cloud alerts use fixed app copy after route verification.
	nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
		if let fields = notification.request.content.userInfo["cloudSchedule"] as? [String: String],
		   let item = CloudScheduleAlert(fields) {
			await MainActor.run { foregroundSchedule = item }
		}
		return []
	}
}
