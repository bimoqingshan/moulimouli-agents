import AstraviaKit
import SwiftUI

struct ApprovalInboxView: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss

	var body: some View {
		let inbox = model.approvals
		NavigationStack {
			List {
				if !model.online {
					Text(L10n.Common.offline)
				} else if model.link.desktop?.approvals != true {
					Text(L10n.Approvals.setup)
				} else if inbox.problem != nil {
					Text(L10n.Approvals.loadError)
					Button(L10n.Common.retry) { Task { await inbox.refresh() } }
				} else if inbox.items.isEmpty {
					if inbox.loading { ProgressView() } else { Text(L10n.Approvals.empty) }
				} else {
					Text(L10n.Approvals.safety).font(.footnote).foregroundStyle(Theme.dim)
					ForEach(inbox.items) { item in
						ApprovalSection(item: item, inbox: inbox)
					}
				}
			}
			.navigationTitle(L10n.Approvals.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { dismiss() }
				}
			}
			.refreshable { await inbox.refresh() }
			.task { await inbox.refresh() }
		}
	}
}

private struct ApprovalSection: View {
	let item: RemoteApproval
	let inbox: ApprovalInbox
	@State private var answers: [String: JSONValue]
	@State private var problem: String?

	init(item: RemoteApproval, inbox: ApprovalInbox) {
		self.item = item
		self.inbox = inbox
		_answers = State(initialValue: item.defaults)
	}

	private var heading: String {
		switch item.kind {
		case .sandbox: L10n.Approvals.sandbox
		case .mcp: L10n.Approvals.mcp
		case .action: L10n.Approvals.action
		}
	}

	var body: some View {
		Section(heading) {
			VStack(alignment: .leading, spacing: 6) {
				if !item.title.isEmpty { Text(item.title).font(.headline) }
				if let title = item.sessionTitle { Text(title).foregroundStyle(Theme.dim) }
				if let message = item.message { Text(message) }
			}
			.textSelection(.enabled)
			if let expires = item.expiresAt {
				LabeledContent(L10n.Approvals.expires) {
					Text(Date(timeIntervalSince1970: expires / 1000), style: .time)
				}
			}
			if item.desktopOnly == true {
				Text(L10n.Approvals.desktopOnly).foregroundStyle(Theme.dim)
			} else {
				if let scope = item.scope { LabeledContent(L10n.Approvals.scope, value: scope) }
				if let target = item.target { LabeledContent(L10n.Approvals.target, value: target).textSelection(.enabled) }
				if let details = item.details {
					Text(details).font(.system(.footnote, design: .monospaced)).textSelection(.enabled)
				}
				ForEach(item.fields ?? [], id: \.key) { field in
					ApprovalFieldEditor(field: field, value: $answers[field.key])
				}
				if let problem { Text(problem).foregroundStyle(.red).font(.footnote) }
				HStack {
					Button(L10n.Approvals.deny, role: .destructive) { submit(false) }
						.buttonStyle(.bordered)
					Spacer()
					if inbox.sending == item.id { ProgressView() }
					Button(item.kind == .mcp ? L10n.Approvals.submit : L10n.Approvals.approve) { submit(true) }
						.buttonStyle(.borderedProminent).tint(Theme.blue)
				}
				.disabled(inbox.loading || inbox.sending != nil)
			}
		}
	}

	private func submit(_ allow: Bool) {
		problem = nil
		Task {
			do { try await inbox.respond(item, allow: allow, values: answers) }
			catch ApprovalProblem.invalid { problem = L10n.Approvals.invalid }
			catch { problem = L10n.Approvals.sendError }
		}
	}
}

private struct ApprovalFieldEditor: View {
	let field: RemoteApproval.Field
	@Binding var value: JSONValue?

	var body: some View {
		VStack(alignment: .leading, spacing: 8) {
			HStack {
				Text(field.title).font(.subheadline.bold())
				if field.required { Text(L10n.Approvals.required).foregroundStyle(Theme.dim).font(.caption) }
			}
			if let hint = field.description { Text(hint).font(.footnote) }
			if let bounds = field.bounds { LabeledContent(L10n.Approvals.range, value: bounds).font(.caption) }
			switch field.kind {
			case .boolean:
				Picker(field.title, selection: Binding(get: { value?.boolValue }, set: { value = $0.map(JSONValue.bool) })) {
					Text(L10n.Approvals.unset).tag(nil as Bool?)
					Text(L10n.Approvals.yes).tag(true as Bool?)
					Text(L10n.Approvals.no).tag(false as Bool?)
				}.labelsHidden().pickerStyle(.segmented)
			case .singleSelect:
				Picker(field.title, selection: Binding(get: { value?.stringValue }, set: { value = $0.map(JSONValue.string) })) {
					Text(L10n.Approvals.unset).tag(nil as String?)
					ForEach(field.options ?? [], id: \.value) { option in
						Text(option.label).tag(option.value as String?)
					}
				}.labelsHidden()
			case .multiSelect:
				ForEach(field.options ?? [], id: \.value) { option in
					Toggle(option.label, isOn: Binding(get: {
						value?.arrayValue?.contains(.string(option.value)) == true
					}, set: { selected in
						var current = (value?.arrayValue ?? []).filter { $0 != .string(option.value) }
						if selected { current.append(.string(option.value)) }
						value = .array(current)
					}))
				}
			case .string, .integer, .number:
				TextField(field.format ?? field.title, text: Binding(get: {
					value?.stringValue ?? value?.serialized() ?? ""
				}, set: { value = .string($0) }), axis: .vertical)
				.autocorrectionDisabled()
				.textInputAutocapitalization(.never)
				.textFieldStyle(.roundedBorder)
			}
		}
	}
}
