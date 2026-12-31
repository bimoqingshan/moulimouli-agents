import AstraviaKit
import SwiftUI

private extension SessionDiagnostics.Tool.Status {
	var title: String {
		switch self {
		case .pending: L10n.Diagnostics.pending
		case .ok: L10n.Diagnostics.ok
		case .error: L10n.Diagnostics.error
		}
	}
}

struct SessionDiagnosticsSheet: View {
	let sessionId: String
	private enum Tab { case requests, tools, workflows }
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var report: SessionDiagnostics?
	@State private var tab = Tab.requests
	@State private var filter: SessionDiagnostics.Tool.Status?
	@State private var busy = false
	@State private var failed = false
	@State private var stopping: SessionDiagnostics.Workflow?
	@State private var interruptionFailed = false

	private var available: Bool { model.online && model.link.desktop?.sessionDiagnostics == true }

	var body: some View {
		NavigationStack {
			List {
				if !available {
					Text(L10n.DesktopSettings.unavailable)
				} else {
					if failed || interruptionFailed {
						Text(interruptionFailed ? L10n.Diagnostics.stopFailed : L10n.Diagnostics.failed).foregroundStyle(Theme.red)
						Button(L10n.Common.retry) { Task { await refresh() } }
					}
					if let report {
						Picker(L10n.Diagnostics.title, selection: $tab) {
							Text(L10n.Diagnostics.requests).tag(Tab.requests)
							Text(L10n.Diagnostics.tools).tag(Tab.tools)
							Text(L10n.Diagnostics.workflows).tag(Tab.workflows)
						}
						.pickerStyle(.segmented)
						.accessibilityIdentifier("diagnostics.tabs")
						switch tab {
						case .requests: requests(report)
						case .tools: tools(report)
						case .workflows: workflows(report)
						}
					} else if busy { ProgressView() }
				}
			}
			.refreshable { await refresh() }
			.navigationTitle(L10n.Diagnostics.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) { Button(L10n.Common.close) { dismiss() } }
				ToolbarItem(placement: .primaryAction) {
					Button(L10n.Integrations.refresh, systemImage: "arrow.clockwise") { Task { await refresh() } }
						.disabled(busy || !available)
						.accessibilityIdentifier("diagnostics.refresh")
				}
			}
			.alert(L10n.Diagnostics.interrupt, isPresented: Binding(
				get: { stopping != nil }, set: { if !$0 { stopping = nil } }
			), presenting: stopping) { workflow in
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.Diagnostics.interrupt, role: .destructive) {
					Task { await refresh(interrupt: workflow.id) }
				}
			} message: { workflow in Text(verbatim: workflow.title) }
			.task(id: available) { if available { await refresh() } }
			.onChange(of: model.desktop?.pairingId) { _, _ in dismiss() }
		}
	}

	private func refresh(interrupt: String? = nil) async {
		guard !busy else { return }
		busy = true
		failed = false
		interruptionFailed = false
		defer { busy = false }
		if let interrupt {
			let sent = await model.runSessionActivityAction(sessionId: sessionId, action: "interrupt_subagent", taskId: interrupt)
			interruptionFailed = !sent
		}
		do { report = try await model.sessionDiagnostics(sessionId) }
		catch { failed = true }
	}

	private func summary(_ total: Int, shown: Int, description: String) -> some View {
		VStack(alignment: .leading, spacing: 5) {
			LabeledContent(L10n.Diagnostics.total, value: String(total))
			Text(description).foregroundStyle(Theme.dim).font(.caption)
			if shown < total { Text(L10n.Diagnostics.recent).foregroundStyle(Theme.dim).font(.caption) }
			if shown == 0 { Text(L10n.Diagnostics.empty).foregroundStyle(Theme.dim) }
		}
	}

	@ViewBuilder private func requests(_ data: SessionDiagnostics) -> some View {
		summary(data.requestCount, shown: data.requests.count, description: L10n.Diagnostics.history)
		ForEach(data.requests.indices, id: \.self) { index in
			let request = data.requests[index]
			VStack(alignment: .leading, spacing: 6) {
				Text(verbatim: "\(request.provider) · \(request.model)").font(.headline)
				Text(time(request.at)).font(.caption).foregroundStyle(Theme.dim)
				LabeledContent(L10n.Diagnostics.input, value: String(request.inputTokens))
				LabeledContent(L10n.Diagnostics.output, value: String(request.outputTokens))
				LabeledContent(L10n.Diagnostics.cacheRead, value: String(request.cacheRead))
				LabeledContent(L10n.Diagnostics.cacheWrite, value: String(request.cacheWrite))
				if !request.stopReason.isEmpty { LabeledContent(L10n.Diagnostics.stop, value: status(request.stopReason)) }
			}
			.font(.subheadline)
		}
	}

	@ViewBuilder private func tools(_ data: SessionDiagnostics) -> some View {
		summary(data.toolCount, shown: data.tools.count, description: L10n.Diagnostics.history)
		Picker(L10n.Diagnostics.filter, selection: $filter) {
			Text(L10n.MouliUI.searchTabAll).tag(SessionDiagnostics.Tool.Status?.none)
			ForEach(SessionDiagnostics.Tool.Status.allCases, id: \.self) { state in
				Text(state.title).tag(Optional(state))
			}
		}
		.accessibilityIdentifier("diagnostics.filter")
		let tools = data.filteredTools(filter)
		if tools.isEmpty && !data.tools.isEmpty { Text(L10n.Diagnostics.noMatches).foregroundStyle(Theme.dim) }
		ForEach(tools.indices, id: \.self) { index in
			let item = tools[index]
			VStack(alignment: .leading, spacing: 5) {
				LabeledContent(item.name, value: item.status.title)
					.foregroundStyle(item.status == .error ? Theme.red : Theme.ink)
				Text(verbatim: item.id).font(.caption.monospaced()).foregroundStyle(Theme.dim)
				HStack {
					Text(time(item.at))
					if let duration = item.durationMs { Text("\(duration.formatted()) \(L10n.Diagnostics.ms)") }
				}
				.font(.caption).foregroundStyle(Theme.dim)
			}
			.accessibilityIdentifier("diagnostics.tool.\(item.id)")
		}
	}

	@ViewBuilder private func workflows(_ data: SessionDiagnostics) -> some View {
		if data.workflowsAvailable {
			summary(data.workflowCount, shown: data.workflows.count, description: L10n.Diagnostics.live)
			ForEach(data.workflows) { item in
				VStack(alignment: .leading, spacing: 5) {
					LabeledContent(item.title, value: status(item.status))
					if let done = item.done, let total = item.total {
						LabeledContent(L10n.Diagnostics.progress, value: "\(done) / \(total)")
					}
					if item.running && model.link.desktop?.activity == true {
						Button(L10n.Diagnostics.interrupt, role: .destructive) { stopping = item }
							.disabled(busy || failed)
							.accessibilityIdentifier("diagnostics.stop.\(item.id)")
					}
				}
			}
		} else { Text(L10n.Diagnostics.unavailable).foregroundStyle(Theme.dim) }
	}

	private func status(_ value: String) -> String {
		switch value {
		case "stop", "completed": L10n.Scheduled.success
		case "length": L10n.Diagnostics.length
		case "toolUse": L10n.Diagnostics.called
		case "error", "failed": L10n.Scheduled.failed
		case "aborted", "interrupted": L10n.Scheduled.aborted
		case "pending", "queued": L10n.Diagnostics.queued
		case "running": L10n.Activity.running
		default: value
		}
	}

	private func time(_ milliseconds: Double) -> String {
		Date(timeIntervalSince1970: milliseconds / 1_000).formatted(date: .abbreviated, time: .standard)
	}
}
