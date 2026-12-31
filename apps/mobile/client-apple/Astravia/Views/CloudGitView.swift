import AstraviaKit
import CoreTransferable
import SwiftUI
import UniformTypeIdentifiers

private nonisolated struct CloudGitBundle: Transferable {
	let data: Data

	static var transferRepresentation: some TransferRepresentation {
		DataRepresentation(exportedContentType: .data) { item in item.data }
			.suggestedFileName("workspace.bundle")
	}
}

private extension CloudFileIssue {
	@MainActor var gitMessage: String {
		switch self {
		case .conflict: L10n.CloudGit.stale
		case .invalid: L10n.CloudGit.invalid
		case .failed: L10n.CloudGit.failed
		default: message
		}
	}
}

struct CloudGitView: View {
	@State private var review: CloudGitReview
	@State private var confirmCommit = false
	@State private var confirmExport = false

	init(files: CloudWorkspaceFiles) {
		_review = State(initialValue: CloudGitReview(files: files))
	}

	var body: some View {
		List {
			if !review.files.supportsGit {
				Text(L10n.ProjectFiles.unavailable)
			} else {
				if review.busy { ProgressView(L10n.Files.loading) }
				if let issue = review.issue {
					Text(issue.gitMessage).foregroundStyle(Theme.red)
					Button(L10n.Integrations.refresh) { Task { await review.refresh() } }
				}
				if let commit = review.lastCommit {
					Label("\(L10n.CloudGit.committed) · \(commit.oid.prefix(8))", systemImage: "checkmark.circle")
				}
				if let status = review.status {
					workspace(status)
					history(status)
				}
			}
		}
		.disabled(review.busy)
		.navigationTitle(L10n.CloudGit.title)
		.navigationSubtitle(review.files.workspace.name)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			ToolbarItem(placement: .primaryAction) {
				Button(L10n.Integrations.refresh, systemImage: "arrow.clockwise") { Task { await review.refresh() } }
					.disabled(review.busy || !review.files.supportsGit)
			}
		}
		.refreshable { await review.refresh() }
		.task { if review.status == nil && review.issue == nil { await review.refresh() } }
		.alert(L10n.CloudGit.commit, isPresented: $confirmCommit) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.CloudGit.commit) { Task { await review.submit() } }
		} message: { Text(L10n.CloudGit.warning) }
		.alert(L10n.CloudGit.exportBundle, isPresented: $confirmExport) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.CloudGit.exportBundle) { Task { await review.exportBundle() } }
		} message: { Text(L10n.CloudGit.exportWarning) }
	}

	@ViewBuilder
	private func workspace(_ status: CloudGitStatus) -> some View {
		Section {
			switch status.blockedReason {
			case .invalidPath(let path):
				Text(verbatim: path).font(.body.monospaced()).textSelection(.enabled)
				Text(L10n.CloudGit.blockedPath).foregroundStyle(Theme.red)
			case .tooLarge: Text(L10n.CloudGit.blockedSize).foregroundStyle(Theme.red)
			case nil:
				if status.changes.isEmpty { Text(L10n.CloudGit.clean).foregroundStyle(Theme.dim) }
			}
			GitChangeRows(review: review, changes: status.changes, source: .snapshot(status.snapshot))
		} header: {
			Text("\(L10n.CloudGit.changes) · \(status.changes.count)")
		} footer: {
			Text("\(L10n.CloudGit.assets) · \(status.excludedAssets)")
		}
		if !status.changes.isEmpty {
			Section {
				TextField(L10n.CloudGit.message, text: $review.message)
					.accessibilityIdentifier("cloudGit.message")
				if !review.message.isEmpty && CloudGitCommit.normalizedMessage(review.message) == nil {
					Text(L10n.CloudGit.invalidMessage).font(.caption).foregroundStyle(Theme.red)
				}
				Button(L10n.CloudGit.commit, systemImage: "checkmark.circle") { confirmCommit = true }
					.disabled(!review.canCommit)
					.accessibilityIdentifier("cloudGit.commit")
			} footer: { Text(L10n.CloudGit.warning) }
		}
	}

	private func history(_ status: CloudGitStatus) -> some View {
		Section {
			if status.head.isEmpty {
				Text(L10n.CloudGit.noHistory).foregroundStyle(Theme.dim)
			} else if let bytes = review.bundle {
				ShareLink(item: CloudGitBundle(data: bytes), preview: SharePreview(L10n.CloudGit.shareBundle)) {
					Label(L10n.CloudGit.shareBundle, systemImage: "square.and.arrow.up")
				}
			} else {
				Button(L10n.CloudGit.exportBundle, systemImage: "square.and.arrow.up") { confirmExport = true }
					.accessibilityIdentifier("cloudGit.export")
			}
			ForEach(status.history) { commit in
				NavigationLink {
					GitRevisionView(review: review, commit: commit)
				} label: {
					VStack(alignment: .leading, spacing: 4) {
						Text(verbatim: commit.message)
						let date = Date(timeIntervalSince1970: Double(commit.createdAt) / 1000)
						Text(verbatim: "#\(commit.sequence) · \(commit.oid.prefix(8)) · \(date.formatted(date: .abbreviated, time: .shortened))")
							.font(.caption).foregroundStyle(Theme.dim)
					}
				}
			}
		} header: {
			Text(status.head.isEmpty ? L10n.CloudGit.history : "\(L10n.CloudGit.history) · \(status.head.prefix(8))")
		}
	}
}

private struct GitChangeRows: View {
	let review: CloudGitReview
	let changes: [CloudGitChange]
	let source: CloudGitSource

	var body: some View {
		ForEach(changes) { change in
			NavigationLink {
				GitPreviewView(review: review, path: change.path, source: source)
			} label: {
				VStack(alignment: .leading, spacing: 4) {
					Text(verbatim: change.path)
					Group {
						switch change.status {
						case .added: Label(L10n.CloudGit.added, systemImage: "plus.circle")
						case .modified: Label(L10n.CloudGit.modified, systemImage: "pencil")
						case .deleted: Label(L10n.CloudGit.deleted, systemImage: "minus.circle")
						}
					}.font(.caption).foregroundStyle(Theme.dim)
				}
			}
		}
	}
}

private struct GitRevisionView: View {
	let review: CloudGitReview
	let commit: CloudGitCommit
	@State private var revision: CloudGitRevision?
	@State private var issue: CloudFileIssue?
	@State private var retry = 0

	var body: some View {
		List {
			if !review.files.supportsGit {
				Text(L10n.ProjectFiles.unavailable)
			} else if let revision {
				Text(verbatim: revision.commit.message)
				Text(verbatim: revision.commit.oid).font(.caption.monospaced()).textSelection(.enabled)
				GitChangeRows(review: review, changes: revision.changes, source: .oid(commit.oid))
			} else if let issue {
				Text(issue.gitMessage).foregroundStyle(Theme.red)
				Button(L10n.Common.retry) { retry += 1 }
			} else { ProgressView(L10n.Files.loading) }
		}
		.navigationTitle(L10n.CloudGit.history)
		.navigationBarTitleDisplayMode(.inline)
		.task(id: retry) {
			guard revision == nil else { return }
			issue = nil
			do throws(CloudFileIssue) { revision = try await review.files.gitCommit(oid: commit.oid) }
			catch { issue = error }
		}
	}
}

private struct GitPreviewView: View {
	let review: CloudGitReview
	let path: String
	let source: CloudGitSource
	@State private var preview: CloudGitPreview?
	@State private var issue: CloudFileIssue?
	@State private var retry = 0
	@State private var showBefore = false
	@State private var newPath = ""
	@State private var restored: String?

	var body: some View {
		List {
			if !review.files.supportsGit {
				Text(L10n.ProjectFiles.unavailable)
			} else if let preview {
				Text(verbatim: path).font(.headline)
				if preview.before != nil && preview.after != nil {
					Picker(L10n.CloudGit.changes, selection: $showBefore) {
						Text(L10n.CloudGit.before).tag(true)
						Text(L10n.CloudGit.after).tag(false)
					}.pickerStyle(.segmented)
				}
				if let text = showBefore ? preview.before : preview.after {
					if case .oid = source { restoreSection(text) }
					Section(showBefore ? L10n.CloudGit.before : L10n.CloudGit.after) {
						if text.isEmpty { Text(L10n.CloudGit.empty).foregroundStyle(Theme.dim) }
						else {
							Text(verbatim: text).font(.body.monospaced()).textSelection(.enabled)
								.fixedSize(horizontal: false, vertical: true)
						}
					}
				}
			} else if let issue {
				Text(issue.gitMessage).foregroundStyle(Theme.red)
				if issue != .conflict { Button(L10n.Common.retry) { retry += 1 } }
			} else { ProgressView(L10n.Files.loading) }
		}
		.navigationTitle(path)
		.navigationBarTitleDisplayMode(.inline)
		.disabled(review.files.saving)
		.task(id: retry) {
			guard preview == nil else { return }
			issue = nil
			do throws(CloudFileIssue) {
				let change = try await review.files.gitChange(path: path, source: source)
				showBefore = change.after == nil
				preview = change
			} catch {
				issue = error
				if error == .conflict { review.invalidate(error) }
			}
		}
	}

	private func restoreSection(_ text: String) -> some View {
		let validPath = CloudProjectFile.validPath(newPath) && !newPath.utf8.elementsEqual(path.utf8)
		return Section {
			TextField(L10n.ProjectFiles.path, text: $newPath)
				.textInputAutocapitalization(.never)
				.autocorrectionDisabled()
				.accessibilityIdentifier("cloudGit.path")
			if !newPath.isEmpty && !validPath {
				Text(L10n.ProjectFiles.invalidPath).font(.caption).foregroundStyle(Theme.red)
			}
			if let issue { Text(issue.message).foregroundStyle(Theme.red) }
			if let restored { Text("\(L10n.CloudGit.restored) · \(restored)") }
			Button(L10n.CloudGit.copy, systemImage: "doc.on.doc") {
				let draft = CloudProjectDraft(path: newPath, text: text)
				Task { await restore(draft) }
			}
			.disabled(!validPath || review.busy)
			.accessibilityIdentifier("cloudGit.copy")
		} footer: { Text(L10n.CloudGit.copyHint) }
	}

	private func restore(_ draft: CloudProjectDraft) async {
		guard review.files.supportsGit else { return }
		issue = nil
		restored = nil
		do {
			let result = try await review.files.save(draft)
			restored = result.path
			newPath = ""
			await review.refresh()
		} catch { issue = error }
	}
}

