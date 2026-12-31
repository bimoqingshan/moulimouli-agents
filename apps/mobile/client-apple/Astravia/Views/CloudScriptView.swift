import AstraviaKit
import SwiftUI

struct CloudScriptView: View {
	@Bindable var runner: CloudScriptRunner
	@Environment(\.dismiss) private var dismiss
	@State private var confirming = false
	@State private var draft: CloudProjectDraft?
	@State private var savedPath: String?
	@State private var scheduling = false
	@State private var scheduledName: String?

	var body: some View {
		NavigationStack {
			Form {
				if runner.available {
					Section {
						Text(verbatim: runner.file.path).font(.body.monospaced())
						LabeledContent(L10n.CloudScript.version, value: runner.file.revision.formatted())
					} footer: { Text(L10n.CloudScript.limits) }
					inputs
					actions
					output
				}
			}
			.navigationTitle(L10n.CloudScript.title)
			.navigationSubtitle(runner.files.workspace.name)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) { runner.stop(); dismiss() }
				}
			}
			.alert(L10n.CloudScript.confirm, isPresented: $confirming) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.CloudScript.run) { savedPath = nil; runner.start() }
			} message: { Text(verbatim: confirmation) }
			.sheet(item: $draft) { draft in
				ProjectFileEditor(files: runner.files, draft: draft) { savedPath = $0.path }
			}
			.sheet(isPresented: $scheduling) {
				CloudScheduleEditor(runner: runner) { scheduledName = $0.name }
			}
		}
		.onDisappear { runner.stop() }
		.onChange(of: runner.available, initial: true) { _, available in
			if !available { runner.stop(); dismiss() }
		}
	}

	private var confirmation: String {
		let revisions = ([runner.file] + runner.selected).map { "\($0.path) · #\($0.revision)" }
		let input = runner.stdin.utf8.count.formatted(.byteCount(style: .file))
		return (revisions + ["\(L10n.CloudScript.input) · \(input)"]).joined(separator: "\n")
	}

	private var inputs: some View {
		Section {
			TextField(L10n.CloudScript.input, text: $runner.stdin, axis: .vertical)
				.lineLimit(2...6)
				.font(.body.monospaced())
				.textInputAutocapitalization(.never)
				.autocorrectionDisabled()
				.accessibilityIdentifier("cloudScript.stdin")
			if !CloudScriptRunner.validStdin(runner.stdin) {
				Text(L10n.CloudScript.invalidInput).font(.caption).foregroundStyle(Theme.red)
			}
			NavigationLink {
				ScriptInputPicker(runner: runner)
			} label: {
				LabeledContent(L10n.CloudScript.inputs, value: "\(runner.selected.count) / \(CloudScriptRunner.maxFiles)")
			}
			.accessibilityIdentifier("cloudScript.inputs")
			ForEach(runner.selected) { file in
				Text(verbatim: "\(file.path) · #\(file.revision)").font(.footnote.monospaced())
			}
			DisclosureGroup(L10n.CloudScript.example) {
				Text(verbatim: L10n.CloudScript.exampleCode).font(.footnote.monospaced()).textSelection(.enabled)
			}
		}
		.disabled(runner.running)
	}

	private var actions: some View {
		Section {
			if runner.running {
				ProgressView(L10n.CloudScript.running)
				Button(L10n.CloudScript.stop, systemImage: "stop.fill", role: .destructive) { runner.stop() }
					.accessibilityIdentifier("cloudScript.stop")
			} else if runner.files.canRun(runner.file) {
				let title = if case .idle = runner.phase { L10n.CloudScript.run } else { L10n.CloudScript.rerun }
				Button(title, systemImage: "play.fill") { confirming = true }
					.disabled(!runner.canStart)
					.accessibilityIdentifier("cloudScript.start")
			}
			if runner.files.scheduleEnabled {
				Button(L10n.CloudSchedules.schedule, systemImage: "calendar.badge.plus") { scheduling = true }
					.disabled(!runner.canSchedule)
					.accessibilityIdentifier("cloudScript.schedule")
				if let scheduledName { Text("\(L10n.CloudSchedules.created) · \(scheduledName)") }
			}
		}
	}

	@ViewBuilder private var output: some View {
		switch runner.phase {
		case .idle, .running: EmptyView()
		case .stopped: Text(L10n.CloudScript.stopped).foregroundStyle(Theme.dim)
		case .failed(let error):
			Text(problem(error)).foregroundStyle(Theme.red)
		case .finished(let result):
			Section {
				LabeledContent(status(result.status), value: Duration.milliseconds(result.durationMs).formatted(.units(allowed: [.milliseconds])))
					.foregroundStyle(result.status == .ok ? Theme.ink : Theme.red)
					.accessibilityIdentifier("cloudScript.status")
				if result.truncated { Text(L10n.CloudScript.truncated).font(.footnote).foregroundStyle(Theme.red) }
			}
			Section(L10n.CloudScript.stdout) {
				transcript(result.stdout)
				if !result.stdout.isEmpty {
					if let copy = result.outputDraft() {
						Button(L10n.CloudScript.save, systemImage: "doc.badge.plus") { draft = copy }
							.accessibilityIdentifier("cloudScript.save")
					} else {
						Text(L10n.CloudScript.nul).font(.footnote).foregroundStyle(Theme.red)
					}
				}
				if let savedPath { Text("\(L10n.CloudScript.saved) · \(savedPath)") }
			}
			Section(L10n.CloudScript.stderr) { transcript(result.stderr) }
		}
	}

	@ViewBuilder private func transcript(_ text: String) -> some View {
		if text.isEmpty { Text(L10n.CloudScript.empty).foregroundStyle(Theme.dim) }
		else { Text(verbatim: text).font(.footnote.monospaced()).textSelection(.enabled).fixedSize(horizontal: false, vertical: true) }
	}

	private func problem(_ error: CloudFileIssue) -> String {
		switch error {
		case .conflict, .missing: L10n.CloudScript.conflict
		case .runnerBusy, .runnerUnavailable, .runnerAuth, .runnerInvalid, .unavailable: error.message
		default: L10n.CloudScript.failed
		}
	}

	private func status(_ value: CloudScriptResult.Status) -> String {
		switch value {
		case .ok: L10n.CloudScript.ok
		case .compileError: L10n.CloudScript.compileError
		case .runtimeError: L10n.CloudScript.runtimeError
		case .timeout: L10n.CloudScript.timeout
		case .memoryLimit: L10n.CloudScript.memoryLimit
		}
	}
}

private struct ScriptInputPicker: View {
	let runner: CloudScriptRunner
	@State private var query = ""

	var body: some View {
		List {
			let options = runner.candidates
			let matches = options.filter { query.isEmpty || $0.path.localizedCaseInsensitiveContains(query) }
			Section {
				if matches.isEmpty {
					Text(options.isEmpty ? L10n.CloudScript.noFiles : L10n.ProjectFiles.noMatches).foregroundStyle(Theme.dim)
				}
				ForEach(matches) { file in
					let selected = runner.selected.contains { $0.id == file.id }
					Button {
						runner.toggle(file)
					} label: {
						HStack {
							Text(verbatim: "\(file.path) · #\(file.revision)").foregroundStyle(Theme.ink)
							Spacer()
							if selected { Image(systemName: "checkmark") }
						}
					}
					.accessibilityAddTraits(selected ? .isSelected : [])
					.disabled(!selected && runner.selected.count == CloudScriptRunner.maxFiles)
				}
			} footer: { Text(L10n.CloudScript.choose) }
		}
		.searchable(text: $query, prompt: L10n.ProjectFiles.search)
		.navigationTitle(L10n.CloudScript.inputs)
		.navigationSubtitle("\(runner.selected.count) / \(CloudScriptRunner.maxFiles)")
		.navigationBarTitleDisplayMode(.inline)
	}
}

