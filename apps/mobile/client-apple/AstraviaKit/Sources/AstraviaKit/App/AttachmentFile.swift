import Foundation

/// Materialize a picker result before its scoped access ends. File providers may
/// omit the size or return short reads, so metadata alone cannot enforce a limit.
public nonisolated enum AttachmentFile {
	public static func read(_ url: URL, maxBytes: Int, allowEmpty: Bool = false) throws -> Data {
		let scoped = url.startAccessingSecurityScopedResource()
		defer { if scoped { url.stopAccessingSecurityScopedResource() } }
		guard maxBytes > 0, maxBytes < Int.max else { throw CocoaError(.fileReadUnknown) }
		var selected = url
		selected.removeAllCachedResourceValues()
		let metadata = try? selected.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey])
		guard metadata?.isRegularFile != false else { throw CocoaError(.fileReadUnknown) }
		if let size = metadata?.fileSize, size > maxBytes { throw PromptAttachmentError.tooLarge(name: url.lastPathComponent) }
		let stream = try FileHandle(forReadingFrom: url)
		defer { try? stream.close() }
		var bytes = Data()
		while let part = try stream.read(upToCount: min(256 * 1024, maxBytes - bytes.count + 1)), !part.isEmpty {
			guard part.count <= maxBytes - bytes.count else { throw PromptAttachmentError.tooLarge(name: url.lastPathComponent) }
			bytes.append(part)
		}
		guard allowEmpty || !bytes.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
		return bytes
	}
}
