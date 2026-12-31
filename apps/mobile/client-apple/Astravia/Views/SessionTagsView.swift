import AstraviaKit
import SwiftUI

private let tagColors = ["#ff5f57", "#ff9f0a", "#ffd60a", "#32d74b", "#0a84ff", "#bf5af0", "#98989d", "#ff375f"]

private func tagColor(_ hex: String) -> Color {
	let rgb = Int(hex.dropFirst(), radix: 16) ?? 0
	return Color(red: Double(rgb >> 16) / 255, green: Double((rgb >> 8) & 255) / 255, blue: Double(rgb & 255) / 255)
}

private struct TagDraft: Identifiable {
	let id = UUID()
	var tagID: String?
	var name = ""
	var color = tagColors[0]
}

/// A session edits assignments. The search sheet edits a draft filter and the shared tag catalog.
struct SessionTagsView: View {
	let sessionId: String?
	let desktopKey: String
	var apply: ((DesktopSearchFilters) -> Void)?
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State var filters = DesktopSearchFilters()
	@State private var catalog: SessionTags?
	@State private var editing: TagDraft?
	@State private var deleting: SessionTag?
	@State private var busy = false
	@State private var failed = false

	var body: some View {
		NavigationStack {
			Form {
				if sessionId == nil { filterOptions }
				if model.link.desktop?.sessionTags == true {
					Section(L10n.SessionTags.title) {
						if busy { ProgressView() }
						if failed {
							Text(L10n.SessionTags.failed).foregroundStyle(.secondary)
							Button(L10n.SessionTags.reload) { Task { await send(.list) } }
						}
						if let catalog {
							ForEach(catalog.tags) { tag in tagRow(tag, version: catalog.version) }
							Button(L10n.SessionTags.newTag, systemImage: "plus") { editing = TagDraft() }
								.accessibilityIdentifier("tags.new")
						}
					}
					.disabled(busy)
				}
			}
			.navigationTitle(sessionId == nil ? L10n.SessionTags.filter : L10n.SessionTags.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(sessionId == nil ? L10n.Common.cancel : L10n.Common.done) { dismiss() }
						.accessibilityIdentifier("tags.close")
				}
				if let apply {
					ToolbarItem(placement: .confirmationAction) {
						Button(L10n.SessionTags.apply) { apply(filters); dismiss() }
							.disabled(!filters.valid || busy)
							.accessibilityIdentifier("search.apply")
					}
				}
			}
			.task { if model.link.desktop?.sessionTags == true { await send(.list) } }
			.onChange(of: model.desktop?.desktopIdentityKey) { _, key in if key != desktopKey { dismiss() } }
			.sheet(item: $editing) { draft in
				TagEditor(draft: draft) { value in
					guard let catalog else { return }
					editing = nil
					Task { await send(.save(version: catalog.version, id: value.tagID, name: value.name, color: value.color)) }
				}
			}
			.alert(L10n.SessionTags.remove, isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), presenting: deleting) { tag in
				Button(L10n.Session.delete, role: .destructive) {
					if let catalog { Task { await send(.delete(version: catalog.version, id: tag.id)) } }
				}
				Button(L10n.Common.cancel, role: .cancel) {}
			} message: { tag in Text(tag.name) }
		}
	}

	private var filterOptions: some View {
		Section {
			Picker(L10n.SessionTags.source, selection: $filters.source) {
				Text(L10n.SessionTags.all).tag(DesktopSearchFilters.Source?.none)
				Text(L10n.SessionTags.conversation).tag(DesktopSearchFilters.Source.conversation)
				Text(L10n.SessionTags.project).tag(DesktopSearchFilters.Source.project)
				Text(L10n.SessionTags.batch).tag(DesktopSearchFilters.Source.batch)
				Text(L10n.SessionTags.claw).tag(DesktopSearchFilters.Source.claw)
			}
			Picker(L10n.SessionTags.project, selection: $filters.projectCwd) {
				Text(L10n.SessionTags.all).tag(String?.none)
				ForEach(model.projects.filter { !$0.isConversation }, id: \.cwd) { project in
					Text(project.name).tag(project.cwd)
				}
			}
			dateField(L10n.SessionTags.fromDate, value: $filters.start)
			dateField(L10n.SessionTags.toDate, value: $filters.end)
			if !filters.valid { Text(L10n.SessionTags.invalidDate).foregroundStyle(.red) }
			Button(L10n.SessionTags.clear) { filters = DesktopSearchFilters() }
		}
	}

	@ViewBuilder private func dateField(_ label: String, value: Binding<Date?>) -> some View {
		Toggle(label, isOn: Binding(get: { value.wrappedValue != nil }, set: { value.wrappedValue = $0 ? Date() : nil }))
		if let day = value.wrappedValue {
			DatePicker(label, selection: Binding(get: { day }, set: { value.wrappedValue = $0 }),
			           in: Date(timeIntervalSince1970: 86400)..., displayedComponents: .date)
		}
	}

	private func tagRow(_ tag: SessionTag, version: String) -> some View {
		let selected = sessionId == nil ? filters.tagId == tag.id : tag.assigned
		return HStack {
			Button {
				if sessionId == nil { filters.tagId = selected ? nil : tag.id }
				else { Task { await send(.assign(version: version, id: tag.id, assigned: !selected)) } }
			} label: {
				HStack {
					Circle().fill(tagColor(tag.color)).frame(width: 12, height: 12)
					Text(tag.name)
					Spacer()
					if selected { Image(systemName: "checkmark") }
				}
				.contentShape(Rectangle())
			}
			.buttonStyle(.plain)
			.accessibilityAddTraits(selected ? .isSelected : [])
			.accessibilityIdentifier("tags.choose.\(tag.id)")
			Menu {
				Button(L10n.SessionTags.edit, systemImage: "pencil") {
					editing = TagDraft(tagID: tag.id, name: tag.name, color: tag.color)
				}
				Button(L10n.Session.delete, systemImage: "trash", role: .destructive) { deleting = tag }
			} label: { Image(systemName: "ellipsis.circle") }
			.accessibilityLabel(L10n.SessionTags.edit)
		}
	}

	private func send(_ change: SessionTagChange) async {
		guard !busy else { return }
		busy = true
		failed = false
		defer { busy = false }
		do {
			let updated = try await model.sessionTags(change, desktopKey: desktopKey, sessionId: sessionId)
			catalog = updated
			if !updated.tags.contains(where: { $0.id == filters.tagId }) { filters.tagId = nil }
		} catch {
			if !Task.isCancelled { failed = true; catalog = nil }
		}
	}
}

private struct TagEditor: View {
	@State var draft: TagDraft
	let save: (TagDraft) -> Void
	@Environment(\.dismiss) private var dismiss

	var body: some View {
		NavigationStack {
			Form {
				TextField(L10n.SessionTags.name, text: $draft.name).accessibilityIdentifier("tags.name")
				Section(L10n.SessionTags.color) {
					LazyVGrid(columns: [GridItem(.adaptive(minimum: 44))]) {
						ForEach(tagColors, id: \.self) { color in
							Button {
								draft.color = color
							} label: {
								Circle().fill(tagColor(color)).frame(width: 34, height: 34)
									.overlay { if draft.color == color { Image(systemName: "checkmark").foregroundStyle(.primary) } }
							}
							.buttonStyle(.borderless)
							.accessibilityLabel(color)
							.accessibilityAddTraits(draft.color == color ? .isSelected : [])
						}
					}
				}
			}
			.navigationTitle(draft.tagID == nil ? L10n.SessionTags.newTag : L10n.SessionTags.edit)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) { Button(L10n.Common.cancel) { dismiss() } }
				ToolbarItem(placement: .confirmationAction) {
					Button(L10n.Common.save) { save(draft) }
						.disabled(!(1...64).contains(draft.name.trimmingCharacters(in: .whitespacesAndNewlines).utf16.count))
						.accessibilityIdentifier("tags.save")
				}
			}
		}
	}
}
