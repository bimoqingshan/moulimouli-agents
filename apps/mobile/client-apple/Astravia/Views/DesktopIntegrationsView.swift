import AstraviaKit
import SwiftUI

private extension IntegrationKind {
	var title: String {
		switch self {
		case .plugin: L10n.Integrations.plugins
		case .mcp: L10n.Integrations.mcp
		case .provider: L10n.Integrations.providers
		}
	}

	var testTitle: String {
		switch self {
		case .plugin: L10n.Integrations.reload
		case .mcp: L10n.Integrations.discover
		case .provider: L10n.Integrations.test
		}
	}
}

struct DesktopIntegrationsView: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var kind = IntegrationKind.plugin
	@State private var catalog: RemoteIntegrationCatalog?
	@State private var editor: DesktopIntegrationDraft?
	@State private var removing: RemoteIntegrationItem?
	@State private var busy = false
	@State private var notice: String?
	@State private var loadFailed = false

	private var available: Bool { model.online && model.link.desktop?.desktopIntegrations == true }

	var body: some View {
		List {
			if !available {
				Text(L10n.DesktopSettings.unavailable)
			} else if let catalog {
				Section {
					Picker(L10n.Integrations.title, selection: $kind) {
						ForEach(IntegrationKind.allCases, id: \.self) { value in
							Text(value.title).tag(value)
						}
					}
					.pickerStyle(.segmented)
					if kind == .plugin {
						Button(L10n.Integrations.install, systemImage: "arrow.down.circle") { perform(.installPlugin) }
					} else {
						Button(kind == .mcp ? L10n.Integrations.addMCP : L10n.Integrations.addProvider, systemImage: "plus") {
							editor = DesktopIntegrationDraft(kind: kind)
						}
						.accessibilityIdentifier("integrations.add.\(kind.rawValue)")
					}
					Button(L10n.Integrations.configure, systemImage: "desktopcomputer") { perform(.configure(kind)) }
				} footer: {
					Text(L10n.Integrations.approval)
				}

				let items = catalog.items.filter { $0.kind == kind }
				if items.isEmpty { Text(L10n.Integrations.empty).foregroundStyle(Theme.dim) }
				ForEach(items) { item in
					Section { row(item) }
				}
			} else if loadFailed {
				Text(L10n.DesktopSettings.failed).foregroundStyle(Theme.red)
				Button(L10n.Common.retry) { Task { await refresh() } }
			} else {
				ProgressView(L10n.DesktopSettings.loading)
			}
		}
		.disabled(busy)
		.overlay {
			if busy && catalog != nil {
				ProgressView(L10n.DesktopSettings.wait).padding().background(.regularMaterial, in: .rect(cornerRadius: 16))
			}
		}
		.navigationTitle(L10n.Integrations.title)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			Button(L10n.Integrations.refresh, systemImage: "arrow.clockwise") { Task { await refresh() } }
				.disabled(!available || busy)
		}
		.task(id: available) { if available { await refresh() } }
		.onChange(of: model.desktop?.pairingId) { _, _ in
			editor = nil
			dismiss()
		}
		.sheet(item: $editor) { draft in
			if let catalog {
				IntegrationEditor(draft: draft, catalog: catalog) {
					editor = nil
					Task { await refresh() }
				}
			}
		}
		.alert(removing?.name ?? "", isPresented: Binding(get: { removing != nil }, set: { if !$0 { removing = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Integrations.remove, role: .destructive) {
				if let removing { perform(.remove(removing)) }
			}
		} message: {
			Text(L10n.Integrations.removeWarning)
		}
		.alert(L10n.Integrations.title, isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
			Button(L10n.Common.close) {}
		} message: {
			Text(notice ?? "")
		}
	}

	@ViewBuilder private func row(_ item: RemoteIntegrationItem) -> some View {
		let meta = [item.id, item.type, item.version].compactMap { $0 }.joined(separator: " · ")
		VStack(alignment: .leading, spacing: 4) {
			Text(verbatim: item.name).font(.headline)
			Text(verbatim: meta).font(.caption).foregroundStyle(Theme.dim)
			if let models = item.models, !models.isEmpty {
				Text(verbatim: models.joined(separator: ", ")).font(.subheadline).foregroundStyle(Theme.dim)
			}
			if let selected = item.defaultModel {
				Label("\(L10n.Integrations.current) · \(selected)", systemImage: "checkmark.circle")
					.font(.caption).foregroundStyle(Theme.blue)
			}
		}
		Toggle(L10n.Integrations.enabled, isOn: Binding(
			get: { item.enabled }, set: { enabled in perform(.setEnabled(item, enabled)) }
		))
		.disabled(!item.toggleable)
		.accessibilityIdentifier("integrations.enabled.\(item.id)")
		if item.kind == .provider, item.enabled, let models = item.models, !models.isEmpty {
			Menu(L10n.Integrations.setDefault) {
				ForEach(models, id: \.self) { key in
					Button(key) { perform(.setDefault(item, model: key)) }
						.disabled(item.defaultModel == key)
				}
			}
		}
		HStack {
			Button(item.kind.testTitle) { perform(.test(item)) }
				.disabled(!item.canTest)
				.accessibilityIdentifier("integrations.test.\(item.id)")
			Spacer()
			if item.canEdit {
				Button(L10n.Scheduled.edit) { editor = DesktopIntegrationDraft(kind: kind, original: item) }
					.accessibilityIdentifier("integrations.edit.\(item.id)")
			}
			Menu {
				Button(L10n.Integrations.configure, systemImage: "desktopcomputer") {
					perform(.configure(item.kind, id: item.id))
				}
				if item.removable {
					Button(L10n.Integrations.remove, systemImage: "trash", role: .destructive) { removing = item }
				}
			} label: {
				Image(systemName: "ellipsis.circle").frame(minWidth: 44, minHeight: 44)
			}
			.accessibilityLabel(L10n.Integrations.actions)
		}
		.buttonStyle(.borderless)
	}

	private func refresh() async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		await readCatalog()
	}

	private func readCatalog() async {
		loadFailed = false
		do {
			catalog = try await model.desktopIntegrations()
		} catch {
			catalog = nil
			loadFailed = true
		}
	}

	private func perform(_ action: DesktopIntegrationAction) {
		guard !busy, let catalog else { return }
		busy = true
		Task {
			defer { busy = false }
			do throws(DesktopSettingsIssue) {
				let result = try await model.manageDesktopIntegration(action, in: catalog)
				switch result {
				case .changed:
					if case .configure = action { notice = L10n.Integrations.opened }
					await readCatalog()
				case let .tested(ok, count):
					guard ok else { notice = L10n.Integrations.failed; return }
					switch kind {
					case .plugin:
						notice = L10n.Integrations.reloaded
						await readCatalog()
					case .mcp:
						notice = count.map { "\(L10n.Integrations.tools) · \($0)" } ?? L10n.Integrations.discovered
					case .provider: notice = L10n.Integrations.reachable
					}
				}
			} catch {
				notice = error.message
			}
		}
	}
}

private struct IntegrationEditor: View {
	@State var draft: DesktopIntegrationDraft
	let catalog: RemoteIntegrationCatalog
	let saved: () -> Void
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var busy = false
	@State private var problem: DesktopSettingsIssue?

	var body: some View {
		NavigationStack {
			Form {
				Section {
					if draft.original == nil {
						TextField(L10n.Integrations.identifier, text: $draft.id)
							.accessibilityIdentifier("integrations.id")
					} else {
						LabeledContent(L10n.Integrations.identifier, value: draft.id)
					}
					if draft.kind == .provider {
						TextField(L10n.Integrations.name, text: $draft.name)
							.accessibilityIdentifier("integrations.name")
					}
					Picker(L10n.Integrations.type, selection: $draft.type) {
						ForEach(draft.kind.types, id: \.self) { value in Text(verbatim: value).tag(value) }
					}
					.disabled(draft.kind == .mcp && draft.original != nil)
					if draft.urlEditable {
						TextField(draft.original == nil ? L10n.Integrations.url : L10n.Integrations.keepURL, text: $draft.url)
							.keyboardType(.URL)
							.accessibilityIdentifier("integrations.url")
					}
				} footer: {
					Text(draft.urlEditable ? L10n.Integrations.urlHint : L10n.Integrations.locked)
				}
				if draft.kind == .provider {
					Section {
						TextField(L10n.Integrations.models, text: $draft.models, axis: .vertical)
							.lineLimit(3...12)
							.accessibilityIdentifier("integrations.models")
					} header: {
						Text(L10n.Integrations.models)
					} footer: {
						if let current = draft.original?.defaultModel, !draft.modelIDs.contains(current) {
							Text(L10n.Integrations.clearsDefault).foregroundStyle(Theme.red)
						}
					}
				} else {
					Section(L10n.Integrations.timeout) {
						TextField(L10n.Integrations.timeout, text: $draft.timeout).keyboardType(.numberPad)
					}
				}
				if let issue = draft.problem(in: catalog) {
					Text(hint(issue)).font(.footnote).foregroundStyle(Theme.dim)
				}
				if let problem {
					Text(problem.message).foregroundStyle(Theme.red)
				}
				Section {
					Button(L10n.Common.save) { Task { await save() } }
						.disabled(!model.online || draft.problem(in: catalog) != nil || problem == .conflict)
						.accessibilityIdentifier("integrations.save")
				} footer: {
					Text(L10n.DesktopSettings.approval)
				}
			}
			.disabled(busy)
			.interactiveDismissDisabled(busy)
			.overlay {
				if busy { ProgressView(L10n.DesktopSettings.wait).padding().background(.regularMaterial, in: .rect(cornerRadius: 16)) }
			}
			.textInputAutocapitalization(.never)
			.autocorrectionDisabled()
			.navigationTitle(draft.kind.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { dismiss() }
				}
			}
		}
	}

	private func hint(_ issue: DesktopIntegrationDraft.Problem) -> String {
		switch issue {
		case .id: draft.kind == .mcp ? L10n.Integrations.mcpID : L10n.Integrations.providerID
		case .name: L10n.Integrations.nameHint
		case .mismatch: L10n.DesktopSettings.conflict
		case .url: L10n.Integrations.urlHint
		case .timeout: L10n.Integrations.timeoutHint
		case .models: L10n.Integrations.modelsHint
		}
	}

	private func save() async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		do {
			_ = try await model.manageDesktopIntegration(.save(draft), in: catalog)
			saved()
		} catch {
			problem = error
		}
	}
}
