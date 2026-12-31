import Foundation

public enum ResourceCategory: String, CaseIterable, Codable, Sendable, Identifiable {
	case all
	case image
	case video
	case document
	case code
	case other

	public var id: String { rawValue }
}

public enum ResourceSource: String, Codable, Sendable {
	case cloud
	case computer
}

public enum ResourceSourceFilter: String, CaseIterable, Codable, Sendable, Identifiable {
	case all
	case cloud
	case computer

	public var id: String { rawValue }
}

public enum ResourceGroupMode: String, CaseIterable, Codable, Sendable, Identifiable {
	case timeline
	case conversation

	public var id: String { rawValue }
}

public enum ResourceOrigin: String, Codable, Sendable {
	case upload
	case generated
	case toolMedia = "tool_media"
	case toolFile = "tool_file"
	case replyLink = "reply_link"
}

public struct ResourceLibraryItem: Equatable, Sendable, Identifiable {
	public var id: String
	public var source: ResourceSource
	public var conversationId: String
	public var conversationTitle: String
	public var projectName: String
	public var name: String
	public var title: String
	public var category: ResourceCategory
	public var origin: ResourceOrigin
	public var mimeType: String
	public var sizeBytes: Int64
	public var createdAtMs: Int64
	public var desktopPath: String
	public var displayPath: String
	public var cloudAssetUrl: String
	public var cloudPreviewUrl: String
	public var cloudDataUrl: String
	public var cloudTextContent: String
	public var cloudAssetId: String
	public var kind: String
	public var deletable: Bool
	public var pageCount: Int
	public var durationSeconds: Int

	public var displayName: String {
		let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
		return trimmed.isEmpty ? name : trimmed
	}

	public init(
		id: String,
		source: ResourceSource,
		conversationId: String,
		conversationTitle: String,
		projectName: String = "",
		name: String,
		title: String = "",
		category: ResourceCategory,
		origin: ResourceOrigin = .toolFile,
		mimeType: String = "application/octet-stream",
		sizeBytes: Int64 = 0,
		createdAtMs: Int64 = 0,
		desktopPath: String = "",
		displayPath: String = "",
		cloudAssetUrl: String = "",
		cloudPreviewUrl: String = "",
		cloudDataUrl: String = "",
		cloudTextContent: String = "",
		cloudAssetId: String = "",
		kind: String = "file",
		deletable: Bool = false,
		pageCount: Int = 0,
		durationSeconds: Int = 0
	) {
		self.id = id
		self.source = source
		self.conversationId = conversationId
		self.conversationTitle = conversationTitle
		self.projectName = projectName
		self.name = name
		self.title = title
		self.category = category
		self.origin = origin
		self.mimeType = mimeType
		self.sizeBytes = sizeBytes
		self.createdAtMs = createdAtMs
		self.desktopPath = desktopPath
		self.displayPath = displayPath
		self.cloudAssetUrl = cloudAssetUrl
		self.cloudPreviewUrl = cloudPreviewUrl
		self.cloudDataUrl = cloudDataUrl
		self.cloudTextContent = cloudTextContent
		self.cloudAssetId = cloudAssetId
		self.kind = kind
		self.deletable = deletable
		self.pageCount = pageCount
		self.durationSeconds = durationSeconds
	}
}

public struct ResourceConversationGroup: Equatable, Sendable, Identifiable {
	public var id: String { "\(source.rawValue):\(conversationId)" }
	public var source: ResourceSource
	public var conversationId: String
	public var title: String
	public var subtitle: String
	public var latestAtMs: Int64
	public var items: [ResourceLibraryItem]

	public init(
		source: ResourceSource,
		conversationId: String,
		title: String,
		subtitle: String = "",
		latestAtMs: Int64 = 0,
		items: [ResourceLibraryItem]
	) {
		self.source = source
		self.conversationId = conversationId
		self.title = title
		self.subtitle = subtitle
		self.latestAtMs = latestAtMs
		self.items = items
	}
}

public enum ResourceLibraryClassifier {
	private static let imageExtensions: Set<String> = [
		"png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "svg", "bmp", "ico", "tif", "tiff",
	]
	private static let videoExtensions: Set<String> = ["mp4", "m4v", "mov", "webm"]
	private static let documentExtensions: Set<String> = [
		"pdf", "ppt", "pptx", "key", "doc", "docx", "pages", "xls", "xlsx", "numbers",
		"csv", "tsv", "md", "markdown", "mdx", "html", "htm", "xhtml", "rtf",
	]
	private static let codeExtensions: Set<String> = [
		"txt", "log", "json", "xml", "yaml", "yml", "toml", "ts", "tsx", "js", "jsx",
		"py", "go", "swift", "kt", "java", "rs", "c", "cpp", "h", "cs", "rb", "php",
		"sh", "bash", "zsh", "sql", "css", "scss", "vue", "svelte", "ini", "conf",
	]

	public static func classify(kind: String = "", name: String, mimeType: String = "") -> ResourceCategory {
		let normKind = kind.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		let normMime = (mimeType.split(separator: ";").first.map(String.init) ?? "")
			.trimmingCharacters(in: .whitespacesAndNewlines)
			.lowercased()
		let ext = FileNames.extensionOf(name.split(separator: "?").first.map(String.init) ?? name)

		if normKind == "image" || normMime.hasPrefix("image/") || imageExtensions.contains(ext) {
			return .image
		}
		if normKind == "video" || normMime.hasPrefix("video/") || videoExtensions.contains(ext) {
			return .video
		}
		if ["html", "slides", "chart", "pptx", "docx", "xlsx", "pdf"].contains(normKind) || documentExtensions.contains(ext) {
			return .document
		}
		if [
			"application/pdf", "text/html", "application/xhtml+xml", "text/markdown",
			"text/csv", "text/tab-separated-values", "application/rtf",
			"application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
		].contains(normMime)
			|| normMime.contains("wordprocessingml")
			|| normMime.contains("presentationml")
			|| normMime.contains("spreadsheetml")
		{
			return .document
		}
		if codeExtensions.contains(ext)
			|| normMime.hasPrefix("text/")
			|| normMime == "application/json"
			|| normMime == "application/xml"
			|| normMime == "application/javascript"
		{
			return .code
		}
		return .other
	}
}

public enum ResourceLibraryCatalog {
	public static func merge(
		cloud: [CloudResourceAsset],
		desktop: [RemoteResourceItem]
	) -> [ResourceLibraryItem] {
		var merged: [ResourceLibraryItem] = []
		merged.reserveCapacity(cloud.count + desktop.count)

		for asset in cloud {
			let resolvedCategory = ResourceCategory(rawValue: asset.category.lowercased())
				.flatMap { $0 == .all ? nil : $0 }
				?? ResourceLibraryClassifier.classify(kind: asset.kind, name: asset.name, mimeType: asset.mimeType)
			let origin: ResourceOrigin = asset.hasOriginal ? .generated : .upload
			merged.append(ResourceLibraryItem(
				id: "cloud:\(asset.id)",
				source: .cloud,
				conversationId: asset.conversationId,
				conversationTitle: asset.conversationTitle,
				name: asset.name,
				title: asset.title,
				category: resolvedCategory,
				origin: origin,
				mimeType: asset.mimeType,
				sizeBytes: asset.sizeBytes,
				createdAtMs: asset.createdAt,
				cloudAssetUrl: asset.assetUrl,
				cloudPreviewUrl: asset.previewUrl,
				cloudDataUrl: asset.dataUrl,
				cloudTextContent: asset.textContent,
				cloudAssetId: asset.hasOriginal ? asset.id : "",
				kind: asset.kind,
				deletable: asset.deletable,
				pageCount: asset.pageCount,
				durationSeconds: asset.durationSeconds
			))
		}

		for item in desktop {
			let resolvedCategory = ResourceCategory(rawValue: item.category.lowercased())
				.flatMap { $0 == .all ? nil : $0 }
				?? ResourceLibraryClassifier.classify(name: item.name, mimeType: item.mimeType)
			let origin = ResourceOrigin(rawValue: item.origin) ?? .toolFile
			merged.append(ResourceLibraryItem(
				id: "desktop:\(item.id)",
				source: .computer,
				conversationId: item.sessionId,
				conversationTitle: item.sessionTitle,
				projectName: item.projectName,
				name: item.name,
				category: resolvedCategory,
				origin: origin,
				mimeType: item.mimeType,
				sizeBytes: Int64(max(0, item.size)),
				createdAtMs: Int64(max(0, item.modifiedAt)),
				desktopPath: item.path,
				displayPath: item.displayPath
			))
		}

		return merged.sorted { lhs, rhs in
			if lhs.createdAtMs != rhs.createdAtMs { return lhs.createdAtMs > rhs.createdAtMs }
			return lhs.name.localizedStandardCompare(rhs.name) == .orderedAscending
		}
	}

	public static func filter(
		_ items: [ResourceLibraryItem],
		source: ResourceSourceFilter,
		category: ResourceCategory,
		query: String
	) -> [ResourceLibraryItem] {
		let needle = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		return items.filter { item in
			if source == .cloud && item.source != .cloud { return false }
			if source == .computer && item.source != .computer { return false }
			if category != .all && item.category != category { return false }
			guard !needle.isEmpty else { return true }
			return item.name.lowercased().contains(needle)
				|| item.title.lowercased().contains(needle)
				|| item.conversationTitle.lowercased().contains(needle)
				|| item.projectName.lowercased().contains(needle)
				|| item.displayPath.lowercased().contains(needle)
		}
	}

	public static func counts(
		for items: [ResourceLibraryItem],
		source: ResourceSourceFilter,
		query: String
	) -> [ResourceCategory: Int] {
		var result: [ResourceCategory: Int] = [:]
		for category in ResourceCategory.allCases {
			result[category] = 0
		}
		let matching = filter(items, source: source, category: .all, query: query)
		result[.all] = matching.count
		for item in matching {
			result[item.category, default: 0] += 1
		}
		return result
	}

	public static func groupByConversation(_ items: [ResourceLibraryItem]) -> [ResourceConversationGroup] {
		var order: [String] = []
		var buckets: [String: [ResourceLibraryItem]] = [:]
		for item in items {
			let key = "\(item.source.rawValue):\(item.conversationId)"
			if buckets[key] == nil {
				order.append(key)
				buckets[key] = []
			}
			buckets[key]?.append(item)
		}
		return order.compactMap { key -> ResourceConversationGroup? in
			guard let groupItems = buckets[key], let first = groupItems.first else { return nil }
			let sorted = groupItems.sorted { lhs, rhs in
				if lhs.createdAtMs != rhs.createdAtMs { return lhs.createdAtMs > rhs.createdAtMs }
				return lhs.name.localizedStandardCompare(rhs.name) == .orderedAscending
			}
			let latest = sorted.first?.createdAtMs ?? 0
			return ResourceConversationGroup(
				source: first.source,
				conversationId: first.conversationId,
				title: first.conversationTitle,
				subtitle: first.projectName,
				latestAtMs: latest,
				items: sorted
			)
		}
		.sorted { lhs, rhs in
			if lhs.latestAtMs != rhs.latestAtMs { return lhs.latestAtMs > rhs.latestAtMs }
			return lhs.title.localizedStandardCompare(rhs.title) == .orderedAscending
		}
	}
}
