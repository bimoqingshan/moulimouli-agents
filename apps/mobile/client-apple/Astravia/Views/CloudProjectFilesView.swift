import AstraviaKit
import SwiftUI
import UniformTypeIdentifiers

struct CloudProjectFilesView: View {
	let files: CloudWorkspaceFiles
	@Environment(CloudChatModel.self) private var cloud
	@Environment(Router.self) private var router
	@Environment(\.dismiss) private var dismiss
	@State private var loading = true
	@State private var query = ""
	@State private var problem: String?
	@State private var editor: CloudProjectDraft?
	@State private var importing = false
	@State private var library = false

	var body: some View {
		NavigationStack {
			List {
				if files.supportsSchedules {
					NavigationLink {
						CloudScheduleList(files: files)
					} label: {
						Label(L10n.CloudSchedules.title, systemImage: "calendar.badge.clock")
					}
					.badge(files.scheduleUnread)
					.accessibilityIdentifier("projectFiles.schedules")
				}
				if files.supportsGit {
					NavigationLink {
						CloudGitView(files: files)
					} label: {
						Label(L10n.CloudGit.title, systemImage: "arrow.triangle.branch")
					}
					.accessibilityIdentifier("projectFiles.git")
				}
				if let problem {
					Text(problem).foregroundStyle(Theme.red)
					Button(L10n.Common.retry) { Task { await refresh() } }
				}
				if loading { ProgressView(L10n.Files.loading) }
				let folders = files.folders(matching: query)
				if folders.isEmpty && !loading && problem == nil {
					Text(files.rows.isEmpty ? L10n.ProjectFiles.noFiles : L10n.ProjectFiles.noMatches)
						.foregroundStyle(Theme.dim)
				}
				ForEach(folders) { folder in
					Section {
						ForEach(folder.files) { file in
							NavigationLink(value: file) {
								VStack(alignment: .leading, spacing: 4) {
									Label(file.name, systemImage: file.kind == .text ? "doc.text" : "link")
										.lineLimit(2)
									Text("\(file.kind == .text ? L10n.ProjectFiles.text : L10n.ProjectFiles.asset) · \(file.sizeBytes.formatted(.byteCount(style: .file)))")
										.font(.caption).foregroundStyle(Theme.dim)
								}
							}
							.accessibilityIdentifier("projectFiles.file.\(file.id)")
						}
					} header: {
						Label(folder.id.isEmpty ? L10n.Files.root : folder.id, systemImage: "folder").textCase(nil)
					}
				}
			}
			.navigationTitle(L10n.ProjectFiles.title)
			.navigationSubtitle(cloud.workspace(files.workspace.id)?.name ?? files.workspace.name)
			.navigationBarTitleDisplayMode(.inline)
			.searchable(text: $query, prompt: L10n.ProjectFiles.search)
			.refreshable { await refresh() }
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { dismiss() }
				}
				ToolbarItem(placement: .primaryAction) {
					Button(L10n.Integrations.refresh, systemImage: "arrow.clockwise") { Task { await refresh() } }
						.disabled(loading)
				}
				ToolbarItem(placement: .primaryAction) {
					Menu {
						Button(L10n.ProjectFiles.create, systemImage: "doc.badge.plus") { editor = CloudProjectDraft() }
						Button(L10n.ProjectFiles.importFile, systemImage: "square.and.arrow.down") { importing = true }
						Button(L10n.ProjectFiles.chooseAsset, systemImage: "link") { library = true }
					} label: { Image(systemName: "plus") }
					.accessibilityLabel(L10n.ProjectFiles.add)
					.accessibilityIdentifier("projectFiles.add")
					.disabled(loading)
				}
			}
			.navigationDestination(for: CloudProjectFile.self) { file in
				ProjectFileDetails(files: files, item: file) {
					cloud.setMode(.cloud)
					dismiss()
					router.closeDrawer()
				}
			}
			.navigationDestination(isPresented: $library) {
				ProjectResourcePicker(files: files) { query = "" }
			}
			.sheet(item: $editor) { draft in
				ProjectFileEditor(files: files, draft: draft) { _ in query = ""; problem = nil }
			}
			.fileImporter(isPresented: $importing, allowedContentTypes: [.item]) { result in
				switch result {
				case .success(let url): Task { await importFile(url) }
				case .failure: problem = L10n.ProjectFiles.importFailed
				}
			}
			.task { await refresh() }
		}
		.onChange(of: files.available) { _, available in if !available { dismiss() } }
	}

	private func refresh() async {
		loading = true
		problem = nil
		defer { loading = false }
		do { try await files.refresh() }
		catch { problem = error.message }
	}

	private func importFile(_ url: URL) async {
		loading = true
		defer { loading = false }
		do {
			let limit = CloudDraftAttachment.maxBytes
			let data = try await Task.detached(priority: .userInitiated) {
				try AttachmentFile.read(url, maxBytes: limit, allowEmpty: true)
			}.value
			guard files.available else { return }
			let mime = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
			editor = try CloudProjectDraft(importing: data, name: url.lastPathComponent, mimeType: mime)
			problem = nil
		} catch { problem = L10n.ProjectFiles.importFailed }
	}
}

struct ProjectFileEditor: View {
	let files: CloudWorkspaceFiles
	@Bindable var draft: CloudProjectDraft
	let saved: (CloudProjectFile) -> Void
	@Environment(\.dismiss) private var dismiss
	@State private var issue: CloudFileIssue?

	private var title: String {
		if draft.original != nil { return draft.isText ? L10n.Files.edit : L10n.ProjectFiles.editPath }
		return draft.isText ? L10n.ProjectFiles.create : L10n.ProjectFiles.chooseAsset
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					TextField(L10n.ProjectFiles.path, text: $draft.path, axis: .vertical)
						.accessibilityIdentifier("projectFiles.path")
					if !draft.path.isEmpty && !CloudProjectFile.validPath(draft.path) {
						Text(L10n.ProjectFiles.invalidPath).foregroundStyle(Theme.red).font(.caption)
					}
				} footer: { Text(L10n.ProjectFiles.pathHint) }
				if draft.isText {
					Section {
						TextEditor(text: $draft.text)
							.font(.body.monospaced())
							.frame(minHeight: 220)
							.accessibilityLabel(L10n.ProjectFiles.text)
							.accessibilityIdentifier("projectFiles.content")
						Text(verbatim: "\(draft.text.utf8.count) / \(CloudProjectFile.maxTextBytes)")
							.font(.caption)
							.foregroundStyle(draft.text.utf8.count > CloudProjectFile.maxTextBytes ? Theme.red : Theme.dim)
					} header: { Text(L10n.ProjectFiles.text) }
					footer: { Text(L10n.ProjectFiles.textHint) }
				} else {
					Section {
						if let upload = draft.upload { Text(verbatim: upload.name) }
						Text(draft.upload == nil ? L10n.ProjectFiles.linkHint : L10n.ProjectFiles.uploadHint)
							.font(.footnote).foregroundStyle(Theme.dim)
					}
				}
				if let issue {
					Text(issue.message).foregroundStyle(Theme.red)
					if issue == .conflict || issue == .missing {
						Button(L10n.ProjectFiles.copy) { draft.makeCopy(); self.issue = nil }
					}
					if draft.isText { ShareLink(item: draft.text) }
				}
			}
			.textInputAutocapitalization(.never)
			.autocorrectionDisabled()
			.disabled(files.saving)
			.navigationTitle(title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel, role: .cancel) { dismiss() }.disabled(files.saving)
				}
				ToolbarItem(placement: .confirmationAction) {
					if files.saving { ProgressView() }
					else {
						Button(L10n.Common.save) { Task { await submit() } }
							.disabled(!files.available || !draft.valid)
							.accessibilityIdentifier("projectFiles.save")
					}
				}
			}
			.interactiveDismissDisabled(files.saving)
		}
	}

	private func submit() async {
		guard !files.saving else { return }
		do {
			let file = try await files.save(draft)
			dismiss()
			saved(file)
		} catch { issue = error }
	}
}

private struct ProjectFileDetails: View {
	let files: CloudWorkspaceFiles
	let item: CloudProjectFile
	let attached: () -> Void
	@Environment(\.dismiss) private var dismiss
	@State private var document: CloudProjectDocument?
	@State private var editor: CloudProjectDraft?
	@State private var preview: ResourceLibraryItem?
	@State private var script: CloudScriptRunner?
	@State private var problem: String?
	@State private var confirming = false
	@State private var loading = true

	var body: some View {
		List {
			if let problem {
				Text(problem).foregroundStyle(Theme.red)
				Button(L10n.Files.reload) { Task { await load() } }
			}
			if loading || files.saving { ProgressView() }
			else if let document {
				Section {
					Text(verbatim: document.file.path).font(.subheadline.monospaced()).textSelection(.enabled)
					if let content = document.content {
						ScrollView {
							Text(verbatim: content).font(.body.monospaced()).textSelection(.enabled)
								.frame(maxWidth: .infinity, alignment: .leading)
						}
						.frame(minHeight: 100, maxHeight: 340)
						if files.canOpenScript(document.file) {
							let manual = files.canRun(document.file)
							Button(manual ? L10n.CloudScript.run : L10n.CloudSchedules.schedule, systemImage: manual ? "play.fill" : "calendar") {
								script = CloudScriptRunner(files: files, file: document.file)
							}
							.accessibilityIdentifier("projectFiles.run")
						}
						ShareLink(item: content) { Label(L10n.MouliUI.resourcesShare, systemImage: "square.and.arrow.up") }
					} else if let attachment = document.attachment {
						Text(verbatim: attachment.name)
						if let summary = attachment.documentSummary { Text(summary).font(.footnote).foregroundStyle(Theme.dim) }
						if !attachment.textContent.isEmpty {
							Text(verbatim: attachment.textContent).font(.footnote).textSelection(.enabled)
						}
						Button(L10n.ProjectFiles.open, systemImage: "arrow.up.forward.square") {
							Task { await openOriginal(document) }
						}
						.accessibilityIdentifier("projectFiles.open")
					}
				}
				Section {
					Button(L10n.ProjectFiles.attach, systemImage: "paperclip") { attach(document) }
						.disabled(!files.canAttach)
						.accessibilityIdentifier("projectFiles.attach")
				} footer: { Text(files.canAttach ? L10n.ProjectFiles.attachHint : L10n.ProjectFiles.wrongChat) }
				Section {
					Button(document.file.kind == .text ? L10n.Files.edit : L10n.ProjectFiles.editPath, systemImage: "pencil") {
						editor = CloudProjectDraft(editing: document)
					}
					.accessibilityIdentifier("projectFiles.edit")
					Button(L10n.ProjectFiles.remove, systemImage: "trash", role: .destructive) { confirming = true }
						.accessibilityIdentifier("projectFiles.delete")
				}
			}
		}
		.navigationTitle(document?.file.name ?? item.name)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			Button(L10n.Integrations.refresh, systemImage: "arrow.clockwise") { Task { await load() } }
				.disabled(loading || files.saving)
		}
		.task { await load() }
		.sheet(item: $editor) { draft in
			ProjectFileEditor(files: files, draft: draft) { _ in Task { await load() } }
		}
		.sheet(item: $preview) { CloudResourcePreviewSheet(item: $0, signedFile: true) }
		.sheet(item: $script) { CloudScriptView(runner: $0) }
		.alert(L10n.ProjectFiles.remove, isPresented: $confirming, presenting: document) { doc in
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.ProjectFiles.remove, role: .destructive) { Task { await remove(doc.file) } }
		} message: { doc in
			Text("\(doc.file.path)\n\(doc.file.kind == .text ? L10n.ProjectFiles.removeText : L10n.ProjectFiles.removeAsset)")
		}
	}

	private func load() async {
		loading = true
		problem = nil
		document = nil
		defer { loading = false }
		do { document = try await files.read(item) }
		catch { problem = error.message }
	}

	private func openOriginal(_ viewed: CloudProjectDocument) async {
		guard !loading, preview == nil else { return }
		loading = true
		problem = nil
		defer { loading = false }
		do { preview = try await files.previewOriginal(viewed) }
		catch { problem = error == .conflict ? L10n.ProjectFiles.changed : error.message }
	}

	private func remove(_ file: CloudProjectFile) async {
		do { try await files.delete(file); dismiss() }
		catch { problem = error == .conflict ? L10n.ProjectFiles.changed : error.message }
	}

	private func attach(_ doc: CloudProjectDocument) {
		do { try files.attach(doc); attached() }
		catch { problem = error.message }
	}
}

private struct ProjectResourcePicker: View {
	let files: CloudWorkspaceFiles
	let added: () -> Void
	@Environment(\.dismiss) private var dismiss
	@State private var query = ""
	@State private var loading = true
	@State private var next: Int?
	@State private var assets: [CloudResourceAsset] = []
	@State private var editor: CloudProjectDraft?
	@State private var issue: CloudFileIssue?

	var body: some View {
		List {
			if let issue {
				Text(issue.message).foregroundStyle(Theme.red)
				Button(L10n.Common.retry) { Task { await load(offset: next ?? 0) } }
			}
			if assets.isEmpty && !loading && issue == nil { Text(L10n.ProjectFiles.noAssets).foregroundStyle(Theme.dim) }
			ForEach(assets) { asset in
				Button { editor = CloudProjectDraft(resource: asset) } label: {
					VStack(alignment: .leading, spacing: 4) {
						Label(asset.name, systemImage: "link")
						Text(asset.sizeBytes.formatted(.byteCount(style: .file))).font(.caption).foregroundStyle(Theme.dim)
					}
				}
			}
			if loading { ProgressView() }
			else if let next, issue == nil {
				Button(L10n.ProjectFiles.moreAssets) { Task { await load(offset: next) } }
			}
		}
		.navigationTitle(L10n.ProjectFiles.chooseAsset)
		.navigationBarTitleDisplayMode(.inline)
		.searchable(text: $query, prompt: L10n.ProjectFiles.assetSearch)
		.task(id: query) { await load(offset: 0) }
		.sheet(item: $editor) { draft in
			ProjectFileEditor(files: files, draft: draft) { _ in added(); dismiss() }
		}
	}

	private func load(offset: Int) async {
		let term = query
		loading = true
		issue = nil
		if offset == 0 { next = nil; assets = [] }
		defer { if term == query && !Task.isCancelled { loading = false } }
		do {
			let page = try await files.resources(query: term, offset: offset)
			guard term == query else { return }
			var ids = Set(assets.map(\.id))
			assets += page.assets.filter { ids.insert($0.id).inserted }
			next = page.nextOffset
		} catch { if term == query && !Task.isCancelled { issue = error } }
	}
}
