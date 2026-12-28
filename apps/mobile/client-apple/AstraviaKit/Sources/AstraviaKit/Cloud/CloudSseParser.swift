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
	public static func parseOpenAiSseDataLine(_ rawLine: String) -> CloudStreamChunk? {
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

	private static func extractText(_ value: JSONValue?) -> String {
		guard let value else { return "" }
		if let text = value.stringValue { return text }
		if let parts = value.arrayValue {
			return parts.compactMap { $0["text"]?.stringValue }.joined()
		}
		return ""
	}

	/// Pure parser for Cloud Agent SSE (`event:` + `data:`) frames.
	public static func parseCloudAgentSseEvent(eventName: String, dataLine: String) -> CloudAgentEvent? {
		let line = dataLine.trimmingCharacters(in: .whitespacesAndNewlines)
		guard line.hasPrefix("data:") else { return nil }
		let payload = String(line.dropFirst(5)).trimmingCharacters(in: .whitespacesAndNewlines)
		guard !payload.isEmpty, let root = try? JSONValue.parse(payload) else { return nil }
		let event = eventName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		switch event {
		case "thinking":
			let delta = root["delta"]?.stringValue ?? ""
			return delta.isEmpty ? nil : .thinking(delta)
		case "text":
			let delta = root["delta"]?.stringValue ?? ""
			return delta.isEmpty ? nil : .text(delta)
		case "tool_call":
			let id = root["id"]?.stringValue ?? ""
			let name = root["name"]?.stringValue ?? ""
			guard !name.isEmpty else { return nil }
			let label = root["label"]?.stringValue ?? name
			return .toolCall(id: id.isEmpty ? name : id, name: name, label: label)
		case "tool_progress":
			let id = root["id"]?.stringValue ?? ""
			let name = root["name"]?.stringValue ?? ""
			let status = root["status"]?.stringValue ?? "running"
			let progress = root["progress"]?.numberValue ?? 0
			let taskId = root["task_id"]?.stringValue ?? ""
			let detail = root["detail"]?.stringValue ?? ""
			return .toolProgress(id: id, name: name, status: status, progress: progress, taskId: taskId, detail: detail)
		case "tool_result":
			let id = root["id"]?.stringValue ?? ""
			let name = root["name"]?.stringValue ?? ""
			let ok = root["ok"]?.boolValue ?? true
			let summary = root["summary"]?.stringValue ?? ""
			let error = root["error"]?.stringValue ?? ""
			return .toolResult(id: id, name: name, ok: ok, summary: summary, error: error)
		case "artifact":
			let name = root["name"]?.stringValue ?? ""
			let kind = root["kind"]?.stringValue ?? "file"
			guard !name.isEmpty || !kind.isEmpty else { return nil }
			return .artifact(CloudAttachment(
				kind: kind,
				name: name.isEmpty ? kind : name,
				mimeType: root["mime_type"]?.stringValue ?? "application/octet-stream",
				dataUrl: root["data_url"]?.stringValue ?? "",
				textContent: root["text_content"]?.stringValue ?? "",
				assetId: root["asset_id"]?.stringValue ?? "",
				assetUrl: root["asset_url"]?.stringValue ?? "",
				title: root["title"]?.stringValue ?? "",
				taskId: root["task_id"]?.stringValue ?? "",
				protocolName: root["protocol"]?.stringValue ?? "",
				status: root["status"]?.stringValue ?? "",
				durationSeconds: Int(root["duration_seconds"]?.numberValue ?? 0),
				pageCount: Int(root["page_count"]?.numberValue ?? 0),
				previewAssetId: root["preview_asset_id"]?.stringValue ?? "",
				previewUrl: root["preview_url"]?.stringValue ?? "",
				sizeBytes: Int64(root["size_bytes"]?.numberValue ?? 0)
			))
		case "done":
			return .done(finishReason: root["finish_reason"]?.stringValue ?? "stop")
		case "error":
			return .error(
				code: Int(root["code"]?.numberValue ?? 50000),
				message: root["message"]?.stringValue ?? "Agent error"
			)
		default:
			return nil
		}
	}
}

public enum CloudAgentEvent: Equatable, Sendable {
	case thinking(String)
	case text(String)
	case toolCall(id: String, name: String, label: String)
	case toolProgress(id: String, name: String, status: String, progress: Double, taskId: String, detail: String)
	case toolResult(id: String, name: String, ok: Bool, summary: String, error: String)
	case artifact(CloudAttachment)
	case done(finishReason: String)
	case error(code: Int, message: String)
}
