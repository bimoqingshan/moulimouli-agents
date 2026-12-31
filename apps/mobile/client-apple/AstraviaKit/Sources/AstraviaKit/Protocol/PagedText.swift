import Foundation

nonisolated enum PagedText {
	@MainActor static func read(
		identity: [String: JSONValue] = [:],
		parameters: [String: JSONValue] = [:],
		load: (JSONValue) async throws -> JSONValue?
	) async throws -> String {
		var text = ""
		var snapshot: String?
		var total: Int?
		var payload = parameters.merging(identity) { _, value in value }
		var offset = 0
		while true {
			try Task.checkCancellation()
			let page = try await load(.object(payload))
			guard identity.allSatisfy({ page?[$0.key] == $0.value }),
			      let token = page?["snapshot"]?.stringValue, !token.isEmpty, snapshot == nil || token == snapshot,
			      let size = page?["total"]?.numberValue.flatMap(Int.init(exactly:)), (0 ... 4 * 1024 * 1024).contains(size),
			      total == nil || size == total, page?["offset"]?.numberValue == Double(offset),
			      let part = page?["text"]?.stringValue, !part.isEmpty || size == 0 else {
				throw ToolOutputProblem.unavailable
			}
			offset += part.utf16.count
			guard offset <= size else { throw ToolOutputProblem.unavailable }
			text += part
			if offset == size { return text }
			snapshot = token
			total = size
			payload["snapshot"] = .string(token)
			payload["offset"] = .number(Double(offset))
		}
	}

	static func preview(_ text: String) -> [String] {
		var rows: [String] = []
		var rest = text[...]
		while !rest.isEmpty {
			let block = rest.prefix(2048)
			let end = block.endIndex == text.endIndex ? block.endIndex : (block.lastIndex(where: \.isNewline).map { block.index(after: $0) } ?? block.endIndex)
			rows.append(String(rest[..<end]))
			rest = rest[end...]
		}
		return rows
	}
}
