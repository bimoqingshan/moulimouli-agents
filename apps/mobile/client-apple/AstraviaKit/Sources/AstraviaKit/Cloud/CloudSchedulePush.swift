import Foundation
import Observation

/// APNs is shared with desktop alerts, but the opt-in, address and owner belong only to cloud schedules.
@Observable
public final class CloudSchedulePush {
	private struct Preference: Codable {
		let server: String
		let user: Int
		let route: String
		var removing = false

		func matches(_ cloud: CloudChatModel) -> Bool { server == cloud.serverUrl && user == cloud.user?.id }
	}

	private static let key = "moulimouli.cloud.schedule_push"
	private let settings: KeyValueStore
	private weak var owner: CloudChatModel?
	private var preference: Preference?
	private var request: Preference?
	private var generation = UUID()
	@ObservationIgnored private var upload: Task<Void, Never>?
	@ObservationIgnored private var token: (value: String, language: String)?
	public private(set) var busy = false
	public private(set) var problem: String?

	init(settings: KeyValueStore) {
		self.settings = settings
		if let text = settings.get(Self.key),
		   let record = try? JSONDecoder().decode(Preference.self, from: Data(text.utf8)),
		   CloudScheduleAlert.validRoute(record.route) {
			preference = record
		}
	}

	func associate(_ cloud: CloudChatModel) {
		if let preference, !preference.matches(cloud) { reset() }
		owner = cloud
		if removalPending { problem = L10n.SchedulePush.removeFailed }
	}

	public var route: String? {
		guard let owner, owner.authenticated, let preference, preference.matches(owner), !preference.removing else { return nil }
		return preference.route
	}
	public var removalPending: Bool { preference?.removing == true }
	public var visible: Bool {
		guard let owner else { return false }
		return preference != nil || (owner.supportsWorkspaceSchedules && owner.supportsSchedulePush)
	}
	public var wantsNotifications: Bool { route != nil || (busy && !removalPending) }

	func recognizes(_ alert: CloudScheduleAlert, server: String) -> Bool {
		preference?.server == server && preference?.route == alert.route && !removalPending
	}

	private func save(_ value: Preference?) {
		preference = value
		if let value, let encoded = try? JSONEncoder().encode(value) {
			settings.set(Self.key, String(decoding: encoded, as: UTF8.self))
		} else { settings.remove(Self.key) }
	}

	/// The OS callbacks may also be sent for the paired desktop. Accept tokens only after this opt-in.
	public func enable(restoring: Bool = false, authorize: () async throws -> Bool, register: () -> Void) async {
		guard visible, let owner, owner.supportsSchedulePush, let user = owner.user?.id, !busy, !removalPending,
		      !restoring || route != nil else { return }
		let target = preference ?? Preference(
			server: owner.serverUrl, user: user, route: "sp_" + UUID().uuidString.lowercased().replacingOccurrences(of: "-", with: "")
		)
		generation = UUID()
		let attempt = generation
		busy = true
		problem = nil
		request = nil
		do {
			let status = try await owner.schedulePushRequest { api, server, token in
				try await api.schedulePushStatus(serverUrl: server, accessToken: token, route: target.route)
			}
			guard attempt == generation else { return }
			// A server-side removal ends the original opt-in, even if this installation retained its address.
			if restoring && !status.registered {
				save(nil)
				busy = false
				problem = L10n.SchedulePush.removed
				return
			}
			guard status.deliveryEnabled else { throw PushProblem.unavailable }
			let allowed = try await authorize()
			guard attempt == generation else { return }
			guard allowed else { busy = false; problem = L10n.SchedulePush.permission; return }
			guard owner.supportsSchedulePush, target.matches(owner) else { throw PushProblem.invalid }
			request = target
			register()
		} catch {
			guard attempt == generation else { return }
			busy = false
			problem = Self.message(error)
		}
	}

	public func registrationFailed() {
		guard request != nil, upload == nil else { return }
		request = nil
		busy = false
		problem = L10n.SchedulePush.failed
	}

	public func receive(_ value: String, language: String) {
		guard let owner, let request, owner.supportsSchedulePush, request.matches(owner) else { return }
		token = (value, language)
		guard upload == nil else { return }
		busy = true
		let attempt = generation
		upload = Task {
			defer {
				if generation == attempt { busy = false; upload = nil; token = nil }
			}
			do {
				while generation == attempt, let current = token {
					let response = try await owner.schedulePushRequest { api, server, access in
						guard self.generation == attempt, request.matches(owner), owner.supportsSchedulePush else { throw PushProblem.invalid }
						return try await api.registerSchedulePush(
							serverUrl: server, accessToken: access, route: request.route, token: current.value, language: current.language
						)
					}
					guard generation == attempt else { return }
					guard response.deliveryEnabled else { throw PushProblem.unavailable }
					guard response.registered else { throw PushProblem.invalid }
					save(request)
					problem = nil
					if token?.value == current.value && token?.language == current.language { break }
				}
			} catch {
				guard generation == attempt else { return }
				self.request = nil
				problem = Self.message(error)
			}
		}
	}

	private static func message(_ error: Error) -> String {
		if let api = error as? CloudAPIError {
			if api.code == 40907 { return L10n.SchedulePush.limit }
			if api.statusCode == 503 { return L10n.SchedulePush.unavailable }
		}
		if case PushProblem.unavailable = error { return L10n.SchedulePush.unavailable }
		return L10n.SchedulePush.failed
	}

	public func disable() async {
		guard let owner, !removalPending || !busy else { return }
		let target = preference ?? (upload == nil ? nil : request)
		let write = upload
		cancelRegistration()
		guard var target, target.matches(owner) else { save(nil); return }
		target.removing = true
		save(target)
		busy = true
		// A sign-out during removal must also wait for the pending registration.
		upload = write
		let attempt = generation
		await write?.value
		guard attempt == generation else { return }
		upload = nil
		defer { if attempt == generation { busy = false } }
		do {
			_ = try await owner.schedulePushRequest { api, server, access in
				try await api.removeSchedulePush(serverUrl: server, accessToken: access, route: target.route)
			}
			if attempt == generation { save(nil) }
		} catch {
			if attempt == generation { problem = L10n.SchedulePush.removeFailed }
		}
	}

	/// A DELETE must follow any PUT already dispatched with the old account's credentials.
	func detach() -> (route: String, write: Task<Void, Never>?)? {
		defer { reset() }
		guard let owner, let target = preference ?? (upload == nil ? nil : request), target.matches(owner) else { return nil }
		return (target.route, upload)
	}

	private func cancelRegistration() {
		generation = UUID()
		request = nil
		token = nil
		upload = nil
		busy = false
		problem = nil
	}

	func reset() {
		cancelRegistration()
		save(nil)
		owner = nil
	}
}

extension CloudChatModel {
	public enum ScheduleAlertAction { case wait, ignore, offline, open }

	public func scheduleAction(_ alert: CloudScheduleAlert) -> ScheduleAlertAction {
		guard ready else { return .wait }
		guard authenticated, schedulePush.recognizes(alert, server: serverUrl) else { return .ignore }
		guard user != nil else { return .offline }
		return schedulePush.route == alert.route ? .open : .ignore
	}

	/// Resolve by ownership through the cloud API. Never switch the active chat or reuse a desktop destination.
	public func scheduleResult(_ alert: CloudScheduleAlert) async throws(CloudFileIssue) -> CloudScheduleRun {
		func allowed() -> Bool { scheduleAction(alert) == .open && !Task.isCancelled }
		guard allowed() else { throw .unavailable }
		do {
			let result = try await schedulePushRequest { api, server, access in
				guard allowed() else { throw CloudFileIssue.unavailable }
				let status = try await api.schedulePushStatus(serverUrl: server, accessToken: access, route: alert.route)
				guard allowed(), status.registered else { throw CloudFileIssue.unavailable }
				let list = try await api.listSchedules(serverUrl: server, accessToken: access, workspaceId: alert.workspaceId)
				guard allowed(), let task = list.first(where: { $0.id == alert.scheduleId }) else { throw CloudFileIssue.missing }
				let runs = try await api.listScheduleRuns(serverUrl: server, accessToken: access, schedule: task)
				guard let match = runs.first(where: { $0.id == alert.runId }),
				      (match.status == .ok) == (alert.kind == .completed) else { throw CloudFileIssue.missing }
				return match
			}
			guard allowed() else { throw CloudFileIssue.unavailable }
			return result
		} catch { throw CloudFileIssue.convert(error) }
	}

	public func markScheduleAlertRead(_ alert: CloudScheduleAlert, run: CloudScheduleRun) async throws(CloudFileIssue) {
		guard run.workspaceId == alert.workspaceId, run.scheduleId == alert.scheduleId, run.id == alert.runId,
		      scheduleAction(alert) == .open else { throw .unavailable }
		guard run.unread else { return }
		do {
			try await schedulePushRequest { api, server, access in
				guard self.scheduleAction(alert) == .open, !Task.isCancelled else { throw CloudFileIssue.unavailable }
				try await api.markScheduleRunRead(serverUrl: server, accessToken: access, run: run)
			}
			guard scheduleAction(alert) == .open else { throw CloudFileIssue.unavailable }
			setScheduleUnread((scheduleUnread[alert.workspaceId] ?? 0) - 1, workspaceId: alert.workspaceId)
		} catch { throw CloudFileIssue.convert(error) }
	}
}

