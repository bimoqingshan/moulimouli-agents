import SwiftUI
import AstraviaKit

struct ProjectGitView: View {
	let project: ManagedProject
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var git: GitWorkspace?
	@State private var busy = false
	@State private var issue: ProjectIssue?
	@State private var notice: String?
	@State private var prompt: ProjectPrompt?
	@State private var preview: RemoteGitDiff?
	@State private var staged = false

	var body: some View {
		VStack(alignment: .leading, spacing: 0) {
			if let issue { Text(issue.message).foregroundStyle(Theme.red).padding() }
			if let notice { Text(notice).font(.footnote).padding() }
			if let git {
				List {
					branchSection(git)
					changesSection(git)
					worktreesSection(git)
				}
				.disabled(busy || git.job?.active == true)
				.refreshable { await load() }
			} else if busy {
				ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
			} else {
				Spacer()
			}
		}
		.frame(maxWidth: .infinity, alignment: .leading)
		.navigationTitle(project.name)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			ToolbarItem(placement: .topBarTrailing) {
				Button(L10n.ProjectTools.refresh, systemImage: "arrow.clockwise") { Task { await load() } }
					.disabled(busy)
			}
		}
		.sheet(item: $prompt) { ProjectPromptSheet(prompt: $0, submit: submit) }
		.sheet(isPresented: Binding(get: { preview != nil }, set: { if !$0 { preview = nil } })) {
			if let preview {
				NavigationStack {
					VStack(alignment: .leading, spacing: 10) { GitDiffContent(diff: preview, staged: $staged) }
						.padding(.horizontal, 12)
						.navigationTitle(preview.path)
						.navigationBarTitleDisplayMode(.inline)
						.toolbar {
							ToolbarItem(placement: .cancellationAction) { Button(L10n.Common.close) { self.preview = nil } }
						}
				}
			}
		}
		.task { await load() }
		.task(id: git?.job?.active == true && issue == nil) {
			while git?.job?.active == true && issue == nil {
				do { try await Task.sleep(for: .seconds(2)) } catch { return }
				if !busy && prompt == nil { await load() }
			}
		}
	}

	private func branchSection(_ git: GitWorkspace) -> some View {
		Section(L10n.ProjectTools.branch) {
			VStack(alignment: .leading, spacing: 8) {
				Label(git.current ?? L10n.ProjectTools.detached, systemImage: "arrow.triangle.branch").font(.headline)
				Label(git.dirty ? L10n.ProjectTools.modified : L10n.ProjectTools.clean, systemImage: git.dirty ? "circle.fill" : "checkmark.circle")
					.font(.footnote).foregroundStyle(git.dirty ? Theme.orange : Theme.green)
				if git.truncated { Text(L10n.ProjectTools.limited).font(.footnote).foregroundStyle(Theme.dim) }
			}
			if git.hasHead {
				Menu {
					ForEach(git.branches, id: \.self) { branch in
						Button(branch) {
							prompt = ProjectPrompt(title: L10n.ProjectTools.switchBranch, detail: branch + "\n" + L10n.ProjectTools.switchHint) { _ in
								.change(project.id, git.version, .checkout(branch))
							}
						}
						.disabled(branch == git.current)
					}
				} label: { Label(L10n.ProjectTools.switchBranch, systemImage: "arrow.left.arrow.right") }
				.disabled(git.dirty || !git.branches.contains { $0 != git.current })
				Button(L10n.ProjectTools.newBranch, systemImage: "plus") {
					prompt = ProjectPrompt(title: L10n.ProjectTools.newBranch, detail: L10n.ProjectTools.switchHint, field: L10n.ProjectTools.branchName) {
						.change(project.id, git.version, .branch($0))
					}
				}
				.disabled(git.dirty)
				if git.dirty { Text(L10n.ProjectTools.dirty).font(.footnote).foregroundStyle(Theme.dim) }
			} else {
				Text(L10n.ProjectTools.unborn).font(.footnote)
			}
		}
	}

	private func changesSection(_ git: GitWorkspace) -> some View {
		Section(L10n.ProjectTools.changes) {
			if git.changes.isEmpty {
				Text(git.dirty ? L10n.ProjectTools.hidden : L10n.ProjectTools.clean).foregroundStyle(Theme.dim)
			}
			ForEach(git.changes) { file in
				VStack(alignment: .leading, spacing: 8) {
					Button {
						send(.change(project.id, git.version, .preview(file.path)))
					} label: {
						HStack(alignment: .firstTextBaseline) {
							Text(verbatim: file.status).font(.system(.caption, design: .monospaced)).foregroundStyle(Theme.dim)
							Text(file.path).lineLimit(2).truncationMode(.middle).multilineTextAlignment(.leading)
							Spacer()
							Image(systemName: "doc.text.magnifyingglass")
						}
					}
					.accessibilityLabel(L10n.ProjectTools.preview + " " + file.path)
					.accessibilityIdentifier("git.preview.\(file.path)")
					HStack {
						if file.canStage {
							Button(L10n.ProjectTools.stage) { send(.change(project.id, git.version, .stage(file.path))) }
								.accessibilityIdentifier("git.stage.\(file.path)")
						}
						if file.canUnstage {
							Button(L10n.ProjectTools.unstage) { send(.change(project.id, git.version, .unstage(file.path))) }
								.accessibilityIdentifier("git.unstage.\(file.path)")
						}
					}
					.buttonStyle(.bordered)
				}
				.buttonStyle(.borderless)
			}
			if git.canCommit {
				Button(L10n.ProjectTools.commit, systemImage: "checkmark.circle") {
					let files = git.changes.filter(\.canUnstage).map(\.path).joined(separator: "\n")
					prompt = ProjectPrompt(title: L10n.ProjectTools.commit, detail: L10n.ProjectTools.commitHint + "\n\n" + files, field: L10n.ProjectTools.commitMessage) {
						.change(project.id, git.version, .commit($0))
					}
				}
				.accessibilityIdentifier("git.commit")
			} else if git.changes.contains(where: \.canUnstage) {
				Text(L10n.ProjectTools.indexBlocked).font(.footnote).foregroundStyle(Theme.orange)
			}
		}
	}

	private func worktreesSection(_ git: GitWorkspace) -> some View {
		Section(L10n.ProjectTools.worktrees) {
			Button(L10n.ProjectTools.newTree, systemImage: "folder.badge.plus") {
				prompt = ProjectPrompt(title: L10n.ProjectTools.newTree, detail: L10n.ProjectTools.treeHint, field: L10n.ProjectTools.branchName) {
					.change(project.id, git.version, .worktree($0))
				}
			}
			.disabled(!git.hasHead)
			Button(L10n.ProjectTools.pr, systemImage: "arrow.down.circle") {
				prompt = ProjectPrompt(title: L10n.ProjectTools.pr, detail: L10n.ProjectTools.prHint, field: L10n.ProjectTools.prNumber) { input in
					guard let number = Int(input), number > 0 && number <= Int32.max else { return nil }
					return .change(project.id, git.version, .pullRequest(number))
				}
			}
			.disabled(!git.hasHead)
			.accessibilityIdentifier("git.pullRequest")
			if let job = git.job { ProjectJobView(job: job) }
			ForEach(git.worktrees) { tree in
				VStack(alignment: .leading, spacing: 10) {
					Label(tree.name, systemImage: tree.snapshot ? "clock.arrow.circlepath" : "folder").font(.headline)
					if tree.snapshot {
						Text(L10n.ProjectTools.snapshot).font(.footnote).foregroundStyle(Theme.dim)
						Button(L10n.ProjectTools.restore) {
							confirm(tree, git, L10n.ProjectTools.restore, L10n.ProjectTools.restoreHint, .restore(tree.id))
						}
					} else {
						Button(L10n.ProjectTools.chat, systemImage: "square.and.pencil") { send(.change(project.id, git.version, .chat(tree.id))) }
							.accessibilityIdentifier("git.chat.\(tree.id)")
						Button(L10n.ProjectTools.apply) {
							confirm(tree, git, L10n.ProjectTools.apply, L10n.ProjectTools.applyHint, .apply(tree.id))
						}
						.disabled(git.dirty)
						if tree.undoable {
							Button(L10n.ProjectTools.undo) {
								confirm(tree, git, L10n.ProjectTools.undo, L10n.ProjectTools.undoHint, .undo(tree.id))
							}
						}
					}
				}
				.buttonStyle(.borderless)
			}
		}
	}

	private func confirm(_ tree: GitWorkspace.Worktree, _ git: GitWorkspace, _ title: String, _ detail: String, _ action: GitChange) {
		prompt = ProjectPrompt(title: title, detail: tree.name + "\n" + detail) { _ in .change(project.id, git.version, action) }
	}

	private func load() async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		notice = nil
		let result = await model.projectRequest(.git(project.id))
		guard !Task.isCancelled else { return }
		switch result {
		case let .git(value): git = value; issue = nil
		case let .problem(error): git = nil; issue = error
		default: git = nil; issue = .failed
		}
	}

	private func send(_ request: ProjectRequest) {
		Task { if let error = await submit(request) { issue = error } }
	}

	private func submit(_ request: ProjectRequest) async -> ProjectIssue? {
		guard !busy else { return .busy }
		busy = true
		let result = await model.projectRequest(request)
		busy = false
		switch result {
		case .pending: await load()
		case .saved:
			await load()
			if issue == nil { notice = L10n.ProjectTools.saved }
		case let .applied(count, unresolved):
			await load()
			notice = L10n.ProjectTools.applied(count) + (unresolved == 0 ? "" : "\n" + L10n.ProjectTools.unresolved(unresolved))
		case let .session(chat): router.show(chat.id)
		case let .preview(diff):
			staged = diff.unstaged.isEmpty && !diff.staged.isEmpty
			preview = diff
		case let .problem(error): return error
		default: return .failed
		}
		return nil
	}
}
