import Foundation
import Testing
@testable import AstraviaKit

@Suite("Resource library")
struct ResourceLibraryTests {
	@Test func workspaceLinksRetainProtectedOriginalsWithoutEnablingDeletionOrLinkingInlineHistory() throws {
		let url = "https://cloud.example.test/content"
		let protected = CloudResourceAsset(id: "casset_1", name: "linked.pdf", assetUrl: url, deletable: false)
		let legacy = CloudResourceAsset(id: "older-id", name: "archive.zip", deletable: true)
		let inline = CloudResourceAsset(id: "inline", name: "excerpt.txt", textContent: "excerpt")
		let rows = ResourceLibraryCatalog.merge(cloud: [protected, legacy, inline], desktop: [])
		let linked = try #require(rows.first { $0.name == protected.name })
		#expect(linked.cloudAssetId == protected.id && linked.cloudAssetUrl == url)
		#expect(linked.origin == .generated && !linked.deletable)
		let old = try #require(rows.first { $0.name == legacy.name })
		#expect(old.cloudAssetId == legacy.id && old.deletable)
		let excerpt = try #require(rows.first { $0.name == inline.name })
		#expect(excerpt.cloudAssetId.isEmpty && excerpt.origin == .upload && !excerpt.deletable)
		#expect(CloudProjectDraft(resource: inline) == nil)
		#expect(CloudProjectDraft(resource: legacy)?.valid == true)
	}

	@Test func classifiesFilesByKindMimeAndExtension() {
		#expect(ResourceLibraryClassifier.classify(kind: "image", name: "photo", mimeType: "") == .image)
		#expect(ResourceLibraryClassifier.classify(name: "clip.mov", mimeType: "application/octet-stream") == .video)
		#expect(ResourceLibraryClassifier.classify(kind: "slides", name: "deck.html", mimeType: "text/html") == .document)
		#expect(ResourceLibraryClassifier.classify(name: "notes.md", mimeType: "text/plain") == .document)
		#expect(ResourceLibraryClassifier.classify(name: "Service.swift", mimeType: "text/plain") == .code)
		#expect(ResourceLibraryClassifier.classify(name: "bundle.zip", mimeType: "application/zip") == .other)
	}

	@Test func mergesFiltersCountsAndGroupsCloudAndDesktopItems() {
		let cloudAssets = [
			CloudResourceAsset(
				id: "c1",
				conversationId: "conv-1",
				conversationTitle: "Brand Deck",
				kind: "image",
				category: "image",
				name: "logo.png",
				mimeType: "image/png",
				sizeBytes: 2048,
				assetUrl: "https://api.example.com/c1",
				createdAt: 3000,
				deletable: true
			),
			CloudResourceAsset(
				id: "c2",
				conversationId: "conv-1",
				conversationTitle: "Brand Deck",
				kind: "file",
				category: "code",
				name: "tokens.json",
				mimeType: "application/json",
				sizeBytes: 512,
				textContent: "{}",
				createdAt: 1000,
				deletable: false
			),
		]
		let desktopItems = [
			RemoteResourceItem(
				id: "d1",
				sessionId: "sess-1",
				sessionTitle: "Fix Login",
				projectName: "web-app",
				path: "docs/report.pdf",
				displayPath: "docs/report.pdf",
				name: "report.pdf",
				mimeType: "application/pdf",
				category: "document",
				origin: "reply_link",
				size: 4096,
				modifiedAt: 2000
			),
		]

		let merged = ResourceLibraryCatalog.merge(cloud: cloudAssets, desktop: desktopItems)
		#expect(merged.map(\.name) == ["logo.png", "report.pdf", "tokens.json"])

		let allCounts = ResourceLibraryCatalog.counts(for: merged, source: .all, query: "")
		#expect(allCounts[.all] == 3)
		#expect(allCounts[.image] == 1)
		#expect(allCounts[.document] == 1)
		#expect(allCounts[.code] == 1)

		let computerOnly = ResourceLibraryCatalog.filter(merged, source: .computer, category: .all, query: "login")
		#expect(computerOnly.map(\.name) == ["report.pdf"])

		let groups = ResourceLibraryCatalog.groupByConversation(merged)
		#expect(groups.count == 2)
		#expect(groups[0].title == "Brand Deck")
		#expect(groups[0].items.count == 2)
		#expect(groups[1].title == "Fix Login")
		#expect(groups[1].items.count == 1)
	}

	@Test func decodesRemoteResourceItemsPayload() throws {
		let json = try JSONValue.parse("""
		{
		  "items": [
		    {
		      "id": "r1",
		      "sessionId": "s1",
		      "sessionTitle": "Weekly Report",
		      "projectCwd": "/work/app",
		      "projectName": "app",
		      "path": "docs/summary.pdf",
		      "displayPath": "docs/summary.pdf",
		      "name": "summary.pdf",
		      "mimeType": "application/pdf",
		      "category": "document",
		      "origin": "tool_media",
		      "size": 12345,
		      "modifiedAt": 1700000000000
		    },
		    { "id": "", "sessionId": "s1", "path": "ignored", "name": "ignored" }
		  ]
		}
		""")
		let items = RemoteAPI.readResourceItems(json)
		#expect(items.count == 1)
		#expect(items[0].name == "summary.pdf")
		#expect(items[0].category == "document")
		#expect(items[0].origin == "tool_media")
	}
}
