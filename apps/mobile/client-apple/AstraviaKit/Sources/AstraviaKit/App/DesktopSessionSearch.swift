import Foundation
import Observation

/// Search belongs to its sheet, not the desktop's paged list. A matching
/// older session can be opened without changing the next page's cursor.
@Observable
public final class DesktopSessionSearch {
	public struct Request: Equatable, Sendable {
		let query: String
		let desktopKey: String?

		@MainActor public init(_ query: String, model: AppModel, enabled: Bool = true) {
			self.query = enabled ? query.trimmingCharacters(in: .whitespacesAndNewlines) : ""
			desktopKey = enabled && model.online && model.link.desktop?.sessionSearch == true ? model.desktop?.desktopIdentityKey : nil
		}
	}

	public enum Status: Equatable {
		case idle, loading, failed, tooLong
		case loaded(RemoteSessionSearchResults)
	}

	@ObservationIgnored private var revision = 0
	private var current: Request?
	private var status: Status = .idle

	public init() {}

	public func status(for request: Request) -> Status {
		guard !request.query.isEmpty, request.desktopKey != nil else { return .idle }
		guard request.query.utf16.count <= 200 else { return .tooLong }
		return request == current ? status : .loading
	}

	public func search(_ request: Request, using model: AppModel, delay: Duration = .milliseconds(300)) async {
		guard !Task.isCancelled else { return }
		revision += 1
		let started = revision
		current = request
		status = .idle
		guard !request.query.isEmpty, request.query.utf16.count <= 200,
		      let key = request.desktopKey, key == model.desktop?.desktopIdentityKey else { return }
		status = .loading
		do {
			try await Task.sleep(for: delay)
			guard revision == started, !Task.isCancelled, model.desktop?.desktopIdentityKey == key else { return }
			let result = try await model.searchSessionMessages(request.query)
			guard revision == started, !Task.isCancelled, model.desktop?.desktopIdentityKey == key else { return }
			status = .loaded(result)
		} catch {
			if revision == started, !Task.isCancelled, model.desktop?.desktopIdentityKey == key { status = .failed }
		}
	}

	public func hits(for request: Request, in sessions: [RemoteSessionSummary]) -> [RemoteSessionSearchHit] {
		guard !request.query.isEmpty else { return [] }
		var hits: [RemoteSessionSearchHit] = []
		if case let .loaded(result) = status(for: request) { hits = result.results }
		var ids = Set(hits.map(\.id))
		let query = request.query.lowercased()
		for session in sessions where ids.insert(session.id).inserted {
			if session.title.lowercased().contains(query) || (session.preview ?? "").lowercased().contains(query) || session.projectName.lowercased().contains(query) {
				hits.append(RemoteSessionSearchHit(session: session, snippet: ""))
			}
		}
		return hits
	}
}
