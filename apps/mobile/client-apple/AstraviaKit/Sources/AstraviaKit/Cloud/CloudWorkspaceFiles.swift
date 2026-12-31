import Foundation
import Observation

public struct CloudProjectFolder: Identifiable {
	public let id: String
	public let files: [CloudProjectFile]
}

public struct CloudProjectResourcePage {
	public let assets: [CloudResourceAsset]
	public let nextOffset: Int?
}

/// A sheet owns its file list. A switch of account, workspace or chat invalidates the entire sheet.
@Observable
public final class CloudWorkspaceFiles: Identifiable {
	public let id = UUID()
	public let workspace: CloudWorkspace
	let cloud: CloudChatModel
	private let account: UUID
	private let target: UUID
	private var request = UUID()
	public private(set) var rows: [CloudProjectFile] = []
	public private(set) var saving = false

	init(workspace: CloudWorkspace, cloud: CloudChatModel) {
		self.workspace = workspace
		self.cloud = cloud
		self.account = cloud.accountSession
		self.target = cloud.draftTarget
	}

	public var available: Bool {
		cloud.accountSession == account && cloud.draftTarget == target && cloud.supportsWorkspaceFiles &&
			cloud.workspace(workspace.id) != nil &&
			(cloud.activeWorkspaceId == workspace.id || cloud.selectedWorkspaceId == workspace.id)
	}

	public var canAttach: Bool {
		available && cloud.activeWorkspaceId == workspace.id && !cloud.workspaceBusy &&
			!cloud.preparingDraft && !cloud.loadingMessages &&
			(cloud.activeConversationId == nil || cloud.activeConversation != nil)
	}

	public func folders(matching query: String) -> [CloudProjectFolder] {
		let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
		let matches = rows.filter { term.isEmpty || $0.path.localizedCaseInsensitiveContains(term) }
		return Dictionary(grouping: matches, by: \.folder).map { path, files in
			CloudProjectFolder(id: path, files: files.sorted { $0.name < $1.name })
		}.sorted { $0.id < $1.id }
	}

	public func refresh() async throws(CloudFileIssue) {
		let pending = UUID()
		request = pending
		let list = try await cloud.projectFileRequest(self) { api, server, token in
			try await api.listProjectFiles(serverUrl: server, accessToken: token, workspaceId: self.workspace.id)
		}
		if request == pending { rows = list }
	}

	public func read(_ item: CloudProjectFile) async throws(CloudFileIssue) -> CloudProjectDocument {
		guard item.workspaceId == workspace.id else { throw .unavailable }
		return try await cloud.projectFileRequest(self) { api, server, token in
			try await api.readProjectFile(serverUrl: server, accessToken: token, file: item)
		}
	}

	public func previewOriginal(_ viewed: CloudProjectDocument) async throws(CloudFileIssue) -> ResourceLibraryItem {
		// A detail page can outlive its signed download URL.
		let current = try await read(viewed.file)
		guard current.file.revision == viewed.file.revision, let attachment = current.attachment,
		      attachment.assetId == viewed.file.assetId else { throw .conflict }
		return ResourceLibraryItem(
			id: attachment.assetId, source: .cloud, conversationId: "", conversationTitle: "",
			name: attachment.name,
			category: ResourceLibraryClassifier.classify(kind: attachment.kind, name: attachment.name, mimeType: attachment.mimeType),
			mimeType: attachment.mimeType, sizeBytes: attachment.sizeBytes,
			cloudAssetUrl: attachment.assetUrl, cloudAssetId: attachment.assetId, kind: attachment.kind
		)
	}

	@discardableResult
	public func save(_ draft: CloudProjectDraft) async throws(CloudFileIssue) -> CloudProjectFile {
		guard !saving, draft.valid else { throw .invalid }
		if let original = draft.original, original.workspaceId != workspace.id { throw .unavailable }
		saving = true
		defer { saving = false }
		if let upload = draft.upload {
			let asset = try await cloud.projectFileRequest(self) { api, server, token in
				try await api.uploadCloudAsset(
					serverUrl: server, accessToken: token, conversationId: nil, kind: upload.kind,
					name: upload.name, mimeType: upload.mimeType, data: upload.data
				)
			}
			// A path conflict after upload must not create another cloud asset on retry.
			draft.uploaded(asset.id)
		}
		let write = draft.write
		let file = try await cloud.projectFileRequest(self) { api, server, token in
			try await api.saveProjectFile(serverUrl: server, accessToken: token, workspaceId: self.workspace.id, write: write)
		}
		request = UUID()
		rows.removeAll { $0.id == file.id }
		rows.append(file)
		return file
	}

	public func delete(_ file: CloudProjectFile) async throws(CloudFileIssue) {
		guard !saving, file.workspaceId == workspace.id else { throw .unavailable }
		saving = true
		defer { saving = false }
		try await cloud.projectFileRequest(self) { api, server, token in
			try await api.deleteProjectFile(serverUrl: server, accessToken: token, file: file)
		}
		request = UUID()
		rows.removeAll { $0.id == file.id }
	}

	public func resources(query: String, offset: Int) async throws(CloudFileIssue) -> CloudProjectResourcePage {
		let page = try await cloud.projectFileRequest(self) { api, server, token in
			try await api.listCloudResources(serverUrl: server, accessToken: token, category: "all", query: query, limit: 50, offset: offset)
		}
		let next = offset + page.assets.count
		return CloudProjectResourcePage(
			assets: page.assets.filter(\.hasOriginal),
			nextOffset: next < page.total && next > offset ? next : nil
		)
	}

	public func attach(_ document: CloudProjectDocument) throws(CloudFileIssue) {
		guard canAttach, document.file.workspaceId == workspace.id else { throw .wrongChat }
		guard let snapshot = document.snapshot else { throw .empty }
		try cloud.addProjectAttachment(snapshot)
	}
}

extension CloudWorkspaceFiles {
	public var supportsSchedules: Bool { available && cloud.supportsWorkspaceSchedules }
	public var scheduleEnabled: Bool { supportsSchedules && cloud.scheduleEnabled }
	public var scheduleUnread: Int { supportsSchedules ? cloud.scheduleUnread[workspace.id] ?? 0 : 0 }

	public func canOpenScript(_ file: CloudProjectFile) -> Bool {
		available && (cloud.supportsWorkspaceRun || scheduleEnabled) && file.workspaceId == workspace.id && file.isScript
	}

	public func canRun(_ file: CloudProjectFile) -> Bool {
		cloud.supportsWorkspaceRun && canOpenScript(file)
	}

	public func runProjectScript(
		file: CloudProjectFile, stdin: String, files: [CloudProjectFile]
	) async throws(CloudFileIssue) -> CloudScriptResult {
		guard canRun(file) else { throw .unavailable }
		return try await cloud.projectFileRequest(self, action: .run) { api, server, token in
			try await api.runProjectScript(serverUrl: server, accessToken: token, file: file, stdin: stdin, files: files)
		}
	}

	public var supportsGit: Bool { available && cloud.supportsWorkspaceGit }

	public func gitStatus() async throws(CloudFileIssue) -> CloudGitStatus {
		try await cloud.projectFileRequest(self, action: .git) { api, server, token in
			try await api.gitStatus(serverUrl: server, accessToken: token, workspaceId: self.workspace.id)
		}
	}

	public func gitChange(path: String, source: CloudGitSource) async throws(CloudFileIssue) -> CloudGitPreview {
		try await cloud.projectFileRequest(self, action: .git) { api, server, token in
			try await api.gitChange(serverUrl: server, accessToken: token, workspaceId: self.workspace.id, path: path, source: source)
		}
	}

	public func commitGit(snapshot: String, message: String) async throws(CloudFileIssue) -> CloudGitCommit {
		guard !saving else { throw .unavailable }
		saving = true
		defer { saving = false }
		return try await cloud.projectFileRequest(self, action: .git) { api, server, token in
			try await api.commitGit(serverUrl: server, accessToken: token, workspaceId: self.workspace.id, snapshot: snapshot, message: message)
		}
	}

	public func gitCommit(oid: String) async throws(CloudFileIssue) -> CloudGitRevision {
		try await cloud.projectFileRequest(self, action: .git) { api, server, token in
			try await api.gitCommit(serverUrl: server, accessToken: token, workspaceId: self.workspace.id, oid: oid)
		}
	}

	public func gitBundle(head: String) async throws(CloudFileIssue) -> Data {
		try await cloud.projectFileRequest(self, action: .git) { api, server, token in
			try await api.gitBundle(serverUrl: server, accessToken: token, workspaceId: self.workspace.id, head: head)
		}
	}
}
