import SwiftUI
import AstraviaKit

/// A panel from the chat's More menu, the phone's counterpart of a desktop activity panel.
struct SessionPanelSheet: View {
	let panel: SessionPanel
	let sessionId: String

	@Environment(AppModel.self) private var model
	@State private var tab = 0
	@State private var activity: RemoteSessionActivitySnapshot = .empty
	@State private var gitStatus: RemoteGitStatusResponse = .empty
	@State private var loadingActivity = false
	@State private var activityRevision = 0
	@State private var loadingGit = false
	@State private var gitRevision = 0

	init(panel: SessionPanel, sessionId: String) {
		self.panel = panel
		self.sessionId = sessionId
		_tab = State(initialValue: panel == .git ? 4 : (panel == .plan ? 1 : 0))
	}

	private var supportsActivity: Bool { model.link.desktop?.activity == true }

	var body: some View {
		switch panel {
		case .files, .plan, .git:
			if supportsActivity || panel == .git {
				NavigationStack {
					VStack(spacing: 8) {
						if supportsActivity || model.isAvailable(.files) {
							Picker("", selection: $tab) {
								if model.isAvailable(.files) { Text(L10n.MouliUI.panelTabFiles).tag(0) }
								if supportsActivity {
									Text(L10n.MouliUI.panelTabPlan).tag(1)
									Text(L10n.MouliUI.panelTabTodo).tag(2)
									Text(L10n.MouliUI.panelTabTasks).tag(3)
								}
								Text(L10n.MouliUI.panelTabGit).tag(4)
							}
							.pickerStyle(.segmented)
							.padding(.horizontal, 16)
							.padding(.top, 8)
						}

						switch tab {
						case 0:
							FolderView(sessionId: sessionId, path: "", title: L10n.Files.root)
						case 1:
							PlanActivityTab(
								plan: activity.plan,
								permissionMode: activity.permissionMode ?? activity.plan?.permissionMode ?? "default",
								loading: loadingActivity,
								onSetMode: { mode in
									Task {
										_ = await model.runSessionActivityAction(sessionId: sessionId, action: "set_permission_mode", permissionMode: mode)
										await refreshActivity()
									}
								},
								onRespondPlan: { requestId, decision, feedback in
									let sent = await model.respondToPlanReview(sessionId: sessionId, requestId: requestId, decision: decision, feedback: feedback)
									if sent { await refreshActivity() }
									return sent
								},
								onRefresh: { await refreshActivity() }
							)
						case 2:
							TodoActivityTab(
								todos: activity.todos,
								loading: loadingActivity,
								onClear: {
									Task {
										_ = await model.runSessionActivityAction(sessionId: sessionId, action: "clear_todos")
										await refreshActivity()
									}
								},
								onRefresh: { await refreshActivity() }
							)
						case 3:
							BackgroundTasksActivityTab(
								sessionId: sessionId,
								tasks: activity.backgroundTasks,
								loading: loadingActivity,
								onStopTask: { task in
									Task {
										let action = task.kind == "subagent" ? "interrupt_subagent" : "kill_task"
										_ = await model.runSessionActivityAction(sessionId: sessionId, action: action, taskId: task.id)
										await refreshActivity()
									}
								},
								onClearFinished: {
									Task {
										_ = await model.runSessionActivityAction(sessionId: sessionId, action: "clear_finished")
										await refreshActivity()
									}
								},
								onRefresh: { await refreshActivity() }
							)
						default:
							GitStatusActivityTab(
								sessionId: sessionId,
								gitStatus: gitStatus,
								loading: loadingGit,
								onRefresh: { await refreshGit() }
							)
						}
					}
					.toolbar {
						if tab != 0 {
							ToolbarItem(placement: .topBarTrailing) {
								Button {
									Task {
										if tab == 4 { await refreshGit() } else { await refreshActivity() }
									}
								} label: {
									Image(systemName: "arrow.clockwise")
								}
							}
						}
					}
					.navigationDestination(for: FileRoute.self) { route in
						switch route {
						case let .folder(entry): FolderView(sessionId: sessionId, path: entry.path, title: entry.name)
						case let .file(entry): FilePreviewScreen(sessionId: sessionId, path: entry.path, title: entry.name)
						}
					}
					.task(id: "\(model.desktop?.pairingId ?? "") \(sessionId) \(tab) \(model.session(sessionId)?.pendingPlanReview == true)") {
						if tab == 4 {
							await refreshGit()
						} else if tab != 0 {
							await refreshActivity()
						}
					}
				}
				.presentationDetents([.medium, .large])
				.presentationDragIndicator(.visible)
				.presentationSizing(.page)
			} else {
				FilesPanel(sessionId: sessionId)
			}
		}
	}

	private func refreshActivity() async {
		activityRevision += 1
		let revision = activityRevision
		loadingActivity = true
		defer { if revision == activityRevision { loadingActivity = false } }
		let snapshot = await model.fetchSessionActivity(sessionId)
		guard revision == activityRevision, !Task.isCancelled else { return }
		activity = snapshot
	}

	private func refreshGit() async {
		gitRevision += 1
		let revision = gitRevision
		loadingGit = true
		defer { if revision == gitRevision { loadingGit = false } }
		let snapshot = await model.fetchGitStatus(sessionId: sessionId)
		guard revision == gitRevision, !Task.isCancelled else { return }
		gitStatus = snapshot
	}
}

private struct PlanActivityTab: View {
	let plan: RemotePlanSnapshot?
	let permissionMode: String
	let loading: Bool
	let onSetMode: (String) -> Void
	let onRespondPlan: (String, String, String?) async -> Bool
	let onRefresh: () async -> Void
	@State private var feedback = ""
	@State private var sending = false

	private func respond(_ requestId: String, decision: String) {
		guard !loading, !sending else { return }
		sending = true
		let text = feedback.trimmingCharacters(in: .whitespacesAndNewlines)
		Task {
			if await onRespondPlan(requestId, decision, text.isEmpty ? nil : text) { feedback = "" }
			sending = false
		}
	}

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 12) {
				Picker("", selection: Binding(get: { permissionMode }, set: { onSetMode($0) })) {
					Text(L10n.MouliUI.panelModeDefault).tag("default")
					Text(L10n.MouliUI.panelModePlan).tag("plan")
				}
				.pickerStyle(.segmented)

				if loading && plan == nil {
					ProgressView().frame(maxWidth: .infinity).padding(.top, 32)
				} else if let plan {
					if let requestId = plan.pendingRequestId, !requestId.isEmpty {
						VStack(alignment: .leading, spacing: 10) {
							Label(L10n.MouliUI.panelPlanPendingReview, systemImage: "exclamationmark.circle.fill")
								.font(.subheadline.weight(.semibold))
								.foregroundStyle(.orange)
							TextField(L10n.MouliUI.panelPlanFeedbackPlaceholder, text: $feedback, axis: .vertical)
								.textFieldStyle(.roundedBorder)
								.lineLimit(1...3)
							HStack(spacing: 10) {
								Button(L10n.MouliUI.panelPlanApprove) {
									respond(requestId, decision: "approve")
								}
								.buttonStyle(.borderedProminent)
								Button(L10n.MouliUI.panelPlanRevise) {
									respond(requestId, decision: "revise")
								}
								.buttonStyle(.bordered)
							}
						}
						.disabled(loading || sending)
						.padding(12)
						.background(Color.orange.opacity(0.1), in: .rect(cornerRadius: 12))
					}

					Text(plan.status)
						.font(.caption.weight(.semibold))
						.foregroundStyle(Theme.blue)
						.padding(.horizontal, 10)
						.padding(.vertical, 4)
						.background(Theme.blue.opacity(0.12), in: .capsule)
					if !plan.content.isEmpty {
						MarkdownView(text: plan.content)
					}
				} else {
					ContentUnavailableView(L10n.MouliUI.panelTabPlan, systemImage: "checklist", description: Text(L10n.MouliUI.panelPlanEmpty))
						.padding(.top, 24)
				}
			}
			.padding(16)
			.frame(maxWidth: .infinity, alignment: .leading)
		}
		.onChange(of: plan?.pendingRequestId) { _, _ in feedback = "" }
		.refreshable { await onRefresh() }
	}
}

private struct TodoActivityTab: View {
	let todos: [RemoteTodoItem]
	let loading: Bool
	let onClear: () -> Void
	let onRefresh: () async -> Void

	var body: some View {
		if loading && todos.isEmpty {
			ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
		} else if todos.isEmpty {
			ContentUnavailableView(L10n.MouliUI.panelTabTodo, systemImage: "checkmark.circle", description: Text(L10n.MouliUI.panelTodoEmpty))
		} else {
			let doneCount = todos.filter { $0.status == "done" }.count
			List {
				Section {
					HStack(spacing: 12) {
						ProgressView(value: Double(doneCount), total: Double(max(1, todos.count))) {
							Text("\(doneCount) / \(todos.count)")
								.font(.caption.weight(.medium))
								.foregroundStyle(Theme.dim)
						}
						Button(L10n.MouliUI.panelTodoClear, role: .destructive) {
							onClear()
						}
						.font(.caption.weight(.medium))
						.buttonStyle(.bordered)
						.controlSize(.mini)
					}
				}
				Section {
					ForEach(todos) { item in
						HStack(spacing: 10) {
							Image(systemName: item.status == "done" ? "checkmark.circle.fill" : (item.status == "in_progress" ? "clock.fill" : "circle"))
								.foregroundStyle(item.status == "done" ? Theme.green : (item.status == "in_progress" ? Theme.blue : Theme.dim))
							VStack(alignment: .leading, spacing: 2) {
								Text(item.content)
									.font(.subheadline)
									.strikethrough(item.status == "done")
								if let activeForm = item.activeForm, !activeForm.isEmpty, item.status == "in_progress" {
									Text(activeForm).font(.caption).foregroundStyle(Theme.dim)
								}
							}
						}
					}
				}
			}
			.listStyle(.insetGrouped)
			.refreshable { await onRefresh() }
		}
	}
}

private struct BackgroundTasksActivityTab: View {
	@Environment(AppModel.self) private var model
	@State private var log: RemoteBackgroundTask?
	let sessionId: String
	let tasks: [RemoteBackgroundTask]
	let loading: Bool
	let onStopTask: (RemoteBackgroundTask) -> Void
	let onClearFinished: () -> Void
	let onRefresh: () async -> Void

	var body: some View {
		if loading && tasks.isEmpty {
			ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
		} else if tasks.isEmpty {
			ContentUnavailableView(L10n.MouliUI.panelTabTasks, systemImage: "terminal", description: Text(L10n.MouliUI.panelTasksEmpty))
		} else {
			let hasFinished = tasks.contains { $0.status != "running" && $0.status != "queued" && $0.status != "pending" }
			List {
				if hasFinished {
					Section {
						Button(L10n.MouliUI.panelTasksClearFinished, systemImage: "trash") {
							onClearFinished()
						}
						.font(.subheadline)
					}
				}
				Section {
					ForEach(tasks) { task in
						HStack(spacing: 12) {
							Image(systemName: task.kind == "subagent" ? "person.2" : (task.kind == "mcp" ? "puzzlepiece" : "terminal"))
								.foregroundStyle(Theme.blue)
							VStack(alignment: .leading, spacing: 2) {
								Text(task.title).font(.subheadline.weight(.medium)).lineLimit(2)
								if let detail = task.detail, !detail.isEmpty {
									Text(detail).font(.caption).foregroundStyle(Theme.dim).lineLimit(2)
								}
								if task.kind == "bash", model.online, model.link.desktop?.taskOutput == true {
									Button(L10n.TaskOutput.open, systemImage: "doc.text.magnifyingglass") { log = task }
										.font(.caption.weight(.medium))
										.buttonStyle(.borderless)
										.accessibilityIdentifier("task.output.open.\(task.id)")
								}
							}
							Spacer()
							if task.status == "running" {
								Button(L10n.MouliUI.panelTasksStop, role: .destructive) {
									onStopTask(task)
								}
								.font(.caption2.weight(.semibold))
								.buttonStyle(.bordered)
								.controlSize(.mini)
							} else {
								Text(task.status)
									.font(.caption2.weight(.semibold))
									.foregroundStyle(Theme.dim)
									.padding(.horizontal, 8)
									.padding(.vertical, 3)
									.background(Theme.card2, in: .capsule)
							}
						}
					}
				}
			}
			.listStyle(.insetGrouped)
			.sheet(item: $log) { task in ToolOutputView(sessionId: sessionId, taskId: task.id) }
			.onChange(of: model.desktop?.pairingId) { _, _ in log = nil }
			.refreshable { await onRefresh() }
		}
	}
}

private struct GitStatusActivityTab: View {
	@Environment(AppModel.self) private var model
	let sessionId: String
	let gitStatus: RemoteGitStatusResponse
	let loading: Bool
	let onRefresh: () async -> Void

	var body: some View {
		if loading && gitStatus.entries.isEmpty && !gitStatus.isRepo {
			ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
		} else if !gitStatus.isRepo {
			ContentUnavailableView(L10n.MouliUI.panelTabGit, systemImage: "chevron.left.forwardslash.chevron.right", description: Text(L10n.MouliUI.panelGitNotRepo))
		} else if gitStatus.entries.isEmpty && !gitStatus.truncated {
			ContentUnavailableView(gitStatus.branch ?? L10n.MouliUI.panelTabGit, systemImage: "checkmark.seal", description: Text(L10n.MouliUI.panelGitEmpty))
		} else {
			List {
				Section {
					if gitStatus.truncated {
						Text(L10n.Files.gitStatusTruncated).font(.footnote).foregroundStyle(Theme.dim)
					}
					ForEach(gitStatus.entries) { entry in
						let deleted = entry.status.contains("D")
						let rowContent = HStack(spacing: 10) {
							Text(entry.status.trimmingCharacters(in: .whitespaces))
								.font(.system(size: 11, weight: .bold, design: .monospaced))
								.foregroundStyle(statusColor(entry.status))
								.frame(width: 24)
							Text(entry.path)
								.font(.subheadline)
								.lineLimit(1)
								.truncationMode(.middle)
						}
						if model.isAvailable(.git) {
							NavigationLink {
								GitDiffView(sessionId: sessionId, entry: entry)
							} label: {
								rowContent
							}
							.accessibilityIdentifier("git.diff.\(entry.path)")
						} else if deleted {
							rowContent
						} else {
							NavigationLink(
								value: FileRoute.file(
									RemoteFileEntry(
										name: entry.path.split(separator: "/").last.map(String.init) ?? entry.path,
										path: entry.path,
										isDirectory: false,
										size: 0,
										modifiedAt: 0
									)
								)
							) {
								rowContent
							}
						}
					}
				} header: {
					if let branch = gitStatus.branch, !branch.isEmpty {
						Label(branch, systemImage: "arrow.triangle.branch")
					}
				}
			}
			.listStyle(.insetGrouped)
			.refreshable { await onRefresh() }
		}
	}

	private func statusColor(_ status: String) -> Color {
		if status.contains("D") { return Theme.red }
		if status == "??" || status.contains("A") { return Theme.green }
		return .orange
	}
}

struct GitDiffContent: View {
	let diff: RemoteGitDiff
	@Binding var staged: Bool

	var body: some View {
		if let message = diff.emptyMessage {
			ContentUnavailableView(message, systemImage: "doc.text")
		} else {
			if diff.binary { Text(L10n.Files.gitBinary).font(.footnote).foregroundStyle(Theme.dim) }
			if diff.truncated { Text(L10n.Files.gitTruncated).font(.footnote).foregroundStyle(Theme.orange) }
			if !diff.staged.isEmpty && !diff.unstaged.isEmpty {
				Picker(L10n.Files.gitChanges, selection: $staged) {
					Text(L10n.Files.gitUnstaged).tag(false)
					Text(L10n.Files.gitStaged).tag(true)
				}
				.pickerStyle(.segmented)
			} else {
				Text(staged ? L10n.Files.gitStaged : L10n.Files.gitUnstaged).font(.headline)
			}
			TextPreview(text: staged ? diff.staged : diff.unstaged, gitDiff: true)
				.id(staged)
				.accessibilityIdentifier("git.diffText")
		}
	}
}

private struct GitDiffView: View {
	let sessionId: String
	let entry: RemoteGitStatusEntry
	@Environment(AppModel.self) private var model
	@State private var diff: RemoteGitDiff?
	@State private var failure: FileViewError?
	@State private var staged = false
	@State private var refresh = 0

	private struct Request: Equatable {
		let sessionId: String
		let path: String
		let desktopKey: String?
		let refresh: Int
	}

	var body: some View {
		VStack(alignment: .leading, spacing: 10) {
			if let diff {
				GitDiffContent(diff: diff, staged: $staged)
			} else if let failure {
				FileFailureView(failure: failure) { refresh += 1 }
			} else {
				ProgressView(L10n.Files.loading).frame(maxWidth: .infinity, maxHeight: .infinity)
			}
		}
		.padding(.horizontal, 12)
		.navigationTitle(entry.path)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			if !entry.status.contains("D") && model.isAvailable(.files) {
				ToolbarItem(placement: .topBarTrailing) {
					NavigationLink {
						FilePreviewScreen(sessionId: sessionId, path: entry.path, title: entry.path)
					} label: {
						Label(L10n.Files.gitOpenFile, systemImage: "doc.text")
					}
					.accessibilityIdentifier("git.openFile")
				}
			}
		}
		.task(id: Request(sessionId: sessionId, path: entry.path, desktopKey: model.desktop?.desktopIdentityKey, refresh: refresh)) {
			diff = nil
			failure = nil
			do {
				let response = try await model.fetchGitDiff(sessionId: sessionId, path: entry.path)
				guard !Task.isCancelled else { return }
				staged = response.unstaged.isEmpty && !response.staged.isEmpty
				diff = response
			} catch {
				if !Task.isCancelled { failure = FileViewError.from(error) }
			}
		}
	}
}

private enum FileRoute: Hashable {
	case folder(RemoteFileEntry)
	case file(RemoteFileEntry)
}

/// The session's working directory on the desktop: folders open in
/// place, files open in a preview. Half height by default so the chat stays in
/// view; pulled down, it gives the chat back as it was.
struct FilesPanel: View {
	let sessionId: String

	var body: some View {
		NavigationStack {
			FolderView(sessionId: sessionId, path: "", title: L10n.Files.root)
				.navigationDestination(for: FileRoute.self) { route in
					switch route {
					case let .folder(entry): FolderView(sessionId: sessionId, path: entry.path, title: entry.name)
					case let .file(entry): FilePreviewScreen(sessionId: sessionId, path: entry.path, title: entry.name)
					}
				}
		}
		.presentationDetents([.medium, .large])
		.presentationDragIndicator(.visible)
		.presentationSizing(.page)
	}
}

private struct FolderView: View {
	let sessionId: String
	let path: String
	let title: String

	@Environment(AppModel.self) private var model
	@State private var listing: FileListing?
	@State private var revision = 0
	@State private var operation: DesktopFileOperation?
	@State private var permissionHint = false
	@State private var receipt: String?
	@State private var failure: FileViewError?

	private var active: Bool { model.transcript(sessionId).sessionState.status.isActive }

	var body: some View {
		VStack(alignment: .leading, spacing: 0) {
			if let receipt {
				Label(receipt, systemImage: "checkmark.circle")
					.font(.footnote).foregroundStyle(Theme.blue)
					.lineLimit(2).truncationMode(.middle)
					.padding(.horizontal).padding(.vertical, 6)
					.accessibilityIdentifier("files.receipt")
			}
			content
		}
			.navigationTitle(title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarTrailing) {
					if model.link.desktop?.fileManagement == true {
						Menu {
							fileAction(.createFile)
							fileAction(.createFolder)
						} label: { Label(L10n.FileTools.title, systemImage: "plus") }
						.disabled(!model.online || listing == nil)
						.accessibilityIdentifier("files.create")
					} else if model.link.desktop?.fileManagement == false {
						Button(L10n.FileTools.title, systemImage: "lock") { permissionHint = true }
							.accessibilityIdentifier("files.manage.lock")
					}
				}
			}
			.alert(L10n.FileTools.title, isPresented: $permissionHint) {
				Button(L10n.Common.done) {}
			} message: { Text(L10n.FileTools.permission) }
			.sheet(item: $operation, onDismiss: {
				listing = nil
				Task { await load() }
			}) { current in
				FileOperationSheet(operation: current) { path in
					let label = current.kind == .trash ? L10n.FileTools.trashed : L10n.FileTools.done
					receipt = "\(label) · \(path)"
				}
			}
			.task(id: model.desktop?.pairingId) { await load() }
			// What the agent wrote shows up once its turn ends; a live watch would cost the desktop for every phone.
			.onChange(of: active) { wasActive, isActive in
				if wasActive, !isActive { Task { await load() } }
			}
	}

	@ViewBuilder
	private var content: some View {
		if let listing {
			if listing.entries.isEmpty {
				ScrollView {
					ContentUnavailableView(L10n.Files.empty, systemImage: "folder", description: Text(L10n.Files.emptyDescription))
						.padding(.top, 40)
				}
				.refreshable { await load() }
			} else {
				List(listing.entries) { entry in
					HStack {
						NavigationLink(value: entry.isDirectory ? FileRoute.folder(entry) : FileRoute.file(entry)) {
							FileRow(entry: entry)
						}
						if model.link.desktop?.fileManagement == true, DesktopTextFile.permitsEditing(entry.path) {
							Menu {
								fileAction(.rename, entry: entry)
								fileAction(.move, entry: entry)
								fileAction(.copy, entry: entry)
								Divider()
								fileAction(.trash, entry: entry)
							} label: {
								Image(systemName: "ellipsis.circle").frame(width: 44, height: 44)
							}
							.buttonStyle(.borderless)
							.disabled(!model.online)
							.accessibilityLabel(L10n.FileTools.actions)
							.accessibilityValue(entry.name)
							.accessibilityIdentifier("files.actions.\(entry.path)")
						}
					}
				}
				.listStyle(.plain)
				.refreshable { await load() }
			}
		} else if let failure {
			FileFailureView(failure: failure) { Task { await load() } }
		} else {
			ProgressView()
				.frame(maxWidth: .infinity, maxHeight: .infinity)
		}
	}

	private func fileAction(_ kind: FileOperationKind, entry: RemoteFileEntry? = nil) -> some View {
		Button(kind.title, systemImage: kind.icon, role: kind == .trash ? .destructive : nil) {
			receipt = nil
			operation = DesktopFileOperation(model: model, sessionId: sessionId, parent: path, kind: kind, entry: entry)
		}
		.accessibilityIdentifier("files.\(kind.rawValue)")
	}

	private func load() async {
		revision += 1
		let current = revision
		do {
			let result = try await model.listFiles(sessionId, path: path)
			guard current == revision, !Task.isCancelled else { return }
			listing = result
			failure = nil
		} catch {
			guard current == revision, !Task.isCancelled else { return }
			if listing == nil { failure = error }
		}
	}
}

private struct FileRow: View {
	let entry: RemoteFileEntry

	var body: some View {
		HStack(spacing: 12) {
			Image(systemName: entry.isDirectory ? "folder.fill" : FileIcon.symbol(for: entry.name))
				.font(.system(size: 18))
				.foregroundStyle(entry.isDirectory ? Theme.blue : Theme.dim)
				.frame(width: 26)
			VStack(alignment: .leading, spacing: 3) {
				Text(entry.name)
					.font(.system(size: 15))
					.foregroundStyle(Theme.ink)
					.lineLimit(1)
					.truncationMode(.middle)
				Text(detail)
					.font(.system(size: 12))
					.foregroundStyle(Theme.dim)
			}
		}
		.padding(.vertical, 2)
	}

	private var detail: String {
		let time = TimeFormat.relative(entry.modifiedAt)
		guard !entry.isDirectory else { return time }
		return "\(FileIcon.size(entry.size)) · \(time)"
	}
}

enum FileIcon {
	static func symbol(for name: String) -> String {
		switch FileNames.extensionOf(name) {
		case "md", "markdown", "mdx", "txt", "log", "rtf": "doc.text"
		case "html", "htm", "xhtml": "globe"
		case "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "svg", "bmp", "tif", "tiff", "ico": "photo"
		case "pdf": "doc.richtext"
		case "csv", "tsv", "xls", "xlsx", "numbers": "tablecells"
		case "ppt", "pptx", "key": "rectangle.on.rectangle"
		case "doc", "docx", "pages": "doc"
		case "mp3", "m4a", "wav", "aac": "waveform"
		case "mp4", "m4v", "mov": "film"
		case "zip", "gz", "tgz", "7z", "rar": "archivebox"
		default: "chevron.left.forwardslash.chevron.right"
		}
	}

	static func size(_ bytes: Double) -> String {
		ByteCountFormatter.string(fromByteCount: Int64(bytes), countStyle: .file)
	}
}

struct FileFailureView: View {
	let failure: FileViewError
	var retry: () -> Void

	var body: some View {
		ContentUnavailableView {
			Label(failure.message, systemImage: symbol)
		} actions: {
			if failure == .offline || failure == .failed {
				Button(L10n.Common.retry, action: retry)
					.buttonStyle(.glass)
			}
		}
	}

	private var symbol: String {
		switch failure {
		case .forbidden: "lock"
		case .notFound: "questionmark.folder"
		case .tooLarge: "externaldrive"
		case .offline: "wifi.slash"
		case .unsupportedDesktop: "arrow.down.circle"
		case .notAFile, .failed: "exclamationmark.triangle"
		}
	}
}
