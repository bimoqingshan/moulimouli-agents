import AstraviaKit
import SwiftUI

struct CloudWorkspaceSelector: View {
	@Environment(CloudChatModel.self) private var cloud
	let selected: () -> Void
	@State private var editing: CloudWorkspace?
	@State private var showEditor = false
	@State private var deleting: CloudWorkspace?
	@State private var projectFiles: CloudWorkspaceFiles?
	@State private var confirmFileRemoval = false
	@State private var confirmHistoryRemoval = false

	var body: some View {
		if let items = cloud.workspaces {
			let current = cloud.workspace(cloud.selectedWorkspaceId)
			HStack(spacing: 8) {
				Menu {
					Button(L10n.CloudWorkspace.all, systemImage: current == nil ? "checkmark" : "tray.full") { choose(nil) }
					ForEach(items) { item in
						let unread = cloud.scheduleUnread[item.id] ?? 0
						let title = unread > 0 ? "\(item.name) · \(L10n.CloudSchedules.unread) \(unread)" : item.name
						Button(title, systemImage: item.id == current?.id ? "checkmark" : "folder") { choose(item.id) }
					}
				} label: {
					HStack {
						Image(systemName: "icloud")
						VStack(alignment: .leading, spacing: 2) {
							Text(L10n.CloudWorkspace.title).font(.caption).foregroundStyle(Theme.dim)
							Text(current?.name ?? L10n.CloudWorkspace.all).font(.subheadline.weight(.medium)).lineLimit(1)
						}
						Spacer(minLength: 0)
						if let current { CloudScheduleBadge(count: cloud.scheduleUnread[current.id] ?? 0) }
						Image(systemName: "chevron.up.chevron.down").font(.caption)
					}
					.frame(minHeight: 44)
				}
				.accessibilityIdentifier("cloud.workspace.select")
				if cloud.workspaceBusy {
					ProgressView()
				} else {
					Menu {
						Button(L10n.CloudWorkspace.create, systemImage: "folder.badge.plus") {
							editing = nil
							showEditor = true
						}
						if let current {
							if cloud.supportsWorkspaceFiles {
								Button(L10n.ProjectFiles.title, systemImage: "folder") { projectFiles = cloud.projectFiles(current.id) }
									.accessibilityIdentifier("cloud.workspace.files")
							}
							Button(L10n.CloudWorkspace.edit, systemImage: "pencil") {
								editing = current
								showEditor = true
							}
							Button(L10n.CloudWorkspace.remove, systemImage: "trash", role: .destructive) {
								confirmFileRemoval = cloud.supportsWorkspaceFiles
								confirmHistoryRemoval = cloud.supportsWorkspaceGit
								deleting = current
							}
								.disabled(!cloud.canDelete(current))
							if !cloud.canDelete(current) { Text(L10n.CloudWorkspace.unavailable) }
						}
					} label: {
						Image(systemName: "ellipsis.circle").frame(width: 44, height: 44)
					}
					.accessibilityLabel(L10n.CloudWorkspace.title)
					.accessibilityIdentifier("cloud.workspace.manage")
				}
			}
			.foregroundStyle(Theme.ink)
			.padding(.leading, 12)
			.disabled(cloud.workspaceBusy)
			.sheet(isPresented: $showEditor) {
				CloudWorkspaceEditor(original: editing) { if editing == nil { selected() } }
			}
			.sheet(item: $projectFiles) { files in CloudProjectFilesView(files: files) }
			.alert(L10n.CloudWorkspace.remove, isPresented: Binding(
				get: { deleting != nil }, set: { if !$0 { deleting = nil } }
			), presenting: deleting) { item in
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.CloudWorkspace.remove, role: .destructive) {
					Task { [confirmFileRemoval, confirmHistoryRemoval] in
						_ = await cloud.deleteWorkspace(item, deleteFiles: confirmFileRemoval, deleteGit: confirmHistoryRemoval)
					}
				}
			} message: { item in
				let warning = confirmHistoryRemoval ? L10n.CloudGit.removeWorkspace :
					(confirmFileRemoval ? L10n.ProjectFiles.removeWorkspace : L10n.CloudWorkspace.removeWarning)
				Text("\(item.name)\n\(warning)")
			}
			if let error = cloud.workspaceError {
				Text(error).font(.footnote).foregroundStyle(Theme.red).padding(.horizontal, 12)
			}
		}
	}

	private func choose(_ id: String?) {
		cloud.selectWorkspace(id)
		selected()
	}
}

private struct CloudWorkspaceEditor: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.dismiss) private var dismiss
	let original: CloudWorkspace?
	let saved: () -> Void
	@State private var draft: CloudWorkspaceDraft
	@State private var confirm = false
	@State private var attempted = false

	init(original: CloudWorkspace?, saved: @escaping () -> Void) {
		self.original = original
		self.saved = saved
		_draft = State(initialValue: CloudWorkspaceDraft(name: original?.name ?? "", instructions: original?.instructions ?? ""))
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					TextField(L10n.CloudWorkspace.name, text: $draft.name)
						.accessibilityIdentifier("cloud.workspace.name")
				} footer: {
					Text(L10n.CloudWorkspace.limits)
				}
				Section {
					TextEditor(text: $draft.instructions)
						.frame(minHeight: 140)
						.accessibilityLabel(L10n.CloudWorkspace.instructions)
						.accessibilityIdentifier("cloud.workspace.instructions")
					Text(verbatim: "\(draft.instructions.unicodeScalars.count) / 8000")
						.font(.caption)
						.foregroundStyle(draft.instructions.unicodeScalars.count > 8_000 ? Theme.red : Theme.dim)
				} header: { Text(L10n.CloudWorkspace.instructions) }
				footer: { Text(L10n.CloudWorkspace.hint) }
				if attempted, let error = cloud.workspaceError { Text(error).foregroundStyle(Theme.red) }
			}
			.disabled(cloud.workspaceBusy)
			.navigationTitle(original == nil ? L10n.CloudWorkspace.create : L10n.CloudWorkspace.edit)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel, role: .cancel) { dismiss() }.disabled(cloud.workspaceBusy)
				}
				ToolbarItem(placement: .confirmationAction) {
					if cloud.workspaceBusy { ProgressView() }
					else {
						Button(L10n.Common.save) { confirm = true }
							.disabled(!draft.valid)
							.accessibilityIdentifier("cloud.workspace.save")
					}
				}
			}
			.alert(L10n.CloudWorkspace.confirm, isPresented: $confirm) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.Common.save) {
					attempted = true
					Task {
						if await cloud.saveWorkspace(original, draft: draft) {
							saved()
							dismiss()
						}
					}
				}
			} message: { Text(verbatim: draft.normalizedName) }
			.interactiveDismissDisabled(cloud.workspaceBusy)
		}
	}
}

struct CloudMoveSheet: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.dismiss) private var dismiss
	let chat: CloudConversationSummary
	@State private var destination: String?
	@State private var attempted = false

	init(chat: CloudConversationSummary) {
		self.chat = chat
		_destination = State(initialValue: chat.workspaceId)
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					Picker(L10n.CloudWorkspace.change, selection: $destination) {
						Text(L10n.CloudWorkspace.ungrouped).tag(String?.none)
						ForEach(cloud.workspaces ?? []) { workspace in
							Text(verbatim: workspace.name).tag(Optional(workspace.id))
						}
					}
					.pickerStyle(.inline)
				} header: {
					Text(chat.title.isEmpty ? L10n.Cloud.untitled : chat.title)
				} footer: { Text(L10n.CloudWorkspace.moveHint) }
				if attempted, let error = cloud.workspaceError { Text(error).foregroundStyle(Theme.red) }
				Button(destination == nil ? L10n.CloudWorkspace.moveOut : L10n.CloudWorkspace.move) {
					attempted = true
					Task { if await cloud.moveConversation(chat, to: destination) { dismiss() } }
				}
				.disabled(destination == chat.workspaceId || !cloud.canMove(chat))
				.accessibilityIdentifier("cloud.workspace.move.confirm")
			}
			.disabled(cloud.workspaceBusy)
			.navigationTitle(L10n.CloudWorkspace.change)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel, role: .cancel) { dismiss() }.disabled(cloud.workspaceBusy)
				}
				if cloud.workspaceBusy { ToolbarItem(placement: .primaryAction) { ProgressView() } }
			}
			.interactiveDismissDisabled(cloud.workspaceBusy)
			.onChange(of: cloud.accountSession) { _, _ in dismiss() }
		}
	}
}

struct CloudChatWorkspaceHeader: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.scenePhase) private var scenePhase
	@State private var refreshFailed = false
	@State private var moving: CloudConversationSummary?
	@State private var projectFiles: CloudWorkspaceFiles?

	var body: some View {
		if let workspaces = cloud.workspaces {
			let current = cloud.activeConversation
			let fallback = cloud.activeWorkspaceId == nil ? L10n.CloudWorkspace.ungrouped : L10n.CloudWorkspace.unknown
			HStack(spacing: 10) {
				Label(cloud.workspace(cloud.activeWorkspaceId)?.name ?? fallback, systemImage: "folder")
					.font(.caption.weight(.medium)).foregroundStyle(Theme.blue)
				if let current {
					Text(current.title.isEmpty ? L10n.Cloud.untitled : current.title)
						.font(.caption).foregroundStyle(Theme.dim)
				}
				Spacer(minLength: 0)
				if refreshFailed {
					Button(L10n.Common.retry, systemImage: "arrow.clockwise") { Task { await refreshUnread() } }
						.labelStyle(.iconOnly)
				}
				if cloud.supportsWorkspaceFiles, let space = cloud.workspace(cloud.activeWorkspaceId) {
					Button { projectFiles = cloud.projectFiles(space.id) } label: {
						CloudScheduleBadge(count: cloud.scheduleUnread[space.id] ?? 0)
						Image(systemName: "folder").frame(width: 44, height: 44)
					}
					.accessibilityLabel(L10n.ProjectFiles.title)
					.accessibilityIdentifier("cloud.chat.files")
				} else {
					CloudScheduleBadge(count: cloud.scheduleUnread.values.reduce(0, +))
				}
				if let current {
					if !workspaces.isEmpty || current.workspaceId != nil {
						Button { moving = current } label: {
							Image(systemName: "folder.badge.plus").frame(width: 44, height: 44)
						}
						.accessibilityLabel(L10n.CloudWorkspace.change)
						.accessibilityIdentifier("cloud.workspace.move")
						.disabled(!cloud.canMove(current))
					}
				}
			}
			.lineLimit(1)
			.frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
			.padding(.horizontal, 16)
			.sheet(item: $moving) { chat in CloudMoveSheet(chat: chat) }
			.sheet(item: $projectFiles) { files in CloudProjectFilesView(files: files) }
			.task(id: cloud.supportsWorkspaceSchedules && scenePhase == .active) {
				refreshFailed = false
				guard cloud.supportsWorkspaceSchedules && scenePhase == .active else { return }
				while !Task.isCancelled {
					do { try await Task.sleep(for: .seconds(30)) } catch { return }
					await refreshUnread()
				}
			}
		}
	}

	private func refreshUnread() async {
		do { try await cloud.refreshScheduleUnread(); refreshFailed = false }
		catch { if !Task.isCancelled { refreshFailed = true } }
	}
}
