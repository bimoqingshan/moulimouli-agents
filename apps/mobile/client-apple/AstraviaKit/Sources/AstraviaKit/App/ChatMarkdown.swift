import Foundation

public nonisolated struct ChatHTML: Sendable {
	public let html: String
	public let preview: [String]

	@concurrent static func render(_ source: String, image: String) async throws -> Self {
		guard !source.isEmpty else { return Self(html: "", preview: []) }
		guard source.hasPrefix("<!doctype html>"), source.hasSuffix("</html>"),
		      let start = source.range(of: "<main>")?.upperBound,
		      let end = source.range(of: "</main>", range: start..<source.endIndex)?.lowerBound,
		      start < end else { throw ToolOutputProblem.unavailable }
		// The desktop escapes message text. Decode it only after removing the static
		// template, so markup quoted by a user remains visible as literal text.
		let text = String(source[start..<end])
			.replacingOccurrences(of: #"<img [^>]*>"#, with: "[\(image)]\n", options: .regularExpression)
			.replacingOccurrences(of: "</h2>", with: "\n")
			.replacingOccurrences(of: "</p>", with: "\n")
			.replacingOccurrences(of: #"<[^>]+>"#, with: "", options: .regularExpression)
			.replacingOccurrences(of: "&lt;", with: "<")
			.replacingOccurrences(of: "&gt;", with: ">")
			.replacingOccurrences(of: "&quot;", with: "\"")
			.replacingOccurrences(of: "&amp;", with: "&")
		return Self(html: source, preview: PagedText.preview(text))
	}
}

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
