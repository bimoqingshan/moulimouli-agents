import SwiftUI
import AstraviaKit

extension ProjectIssue {
	var message: String {
		switch self {
		case .busy: L10n.ProjectTools.busy
		case .conflict: L10n.ProjectTools.conflict
		case .dirty: L10n.ProjectTools.dirty
		case .exists: L10n.ProjectTools.exists
		case .missing: L10n.ProjectTools.missing
		case .invalid: L10n.ProjectTools.invalid
		case .notRepo: L10n.ProjectTools.notRepo
		case .unavailable: L10n.ProjectTools.unavailable
		case .failed: L10n.ProjectTools.failed
		}
	}
}

struct ProjectJobView: View {
	let job: ProjectJob

	private var title: String {
		switch job.kind {
		case .clone: L10n.ProjectTools.clone
		case .choose: L10n.ProjectTools.choose
		case .importZip: L10n.ProjectTools.importZip
		case .exportZip: L10n.ProjectTools.exportZip
		case .pullRequest: L10n.ProjectTools.pr
		}
	}

	private var status: String {
		switch job.status {
		case .confirming: L10n.ProjectTools.confirming
		case .running: job.kind == .clone ? L10n.ProjectTools.running : L10n.ProjectTools.working
		case .done: job.kind == .clone ? L10n.ProjectTools.done : L10n.ProjectTools.finished
		case .failed: job.kind == .clone ? L10n.ProjectTools.cloneFailed : L10n.ProjectTools.failed
		case .declined: job.kind == .clone ? L10n.ProjectTools.declined : L10n.ProjectTools.stopped
		case .cancelled: job.kind == .clone ? L10n.ProjectTools.cancelled : L10n.ProjectTools.stopped
		}
	}

	var body: some View {
		VStack(alignment: .leading, spacing: 6) {
			Text([title, job.name].compactMap { $0 }.joined(separator: " · ")).font(.headline)
			Text(status).font(.footnote).foregroundStyle(job.status == .failed ? Theme.red : Theme.dim)
			if job.active { ProgressView().progressViewStyle(.linear) }
			if let missing = job.missingSources, missing > 0 {
				Text(L10n.ProjectTools.missingSources(missing)).font(.footnote).foregroundStyle(Theme.orange)
			}
		}
	}
}

struct ProjectPrompt: Identifiable {
	let id = UUID()
	let title: String
	let detail: String
	var field: String? = nil
	var initial: String = ""
	var destructive = false
	let request: (String) -> ProjectRequest?
}

struct ProjectPromptSheet: View {
	let prompt: ProjectPrompt
	let submit: (ProjectRequest) async -> ProjectIssue?
	@Environment(\.dismiss) private var dismiss
	@State private var draft = ""
	@State private var busy = false
	@State private var failure: ProjectIssue?

	var body: some View {
		NavigationStack {
			Form {
				Section {
					if let field = prompt.field {
						TextField(field, text: $draft, axis: .vertical)
							.lineLimit(1...6)
							.autocorrectionDisabled()
							.textInputAutocapitalization(.never)
							.accessibilityIdentifier("projects.input")
					}
					Text(prompt.detail).font(.footnote).foregroundStyle(Theme.dim)
					if let failure { Text(failure.message).foregroundStyle(Theme.red) }
				}
				Section {
					Button(role: prompt.destructive ? .destructive : nil) {
						guard let request = prompt.request(draft.trimmingCharacters(in: .whitespacesAndNewlines)) else {
							failure = .invalid
							return
						}
						busy = true
						Task {
							failure = await submit(request)
							busy = false
							if failure == nil { dismiss() }
						}
					} label: {
						HStack {
							if busy { ProgressView() }
							Text(prompt.title)
						}
					}
					.disabled(failure == .conflict || (prompt.field != nil && draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
					.accessibilityIdentifier("projects.confirm")
				}
			}
			.disabled(busy)
			.navigationTitle(prompt.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(busy)
				}
			}
		}
		.interactiveDismissDisabled(busy)
		.onAppear { draft = prompt.initial }
		.onChange(of: draft) { _, _ in if failure == .invalid { failure = nil } }
	}
}

struct ProjectManagementView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		Group {
			if model.online && model.link.desktop?.projectManagement == true {
				ProjectCatalogView().id(model.desktop?.desktopIdentityKey)
			} else {
				ContentUnavailableView {
					Label(L10n.ProjectTools.title, systemImage: "folder.badge.gearshape")
				} description: {
					Text(model.online ? L10n.ProjectTools.access : L10n.ProjectTools.offline)
				}
			}
		}
		.navigationTitle(L10n.ProjectTools.title)
		.navigationBarTitleDisplayMode(.inline)
	}
}

private struct ProjectCatalogView: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var catalog: ProjectCatalog?
	@State private var prompt: ProjectPrompt?
	@State private var busy = false
	@State private var issue: ProjectIssue?

	var body: some View {
		List {
			if let issue { Text(issue.message).foregroundStyle(Theme.red) }
			if let catalog {
				if let job = catalog.job {
					Section {
						ProjectJobView(job: job)
						if job.kind == .clone && job.active {
							Button(L10n.ProjectTools.cancelClone) { send(.manage(catalog.version, .cancelClone(job.id))) }
						}
					}
				}
				if catalog.projects.isEmpty { Text(L10n.ProjectTools.empty).foregroundStyle(Theme.dim) }
				ForEach([false, true], id: \.self) { archived in
					let rows = catalog.projects.filter { $0.archived == archived }
					if !rows.isEmpty {
						Section(archived ? L10n.ProjectTools.archived : L10n.ProjectTools.active) {
							ForEach(rows) { project in
								row(project, version: catalog.version)
									.disabled(catalog.job?.active == true)
							}
						}
					}
				}
			}
		}
		.disabled(busy)
		.overlay { if busy && catalog == nil { ProgressView() } }
		.refreshable { await load() }
		.toolbar {
			ToolbarItemGroup(placement: .topBarTrailing) {
				Button(L10n.ProjectTools.refresh, systemImage: "arrow.clockwise") { Task { await load() } }
					.disabled(busy)
				if let catalog {
					Menu {
						Button(L10n.ProjectTools.create, systemImage: "folder.badge.plus") {
							prompt = ProjectPrompt(title: L10n.ProjectTools.create, detail: L10n.ProjectTools.relative, field: L10n.ProjectTools.folder) {
								.manage(catalog.version, .create($0))
							}
						}
						Button(L10n.ProjectTools.open, systemImage: "folder") {
							prompt = ProjectPrompt(title: L10n.ProjectTools.open, detail: L10n.ProjectTools.relative, field: L10n.ProjectTools.folder) {
								.manage(catalog.version, .open($0))
							}
						}
						Button(L10n.ProjectTools.choose, systemImage: "desktopcomputer") {
							prompt = ProjectPrompt(title: L10n.ProjectTools.choose, detail: L10n.ProjectTools.chooseHint) { _ in
								.manage(catalog.version, .choose)
							}
						}
						Button(L10n.ProjectTools.importZip, systemImage: "square.and.arrow.down") {
							prompt = ProjectPrompt(title: L10n.ProjectTools.importZip, detail: L10n.ProjectTools.importHint) { _ in
								.manage(catalog.version, .importZip)
							}
						}
						Button(L10n.ProjectTools.clone, systemImage: "arrow.down.circle") {
							prompt = ProjectPrompt(title: L10n.ProjectTools.clone, detail: L10n.ProjectTools.cloneHint, field: L10n.ProjectTools.url) {
								.manage(catalog.version, .clone($0))
							}
						}
					} label: { Label(L10n.ProjectTools.add, systemImage: "plus") }
					.disabled(busy || catalog.job?.active == true)
					.accessibilityIdentifier("projects.add")
				}
			}
		}
		.sheet(item: $prompt) { ProjectPromptSheet(prompt: $0, submit: submit) }
		.task { await load() }
		.task(id: catalog?.job?.active == true && issue == nil) {
			while catalog?.job?.active == true && issue == nil {
				do { try await Task.sleep(for: .seconds(2)) } catch { return }
				if !busy && prompt == nil { await load() }
			}
		}
	}

	private func row(_ project: ManagedProject, version: String) -> some View {
		VStack(alignment: .leading, spacing: 10) {
			HStack {
				Image(systemName: project.archived ? "archivebox" : "folder").foregroundStyle(Theme.dim)
				VStack(alignment: .leading) {
					Text(project.name).font(.headline)
					if project.folder != project.name { Text(project.folder).font(.caption).foregroundStyle(Theme.dim) }
				}
				Spacer()
				Menu {
					Button(L10n.ProjectTools.rename, systemImage: "pencil") {
						prompt = ProjectPrompt(title: L10n.ProjectTools.rename, detail: L10n.ProjectTools.renameHint, field: L10n.ProjectTools.name, initial: project.name) {
							.manage(version, .rename(project.id, $0))
						}
					}
					if project.archived {
						Button(L10n.ProjectTools.unarchive, systemImage: "arrow.uturn.backward") { send(.manage(version, .unarchive(project.id))) }
					} else {
						Button(L10n.ProjectTools.archive, systemImage: "archivebox") {
							prompt = ProjectPrompt(title: L10n.ProjectTools.archive, detail: project.name + "\n" + L10n.ProjectTools.archiveHint) { _ in
								.manage(version, .archive(project.id))
							}
						}
					}
					Button(L10n.ProjectTools.exportZip, systemImage: "square.and.arrow.up") {
						prompt = ProjectPrompt(title: L10n.ProjectTools.exportZip, detail: project.name + "\n" + L10n.ProjectTools.exportHint) { _ in
							.manage(version, .exportZip(project.id))
						}
					}
					Button(L10n.ProjectTools.remove, systemImage: "minus.circle", role: .destructive) {
						prompt = ProjectPrompt(title: L10n.ProjectTools.remove, detail: project.name + "\n" + L10n.ProjectTools.removeHint, destructive: true) { _ in
							.manage(version, .remove(project.id))
						}
					}
				} label: { Label(L10n.ProjectTools.actions, systemImage: "ellipsis.circle").labelStyle(.iconOnly).frame(width: 44, height: 44) }
				.accessibilityIdentifier("projects.actions.\(project.id)")
			}
			if !project.archived {
				Button(L10n.ProjectTools.chat, systemImage: "square.and.pencil") { send(.manage(version, .chat(project.id))) }
				NavigationLink {
					ProjectGitView(project: project)
				} label: { Label(L10n.ProjectTools.git, systemImage: "arrow.triangle.branch") }
				.accessibilityIdentifier("projects.git.\(project.id)")
			}
		}
		.buttonStyle(.borderless)
	}

	private func load() async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		let result = await model.projectRequest(.catalog)
		guard !Task.isCancelled else { return }
		switch result {
		case let .catalog(value):
			let completed = value.job?.status == .done && catalog?.job != value.job
			catalog = value
			issue = nil
			if completed { await model.refreshProjects() }
		case let .problem(error): issue = error
		default: issue = .failed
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
		case .saved, .pending: await load()
		case let .session(chat): router.show(chat.id)
		case let .problem(error): return error
		default: return .failed
		}
		return nil
	}
}
