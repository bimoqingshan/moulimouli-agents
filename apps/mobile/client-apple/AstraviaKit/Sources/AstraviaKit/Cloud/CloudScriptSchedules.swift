import Foundation
import Observation

extension CloudFileIssue {
	@MainActor public var scheduleMessage: String {
		switch self {
		case .runnerInvalid, .invalid: L10n.CloudSchedules.invalid
		case .runnerAuth: L10n.CloudSchedules.auth
		case .runnerUnavailable: L10n.CloudSchedules.unavailable
		case .runnerBusy, .scheduleLimit, .unavailable: message
		case .missing, .conflict: L10n.CloudSchedules.conflict
		default: L10n.CloudSchedules.failed
		}
	}
}

@Observable
public final class CloudScriptSchedules {
	public let files: CloudWorkspaceFiles
	public private(set) var items: [CloudScriptSchedule] = []
	public private(set) var runs: [CloudScheduleRun] = []
	public private(set) var loading = false
	public private(set) var writing = false
	public private(set) var issue: CloudFileIssue?
	private var request = UUID()

	public init(files: CloudWorkspaceFiles) { self.files = files }

	public func refresh(scheduleId: String? = nil) async {
		guard !writing else { return }
		let pending = UUID()
		request = pending
		loading = true
		defer { if request == pending { loading = false } }
		let workspace = files.workspace.id
		do {
			let latest = try await files.cloud.projectFileRequest(files, action: .schedules) { api, server, token in
				try await api.listSchedules(serverUrl: server, accessToken: token, workspaceId: workspace)
			}
			guard request == pending else { return }
			items = latest
			issue = nil
			publishUnread()
			guard let scheduleId else { return }
			guard let task = latest.first(where: { $0.id == scheduleId }) else {
				runs = []
				issue = .missing
				return
			}
			let recent = try await files.cloud.projectFileRequest(files, action: .schedules) { api, server, token in
				try await api.listScheduleRuns(serverUrl: server, accessToken: token, schedule: task)
			}
			guard request == pending else { return }
			runs = recent
			updateUnread(task.id)
		} catch {
			if request == pending && !Task.isCancelled { issue = error }
		}
	}

	@discardableResult
	public func create(_ draft: CloudScheduleDraft) async throws(CloudFileIssue) -> CloudScriptSchedule {
		guard files.scheduleEnabled, draft.file.workspaceId == files.workspace.id else { throw .unavailable }
		guard draft.valid else { throw .invalid }
		try beginWrite()
		defer { writing = false }
		let saved = try await files.cloud.projectFileRequest(files, action: .activateSchedule) { api, server, token in
			try await api.createSchedule(serverUrl: server, accessToken: token, draft: draft)
		}
		items.insert(saved, at: 0)
		return saved
	}

	/// A nil date pauses the task. A future date schedules the original file versions again.
	public func update(_ item: CloudScriptSchedule, nextAt: Int64?) async throws(CloudFileIssue) {
		let index = try editableIndex(item)
		if let nextAt {
			guard files.scheduleEnabled else { throw .unavailable }
			guard CloudScheduleDraft.future(nextAt) else { throw .invalid }
		} else if item.state != .active { throw .conflict }
		try beginWrite()
		defer { writing = false }
		let action: CloudChatModel.ProjectAction = nextAt == nil ? .schedules : .activateSchedule
		items[index] = try await files.cloud.projectFileRequest(files, action: action) { api, server, token in
			try await api.updateSchedule(serverUrl: server, accessToken: token, schedule: item, nextAt: nextAt)
		}
		publishUnread()
	}

	public func remove(_ item: CloudScriptSchedule) async throws(CloudFileIssue) {
		let index = try editableIndex(item)
		try beginWrite()
		defer { writing = false }
		try await files.cloud.projectFileRequest(files, action: .schedules) { api, server, token in
			try await api.deleteSchedule(serverUrl: server, accessToken: token, schedule: item)
		}
		items.remove(at: index)
		runs.removeAll { $0.scheduleId == item.id }
		publishUnread()
	}

	public func markRead(_ run: CloudScheduleRun) async throws(CloudFileIssue) {
		guard run.workspaceId == files.workspace.id,
		      let index = runs.firstIndex(where: { $0.id == run.id && $0.scheduleId == run.scheduleId }) else { throw .missing }
		guard runs[index].unread else { return }
		try beginWrite()
		defer { writing = false }
		try await files.cloud.projectFileRequest(files, action: .schedules) { api, server, token in
			try await api.markScheduleRunRead(serverUrl: server, accessToken: token, run: run)
		}
		runs[index].unread = false
		updateUnread(run.scheduleId)
	}

	private func editableIndex(_ item: CloudScriptSchedule) throws(CloudFileIssue) -> Int {
		guard item.workspaceId == files.workspace.id,
		      let index = items.firstIndex(where: { $0.id == item.id && $0.revision == item.revision }),
		      items[index].state != .running else { throw .conflict }
		return index
	}

	private func beginWrite() throws(CloudFileIssue) {
		guard !writing else { throw .unavailable }
		// A list request begun before this write must not restore an outdated row or unread badge.
		request = UUID()
		loading = false
		writing = true
	}

	private func updateUnread(_ scheduleId: String) {
		guard let index = items.firstIndex(where: { $0.id == scheduleId }) else { return }
		items[index].unread = runs.filter { $0.scheduleId == scheduleId && $0.unread }.count
		publishUnread()
	}

	private func publishUnread() {
		files.cloud.setScheduleUnread(items.reduce(0) { $0 + $1.unread }, workspaceId: files.workspace.id)
	}
}

