import Foundation
import UniformTypeIdentifiers

@MainActor extension SharedDraftInbox.Writer {
	public func append(_ provider: NSItemProvider) async throws {
		let types = provider.registeredTypeIdentifiers.compactMap { UTType($0) }
		let isFile = types.contains(.fileURL)
		if !isFile && types.contains(.url) {
			let link = try await string(from: provider, type: .url)
			guard let url = URL(string: link), let scheme = url.scheme, ["http", "https"].contains(scheme.lowercased()),
			      url.host != nil else { throw CocoaError(.fileReadCorruptFile) }
			try append(text: url.absoluteString)
			return
		}
		if !isFile, provider.suggestedName == nil, provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
			try append(text: try await string(from: provider, type: .plainText))
			return
		}
		guard let type = types.first(where: { $0.conforms(to: .data) && !$0.conforms(to: .url) }) ?? (isFile ? .fileURL : nil) else {
			throw CocoaError(.fileReadUnsupportedScheme)
		}
		let suggested = provider.suggestedName
		// Read the temporary URL inside the callback, before the provider releases it.
		let file: (Data, String) = try await withCheckedThrowingContinuation { continuation in
			let loaded: @Sendable (URL?, Error?) -> Void = { url, error in
				do {
					guard let url, url.isFileURL else { throw error ?? CocoaError(.fileReadCorruptFile) }
					let data = try AttachmentFile.read(url, maxBytes: PromptDraft.maxAttachmentBytes)
					continuation.resume(returning: (data, url.lastPathComponent))
				} catch {
					continuation.resume(throwing: error)
				}
			}
			if type == .fileURL {
				provider.loadItem(forTypeIdentifier: type.identifier) { value, error in loaded(value as? URL, error) }
			} else {
				provider.loadFileRepresentation(forTypeIdentifier: type.identifier, completionHandler: loaded)
			}
		}
		var name = suggested.flatMap { $0.isEmpty ? nil : $0 } ?? file.1
		let ext = (file.1 as NSString).pathExtension
		let contentType = UTType(filenameExtension: ext) ?? type
		if (name as NSString).pathExtension.isEmpty, let suffix = contentType.preferredFilenameExtension {
			name += "." + suffix
		}
		try append(data: file.0, name: name, mimeType: contentType.preferredMIMEType ?? "application/octet-stream",
		                  kind: contentType.conforms(to: .image) ? .image : .file)
	}

	private func string(from provider: NSItemProvider, type: UTType) async throws -> String {
		try await withCheckedThrowingContinuation { continuation in
			provider.loadItem(forTypeIdentifier: type.identifier) { value, error in
				if let text = value as? String { continuation.resume(returning: text) }
				else if let url = value as? URL { continuation.resume(returning: url.absoluteString) }
				else if let data = value as? Data, let text = String(data: data, encoding: .utf8) {
					continuation.resume(returning: text)
				} else { continuation.resume(throwing: error ?? CocoaError(.fileReadCorruptFile)) }
			}
		}
	}
}
