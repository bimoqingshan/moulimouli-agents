import Foundation

public struct CloudStreamChunk: Equatable, Sendable {
	public var contentDelta: String
	public var reasoningDelta: String
	public var done: Bool

	public var isEmpty: Bool {
		!done && contentDelta.isEmpty && reasoningDelta.isEmpty
	}

	public init(contentDelta: String = "", reasoningDelta: String = "", done: Bool = false) {
		self.contentDelta = contentDelta
		self.reasoningDelta = reasoningDelta
		self.done = done
	}
}

/// Pure parser for OpenAI Chat Completions SSE `data:` lines.
public enum CloudSseParser {
	public nonisolated static func parseOpenAiSseDataLine(_ rawLine: String) -> CloudStreamChunk? {
		let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
		guard !line.isEmpty, !line.hasPrefix(":"), line.hasPrefix("data:") else { return nil }
		let payload = String(line.dropFirst(5)).trimmingCharacters(in: .whitespacesAndNewlines)
		guard !payload.isEmpty else { return nil }
		if payload == "[DONE]" { return CloudStreamChunk(done: true) }
		guard let root = try? JSONValue.parse(payload),
		      let choices = root["choices"]?.arrayValue,
		      let delta = choices.first?["delta"]
		else { return nil }
		let content = extractText(delta["content"])
		let reasoningPrimary = extractText(delta["reasoning_content"])
		let reasoning = reasoningPrimary.isEmpty ? extractText(delta["reasoning"]) : reasoningPrimary
		let chunk = CloudStreamChunk(contentDelta: content, reasoningDelta: reasoning)
		return chunk.isEmpty ? nil : chunk
	}

	private nonisolated static func extractText(_ value: JSONValue?) -> String {
		guard let value else { return "" }
		if let text = value.stringValue { return text }
		if let parts = value.arrayValue {
			return parts.compactMap { $0["text"]?.stringValue }.joined()
		}
		return ""
	}
}
