import Foundation
import Testing
@testable import AstraviaKit

extension AppModelTests {
	@Test func filtersTaggedDesktopConversationsAndPagesWithoutLocalMatches() async throws {
		let desktop = scriptedDesktop()
		let fallback = desktop.onRequest
		var requests: [RemoteRequest] = []
		desktop.onRequest = { connection, request in
			let reply: JSONValue
			switch request.method {
			case .sessionTags:
				let tag: JSONValue = ["id": "t", "name": "Next", "color": "#abcdef", "assigned": true]
				reply = request.payload?["action"] == "list" ? ["version": "1", "tags": []] : ["version": "2", "tags": [tag]]
			case .sessionSearch:
				let more = request.payload?["before"] == nil
				let hit: JSONValue = ["session": ["id": more ? "match" : "later", "title": "Earlier", "projectCwd": "/work"], "snippet": ""]
				reply = ["results": [hit], "hasMore": .bool(more)]
			default: fallback?(connection, request); return
			}
			requests.append(request)
			try? connection.respond(requestId: request.requestId, success: true, payload: reply)
		}
		let (model, connection) = try await pairedWorkspace(desktop)
		defer { model.unpair() }
		let key = try #require(model.desktop?.desktopIdentityKey)
		#expect((try? await model.sessionTags(.list, desktopKey: key, sessionId: "s1")) == nil)
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "sessionSearch": true, "advancedSearch": true, "sessionTags": true])
		try #require(await eventually { model.link.desktop?.sessionTags == true })
		let empty = try await model.sessionTags(.list, desktopKey: key, sessionId: "s1")
		let result = try await model.sessionTags(.save(version: empty.version, id: nil, name: " Next ", color: "#abcdef"), desktopKey: key, sessionId: "s1")
		#expect(requests.last?.sessionId == "s1")
		#expect(requests.last?.payload == ["action": "create", "version": "1", "name": "Next", "color": "#abcdef"])
		#expect(result.tags.first?.assigned == true)
		var filters = DesktopSearchFilters()
		filters.tagId = result.tags.first?.id
		filters.source = .project
		filters.projectCwd = "/work"
		let search = DesktopSessionSearch()
		let request = DesktopSessionSearch.Request("周报", model: model, filters: filters)
		await search.search(request, using: model, delay: .zero)
		#expect(requests.last?.payload == ["query": "周报", "limit": 50, "sourceKind": "project", "projectCwd": "/work", "tagId": "t"])
		#expect(search.hits(for: request, in: model.sessions).map(\.id) == ["match"])
		await search.more(request, using: model)
		#expect(requests.last?.payload?["before"] == "match")
		#expect(search.hits(for: request, in: model.sessions).map(\.id) == ["match", "later"])
	}

	@Test func searchFilterIncludesTheLastLocalDayAndRejectsBrokenTags() throws {
		var calendar = Calendar(identifier: .gregorian)
		calendar.timeZone = try #require(TimeZone(identifier: "America/Los_Angeles"))
		var filters = DesktopSearchFilters()
		filters.start = calendar.date(from: DateComponents(year: 2026, month: 3, day: 8, hour: 10))
		filters.end = filters.start
		let fields = filters.payload(query: "", before: nil, calendar: calendar)
		let start = try #require(fields["modifiedFrom"]?.numberValue)
		let end = try #require(fields["modifiedBefore"]?.numberValue)
		#expect(end - start == 23 * 3600 * 1000)
		#expect(SessionTags(["version": "1", "tags": [["name": "missing id"]]]) == nil)
	}
}
