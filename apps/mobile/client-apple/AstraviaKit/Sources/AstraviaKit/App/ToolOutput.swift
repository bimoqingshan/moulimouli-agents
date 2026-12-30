import Foundation

public enum ToolOutputProblem: Error { case unavailable, missing, tooLarge }

/// The original stays intact for Copy. Each display block is small even for a single-line JSON document.
public nonisolated struct ToolOutput: Sendable, Equatable {
	public let text: String
	public let isError: Bool

	private init(command: String) {
		text = command
		isError = false
	}

	@MainActor static func command(_ id: String, load: (JSONValue) async throws -> JSONValue?) async throws -> Self {
		try await Self(command: PagedText.read(identity: ["taskId": .string(id)], load: load))
	}

	@MainActor init?(_ value: JSONValue?, for card: ToolCard) {
		guard value?["toolCallId"]?.stringValue == card.toolCallId,
		      value?["toolName"]?.stringValue == card.toolName,
		      let text = value?["result"]?.stringValue,
		      let isError = value?["isError"]?.boolValue else { return nil }
		self.text = text
		self.isError = isError
	}

	public func rows(matching query: String) -> [String] {
		if !query.isEmpty {
			return text.split(whereSeparator: \.isNewline).compactMap { line in
				guard let match = line.range(of: query, options: .caseInsensitive) else { return nil }
				let start = line.index(match.lowerBound, offsetBy: -160, limitedBy: line.startIndex) ?? line.startIndex
				let end = line.index(match.upperBound, offsetBy: 360, limitedBy: line.endIndex) ?? line.endIndex
				return (start == line.startIndex ? "" : "…") + String(line[start..<end]) + (end == line.endIndex ? "" : "…")
			}
		}
		return PagedText.preview(text)
	}
}
