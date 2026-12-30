import Foundation

enum RemoteUploadFailure: Error {
	case desktopUpdateRequired
	case invalidTransfer
}

enum RemoteUpload {
	/// Send the next chunk only when the desktop acknowledges the preceding byte offset.
	static func send(
		data: Data,
		fields: [String: JSONValue],
		chunked: Bool,
		channel: () -> LinkChannel?,
		request: (JSONValue) async throws -> JSONValue?
	) async throws -> JSONValue? {
		guard !data.isEmpty, data.count <= RemoteAPI.maxFileBytes else { throw RemoteUploadFailure.invalidTransfer }
		let singleLimit = chunked ? RemoteFileReader.chunkBytes(on: channel()) ?? RemoteAPI.maxUploadBytes : RemoteAPI.maxUploadBytes
		if data.count <= singleLimit {
			var body = fields
			body["data"] = .string(data.base64EncodedString())
			return try await request(.object(body))
		}
		guard chunked else { throw RemoteUploadFailure.desktopUpdateRequired }
		func payload(_ chunk: [String: JSONValue]) -> JSONValue {
			var body = fields
			body["chunk"] = .object(chunk)
			return .object(body)
		}
		var offset = 0
		var transfer: String?
		do {
			while offset < data.count {
				try Task.checkCancellation()
				let length = RemoteFileReader.chunkBytes(on: channel()) ?? RemoteAPI.maxUploadBytes
				let end = min(offset + length, data.count)
				let bytes = data[(data.startIndex + offset)..<(data.startIndex + end)]
				var chunk: [String: JSONValue] = [
					"offset": .number(Double(offset)), "total": .number(Double(data.count)),
					"data": .string(bytes.base64EncodedString()),
				]
				if let transfer { chunk["transferId"] = .string(transfer) }
				let response = try await request(payload(chunk))
				if end == data.count { return response }
				guard let id = response?["transferId"]?.stringValue, !id.isEmpty,
				      transfer == nil || transfer == id, response?["nextOffset"]?.numberValue == Double(end)
				else { throw RemoteUploadFailure.invalidTransfer }
				transfer = id
				offset = end
			}
			throw RemoteUploadFailure.invalidTransfer
		} catch {
			if let transfer {
				_ = try? await request(payload(["transferId": .string(transfer), "cancel": true]))
			}
			throw error
		}
	}
}
