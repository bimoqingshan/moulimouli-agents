import SwiftUI
import AstraviaKit

struct BatchProjectEditor: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	let project: RemoteBatchProjectSummary?
	@State private var options: BatchOptions?
	@State private var settings: RemoteBatchConfiguration?
	@State private var inherit = false
	@State private var optionsFailed = false
	@State private var timeout = ""
	@State private var patterns = ""
	@State private var name = ""
	@State private var prompt = ""
	@State private var folders: [String] = []
	@State private var concurrency = 1
	@State private var fullAccess = false
	@State private var saving = false
	@State private var error: String?

	init(project: RemoteBatchProjectSummary? = nil) {
		self.project = project
		_name = State(initialValue: project?.name ?? "")
		_prompt = State(initialValue: project?.prompt ?? "")
		_concurrency = State(initialValue: project?.concurrency ?? 1)
		_fullAccess = State(initialValue: project?.executionMode == "full-access")
		_inherit = State(initialValue: project?.executionMode == "inherit")
	}

	private var request: RemoteBatchCreateRequest {
		var config = settings
		config?.timeoutMinutes = Int(timeout) ?? 0
		var seen = Set<String>()
		config?.artifactPatterns = patterns.components(separatedBy: .newlines)
			.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty && seen.insert($0).inserted }
		return RemoteBatchCreateRequest(name: name, prompt: prompt, folders: folders, concurrency: concurrency,
			fullAccess: fullAccess, configuration: config, inheritAccess: inherit)
	}

	private var advanced: Bool { project != nil || model.link.desktop?.batchConfiguration == true }

	private func loadOptions() async {
		await model.refreshProjects()
		guard advanced else { return }
		guard let loaded = await model.loadBatchOptions(for: project) else {
			optionsFailed = true
			return
		}
		options = loaded
		settings = loaded.configuration
		timeout = String(loaded.configuration.timeoutMinutes)
		patterns = loaded.configuration.artifactPatterns.joined(separator: "\n")
	}

	private func submit() {
		guard !saving else { return }
		let draft = request
		saving = true
		Task {
			defer { saving = false }
			if let project {
				if await model.updateBatchProject(project, request: draft) { dismiss() }
				else { error = L10n.BatchEditor.updateFailed }
				return
			}
			switch await model.createBatchProject(draft) {
			case .created: dismiss()
			case .failed: error = L10n.BatchEditor.failed
			case .nameTaken: error = L10n.BatchEditor.taken
			}
		}
	}

	var body: some View {
		let sources = model.projects.filter { $0.canBeBatchSource && $0.cwd != project?.id && options?.sources.contains($0.cwd) != true }
		NavigationStack {
			Form {
				Section {
					TextField(L10n.BatchEditor.name, text: $name)
						.disabled(project != nil)
						.accessibilityIdentifier("batch.name")
					if project == nil && !name.isEmpty && !request.nameIsValid {
						Text(L10n.BatchEditor.invalidName).font(.caption).foregroundStyle(Theme.red)
					}
					TextField(L10n.MouliUI.automationsPromptLabel, text: $prompt, axis: .vertical)
						.lineLimit(2...5)
						.accessibilityIdentifier("batch.prompt")
				} footer: {
					Text(project == nil ? L10n.BatchEditor.intro : L10n.BatchEditor.editHint)
				}
				Section(project == nil ? L10n.BatchEditor.folders : L10n.BatchEditor.append) {
					if sources.isEmpty && project == nil { Text(L10n.BatchEditor.empty).foregroundStyle(Theme.dim) }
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
					if project != nil { Toggle(L10n.BatchEditor.inherit, isOn: $inherit) }
					if !inherit {
						Toggle(L10n.BatchEditor.full, isOn: $fullAccess)
						if fullAccess { Text(L10n.BatchEditor.warning).font(.caption).foregroundStyle(Theme.red) }
						else { Text(L10n.BatchEditor.sandbox).font(.caption).foregroundStyle(Theme.dim) }
					}
				}
				if advanced {
					if let options, let settings = Binding($settings) {
						BatchAdvancedFields(options: options, settings: settings, timeout: $timeout, patterns: $patterns)
					} else if optionsFailed {
						Text(L10n.BatchEditor.optionsFailed).foregroundStyle(Theme.red)
					} else { ProgressView() }
				}
			}
			.disabled(saving || (advanced && options == nil))
			.interactiveDismissDisabled(saving)
			.navigationTitle(project == nil ? L10n.BatchEditor.title : L10n.BatchEditor.edit)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(saving)
				}
				ToolbarItem(placement: .topBarTrailing) {
					Button(project == nil ? L10n.BatchEditor.create : L10n.Common.save, action: submit)
						.disabled(saving || !model.online || (advanced && options == nil) ||
							!request.isValid(projects: model.projects, editing: project != nil))
						.accessibilityIdentifier(project == nil ? "batch.create" : "batch.save")
				}
			}
			.alert(error ?? "", isPresented: Binding(get: { error != nil }, set: { if !$0 { error = nil } })) {
				Button(L10n.Common.done) { error = nil }
			}
			.task { await loadOptions() }
		}
	}
}

private struct BatchAdvancedFields: View {
	let options: BatchOptions
	@Binding var settings: RemoteBatchConfiguration
	@Binding var timeout: String
	@Binding var patterns: String

	var body: some View {
		Section {
			Picker(L10n.BatchEditor.model, selection: $settings.modelKey) {
				Text(L10n.BatchEditor.defaultModel).tag(String?.none)
				ForEach(options.models.keys.sorted(), id: \.self) { key in
					Text("\(options.models[key] ?? key) · \(key)").tag(Optional(key))
				}
			}
			Text(L10n.BatchEditor.timeout).font(.caption)
			TextField(L10n.BatchEditor.timeout, text: $timeout)
				.keyboardType(.numberPad)
				.accessibilityIdentifier("batch.timeout")
				.foregroundStyle((1...10080).contains(Int(timeout) ?? 0) ? Color.primary : Theme.red)
			Toggle(L10n.BatchEditor.notify, isOn: $settings.notifyEnabled)
				.accessibilityIdentifier("batch.notify")
		}
		Section {
			TextField(L10n.BatchEditor.patterns, text: $patterns, axis: .vertical)
				.lineLimit(2...5)
				.autocorrectionDisabled()
				.textInputAutocapitalization(.never)
				.accessibilityIdentifier("batch.patterns")
		} footer: {
			Text(L10n.BatchEditor.patternHint)
		}
		if !options.skills.isEmpty {
			Section {
				DisclosureGroup(L10n.BatchEditor.skills + " · \(settings.skills.count)") {
					ForEach(options.skills.keys.sorted(), id: \.self) { name in
						let selected = settings.skills.contains(name)
						Toggle(options.skills[name] ?? name, isOn: Binding(
							get: { selected },
							set: { checked in
								settings.skills.removeAll { $0 == name }
								if checked { settings.skills.append(name) }
							}
						))
						.disabled(!selected && settings.skills.count >= 8)
						.accessibilityIdentifier("batch.skill.\(name)")
					}
				}
			}
		}
	}
}

struct BatchRecoverySheet: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	let project: RemoteBatchProjectSummary
	let task: RemoteBatchTaskItem?
	let retry: Bool
	@State private var text = ""
	@State private var sending = false
	@State private var failed = false

	private var title: String {
		if task != nil { return L10n.BatchEditor.resumeText }
		return retry ? L10n.BatchEditor.retryFailed : L10n.BatchEditor.resetFailed
	}

	var body: some View {
		NavigationStack {
			Form {
				Text(project.name).font(.headline)
				if project.executionMode == "full-access" { Text(L10n.BatchEditor.warning).foregroundStyle(Theme.red) }
				if project.executionMode == "inherit" { Text(L10n.BatchEditor.inherit).foregroundStyle(Theme.red) }
				if let task {
					Text(task.name)
					TextField(L10n.BatchEditor.instructions, text: $text, axis: .vertical)
						.lineLimit(2...6)
						.accessibilityIdentifier("batch.instructions")
				} else {
					Text(retry ? L10n.BatchEditor.retryWarning : L10n.BatchEditor.resetWarning)
					ForEach(project.tasks.filter { $0.status == "failed" }) { item in Text(item.name) }
				}
				if failed { Text(L10n.BatchEditor.recoverFailed).foregroundStyle(Theme.red) }
				Button(task == nil ? title : L10n.MouliUI.batchResume, role: task == nil ? .destructive : nil) {
					guard !sending else { return }
					let action: BatchRecovery = task.map { .resume($0, text) } ?? (retry ? .retry : .reset)
					sending = true
					Task {
						let accepted = await model.recoverBatch(project, action: action)
						sending = false
						if accepted { dismiss() } else { failed = true }
					}
				}
				.accessibilityIdentifier("batch.confirmRecovery")
				.disabled(!model.online || failed || (task != nil && text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
			}
			.disabled(sending)
			.interactiveDismissDisabled(sending)
			.navigationTitle(title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(sending)
				}
			}
		}
	}
}

struct BatchProjectActions: View {
	let project: RemoteBatchProjectSummary
	@State private var editing: RemoteBatchProjectSummary?
	@State private var recovering: RemoteBatchProjectSummary?
	@State private var retry = false

	var body: some View {
		ViewThatFits(in: .horizontal) {
			HStack { actions }
			VStack(alignment: .leading) { actions }
		}
		.buttonStyle(.borderless)
		.font(.footnote)
		.sheet(item: $editing) { BatchProjectEditor(project: $0) }
		.sheet(item: $recovering) { BatchRecoverySheet(project: $0, task: nil, retry: retry) }
	}

	@ViewBuilder private var actions: some View {
		Button(L10n.BatchEditor.edit) { editing = project }
			.accessibilityIdentifier("batch.edit.\(project.id)")
		if project.tasks.contains(where: { $0.status == "failed" }) {
			Button(L10n.BatchEditor.retryFailed) { retry = true; recovering = project }
				.accessibilityIdentifier("batch.retryFailed.\(project.id)")
			Button(L10n.BatchEditor.resetFailed) { retry = false; recovering = project }
				.accessibilityIdentifier("batch.resetFailed.\(project.id)")
		}
	}
}

struct BatchResumeActions: View {
	@Environment(AppModel.self) private var model
	let project: RemoteBatchProjectSummary
	let task: RemoteBatchTaskItem
	@State private var reviewing: RemoteBatchProjectSummary?

	var body: some View {
		Menu(L10n.MouliUI.batchResume) {
			Button(L10n.MouliUI.batchResume) {
				Task { _ = await model.runBatchAction(action: "resume_task", projectId: project.id, taskId: task.id) }
			}
			Button(L10n.BatchEditor.resumeText) { reviewing = project }
		}
		.accessibilityIdentifier("batch.resume.\(task.id)")
		.sheet(item: $reviewing) { BatchRecoverySheet(project: $0, task: task, retry: false) }
	}
}
