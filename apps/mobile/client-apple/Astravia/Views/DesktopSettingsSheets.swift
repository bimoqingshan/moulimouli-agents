import AstraviaKit
import SwiftUI

/// Both editors keep unsaved changes on cancellation, and require an explicit reload after a conflict.
private struct DesktopSettingsSheet<Settings: Equatable, Fields: View>: View {
	let title: String
	let loading: String
	let load: () async throws(DesktopSettingsIssue) -> Settings
	let save: (Settings) async throws(DesktopSettingsIssue) -> Settings
	let valid: (Settings) -> Bool
	@ViewBuilder let fields: (Binding<Settings>, Binding<Bool>) -> Fields
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var draft: Settings?
	@State private var original: Settings?
	@State private var busy = false
	@State private var problem: DesktopSettingsIssue?

	var body: some View {
		NavigationStack {
			Form {
				if let problem {
					Section {
						Text(problem.message).foregroundStyle(Theme.red)
						Button(draft == nil ? L10n.Common.retry : L10n.DesktopSettings.reload) {
							Task { await reload() }
						}
					}
				}
				if let value = Binding($draft) {
					fields(value, $busy)
					Section {
						Text(L10n.DesktopSettings.approval).font(.footnote).foregroundStyle(Theme.dim)
					}
				}
			}
			.disabled(busy || !model.online)
			.overlay {
				if busy || !model.online {
					ProgressView(!model.online ? L10n.Common.offline : draft == nil ? loading : L10n.DesktopSettings.wait)
						.padding().background(.regularMaterial, in: .rect(cornerRadius: 16))
				}
			}
			.navigationTitle(title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { dismiss() }
				}
				ToolbarItem(placement: .confirmationAction) {
					Button(L10n.Common.save) {
						if let draft { Task { await submit(draft) } }
					}
					.disabled(busy || !model.online || draft == original || draft.map(valid) != true || problem == .conflict)
					.accessibilityIdentifier("desktop.settings.save")
				}
			}
			.task { await reload() }
			.onChange(of: model.desktop?.pairingId) { _, _ in dismiss() }
		}
	}

	private func reload() async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		do {
			let latest = try await load()
			draft = latest
			original = latest
			problem = nil
		} catch {
			problem = error
		}
	}

	private func submit(_ settings: Settings) async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		do {
			_ = try await save(settings)
			dismiss()
		} catch {
			problem = error
		}
	}
}

struct KnowledgeSettingsSheet: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		DesktopSettingsSheet(
			title: L10n.KnowledgeSettings.title, loading: L10n.DesktopSettings.loading,
			load: model.knowledgeSettings, save: model.saveKnowledgeSettings, valid: { $0.isValid }
		) { draft, busy in
			KnowledgeSettingsFields(draft: draft, busy: busy)
		}
	}
}

private struct KnowledgeSettingsFields: View {
	@Environment(AppModel.self) private var model
	@Binding var draft: RemoteKnowledgeSettings
	@Binding var busy: Bool
	@State private var testResult: String?

	var body: some View {
		Section {
			Toggle(L10n.KnowledgeSettings.enable, isOn: $draft.enabled)
				.accessibilityIdentifier("knowledge.settings.enabled")
			Picker(L10n.KnowledgeSettings.interval, selection: $draft.intervalMinutes) {
				ForEach(RemoteKnowledgeSettings.intervals, id: \.self) { minutes in
					Text(minutes == 0 ? L10n.KnowledgeSettings.manual : "\(minutes) \(L10n.KnowledgeSettings.minutes)").tag(minutes)
				}
			}
			Picker(L10n.KnowledgeSettings.concurrency, selection: $draft.concurrency) {
				ForEach(RemoteKnowledgeSettings.concurrencyOptions, id: \.self) { count in
					Text(verbatim: String(count)).tag(count)
				}
			}
		} footer: {
			Text(L10n.KnowledgeSettings.scope)
		}
		Section {
			Picker(L10n.KnowledgeSettings.model, selection: Binding(get: { draft.modelKey }, set: { key in
				if draft.modelKey != key {
					draft.modelKey = key
					draft.reasoningLevel = ""
					testResult = nil
				}
			})) {
				Text(L10n.KnowledgeSettings.none).tag("")
				if !draft.modelKey.isEmpty, draft.selectedModel == nil {
					Text(verbatim: draft.modelKey).tag(draft.modelKey)
				}
				ForEach(draft.models) { option in
					Text(verbatim: "\(option.name) · \(option.key)").tag(option.key)
				}
			}
			.accessibilityIdentifier("knowledge.settings.model")
			.onChange(of: draft.revision) { _, _ in testResult = nil }
			if let option = draft.selectedModel, !option.thinkingLevels.isEmpty || !draft.reasoningLevel.isEmpty {
				Picker(L10n.KnowledgeSettings.reasoning, selection: $draft.reasoningLevel) {
					Text(L10n.KnowledgeSettings.automatic).tag("")
					if !draft.reasoningLevel.isEmpty, !option.thinkingLevels.contains(draft.reasoningLevel) {
						Text(verbatim: draft.reasoningLevel).tag(draft.reasoningLevel)
					}
					ForEach(option.thinkingLevels, id: \.self) { level in Text(L10n.Chat.level(level)).tag(level) }
				}
			}
			if !draft.isValid {
				Text(L10n.KnowledgeSettings.unavailable).foregroundStyle(Theme.red)
			}
			Button(L10n.KnowledgeSettings.test) { Task { await test() } }
				.disabled(draft.selectedModel == nil)
				.accessibilityIdentifier("knowledge.settings.test")
			if let testResult { Text(testResult) }
		} footer: {
			Text(L10n.KnowledgeSettings.cost)
		}
	}

	private func test() async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		do {
			let ok = try await model.testKnowledgeModel(draft.modelKey)
			testResult = ok ? L10n.KnowledgeSettings.passed : L10n.KnowledgeSettings.failed
		} catch {
			testResult = error.message
		}
	}
}

struct TaskNotificationsSheet: View {
	let task: RemoteAutomationTask
	@Environment(AppModel.self) private var model

	var body: some View {
		DesktopSettingsSheet(
			title: L10n.TaskNotifications.title, loading: L10n.TaskNotifications.loading,
			load: { () async throws(DesktopSettingsIssue) in try await model.automationNotifications(task.id) },
			save: model.saveAutomationNotifications, valid: { $0.isValid }
		) { draft, _ in
			TaskNotificationFields(name: task.name, draft: draft)
		}
	}
}

private struct TaskNotificationFields: View {
	let name: String
	@Binding var draft: RemoteAutomationNotifications

	var body: some View {
		Section(name) {
			Toggle(L10n.TaskPolicy.claw, isOn: $draft.notifyClaw)
				.accessibilityIdentifier("automation.notifications.claw")
		}
		Section {
			ForEach(draft.webhooks) { hook in
				let selected = draft.webhookIds.contains(hook.id)
				Toggle(isOn: Binding(get: { selected }, set: { checked in
					if checked { draft.webhookIds.append(hook.id) }
					else { draft.webhookIds.removeAll { $0 == hook.id } }
				})) {
					Text(verbatim: hook.name)
					if !hook.enabled { Text(L10n.TaskNotifications.disabled).font(.caption) }
				}
				.disabled(!hook.enabled && !selected)
				.accessibilityIdentifier("automation.notifications.webhook.\(hook.id)")
			}
			if draft.webhooks.isEmpty { Text(L10n.TaskNotifications.empty).foregroundStyle(Theme.dim) }
			if !draft.missingIds.isEmpty {
				Button(L10n.TaskNotifications.removeMissing, role: .destructive) {
					let missing = Set(draft.missingIds)
					draft.webhookIds.removeAll { missing.contains($0) }
				}
			}
		} header: {
			Text(L10n.TaskNotifications.destinations)
		} footer: {
			Text(L10n.TaskNotifications.delivery)
		}
		if !draft.webhookIds.isEmpty {
			Section {
				Picker(L10n.TaskNotifications.event, selection: $draft.when) {
					Text(L10n.TaskPolicy.always).tag(RemoteAutomationPolicy.Delivery.always)
					Text(L10n.TaskPolicy.success).tag(RemoteAutomationPolicy.Delivery.success)
					Text(L10n.TaskPolicy.failure).tag(RemoteAutomationPolicy.Delivery.failure)
				}
				.accessibilityIdentifier("automation.notifications.when")
				TextField(L10n.TaskNotifications.template, text: $draft.template, axis: .vertical)
					.lineLimit(3...12)
					.textInputAutocapitalization(.never)
					.autocorrectionDisabled()
					.accessibilityIdentifier("automation.notifications.template")
				if draft.template.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
					Button(L10n.TaskNotifications.useTemplate) {
						draft.template = L10n.TaskNotifications.defaultTemplate
					}
				}
				if draft.template.utf16.count > RemoteAutomationNotifications.templateLimit {
					Text(L10n.TaskNotifications.limit).foregroundStyle(Theme.red)
				}
			} footer: {
				Text(L10n.TaskNotifications.variables)
			}
		}
	}
}
