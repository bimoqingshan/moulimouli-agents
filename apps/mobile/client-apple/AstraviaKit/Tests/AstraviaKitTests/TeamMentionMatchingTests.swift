import Testing
@testable import AstraviaKit

struct TeamMentionMatchingTests {
	@Test func matchesCompleteTokensWithoutSelectingPrefixHandles() {
		let members = [
			RemoteTeamMemberSummary(id: "short", handle: "dev", name: "Dev"),
			RemoteTeamMemberSummary(id: "long", handle: "developer", name: "Developer"),
		]
		let mentions = teamMessageMentions(text: "Please ask @developer, then @dev.", members: members)
		#expect(mentions.map(\.participantId) == ["long", "short"])
		#expect(mentions.map(\.handle) == ["developer", "dev"])
		#expect(mentions.map(\.start) == [11, 28])
	}

	@Test func ignoresEmbeddedHandles() {
		let member = RemoteTeamMemberSummary(id: "dev", handle: "dev", name: "Dev")
		#expect(teamMessageMentions(text: "email@dev and @devops", members: [member]).isEmpty)
	}

	@Test func usesExactTextAndUnicodeBoundariesWithUTF16Offsets() {
		let dev = RemoteTeamMemberSummary(id: "dev", handle: "dev", name: "Dev")
		let cafe = RemoteTeamMemberSummary(id: "cafe", handle: "café", name: "Cafe")
		#expect(teamMessageMentions(text: "@cafe\u{301}", members: [cafe]).isEmpty)
		let text = "𐐀@dev @dev𐐀 @devⅣ 🪐@dev"
		let mentions = teamMessageMentions(text: text, members: [dev])
		#expect(mentions.map(\.start) == [text.utf16.count - 4])
		#expect(mentions.map(\.end) == [text.utf16.count])
	}
}
