package org.astravia.android.domain.work

import org.astravia.android.domain.cloud.CloudResourceAsset
import org.astravia.android.domain.remote.RemoteResourceItem

enum class ResourceCategory {
    All,
    Image,
    Video,
    Document,
    Code,
    Other,
    ;

    companion object {
        fun fromWire(value: String): ResourceCategory? =
            when (value.trim().lowercase()) {
                "image" -> Image
                "video" -> Video
                "document" -> Document
                "code" -> Code
                "other" -> Other
                else -> null
            }
    }
}

enum class ResourceSource {
    Cloud,
    Computer,
}

enum class ResourceSourceFilter {
    All,
    Cloud,
    Computer,
}

enum class ResourceGroupMode {
    Timeline,
    Conversation,
}

enum class ResourceOrigin {
    Upload,
    Generated,
    ToolMedia,
    ToolFile,
    ReplyLink,
    ;

    companion object {
        fun fromWire(value: String): ResourceOrigin =
            when (value.trim().lowercase()) {
                "upload" -> Upload
                "generated" -> Generated
                "tool_media" -> ToolMedia
                "reply_link" -> ReplyLink
                else -> ToolFile
            }
    }
}

data class ResourceLibraryItem(
    val id: String,
    val source: ResourceSource,
    val conversationId: String,
    val conversationTitle: String,
    val projectName: String = "",
    val name: String,
    val title: String = "",
    val category: ResourceCategory,
    val origin: ResourceOrigin = ResourceOrigin.ToolFile,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val createdAtMs: Long = 0L,
    val desktopPath: String = "",
    val displayPath: String = "",
    val cloudAssetUrl: String = "",
    val cloudPreviewUrl: String = "",
    val cloudDataUrl: String = "",
    val cloudTextContent: String = "",
    val cloudAssetId: String = "",
    val kind: String = "file",
    val deletable: Boolean = false,
    val pageCount: Int = 0,
    val durationSeconds: Int = 0,
) {
    val displayName: String
        get() = title.trim().ifBlank { name }
}

data class ResourceConversationGroup(
    val source: ResourceSource,
    val conversationId: String,
    val title: String,
    val subtitle: String = "",
    val latestAtMs: Long = 0L,
    val items: List<ResourceLibraryItem>,
) {
    val key: String
        get() = "${source.name}:$conversationId"
}

object ResourceLibraryClassifier {
    private val imageExtensions =
        setOf("png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "svg", "bmp", "ico", "tif", "tiff")
    private val videoExtensions = setOf("mp4", "m4v", "mov", "webm")
    private val documentExtensions =
        setOf(
            "pdf", "ppt", "pptx", "key", "doc", "docx", "pages",
            "xls", "xlsx", "numbers", "csv", "tsv", "md", "markdown", "mdx",
            "html", "htm", "xhtml", "rtf",
        )
    private val codeExtensions =
        setOf(
            "txt", "log", "json", "xml", "yaml", "yml", "toml",
            "ts", "tsx", "js", "jsx", "py", "go", "swift", "kt",
            "java", "rs", "c", "cpp", "h", "cs", "rb", "php",
            "sh", "bash", "zsh", "sql", "css", "scss", "vue", "svelte", "ini", "conf",
        )
    private val documentKinds = setOf("html", "slides", "chart", "pptx", "docx", "xlsx", "pdf")
    private val documentMimes =
        setOf(
            "application/pdf",
            "text/html",
            "application/xhtml+xml",
            "text/markdown",
            "text/csv",
            "text/tab-separated-values",
            "application/rtf",
            "application/msword",
            "application/vnd.ms-excel",
            "application/vnd.ms-powerpoint",
        )

    fun classify(kind: String = "", name: String, mimeType: String = ""): ResourceCategory {
        val normKind = kind.trim().lowercase()
        val normMime = mimeType.substringBefore(';').trim().lowercase()
        val ext = FileNames.extensionOf(name.substringBefore('?'))

        if (normKind == "image" || normMime.startsWith("image/") || ext in imageExtensions) {
            return ResourceCategory.Image
        }
        if (normKind == "video" || normMime.startsWith("video/") || ext in videoExtensions) {
            return ResourceCategory.Video
        }
        if (normKind in documentKinds || ext in documentExtensions) {
            return ResourceCategory.Document
        }
        if (
            normMime in documentMimes ||
            normMime.contains("wordprocessingml") ||
            normMime.contains("presentationml") ||
            normMime.contains("spreadsheetml")
        ) {
            return ResourceCategory.Document
        }
        if (
            ext in codeExtensions ||
            normMime.startsWith("text/") ||
            normMime == "application/json" ||
            normMime == "application/xml" ||
            normMime == "application/javascript"
        ) {
            return ResourceCategory.Code
        }
        return ResourceCategory.Other
    }
}

object ResourceLibraryCatalog {
    fun merge(
        cloud: List<CloudResourceAsset>,
        desktop: List<RemoteResourceItem>,
    ): List<ResourceLibraryItem> {
        val out = ArrayList<ResourceLibraryItem>(cloud.size + desktop.size)
        for (asset in cloud) {
            val category =
                ResourceCategory.fromWire(asset.category)
                    ?: ResourceLibraryClassifier.classify(kind = asset.kind, name = asset.name, mimeType = asset.mimeType)
            out +=
                ResourceLibraryItem(
                    id = "cloud:${asset.id}",
                    source = ResourceSource.Cloud,
                    conversationId = asset.conversationId,
                    conversationTitle = asset.conversationTitle,
                    name = asset.name,
                    title = asset.title,
                    category = category,
                    origin = if (asset.hasOriginal) ResourceOrigin.Generated else ResourceOrigin.Upload,
                    mimeType = asset.mimeType,
                    sizeBytes = asset.sizeBytes,
                    createdAtMs = asset.createdAt,
                    cloudAssetUrl = asset.assetUrl,
                    cloudPreviewUrl = asset.previewUrl,
                    cloudDataUrl = asset.dataUrl,
                    cloudTextContent = asset.textContent,
                    cloudAssetId = if (asset.hasOriginal) asset.id else "",
                    kind = asset.kind,
                    deletable = asset.deletable,
                    pageCount = asset.pageCount,
                    durationSeconds = asset.durationSeconds,
                )
        }
        for (item in desktop) {
            val category =
                ResourceCategory.fromWire(item.category)
                    ?: ResourceLibraryClassifier.classify(name = item.name, mimeType = item.mimeType)
            out +=
                ResourceLibraryItem(
                    id = "desktop:${item.id}",
                    source = ResourceSource.Computer,
                    conversationId = item.sessionId,
                    conversationTitle = item.sessionTitle,
                    projectName = item.projectName,
                    name = item.name,
                    category = category,
                    origin = ResourceOrigin.fromWire(item.origin),
                    mimeType = item.mimeType,
                    sizeBytes = item.size.coerceAtLeast(0L),
                    createdAtMs = item.modifiedAt.coerceAtLeast(0L),
                    desktopPath = item.path,
                    displayPath = item.displayPath,
                )
        }
        return out.sortedWith(
            compareByDescending<ResourceLibraryItem> { it.createdAtMs }
                .thenBy { it.name.lowercase() },
        )
    }

    fun filter(
        items: List<ResourceLibraryItem>,
        source: ResourceSourceFilter,
        category: ResourceCategory,
        query: String,
    ): List<ResourceLibraryItem> {
        val needle = query.trim().lowercase()
        return items.filter { item ->
            if (source == ResourceSourceFilter.Cloud && item.source != ResourceSource.Cloud) return@filter false
            if (source == ResourceSourceFilter.Computer && item.source != ResourceSource.Computer) return@filter false
            if (category != ResourceCategory.All && item.category != category) return@filter false
            if (needle.isEmpty()) return@filter true
            item.name.lowercase().contains(needle) ||
                item.title.lowercase().contains(needle) ||
                item.conversationTitle.lowercase().contains(needle) ||
                item.projectName.lowercase().contains(needle) ||
                item.displayPath.lowercase().contains(needle)
        }
    }

    fun counts(
        items: List<ResourceLibraryItem>,
        source: ResourceSourceFilter,
        query: String,
    ): Map<ResourceCategory, Int> {
        val map = mutableMapOf<ResourceCategory, Int>()
        for (cat in ResourceCategory.entries) map[cat] = 0
        val matching = filter(items, source = source, category = ResourceCategory.All, query = query)
        map[ResourceCategory.All] = matching.size
        for (item in matching) {
            map[item.category] = (map[item.category] ?: 0) + 1
        }
        return map
    }

    fun groupByConversation(items: List<ResourceLibraryItem>): List<ResourceConversationGroup> {
        val grouped = LinkedHashMap<String, MutableList<ResourceLibraryItem>>()
        for (item in items) {
            val key = "${item.source.name}:${item.conversationId}"
            grouped.getOrPut(key) { mutableListOf() } += item
        }
        return grouped.values.map { groupItems ->
            val sorted =
                groupItems.sortedWith(
                    compareByDescending<ResourceLibraryItem> { it.createdAtMs }
                        .thenBy { it.name.lowercase() },
                )
            val first = sorted.first()
            ResourceConversationGroup(
                source = first.source,
                conversationId = first.conversationId,
                title = first.conversationTitle,
                subtitle = first.projectName,
                latestAtMs = first.createdAtMs,
                items = sorted,
            )
        }.sortedWith(
            compareByDescending<ResourceConversationGroup> { it.latestAtMs }
                .thenBy { it.title.lowercase() },
        )
    }
}
