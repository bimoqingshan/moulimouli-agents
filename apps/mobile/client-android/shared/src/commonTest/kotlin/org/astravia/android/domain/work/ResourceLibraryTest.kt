package org.astravia.android.domain.work

import kotlin.test.Test
import kotlin.test.assertEquals
import org.astravia.android.domain.cloud.CloudResourceAsset
import org.astravia.android.domain.remote.RemoteResourceItem

class ResourceLibraryTest {
    @Test
    fun classifiesFilesByKindMimeAndExtension() {
        assertEquals(ResourceCategory.Image, ResourceLibraryClassifier.classify(kind = "image", name = "photo", mimeType = ""))
        assertEquals(ResourceCategory.Video, ResourceLibraryClassifier.classify(name = "clip.mov", mimeType = "application/octet-stream"))
        assertEquals(ResourceCategory.Document, ResourceLibraryClassifier.classify(kind = "slides", name = "deck.html", mimeType = "text/html"))
        assertEquals(ResourceCategory.Document, ResourceLibraryClassifier.classify(name = "notes.md", mimeType = "text/plain"))
        assertEquals(ResourceCategory.Code, ResourceLibraryClassifier.classify(name = "Main.kt", mimeType = "text/plain"))
        assertEquals(ResourceCategory.Other, ResourceLibraryClassifier.classify(name = "bundle.zip", mimeType = "application/zip"))
    }

    @Test
    fun linkedCloudOriginalKeepsItsIdentityAndPreviewButCannotBeDeleted() {
        val original = CloudResourceAsset("casset_report", name = "report.pdf", assetUrl = "https://example.test/download", deletable = false)
        val legacy = original.copy(id = "legacy", deletable = true)
        val inline = original.copy(id = "message", assetUrl = "", textContent = "inline")
        val catalog = ResourceLibraryCatalog.merge(listOf(original, legacy, inline), emptyList()).associateBy { it.id }
        val linked = catalog.getValue("cloud:casset_report")
        assertEquals(original.id, linked.cloudAssetId)
        assertEquals(original.assetUrl, linked.cloudAssetUrl)
        assertEquals(ResourceOrigin.Generated, linked.origin)
        assertEquals(false, linked.deletable)
        assertEquals(legacy.id, catalog.getValue("cloud:legacy").cloudAssetId)
        val message = catalog.getValue("cloud:message")
        assertEquals("", message.cloudAssetId)
        assertEquals(ResourceOrigin.Upload, message.origin)
    }

    @Test
    fun mergesFiltersCountsAndGroupsCloudAndDesktopItems() {
        val cloudAssets =
            listOf(
                CloudResourceAsset(
                    id = "c1",
                    conversationId = "conv-1",
                    conversationTitle = "Brand Deck",
                    kind = "image",
                    category = "image",
                    name = "logo.png",
                    mimeType = "image/png",
                    sizeBytes = 2048L,
                    assetUrl = "https://api.example.com/c1",
                    createdAt = 3000L,
                    deletable = true,
                ),
                CloudResourceAsset(
                    id = "c2",
                    conversationId = "conv-1",
                    conversationTitle = "Brand Deck",
                    kind = "file",
                    category = "code",
                    name = "tokens.json",
                    mimeType = "application/json",
                    sizeBytes = 512L,
                    textContent = "{}",
                    createdAt = 1000L,
                    deletable = false,
                ),
            )
        val desktopItems =
            listOf(
                RemoteResourceItem(
                    id = "d1",
                    sessionId = "sess-1",
                    sessionTitle = "Fix Login",
                    projectName = "web-app",
                    path = "docs/report.pdf",
                    displayPath = "docs/report.pdf",
                    name = "report.pdf",
                    mimeType = "application/pdf",
                    category = "document",
                    origin = "reply_link",
                    size = 4096L,
                    modifiedAt = 2000L,
                ),
            )

        val merged = ResourceLibraryCatalog.merge(cloud = cloudAssets, desktop = desktopItems)
        assertEquals(listOf("logo.png", "report.pdf", "tokens.json"), merged.map { it.name })

        val counts = ResourceLibraryCatalog.counts(merged, source = ResourceSourceFilter.All, query = "")
        assertEquals(3, counts[ResourceCategory.All])
        assertEquals(1, counts[ResourceCategory.Image])
        assertEquals(1, counts[ResourceCategory.Document])
        assertEquals(1, counts[ResourceCategory.Code])

        val computerOnly = ResourceLibraryCatalog.filter(merged, source = ResourceSourceFilter.Computer, category = ResourceCategory.All, query = "login")
        assertEquals(listOf("report.pdf"), computerOnly.map { it.name })

        val groups = ResourceLibraryCatalog.groupByConversation(merged)
        assertEquals(2, groups.size)
        assertEquals("Brand Deck", groups[0].title)
        assertEquals(2, groups[0].items.size)
        assertEquals("Fix Login", groups[1].title)
        assertEquals(1, groups[1].items.size)
    }
}
