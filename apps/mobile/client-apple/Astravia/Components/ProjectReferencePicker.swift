import SwiftUI
import AstraviaKit

struct ProjectReferenceStrip: View {
	@Binding var draft: PromptDraft

	var body: some View {
		ScrollView(.horizontal, showsIndicators: false) {
			HStack(spacing: 6) {
				ForEach(draft.references) { item in
					Button {
						draft.toggleReference(item)
					} label: {
						HStack(spacing: 6) {
							Image(systemName: item.isDirectory ? "folder" : "doc")
							Text(item.path).lineLimit(1).truncationMode(.middle)
							Image(systemName: "xmark.circle.fill")
						}
						.font(.caption)
						.frame(maxWidth: 230)
					}
					.buttonStyle(.bordered)
					.accessibilityLabel(L10n.Chat.removeAttachment(item.path))
					.accessibilityIdentifier("composer.reference")
				}
			}
			.padding(.horizontal, 12)
		}
	}
}

struct ProjectReferencePicker: View {
	let scope: ProjectReferenceScope
	@Binding var draft: PromptDraft
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var query = ""
	@State private var page: ProjectReferencePage?
	@State private var failed = false
	@State private var retry = 0

	var body: some View {
		NavigationStack {
			List {
				Text(L10n.ProjectRefs.limit).font(.footnote).foregroundStyle(Theme.dim)
				if failed {
					Text(L10n.ProjectRefs.failed).foregroundStyle(Theme.red)
					Button(L10n.Common.retry) { retry += 1 }
				} else if let page {
					if page.entries.isEmpty { Text(L10n.ProjectRefs.empty) }
					ForEach(page.entries) { item in
						let selected = draft.references.contains(item)
						Button {
							draft.toggleReference(item)
						} label: {
							HStack {
								Image(systemName: item.isDirectory ? "folder" : "doc")
									.accessibilityLabel(item.isDirectory ? L10n.ProjectRefs.folder : L10n.ProjectRefs.file)
								Text(item.path).foregroundStyle(.primary).multilineTextAlignment(.leading)
								Spacer()
								if selected { Image(systemName: "checkmark") }
							}
						}
						.disabled(draft.references.count >= PromptDraft.maxAttachments && !draft.references.contains { $0.path == item.path })
						.accessibilityAddTraits(selected ? .isSelected : [])
						.accessibilityIdentifier("references.item")
					}
					if page.hasMore { Text(L10n.ProjectRefs.more).font(.footnote).foregroundStyle(Theme.dim) }
				} else {
					ProgressView().frame(maxWidth: .infinity)
				}
			}
			.navigationTitle(L10n.ProjectRefs.title)
			.navigationBarTitleDisplayMode(.inline)
			.searchable(text: $query, prompt: L10n.ProjectRefs.search)
			.toolbar {
				ToolbarItem(placement: .confirmationAction) {
					Button(L10n.Common.done) { dismiss() }.accessibilityIdentifier("references.done")
				}
			}
			.task(id: Search(scope: scope, text: query, retry: retry)) {
				page = nil
				failed = false
				if !query.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
				guard !Task.isCancelled else { return }
				let result = await model.fileReferences(scope, query: query)
				guard !Task.isCancelled else { return }
				page = result
				failed = result == nil
			}
		}
	}

	private struct Search: Equatable {
		let scope: ProjectReferenceScope
		let text: String
		let retry: Int
	}
}
