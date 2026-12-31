import SwiftUI
import AstraviaKit

struct MessageVersionsView: View {
	let sessionId: String
	let open: (String) -> Void
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var page: MessageVersions?
	private enum Panel {
		case list, editing(MessageVersion), deleting(MessageVersion)

		var title: String {
			switch self {
			case .list: L10n.Versions.title
			case .editing: L10n.Versions.editor
			case .deleting: L10n.MessageDelete.title
			}
		}

		var isList: Bool {
			if case .list = self { return true }
			return false
		}
	}

	@State private var panel: Panel = .list
	@State private var draft = ""
	@State private var kept: Set<Int> = []
	@State private var additions = PromptDraft()
	@State private var picking = false
	@State private var busy = false
	@State private var problem: String?

	private var deletionAvailable: Bool { model.online && model.link.desktop?.messageDeletion == true }

	var body: some View {
		NavigationStack {
			VStack(alignment: .leading, spacing: 12) {
				if busy { ProgressView().frame(maxWidth: .infinity) }
				if let problem {
					Text(problem).foregroundStyle(Theme.red).padding(.horizontal)
				}
				switch panel {
				case let .deleting(item):
					Text(L10n.MessageDelete.warning).font(.callout)
					ScrollView {
						Text(verbatim: item.text)
							.frame(maxWidth: .infinity, alignment: .leading)
							.accessibilityIdentifier("versions.delete.text")
					}
					Button(L10n.MessageDelete.action, role: .destructive) {
						panel = .list
						change(item, .delete)
					}
					.buttonStyle(.bordered)
					.frame(maxWidth: .infinity)
					.accessibilityIdentifier("versions.delete.confirm")
				case let .editing(editing):
					Text(L10n.Versions.caption).font(.footnote).foregroundStyle(Theme.dim)
					if editing.canEditMaterials { materialEditor(editing) }
					TextEditor(text: $draft)
						.accessibilityLabel(L10n.Versions.editor)
						.accessibilityIdentifier("versions.draft")
					if draft.utf16.count > 100_000 {
						Text(L10n.Versions.limit).foregroundStyle(Theme.red)
					}
					Button(L10n.Versions.send) {
						change(editing, editing.materials.isEmpty && additions.attachments.isEmpty ? .edit(draft) :
							.revise(draft, keep: kept, adding: additions.attachments))
					}
						.buttonStyle(.borderedProminent)
						.disabled((draft == editing.text && kept.count == editing.materials.count && additions.attachments.isEmpty) || draft.utf16.count > 100_000 ||
							(kept.isEmpty && additions.attachments.isEmpty && draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
						.accessibilityIdentifier("versions.send")
				case .list:
					List {
						Text(L10n.Versions.caption).font(.footnote).foregroundStyle(Theme.dim)
						if let page {
							if page.messages.isEmpty { Text(L10n.Versions.empty) }
							ForEach(page.messages) { item in row(item) }
							if page.hasMore {
								Button(L10n.Versions.older) { Task { await load(after: page) } }
							}
						}
					}
				}
			}
			.padding(.horizontal, panel.isList ? 0 : 16)
			.disabled(busy)
			.navigationTitle(panel.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(panel.isList ? L10n.Common.close : L10n.Common.cancel) {
						if panel.isList { dismiss() } else { panel = .list }
					}
					.disabled(busy)
					.accessibilityIdentifier(panel.isList ? "versions.close" : "versions.cancel")
				}
				if panel.isList {
					ToolbarItem(placement: .confirmationAction) {
						Button(L10n.Versions.refresh, systemImage: "arrow.clockwise") { Task { await load() } }
							.disabled(busy)
					}
				}
			}
		}
		.interactiveDismissDisabled(busy || !panel.isList)
		.onChange(of: deletionAvailable) { _, enabled in
			if !enabled, case .deleting = panel { panel = .list }
		}
		.onChange(of: model.desktop?.pairingId) { _, _ in dismiss() }
		.task { await load() }
	}

	private func materialEditor(_ item: MessageVersion) -> some View {
		VStack(alignment: .leading, spacing: 6) {
			if !item.materials.isEmpty { Text(L10n.Versions.keep).font(.footnote) }
			ScrollView(.horizontal) {
				HStack {
					ForEach(item.materials.indices, id: \.self) { index in
						let part = item.materials[index]
						Button {
							if !kept.insert(index).inserted { kept.remove(index) }
						} label: {
							Label(part.name ?? L10n.Chat.mediaImage, systemImage: kept.contains(index) ? "checkmark.circle.fill" : "circle")
						}
						.accessibilityIdentifier("versions.keep.\(index)")
						.accessibilityAddTraits(kept.contains(index) ? .isSelected : [])
					}
					ForEach(additions.attachments) { file in
						Button(file.name, systemImage: "xmark.circle") { additions.remove(file.id) }
							.accessibilityLabel(L10n.Chat.removeAttachment(file.name))
					}
				}
			}
			Button(L10n.Chat.attach, systemImage: "paperclip") { picking = true }
				.accessibilityIdentifier("versions.attach")
				.disabled(additions.attachments.count >= PromptDraft.maxAttachments)
				.sheet(isPresented: $picking) { AttachmentSheet(draft: $additions, onSkills: nil) }
		}
	}

	private func row(_ item: MessageVersion) -> some View {
		VStack(alignment: .leading, spacing: 8) {
			if !item.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
				Text(verbatim: item.text).lineLimit(6)
			}
			if !item.materials.isEmpty {
				Text(verbatim: item.materials.map { $0.name ?? L10n.Chat.mediaImage }.joined(separator: " · "))
					.font(.footnote).foregroundStyle(Theme.dim).lineLimit(2)
			}
			if !item.canRevise { Text(L10n.Versions.protected).font(.footnote).foregroundStyle(Theme.dim) }
			if item.count > 1 {
				HStack {
					Button(L10n.Versions.previous, systemImage: "chevron.left") { change(item, .previous) }
						.disabled(item.index == 0)
						.accessibilityIdentifier("versions.previous.\(item.id)")
					Text(verbatim: "\(item.index + 1) / \(item.count)").monospacedDigit()
					Button(L10n.Versions.next, systemImage: "chevron.right") { change(item, .next) }
						.disabled(item.index + 1 == item.count)
						.accessibilityIdentifier("versions.next.\(item.id)")
				}
				.labelStyle(.iconOnly)
			}
			HStack {
				if item.canRevise {
					Button(L10n.Versions.edit, systemImage: "pencil") {
						draft = item.text
						kept = Set(item.materials.indices)
						additions.clear()
						panel = .editing(item)
						problem = nil
					}
					.accessibilityIdentifier("versions.edit.\(item.id)")
				}
				Button(L10n.Versions.fork, systemImage: "arrow.triangle.branch") { change(item, .fork) }
					.accessibilityIdentifier("versions.fork.\(item.id)")
				if item.canEdit && deletionAvailable {
					Spacer()
					Button(L10n.MessageDelete.action, systemImage: "trash", role: .destructive) {
						problem = nil
						panel = .deleting(item)
					}
					.labelStyle(.iconOnly)
					.frame(minWidth: 44, minHeight: 44)
					.accessibilityIdentifier("versions.delete.\(item.id)")
				}
			}
		}
		.buttonStyle(.borderless)
	}

	private func load(after previous: MessageVersions? = nil) async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		switch await model.messageVersions(sessionId, after: previous) {
		case let .ready(next): page = next; problem = nil
		case .conflict: problem = L10n.Versions.conflict
		default: problem = L10n.Versions.failed
		}
	}

	private func change(_ item: MessageVersion, _ action: MessageVersionAction) {
		guard !busy, let page else { return }
		busy = true
		problem = nil
		Task {
			defer { busy = false }
			switch await model.changeMessageVersion(sessionId, page: page, item: item, action: action) {
			case .changed: dismiss()
			case let .forked(fork):
				dismiss()
				open(fork.id)
			case .busy: problem = L10n.Versions.busy
			case .conflict:
				if action == .delete { self.page = nil }
				problem = L10n.Versions.conflict
			default:
				if action == .delete { self.page = nil }
				problem = L10n.Versions.failed
			}
		}
	}
}
