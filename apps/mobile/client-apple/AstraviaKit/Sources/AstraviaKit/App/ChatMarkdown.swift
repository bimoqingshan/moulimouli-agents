import Foundation

public nonisolated struct ChatMarkdown: Sendable {
	public let markdown: String
	public let preview: [String]

	private struct Message: Decodable {
		enum Kind: String, Decodable { case user, assistant }
		let kind: Kind
		let text: String
	}

	@concurrent static func render(_ source: String, title: String, question: String, answer: String) async throws -> Self {
		let messages = try JSONDecoder().decode([Message].self, from: Data(source.utf8))
		guard !messages.isEmpty else { return Self(markdown: "", preview: []) }
		let heading = title.split(whereSeparator: \.isNewline).joined(separator: " ")
		var markdown = "# \(heading)\n"
		for message in messages {
			try Task.checkCancellation()
			guard !message.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw ToolOutputProblem.unavailable }
			markdown += "\n## \(message.kind == .user ? question : answer)\n\n\(message.text)\n"
		}
		return Self(markdown: markdown, preview: PagedText.preview(markdown))
	}
}
