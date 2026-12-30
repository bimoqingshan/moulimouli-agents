import AstraviaKit
import SwiftUI

struct ToolOutputView: View {
	let sessionId: String
	private enum Source {
		case tool(ToolCard)
		case command(String)
	}
	private let source: Source

	init(sessionId: String, tool: ToolCard) {
		self.sessionId = sessionId
		source = .tool(tool)
	}

	init(sessionId: String, taskId: String) {
		self.sessionId = sessionId
		source = .command(taskId)
	}

	private var title: String {
		switch source {
		case let .tool(tool): tool.toolName
		case .command: L10n.TaskOutput.title
		}
	}

	private var isCommand: Bool {
		if case .command = source { return true }
		return false
	}

	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var output: ToolOutput?
	@State private var failure: ToolOutputProblem?
	@State private var attempt = 0
	@State private var query = ""
	@State private var rows: [String]?
	@State private var copied = false
	@State private var refreshing = false
	@State private var revision = 0

	var body: some View {
		NavigationStack {
			Group {
				if let output {
					VStack(spacing: 0) {
						if refreshing { ProgressView().padding(.vertical, 4) }
						if failure != nil {
							Text(L10n.TaskOutput.stale).font(.footnote).foregroundStyle(.secondary).padding(8)
						}
						if output.text.isEmpty {
							ContentUnavailableView(isCommand ? L10n.TaskOutput.empty : L10n.ToolOutput.empty, systemImage: "doc")
						} else {
							results(output)
								.id(revision)
								.searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: L10n.ToolOutput.search)
								.toolbar {
									ToolbarItem(placement: .topBarTrailing) {
										Button(copied ? L10n.Chat.copied : L10n.ToolOutput.copy, systemImage: copied ? "checkmark" : "doc.on.doc") {
											UIPasteboard.general.string = output.text
											copied = true
										}
										.accessibilityIdentifier("tool.output.copy")
									}
								}
						}
					}
				} else if let failure {
					ContentUnavailableView {
						Label(title, systemImage: "exclamationmark.triangle")
					} description: {
						Text(message(failure))
					} actions: {
						if failure != .tooLarge { Button(L10n.Common.retry) { attempt += 1 } }
					}
				} else {
					ProgressView()
				}
			}
			.navigationTitle(title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				if isCommand, output != nil {
					ToolbarItem(placement: .topBarTrailing) {
						Button(L10n.TaskOutput.refresh, systemImage: "arrow.clockwise") { attempt += 1 }
							.disabled(refreshing || !model.online)
							.accessibilityIdentifier("task.output.refresh")
					}
				}
				ToolbarItem(placement: .cancellationAction) { Button(L10n.Common.close) { dismiss() } }
			}
			.task(id: attempt) {
				failure = nil
				refreshing = true
				defer { refreshing = false }
				do {
					let next = switch source {
					case let .tool(tool): try await model.toolOutput(sessionId, tool: tool)
					case let .command(id): try await model.taskOutput(sessionId, taskId: id)
					}
					guard !Task.isCancelled else { return }
					rows = nil
					copied = false
					revision += 1
					output = next
				} catch { failure = error as? ToolOutputProblem ?? .unavailable }
			}
		}
	}

	private func results(_ output: ToolOutput) -> some View {
		Group {
			if let rows {
				if rows.isEmpty {
					ContentUnavailableView(L10n.ToolOutput.none, systemImage: "magnifyingglass")
				} else {
					ScrollView {
						LazyVStack(alignment: .leading, spacing: query.isEmpty ? 0 : 10) {
							ForEach(rows.indices, id: \.self) { index in
								Text(verbatim: rows[index])
									.font(.mono(12))
									.textSelection(.enabled)
									.frame(maxWidth: .infinity, alignment: .leading)
							}
						}
						.padding(16)
					}
					.id(query)
					.accessibilityIdentifier("tool.output.text")
				}
			} else { ProgressView() }
		}
		.task(id: query) {
			let search = query
			let filtered = await Task.detached(priority: .userInitiated) { output.rows(matching: search) }.value
			if !Task.isCancelled { rows = filtered }
		}
	}

	private func message(_ failure: ToolOutputProblem) -> String {
		switch failure {
		case .tooLarge: L10n.ToolOutput.tooLarge
		case .missing: L10n.ToolOutput.missing
		case .unavailable: L10n.ToolOutput.error
		}
	}
}
