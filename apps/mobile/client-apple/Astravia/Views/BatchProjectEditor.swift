import SwiftUI
import AstraviaKit

struct BatchProjectEditor: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var name = ""
	@State private var prompt = ""
	@State private var folders: [String] = []
	@State private var concurrency = 1
	@State private var fullAccess = false
	@State private var saving = false
	@State private var error: String?

	private var request: RemoteBatchCreateRequest {
		RemoteBatchCreateRequest(name: name, prompt: prompt, folders: folders, concurrency: concurrency, fullAccess: fullAccess)
	}

	var body: some View {
		let sources = model.projects.filter(\.canBeBatchSource)
		NavigationStack {
			Form {
				Section {
					TextField(L10n.BatchEditor.name, text: $name)
						.accessibilityIdentifier("batch.name")
					if !name.isEmpty && !request.nameIsValid {
						Text(L10n.BatchEditor.invalidName).font(.caption).foregroundStyle(Theme.red)
					}
					TextField(L10n.MouliUI.automationsPromptLabel, text: $prompt, axis: .vertical)
						.lineLimit(2...5)
						.accessibilityIdentifier("batch.prompt")
				} footer: {
					Text(L10n.BatchEditor.intro)
				}
				Section(L10n.BatchEditor.folders) {
					if sources.isEmpty { Text(L10n.BatchEditor.empty).foregroundStyle(Theme.dim) }
					ForEach(sources, id: \.cwd) { source in
						Toggle(isOn: Binding(
							get: { folders.contains(source.cwd) },
							set: { selected in
								folders.removeAll { $0 == source.cwd }
								if selected { folders.append(source.cwd) }
							}
						)) {
							VStack(alignment: .leading) {
								Text(source.name)
								Text(source.cwd).font(.caption).foregroundStyle(Theme.dim)
							}
						}
						.accessibilityIdentifier("batch.folder.\(source.cwd)")
					}
				}
				Section {
					Stepper(value: $concurrency, in: 1...64) {
						LabeledContent(L10n.BatchEditor.parallel, value: String(concurrency))
					}
					Toggle(L10n.BatchEditor.full, isOn: $fullAccess)
					if fullAccess { Text(L10n.BatchEditor.warning).font(.caption).foregroundStyle(Theme.red) }
					else { Text(L10n.BatchEditor.sandbox).font(.caption).foregroundStyle(Theme.dim) }
				}
			}
			.disabled(saving)
			.interactiveDismissDisabled(saving)
			.navigationTitle(L10n.BatchEditor.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(saving)
				}
				ToolbarItem(placement: .topBarTrailing) {
					Button(L10n.BatchEditor.create) {
						guard !saving else { return }
						let draft = request
						saving = true
						Task {
							let result = await model.createBatchProject(draft)
							saving = false
							switch result {
							case .created: dismiss()
							case .failed: error = L10n.BatchEditor.failed
							case .nameTaken: error = L10n.BatchEditor.taken
							}
						}
					}
					.disabled(saving || !model.online || !request.isValid(projects: model.projects))
					.accessibilityIdentifier("batch.create")
				}
			}
			.alert(error ?? "", isPresented: Binding(get: { error != nil }, set: { if !$0 { error = nil } })) {
				Button(L10n.Common.done) { error = nil }
			}
			.task { await model.refreshProjects() }
		}
	}
}
