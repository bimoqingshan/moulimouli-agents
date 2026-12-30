import Foundation
import Testing
@testable import AstraviaKit

@Suite struct AttachmentFileTests {
	@Test func readsWholePickerFilesUpToTheLimitWithoutTruncating() throws {
		let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
		defer { try? FileManager.default.removeItem(at: url) }
		let original = Data(repeating: 9, count: 300_001)
		try original.write(to: url)
		let complete = try AttachmentFile.read(url, maxBytes: original.count)
		#expect(complete == original)
		#expect(throws: PromptAttachmentError.tooLarge(name: url.lastPathComponent)) {
			try AttachmentFile.read(url, maxBytes: original.count - 1)
		}
		try Data().write(to: url)
		#expect(throws: CocoaError.self) { try AttachmentFile.read(url, maxBytes: 1) }
	}
}

extension AppModelTests {
	@Test func largeAttachmentsAndKnowledgeFilesRequireACompleteUpload() async throws {
		let log = RequestLog()
		let desktop = scriptedDesktop(recording: log)
		let fallback = desktop.onRequest
		let original = Data(repeating: 13, count: RemoteAPI.maxUploadBytes) + Data([3, 1, 4])
		let attachment = PromptAttachment(kind: .file, name: "large.pdf", mimeType: "application/pdf", data: original)
		var received = Data()
		var completed: [RemoteRequestMethod] = []
		desktop.onRequest = { connection, request in
			let response: JSONValue
			switch request.method {
			case .sessionUpload, .knowledgeUpload:
				let chunk = request.payload?["chunk"]
				#expect(request.payload?["data"] == nil)
				#expect(request.payload?["name"] == "large.pdf")
				#expect(chunk?["offset"]?.numberValue == Double(received.count))
				#expect(chunk?["total"]?.numberValue == Double(original.count))
				if !received.isEmpty { #expect(chunk?["transferId"] == "transfer") }
				received += Data(base64Encoded: chunk?["data"]?.stringValue ?? "") ?? Data()
				if received.count == original.count {
					#expect(received == original)
					received.removeAll()
					completed.append(request.method)
					response = request.method == .sessionUpload ? ["uploadId": "complete"] : ["uploaded": true]
				} else {
					response = ["transferId": "transfer", "nextOffset": .number(Double(received.count))]
				}
			case .knowledgeRead:
				#expect(request.payload?["kbId"] == "kb")
				#expect(request.payload?["relPath"] == "large.pdf")
				let offset = Int(request.payload?["offset"]?.numberValue ?? 0)
				if offset > 0 { #expect(request.payload?["modifiedAt"] == 42) }
				let part = original.dropFirst(offset).prefix(RemoteAPI.maxUploadBytes)
				response = ["data": .string(part.base64EncodedString()), "offset": .number(Double(offset)),
					"totalSize": .number(Double(original.count)), "modifiedAt": 42, "mimeType": "application/pdf"]
			default:
				fallback?(connection, request)
				return
			}
			try? connection.respond(requestId: request.requestId, success: true, payload: response)
		}
		let model = AppModel(platform: .memory(createTransport: desktop.createTransport))
		model.start()
		defer { model.unpair() }
		let invite = PairingURI.build(RemotePairingInvite(pairingId: "pair-1234567890abcdef", mobileSecret: "secret-1234567890abcdef", desktopIdentityKey: desktop.identityKey, desktopName: "MacBook Pro", lanEndpoints: ["192.168.1.20:43117"]))
		#expect(await model.pairWithCode(invite))
		#expect(await eventually { model.online && model.sessionsLoaded })
		#expect(await model.sendPrompt(nil, "summarize", attachments: [attachment]) == nil)
		#expect(!log.entries.contains { $0.method == .sessionCreate })
		let connection = try #require(desktop.onlineAcceptor())
		try connection.emitEvent(.deviceStatus, payload: ["deviceName": "Mac", "lanEndpoints": [], "relayEnabled": false, "runningSessionCount": 0, "knowledge": true, "chunkedUploads": true])
		#expect(await eventually { model.link.desktop?.chunkedUploads == true })
		#expect(await model.sendPrompt(nil, "summarize", attachments: [attachment]) == "s2")
		#expect(log.entries.first { $0.method == .sessionPrompt }?.payload?["attachments"] == ["complete"])
		#expect(await model.uploadKnowledgeFile(kbId: "kb", name: "large.pdf", data: original))
		#expect(completed == [.sessionUpload, .knowledgeUpload])
		let preview = await model.readKnowledgeFile(kbId: "kb", relPath: "large.pdf")
		#expect(preview?.data == original)
	}

	@Test func abortsBadReceiptsOnTheOriginalTransfer() async throws {
		var offsets: [Double] = []
		var cancelled = false
		do {
			_ = try await RemoteUpload.send(data: Data(repeating: 1, count: 300_000), fields: [:], chunked: true, channel: { .p2p }) { body in
				let chunk = body["chunk"]
				if chunk?["cancel"] == true {
					cancelled = chunk?["transferId"] == "original"
					return nil
				}
				offsets.append(chunk?["offset"]?.numberValue ?? -1)
				return ["transferId": "original", "nextOffset": 131072]
			}
			Issue.record("Expected rejection of a repeated receipt")
		} catch RemoteUploadFailure.invalidTransfer {}
		#expect(offsets == [0, 131072])
		#expect(cancelled)
	}
}
