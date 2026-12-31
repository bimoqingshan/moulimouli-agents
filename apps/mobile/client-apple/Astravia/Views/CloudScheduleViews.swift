import AstraviaKit
import SwiftUI

struct CloudScheduleBadge: View {
	let count: Int
	var body: some View {
		if count > 0 {
			Label(count.formatted(), systemImage: "calendar.badge.clock")
				.font(.caption.weight(.semibold)).foregroundStyle(Theme.blue)
				.accessibilityLabel("\(L10n.CloudSchedules.unread) \(count)")
		}
	}
}

private func scheduleTime(_ millis: Int64) -> String {
	Date(timeIntervalSince1970: Double(millis) / 1000).formatted(date: .abbreviated, time: .shortened)
}

private extension CloudScheduleCycle {
	@MainActor var label: String {
		switch self {
		case .once: L10n.CloudSchedules.once
		case .daily: L10n.CloudSchedules.daily
		case .weekly: L10n.CloudSchedules.weekly
		}
	}
}

private extension CloudScriptSchedule {
	@MainActor var stateLabel: String {
		switch state {
		case .active: L10n.CloudSchedules.active
		case .running: L10n.CloudSchedules.running
		case .paused: L10n.CloudSchedules.paused
		case .completed: L10n.CloudSchedules.completed
		}
	}
	@MainActor var actionLabel: String { state == .paused ? L10n.CloudSchedules.resume : L10n.CloudSchedules.reschedule }
}

private extension CloudScheduleRun {
	@MainActor var statusLabel: String {
		switch status {
		case .ok: L10n.CloudScript.ok
		case .compileError: L10n.CloudScript.compileError
		case .runtimeError: L10n.CloudScript.runtimeError
		case .timeout: L10n.CloudScript.timeout
		case .memoryLimit: L10n.CloudScript.memoryLimit
		case .stale: L10n.CloudSchedules.stale
		case .busy: L10n.CloudSchedules.busy
		case .unavailable: L10n.CloudSchedules.unavailableRun
		case .interrupted: L10n.CloudSchedules.interrupted
		}
	}
}

struct CloudScheduleEditor: View {
	@Environment(\.dismiss) private var dismiss
	@State private var book: CloudScriptSchedules
	@State private var name: String
	@State private var cycle: CloudScheduleCycle
	@State private var date: Date
	@State private var confirming = false
	@State private var issue: CloudFileIssue?
	private let existing: CloudScriptSchedule?
	private let runner: CloudScriptRunner?
	private let created: ((CloudScriptSchedule) -> Void)?

	init(runner: CloudScriptRunner, created: @escaping (CloudScriptSchedule) -> Void) {
		_book = State(initialValue: CloudScriptSchedules(files: runner.files))
		_name = State(initialValue: runner.file.name)
		_cycle = State(initialValue: .once)
		_date = State(initialValue: Self.initialDate())
		self.runner = runner
		self.created = created
		existing = nil
	}

	init(book: CloudScriptSchedules, item: CloudScriptSchedule) {
		_book = State(initialValue: book)
		_name = State(initialValue: item.name)
		_cycle = State(initialValue: item.cycle)
		_date = State(initialValue: CloudScheduleDraft.future(item.nextAt)
			? Date(timeIntervalSince1970: Double(item.nextAt) / 1000) : Self.initialDate())
		runner = nil
		created = nil
		existing = item
	}

	private static func initialDate() -> Date {
		Calendar.current.dateInterval(of: .minute, for: .now.addingTimeInterval(3600))?.start ?? .now.addingTimeInterval(3600)
	}

	private var nextAt: Int64 { Int64(date.timeIntervalSince1970 * 1000) }
	private var title: String { existing?.actionLabel ?? L10n.CloudSchedules.create }
	private var valid: Bool {
		book.files.scheduleEnabled && CloudScheduleDraft.validName(name) && CloudScheduleDraft.future(nextAt) && !book.writing
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					if existing == nil {
						TextField(L10n.CloudSchedules.name, text: $name)
							.accessibilityIdentifier("cloudSchedules.name")
						if !CloudScheduleDraft.validName(name) { Text(L10n.CloudSchedules.invalidName).foregroundStyle(Theme.red) }
						Picker(L10n.CloudSchedules.repeatCycle, selection: $cycle) {
							ForEach(CloudScheduleCycle.allCases, id: \.self) { Text($0.label).tag($0) }
						}
					} else {
						Text(verbatim: name)
						LabeledContent(L10n.CloudSchedules.repeatCycle, value: cycle.label)
					}
					DatePicker(L10n.CloudSchedules.start, selection: $date, displayedComponents: [.date, .hourAndMinute])
					if !CloudScheduleDraft.future(nextAt) { Text(L10n.CloudSchedules.future).foregroundStyle(Theme.red) }
				}
				Section {
					if let runner {
						ForEach([runner.file] + runner.selected) { version($0.path, $0.revision) }
						standardInput(runner.stdin)
					} else if let existing {
						version(existing.path, existing.fileRevision)
						ForEach(existing.files) { version($0.path, $0.revision) }
						standardInput(existing.stdin)
					}
				} header: { Text(L10n.CloudScript.version) }
				footer: { Text(L10n.CloudSchedules.confirmation) }
				if !book.files.scheduleEnabled { Text(L10n.CloudSchedules.disabled) }
				if let issue { Text(issue.scheduleMessage).foregroundStyle(Theme.red) }
				Button(title) { confirming = true }
					.disabled(!valid)
					.accessibilityIdentifier("cloudSchedules.save")
			}
			.disabled(book.writing)
			.navigationTitle(title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(book.writing)
				}
				if book.writing { ToolbarItem(placement: .primaryAction) { ProgressView() } }
			}
			.alert(title, isPresented: $confirming) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(title) { Task { await submit() } }
			} message: {
				Text(verbatim: "\(name)\n\(scheduleTime(nextAt)) · \(cycle.label)\n\(L10n.CloudSchedules.confirmation)")
			}
			.interactiveDismissDisabled(book.writing)
		}
	}

	private func version(_ path: String, _ revision: Int) -> some View {
		Text(verbatim: "\(path) · #\(revision)").font(.footnote.monospaced())
	}

	private func standardInput(_ value: String) -> some View {
		DisclosureGroup(value.isEmpty ? L10n.CloudSchedules.noInput : L10n.CloudScript.input) {
			Text(verbatim: value).font(.footnote.monospaced()).textSelection(.enabled)
		}.disabled(value.isEmpty)
	}

	private func submit() async {
		issue = nil
		do {
			if let runner {
				let draft = CloudScheduleDraft(name: name, file: runner.file, stdin: runner.stdin, files: runner.selected, cycle: cycle, nextAt: nextAt)
				let task = try await book.create(draft)
				created?(task)
			} else if let existing {
				try await book.update(existing, nextAt: nextAt)
			}
			dismiss()
		} catch { issue = error }
	}
}

struct CloudScheduleList: View {
	@State private var book: CloudScriptSchedules

	init(files: CloudWorkspaceFiles) { _book = State(initialValue: CloudScriptSchedules(files: files)) }

	var body: some View {
		List {
			SchedulePushSetting()
			if !book.files.scheduleEnabled { Text(L10n.CloudSchedules.disabled).foregroundStyle(Theme.dim) }
			if let issue = book.issue { Text(issue.scheduleMessage).foregroundStyle(Theme.red) }
			Section {
				if book.items.isEmpty {
					if book.loading { ProgressView(L10n.Files.loading) }
					else if book.issue == nil { Text(L10n.CloudSchedules.empty).foregroundStyle(Theme.dim) }
				}
				ForEach(book.items) { item in
					NavigationLink {
						CloudScheduleDetail(book: book, id: item.id)
					} label: {
						VStack(alignment: .leading, spacing: 4) {
							Text(verbatim: item.name).font(.headline)
							Text(verbatim: item.path).font(.footnote.monospaced())
							Text("\(item.stateLabel) · \(item.cycle.label)").font(.subheadline)
							if item.state == .active {
								Text("\(L10n.CloudSchedules.next) · \(scheduleTime(item.nextAt))").font(.caption)
							}
						}
					}
					.badge(item.unread)
				}
			} footer: { if book.files.scheduleEnabled { Text(L10n.CloudSchedules.note) } }
		}
		.navigationTitle(L10n.CloudSchedules.title)
		.navigationSubtitle(book.files.workspace.name)
		.navigationBarTitleDisplayMode(.inline)
		.modifier(ScheduleRefresh(book: book, id: nil))
	}
}

private struct ScheduleRefresh: ViewModifier {
	let book: CloudScriptSchedules
	let id: String?
	@Environment(\.scenePhase) private var phase
	@Environment(\.dismiss) private var dismiss

	func body(content: Content) -> some View {
		content
			.toolbar {
				ToolbarItem(placement: .primaryAction) {
					Button(L10n.Integrations.refresh, systemImage: "arrow.clockwise") {
						Task { await book.refresh(scheduleId: id) }
					}.disabled(book.loading || book.writing)
				}
			}
			.refreshable { await book.refresh(scheduleId: id) }
			.task(id: phase) {
				guard phase == .active else { return }
				while !Task.isCancelled {
					await book.refresh(scheduleId: id)
					do { try await Task.sleep(for: .seconds(30)) } catch { return }
				}
			}
			.onChange(of: book.files.supportsSchedules) { _, available in if !available { dismiss() } }
	}
}

private struct CloudScheduleDetail: View {
	let book: CloudScriptSchedules
	let id: String
	@Environment(\.dismiss) private var dismiss
	@State private var editing: CloudScriptSchedule?
	@State private var removing: CloudScriptSchedule?
	@State private var problem: CloudFileIssue?

	var body: some View {
		List {
			if let issue = problem ?? book.issue { Text(issue.scheduleMessage).foregroundStyle(Theme.red) }
			if let item = book.items.first(where: { $0.id == id }) {
				Section {
					Text(verbatim: item.name).font(.headline)
					Text("\(item.stateLabel) · \(item.cycle.label)")
					LabeledContent(item.state == .active ? L10n.CloudSchedules.next : L10n.CloudSchedules.scheduled,
					               value: scheduleTime(item.nextAt))
					if item.state == .running && item.startedAt > 0 {
						LabeledContent(L10n.CloudSchedules.started, value: scheduleTime(item.startedAt))
					}
					Text(verbatim: "\(item.path) · #\(item.fileRevision)").font(.footnote.monospaced())
					ForEach(item.files) { input in
						Text(verbatim: "\(input.path) · #\(input.revision)").font(.footnote.monospaced())
					}
					if item.stdin.isEmpty { Text(L10n.CloudSchedules.noInput).foregroundStyle(Theme.dim) }
					else {
						DisclosureGroup(L10n.CloudScript.input) {
							Text(verbatim: item.stdin).font(.footnote.monospaced()).textSelection(.enabled)
						}
					}
				}
				Section {
					if !book.files.scheduleEnabled { Text(L10n.CloudSchedules.disabled).foregroundStyle(Theme.dim) }
					if item.state == .active {
						Button(L10n.CloudSchedules.pause, systemImage: "pause") { Task { await pause(item) } }
					}
					if book.files.scheduleEnabled {
						Button(item.actionLabel, systemImage: "calendar") { problem = nil; editing = item }
					}
					Button(L10n.CloudSchedules.deleteTask, systemImage: "trash", role: .destructive) { removing = item }
				}
				.disabled(item.state == .running || book.writing)
				Section(L10n.CloudSchedules.history) {
					let runs = book.runs.filter { $0.scheduleId == id }
					if runs.isEmpty {
						if book.loading { ProgressView(L10n.Files.loading) }
						else if book.issue == nil { Text(L10n.CloudSchedules.noHistory).foregroundStyle(Theme.dim) }
					}
					ForEach(runs) { run in
						NavigationLink {
							CloudScheduleResult(book: book, run: run)
						} label: {
							VStack(alignment: .leading, spacing: 4) {
								Text(run.statusLabel).foregroundStyle(run.status == .ok ? Theme.ink : Theme.red)
								Text(scheduleTime(run.dueAt)).font(.caption).foregroundStyle(Theme.dim)
							}
						}
						.badge(run.unread ? 1 : 0)
						.disabled(book.writing)
					}
				}
			}
		}
		.navigationTitle(L10n.CloudSchedules.title)
		.navigationBarTitleDisplayMode(.inline)
		.modifier(ScheduleRefresh(book: book, id: id))
		.onChange(of: book.loading) { _, loading in if loading { problem = nil } }
		.sheet(item: $editing) { item in CloudScheduleEditor(book: book, item: item) }
		.alert(L10n.CloudSchedules.deleteTask, isPresented: Binding(
			get: { removing != nil }, set: { if !$0 { removing = nil } }
		), presenting: removing) { item in
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.CloudSchedules.deleteTask, role: .destructive) { Task { await remove(item) } }
		} message: { item in Text(verbatim: "\(item.name)\n\(L10n.CloudSchedules.deleteConfirm)") }
	}

	private func pause(_ task: CloudScriptSchedule) async {
		problem = nil
		do { try await book.update(task, nextAt: nil) }
		catch { problem = error }
	}

	private func remove(_ task: CloudScriptSchedule) async {
		problem = nil
		do { try await book.remove(task); dismiss() }
		catch { problem = error }
	}
}

private struct CloudScheduleResult: View {
	let book: CloudScriptSchedules
	let run: CloudScheduleRun
	@State private var attempted = false
	@State private var issue: CloudFileIssue?

	var body: some View {
		List {
			if let issue {
				Text("\(L10n.CloudSchedules.readFailed) \(issue.scheduleMessage)").foregroundStyle(Theme.red)
				Button(L10n.Common.retry) { Task { await read() } }.disabled(book.writing)
			}
			CloudScheduleResultSections(run: run)
		}
		.navigationTitle(L10n.CloudSchedules.history)
		.navigationBarTitleDisplayMode(.inline)
		.task { if run.unread && !attempted { await read() } }
	}

	private func read() async {
		attempted = true
		issue = nil
		do { try await book.markRead(run) }
		catch { issue = error }
	}
}

struct CloudScheduleResultSections: View {
	let run: CloudScheduleRun

	var body: some View {
		Section {
			Text(run.statusLabel).foregroundStyle(run.status == .ok ? Theme.ink : Theme.red)
			LabeledContent(L10n.CloudSchedules.scheduled, value: scheduleTime(run.dueAt))
			if run.startedAt > 0 { LabeledContent(L10n.CloudSchedules.started, value: scheduleTime(run.startedAt)) }
			LabeledContent(L10n.TaskRun.duration, value: Duration.milliseconds(run.durationMs).formatted(.units(allowed: [.milliseconds])))
			if run.truncated { Text(L10n.CloudScript.truncated).foregroundStyle(Theme.red) }
		}
		Section(L10n.CloudScript.stdout) { transcript(run.stdout) }
		Section(L10n.CloudScript.stderr) { transcript(run.stderr) }
	}

	@ViewBuilder private func transcript(_ text: String) -> some View {
		if text.isEmpty { Text(L10n.CloudScript.empty).foregroundStyle(Theme.dim) }
		else { Text(verbatim: text).font(.footnote.monospaced()).textSelection(.enabled).fixedSize(horizontal: false, vertical: true) }
	}
}

