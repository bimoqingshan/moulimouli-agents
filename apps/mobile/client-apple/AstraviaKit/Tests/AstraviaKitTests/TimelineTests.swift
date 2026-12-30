import Testing
@testable import AstraviaKit

struct TimelineTests {
	@Test func paginationRejectsDuplicatesUnknownRolesAndEmptyContinuations() throws {
		let question: JSONValue = ["kind": "user", "id": "u1", "snippet": "Hello"]
		let reply: JSONValue = ["kind": "assistant", "id": "a1", "snippet": "Hello again"]
		let first = try #require(TimelinePage(["hits": .array([reply]), "hasMore": true], query: "hello", after: nil))
		let both = try #require(TimelinePage(["hits": .array([question]), "hasMore": false], query: "hello", after: first))
		#expect(both.hits.map(\.id) == ["a1", "u1"])
		#expect(TimelinePage(["hits": .array([reply]), "hasMore": false], query: "hello", after: first) == nil)
		#expect(TimelinePage(["hits": [], "hasMore": true], query: "hello", after: nil) == nil)
		#expect(TimelinePage(["hits": [["kind": "marker", "id": "t1", "snippet": "tool"]], "hasMore": false], query: "hello", after: nil) == nil)
		let rows: [ChatDisplayRow] = [
			.user(id: "u1", text: "Hello", attachments: []),
			.markdownBlock(id: "a1-text-b0", block: .paragraph("Intro"), bottomSpacing: 0),
			.markdownBlock(id: "a1-text-b1", block: .code("Hello again"), bottomSpacing: 0),
		]
		#expect(both.hits[0].rowID(in: rows, matching: "hello") == "a1-text-b1")
		#expect(both.hits[1].rowID(in: rows, matching: "hello") == "u1")
		#expect(both.hits[1].rowID(in: [.marker(id: "u1", text: "Hello")], matching: "hello") == nil)
	}
}
