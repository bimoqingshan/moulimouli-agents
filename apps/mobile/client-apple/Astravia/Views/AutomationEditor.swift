import SwiftUI
import AstraviaKit

struct SessionAutomationButton: View {
	@Environment(AppModel.self) private var model
	let chat: RemoteSessionSummary
	@Binding var selection: RemoteSessionSummary?

	var body: some View {
		if model.canSchedule(in: chat) {
			Button(L10n.SessionTask.create, systemImage: "clock.badge.plus") { selection = chat }
				.accessibilityIdentifier("session.schedule.\(chat.id)")
		}
	}
}

extension View {
	func sessionAutomationEditor(
		_ selection: Binding<RemoteSessionSummary?>, model: AppModel, onDismiss: (() -> Void)? = nil
	) -> some View {
		sheet(item: selection, onDismiss: onDismiss) { chat in
			AutomationEditor(projects: model.projects, initialSession: chat) { request in
				await model.createAutomation(request) ? .saved : .failed
			}
		}
		.onChange(of: model.desktop?.pairingId) { _, _ in selection.wrappedValue = nil }
	}
}

struct AutomationEditor: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var name = ""
	@State private var instruction = AutomationInstruction()
	@State private var promptMode: TaskPromptMode?
	@State private var pickingSkill = false
	@State private var enabled = true
	@State private var scheduleKind = "daily"
	@State private var cronText: String?
	@State private var previewAttempt = 0
	@State private var completedPreview: (key: PreviewKey, result: AutomationPreviewResult)?

	private struct PreviewKey: Equatable {
		let timing: RemoteAutomationTiming
		let attempt: Int
	}

	@State private var weekdays: Set<Int> = [1]
	@State private var minuteText = "0"
	@State private var monthDays: Set<Int> = []
	@State private var lastDay = false
	@State private var timeText = "09:00"
	@State private var intervalText = "60"
	@State private var taskModel: RemoteAutomationModel?
	@State private var taskAgentID: String?
	@State private var taskAgentName: String?
	@State private var pickingAgent = false
	@State private var projectCwd: String?
	private enum TaskConversation { case keep, fresh, dedicated, existing }
	@State private var target = TaskConversation.fresh
	@State private var selectedID: String?
	@State private var picking = false
	@State private var confirming = false
	@State private var due = Date(timeIntervalSince1970: floor(Date().timeIntervalSince1970 / 60) * 60 + 3600)
	@State private var saving = false
	@State private var problem: (result: WorkspaceSaveResult, message: String)?

	let projects: [RemoteProjectSummary]
	let editing: RemoteAutomationTask?
	let save: (RemoteAutomationCreateRequest) async -> WorkspaceSaveResult

	init(
		projects: [RemoteProjectSummary], editing: RemoteAutomationTask? = nil, initialProjectCwd: String? = nil,
		initialSession: RemoteSessionSummary? = nil,
		save: @escaping (RemoteAutomationCreateRequest) async -> WorkspaceSaveResult
	) {
		self.projects = projects
		self.editing = editing
		self.save = save
		if let task = editing {
			_target = State(initialValue: task.targetMode == "same-session" ? .keep : .fresh)
			_name = State(initialValue: task.name)
			let conversation = projects.contains { $0.isConversation && $0.cwd == task.projectCwd }
			let cwd = conversation ? nil : task.projectCwd
			_projectCwd = State(initialValue: cwd)
			_instruction = State(initialValue: AutomationInstruction(task.prompt, cwd: cwd))
			_taskModel = State(initialValue: task.model)
			_taskAgentID = State(initialValue: task.agentProfileId)
			_taskAgentName = State(initialValue: task.agentName)
			_scheduleKind = State(initialValue: task.scheduleKind)
			_cronText = State(initialValue: task.timing?.cron)
			if let days = task.timing?.weekdays { _weekdays = State(initialValue: Set(days)) }
			if let minute = task.timing?.minute { _minuteText = State(initialValue: String(minute)) }
			if let days = task.timing?.monthDays { _monthDays = State(initialValue: Set(days)) }
			_lastDay = State(initialValue: task.timing?.lastDay == true)
			if let hour = task.timing?.hour, let minute = task.timing?.minute {
				_timeText = State(initialValue: String(format: "%02d:%02d", hour, minute))
			}
			if let minutes = task.timing?.everyMinutes { _intervalText = State(initialValue: String(minutes)) }
			if let at = task.timing?.at { _due = State(initialValue: Date(timeIntervalSince1970: at / 1000)) }
		} else if let chat = initialSession {
			let title = chat.title.trimmingCharacters(in: .whitespacesAndNewlines)
			_name = State(initialValue: title.isEmpty ? L10n.Home.untitled : title)
			_projectCwd = State(initialValue: projects.contains { $0.isConversation && $0.cwd == chat.projectCwd } ? nil : chat.projectCwd)
			_target = State(initialValue: .existing)
			_selectedID = State(initialValue: chat.id)
		} else {
			_projectCwd = State(initialValue: initialProjectCwd)
		}
	}

	private var supportsCalendar: Bool { model.link.desktop?.automationCalendar == true }
	private var supportsCron: Bool { supportsCalendar && model.link.desktop?.automationCron == true }

	private var previewKey: PreviewKey? {
		guard supportsCalendar, model.online, request.canSendTiming(to: model.link.desktop),
		      let plan = request.timing, plan.isCalendar else { return nil }
		return PreviewKey(timing: plan, attempt: previewAttempt)
	}

	private var previewResult: AutomationPreviewResult? {
		guard let completedPreview, completedPreview.key == previewKey else { return nil }
		return completedPreview.result
	}

	private func loadPreview() async {
		completedPreview = nil
		guard let key = previewKey else { return }
		let draft = request
		do { try await Task.sleep(for: .milliseconds(200)) } catch { return }
		let result = await model.automationPreview(draft)
		guard !Task.isCancelled, previewKey == key else { return }
		completedPreview = (key, result)
	}

	private var supportsDedicated: Bool { model.link.desktop?.automationDedicated == true }
	private var supportsRetarget: Bool { model.link.desktop?.automationRetarget == true }
	private var keepingBound: Bool { target == .keep && editing?.boundSessionId != nil }
	private var retarget: Bool {
		guard let editing, target != .keep else { return false }
		return editing.targetMode == "same-session" || target != .fresh || (supportsRetarget && editing.projectCwd != scope)
	}
	private var reuse: Bool { target == .existing }
	private var dedicated: Bool { target == .dedicated }

	private var scope: String? { projectCwd ?? model.conversationCwd }

	private var selected: RemoteSessionSummary? {
		guard reuse, let selectedID else { return nil }
		let chat = editing == nil ? model.session(selectedID) : model.sessions.first { $0.id == selectedID }
		return chat?.allowsAutomation(in: scope) == true ? chat : nil
	}

	private var canSave: Bool {
		guard !saving, problem?.result != .conflict, model.paired, model.online,
		      model.link.desktop?.automations == true, !instruction.needsReview(cwd: projectCwd),
		      request.isValid(projects: projects, editing: editing) else { return false }
		guard request.canSendTiming(to: model.link.desktop, editing: editing) else { return false }
		if scheduleKind == "custom", request.needsCalendarSupport(editing: editing) {
			guard case .ready = previewResult else { return false }
		}
		guard !retarget || supportsRetarget else { return false }
		guard reuse || request.agentProfileId == editing?.agentProfileId || model.link.desktop?.automationAgents == true else { return false }
		guard taskModel == editing?.model || model.link.desktop?.automationModels == true else { return false }
		guard !dedicated || supportsDedicated else { return false }
		return !reuse || (model.link.desktop?.automationBinding == true && selected != nil)
	}

	private func submit() {
		guard canSave else { return }
		let task = request
		let failure = saveFailure
		saving = true
		problem = nil
		Task {
			let outcome = await save(task)
			saving = false
			if outcome == .saved {
				dismiss()
			} else {
				problem = (outcome, outcome == .conflict ? L10n.Scheduled.conflict : failure)
			}
		}
	}

	private var request: RemoteAutomationCreateRequest {
		let clock = timeText.split(separator: ":", omittingEmptySubsequences: false)
		let hour = clock.count == 2 ? Int(clock[0]) : nil
		let minute = clock.count == 2 ? Int(clock[1]) : nil
		return RemoteAutomationCreateRequest(
			name: name.trimmingCharacters(in: .whitespacesAndNewlines),
			prompt: instruction.prompt,
			scheduleKind: scheduleKind,
			cron: cronText ?? "",
			hour: hour ?? -1,
			minute: scheduleKind == "hourly" ? (Int(minuteText) ?? -1) : (minute ?? -1),
			weekdays: weekdays.sorted(),
			monthDays: monthDays.sorted(),
			lastDay: lastDay,
			everyMinutes: Int(intervalText) ?? 0,
			at: scheduleKind == "once" ? (due.timeIntervalSince1970 * 1000).rounded() : nil,
			projectCwd: reuse || retarget ? scope : projectCwd,
			enabled: enabled,
			boundSessionId: reuse ? selectedID : nil,
			model: taskModel,
			agentProfileId: reuse ? nil : (keepingBound ? editing?.agentProfileId : taskAgentID),
			dedicated: dedicated,
			retarget: retarget
		)
	}

	private var cronBinding: Binding<String> {
		Binding(get: { cronText ?? "" }, set: { cronText = $0 })
	}

	@ViewBuilder private var scheduleFields: some View {
		if let editing, editing.timing == nil || (editing.scheduleKind == "custom" && !supportsCron) {
			Section(L10n.Scheduled.schedule) {
				Text(editing.scheduleSummary)
				Text(L10n.Scheduled.keepSchedule).font(.caption).foregroundStyle(Theme.dim)
			}
		} else {
			Section {
				Picker(L10n.Scheduled.schedule, selection: Binding(
					get: { scheduleKind },
					set: { next in
						if next == "custom", cronText == nil { cronText = request.timing?.cronDraft ?? "" }
						scheduleKind = next
					}
				)) {
					Text(L10n.Scheduled.once).tag("once")
					if supportsCalendar { Text(L10n.CalendarPlan.hourly).tag("hourly") }
					Text(L10n.MouliUI.automationsScheduleDaily).tag("daily")
					Text(L10n.MouliUI.automationsScheduleWeekly).tag("weekly")
					if supportsCalendar { Text(L10n.CalendarPlan.monthly).tag("monthly") }
					Text(L10n.MouliUI.automationsScheduleInterval).tag("interval")
					if supportsCron { Text(L10n.TaskCron.title).tag("custom") }
				}
				.pickerStyle(.menu)
				.accessibilityIdentifier("automation.schedule")
				if scheduleKind == "custom" {
					TextField(L10n.TaskCron.expression, text: cronBinding, prompt: Text(L10n.TaskCron.example))
						.font(.body.monospaced())
						.textInputAutocapitalization(.never)
						.autocorrectionDisabled()
						.keyboardType(.asciiCapable)
						.accessibilityIdentifier("automation.cron")
					Text(L10n.TaskCron.hint).font(.caption).foregroundStyle(Theme.dim)
				} else if scheduleKind == "once" {
					DatePicker(L10n.Scheduled.once, selection: $due, displayedComponents: [.date, .hourAndMinute])
						.labelsHidden()
						.accessibilityIdentifier("automation.once")
					Text(L10n.Scheduled.localTime).font(.caption).foregroundStyle(due < Date() ? Theme.red : Theme.dim)
				} else if scheduleKind == "hourly" {
					TextField(L10n.CalendarPlan.minute, text: $minuteText)
						.keyboardType(.numberPad)
						.accessibilityIdentifier("automation.minute")
					if !(0...59).contains(request.minute) {
						Text(L10n.CalendarPlan.invalidMinute).font(.caption).foregroundStyle(Theme.red)
					}
				} else if scheduleKind == "interval" {
					TextField(L10n.MouliUI.automationsIntervalLabel, text: $intervalText)
						.keyboardType(.numberPad)
					if !(1...10_080).contains(request.everyMinutes) {
						Text(L10n.Scheduled.intervalRange).font(.caption).foregroundStyle(Theme.red)
					}
				} else {
					TextField(L10n.MouliUI.automationsTimeLabel, text: $timeText)
						.keyboardType(.numbersAndPunctuation)
					if !(0...23).contains(request.hour) || !(0...59).contains(request.minute) {
						Text(L10n.Scheduled.invalidTime).font(.caption).foregroundStyle(Theme.red)
					} else {
						Text(L10n.Scheduled.desktopTime).font(.caption).foregroundStyle(Theme.dim)
					}
				}
			}
			if scheduleKind == "weekly" {
				Section(L10n.MouliUI.automationWeekdays) {
					ForEach([1, 2, 3, 4, 5, 6, 0], id: \.self) { day in
						Button {
							if !weekdays.insert(day).inserted { weekdays.remove(day) }
						} label: {
							HStack {
								Text(L10n.MouliUI.weekdayNames[day])
								Spacer()
								if weekdays.contains(day) { Image(systemName: "checkmark") }
							}
						}
						.accessibilityIdentifier("automation.weekday.\(day)")
						.accessibilityAddTraits(weekdays.contains(day) ? .isSelected : [])
					}
				}
			}
			if scheduleKind == "monthly" {
				AutomationMonthDays(days: $monthDays, lastDay: $lastDay)
			}
			if previewKey != nil {
				AutomationCalendarPreview(result: previewResult, custom: scheduleKind == "custom") { previewAttempt += 1 }
			}
			if scheduleKind == "custom" {
				AutomationCronFields(text: cronBinding)
			}
		}
	}

	private func applyTemplate(_ draft: RemoteAutomationCreateRequest) {
		name = draft.name
		instruction.body = draft.prompt
		scheduleKind = draft.scheduleKind
		timeText = String(format: "%02d:%02d", draft.hour, draft.minute)
		if draft.scheduleKind == "weekly" { weekdays = Set(draft.weekdays) }
		cronText = nil
	}

	private var permission: String {
		enabled ? L10n.Scheduled.permission : L10n.TaskActivation.paused
	}

	private var submitLabel: String {
		if editing != nil { return L10n.Common.save }
		return enabled ? L10n.MouliUI.automationsCreateAction : L10n.TaskActivation.create
	}

	private var saveFailure: String {
		if !enabled { return L10n.TaskActivation.failed }
		if retarget { return L10n.RetargetTask.failed }
		return switch target {
		case .keep, .fresh: L10n.Scheduled.saveFailed
		case .dedicated: L10n.DedicatedTask.failed
		case .existing: L10n.AutomationTarget.failed
		}
	}

	private var reviewTitle: String {
		if retarget { return L10n.RetargetTask.review }
		return dedicated ? L10n.DedicatedTask.review : L10n.AutomationTarget.review
	}

	private var reviewMessage: String {
		var lines = [request.name, projectCwd ?? L10n.Home.conversation]
		if reuse {
			guard let selected else { return L10n.AutomationTarget.unavailable }
			if let projectCwd { lines[1] = "\(selected.projectName) · \(projectCwd)" }
			lines.append(selected.title.isEmpty ? L10n.Home.untitled : selected.title)
			if let label = selected.worktreeLabel { lines.append(label) }
			lines.append(L10n.TaskAgent.inherit)
		} else {
			lines.append(dedicated ? L10n.DedicatedTask.hint : L10n.AutomationTarget.newChat)
			if taskAgentID != nil { lines.append(taskAgentName ?? L10n.TaskAgent.unavailable) }
		}
		if retarget {
			lines.append(L10n.RetargetTask.hint)
			lines.append(editing?.policy?.summary(includeDisabled: true) ?? L10n.TaskPolicy.unavailable)
		}
		lines.append(permission)
		return lines.joined(separator: "\n")
	}

	@ViewBuilder
	private var skillField: some View {
		let review = instruction.needsReview(cwd: projectCwd)
		let skill = instruction.skill
		let option = model.skillCatalog(cwd: projectCwd).options?.first { $0.id == skill?.id }
		let title = review ? skill?.name : (option?.displayName ?? skill?.name)
		Button { pickingSkill = true } label: {
			LabeledContent(L10n.TaskSkill.title, value: title ?? L10n.TaskSkill.choose)
		}
		.accessibilityIdentifier("automation.skill")
		if review {
			Text(L10n.TaskSkill.review).font(.caption).foregroundStyle(Theme.red)
				.accessibilityIdentifier("automation.reviewSkill")
		}
		if skill != nil {
			Button(L10n.TaskSkill.remove) { instruction.select(nil, cwd: projectCwd) }
				.accessibilityIdentifier("automation.removeSkill")
		}
	}

	private var targetFields: some View {
		Section {
			if let editing, target == .keep {
				Text(editing.projectName)
				Text(editing.awaitingSession && supportsDedicated ? L10n.DedicatedTask.pending : L10n.Scheduled.keepProject).font(.caption).foregroundStyle(Theme.dim)
			} else {
				Picker(L10n.Scheduled.project, selection: $projectCwd) {
					Text(L10n.Home.conversation).tag(String?.none)
					ForEach(projects.filter { !$0.isConversation }, id: \.cwd) { project in
						Text("\(project.name) · \(project.cwd)").tag(Optional(project.cwd))
					}
				}
				.accessibilityIdentifier("automation.project")
				if let projectCwd, !projects.contains(where: { $0.cwd == projectCwd }) {
					Text(L10n.Scheduled.missing).foregroundStyle(Theme.red)
				}
			}
			skillField
			if editing == nil ? (model.link.desktop?.automationBinding == true || supportsDedicated || target != .fresh) : supportsRetarget {
				Picker(L10n.DedicatedTask.mode, selection: $target) {
					if editing?.targetMode == "same-session" {
						Text(L10n.RetargetTask.keep).tag(TaskConversation.keep)
					}
					Text(L10n.AutomationTarget.newChat).tag(TaskConversation.fresh)
					if supportsDedicated || dedicated {
						Text(L10n.DedicatedTask.title).tag(TaskConversation.dedicated)
					}
					if model.link.desktop?.automationBinding == true || reuse {
						Text(L10n.AutomationTarget.reuse).tag(TaskConversation.existing)
					}
				}
				.accessibilityIdentifier("automation.targetMode")
				if reuse {
					Button { picking = true } label: {
						VStack(alignment: .leading, spacing: 4) {
							Label(L10n.AutomationTarget.select, systemImage: "bubble.left.and.bubble.right")
							if let selected { AutomationChatLabel(chat: selected) }
						}
					}
					.accessibilityIdentifier("automation.select")
					.disabled(scope == nil || model.link.desktop?.automationBinding != true)
					if (selectedID != nil && selected == nil) || model.link.desktop?.automationBinding != true || scope == nil {
						Text(L10n.AutomationTarget.unavailable).font(.caption).foregroundStyle(Theme.red)
					}
					Text(L10n.AutomationTarget.context).font(.caption).foregroundStyle(Theme.dim)
				} else if dedicated {
					Text(L10n.DedicatedTask.hint).font(.caption).foregroundStyle(Theme.dim)
				}
			}
		} footer: {
			Text(permission)
		}
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					if editing == nil { AutomationTemplateMenu(apply: applyTemplate) }
					TextField(L10n.MouliUI.automationsNameLabel, text: $name)
						.accessibilityIdentifier("automation.name")
					if editing == nil {
						Toggle(L10n.TaskActivation.enabled, isOn: $enabled)
							.accessibilityIdentifier("automation.enabled")
					}
					if request.name.utf16.count > 200 { Text(L10n.Scheduled.nameLimit).font(.caption).foregroundStyle(Theme.red) }
					if let skill = instruction.skill {
						Label(skill.name, systemImage: "sparkles")
							.font(.subheadline).foregroundStyle(Theme.dim).lineLimit(2)
					}
					TextField(
						L10n.MouliUI.automationsPromptLabel, text: $instruction.body,
						prompt: model.online ? Text("\(L10n.MouliUI.automationsPromptLabel) · \(L10n.TaskShortcut.hint)") : nil, axis: .vertical
					)
						.lineLimit(3...6)
						.accessibilityIdentifier("automation.prompt")
					if let shortcut = TaskSkillShortcut(instruction.body) {
						TaskSkillSuggestions(shortcut: shortcut, cwd: projectCwd) { instruction = $0 }
							.id(projectCwd)
					}
					HStack {
						Button(L10n.TaskPrompt.expand) { promptMode = .edit }
							.accessibilityIdentifier("automation.prompt.expand")
						Spacer(minLength: 8)
						Button(L10n.TaskPrompt.openPreview) { promptMode = .preview }
							.disabled(instruction.body.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
							.accessibilityIdentifier("automation.prompt.preview")
					}
					.buttonStyle(.borderless)
					.font(.subheadline)
					.frame(minHeight: 44)
				}
				scheduleFields
				targetFields
				if let editing {
					Section {
						Text(editing.policy?.summary(includeDisabled: true) ?? L10n.TaskPolicy.unavailable)
							.accessibilityIdentifier("automation.policy")
					} header: {
						Text(L10n.TaskPolicy.title)
					} footer: {
						if editing.policy != nil {
							Text(model.link.desktop?.automationNotifications == true ? L10n.TaskNotifications.editHint : L10n.TaskPolicy.hint)
						}
					}
				}
				if model.link.desktop?.automationAgents == true && model.link.desktop?.sessionAgents == true {
					if reuse || keepingBound {
						Text(L10n.TaskAgent.inherit).font(.caption).foregroundStyle(Theme.dim)
					} else {
						Section {
							Button { pickingAgent = true } label: {
								LabeledContent(L10n.TaskAgent.title, value: taskAgentID == nil ? L10n.SessionAgent.plain : taskAgentName ?? L10n.TaskAgent.unavailable)
							}
							.accessibilityIdentifier("automation.agent")
						} footer: {
							Text(L10n.TaskAgent.hint)
						}
					}
				}
				if model.link.desktop?.automationModels == true {
					AutomationModelSection(selection: $taskModel)
				}
			}
			.safeAreaInset(edge: .top, spacing: 0) {
				if let problem {
					Text(verbatim: problem.message)
						.font(.callout).foregroundStyle(Theme.red)
						.frame(maxWidth: .infinity, alignment: .leading)
						.padding(.horizontal).padding(.vertical, 8)
						.background(.regularMaterial)
						.accessibilityIdentifier("automation.saveProblem")
				}
			}
			.disabled(saving)
			.task(id: previewKey) { await loadPreview() }
			.onChange(of: projectCwd) { _, _ in selectedID = nil }
			.onChange(of: target) { _, next in
				selectedID = nil
				if next == .keep, let editing {
					projectCwd = projects.first { $0.cwd == editing.projectCwd }?.isConversation == true ? nil : editing.projectCwd
				}
			}
			.sheet(item: $promptMode) { mode in
				TaskPromptEditor(instruction: instruction, cwd: projectCwd, mode: mode) { instruction = $0 }
					.presentationDetents([.large])
			}
			.sheet(isPresented: $pickingSkill) {
				let current = instruction.needsReview(cwd: projectCwd) ? nil : instruction.skill
				SkillSheet(cwd: projectCwd, selected: current.map { [$0] } ?? [], forAutomation: true) { skill in
					instruction.select(skill, cwd: projectCwd)
				}
			}
			.sheet(isPresented: $pickingAgent) {
				SessionAgentPicker(current: taskAgentID) { agent in
					taskAgentID = agent?.id
					taskAgentName = agent?.name
				}
			}
			.sheet(isPresented: $picking) {
				AutomationChatPicker(project: scope) { chat in
					selectedID = chat.id
					picking = false
				}
			}
			.alert(reviewTitle, isPresented: $confirming) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(retarget ? L10n.RetargetTask.confirm : L10n.AutomationTarget.confirm) { submit() }
					.disabled(!canSave)
			} message: {
				Text(verbatim: reviewMessage)
			}
			.interactiveDismissDisabled(saving)
			.navigationTitle(editing == nil ? L10n.MouliUI.automationsNew : L10n.Scheduled.edit)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(saving)
				}
				ToolbarItem(placement: .topBarTrailing) {
					Button(submitLabel) {
						if reuse || dedicated || retarget { confirming = true } else { submit() }
					}
					.disabled(!canSave)
					.accessibilityIdentifier(editing == nil ? "automation.create" : "automation.save")
				}
			}
		}
	}
}

private enum TaskPromptMode: String, Identifiable {
	case edit, preview
	var id: String { rawValue }
}

private struct TaskSkillSuggestions: View {
	@Environment(AppModel.self) private var model
	let shortcut: TaskSkillShortcut
	let cwd: String?
	let pick: (AutomationInstruction) -> Void
	@State private var dismissedQuery: String?

	var body: some View {
		if model.online, dismissedQuery != shortcut.query {
			let catalog = model.skillCatalog(cwd: cwd).forAutomation
			HStack(spacing: 8) {
				if catalog.failed {
					Button("\(L10n.Skills.loadFailed) · \(L10n.Skills.retry)") { Task { await model.loadSkills(cwd: cwd) } }
						.accessibilityIdentifier("automation.suggest.retry")
				} else if let options = catalog.options {
					let matches = options.matching(shortcut.query)
					if matches.isEmpty {
						Text(L10n.TaskShortcut.noMatch).foregroundStyle(Theme.dim)
					} else {
						ScrollView(.horizontal) {
							HStack {
								ForEach(matches) { option in
									let title = option.displayName == option.name ? option.name : "\(option.displayName) · \(option.name)"
									Button(title) { pick(shortcut.selecting(option, cwd: cwd)) }
										.buttonStyle(.bordered)
										.accessibilityIdentifier("automation.suggest.\(option.name)")
								}
							}
						}
						.id(shortcut.query)
					}
				} else {
					ProgressView()
				}
				Spacer(minLength: 0)
				Button { dismissedQuery = shortcut.query } label: {
					Image(systemName: "xmark").frame(width: 44, height: 44).contentShape(Rectangle())
				}
				.accessibilityLabel(L10n.TaskShortcut.dismiss)
				.accessibilityIdentifier("automation.suggest.dismiss")
			}
			.buttonStyle(.borderless)
			.font(.subheadline)
			.task(id: cwd) {
				dismissedQuery = nil
				await model.loadSkills(cwd: cwd)
			}
		}
	}
}

private struct TaskPromptEditor: View {
	@Environment(\.dismiss) private var dismiss
	@Environment(AppModel.self) private var model
	@State private var draft: AutomationInstruction
	@State private var selection: TextSelection?
	@State private var mode: TaskPromptMode
	let cwd: String?
	let apply: (AutomationInstruction) -> Void

	init(instruction: AutomationInstruction, cwd: String?, mode: TaskPromptMode, apply: @escaping (AutomationInstruction) -> Void) {
		_draft = State(initialValue: instruction)
		_mode = State(initialValue: mode)
		self.cwd = cwd
		self.apply = apply
	}

	var body: some View {
		NavigationStack {
			VStack(alignment: .leading, spacing: 12) {
				Picker(L10n.MouliUI.automationsPromptLabel, selection: $mode) {
					Text(L10n.TaskPrompt.edit).tag(TaskPromptMode.edit)
					Text(L10n.TaskPrompt.preview).tag(TaskPromptMode.preview)
				}
				.pickerStyle(.segmented)
				.accessibilityIdentifier("automation.prompt.mode")
				if let skill = draft.skill {
					HStack {
						Label("\(L10n.TaskSkill.title) · \(skill.name)", systemImage: "sparkles")
							.foregroundStyle(Theme.dim).lineLimit(2)
						Spacer()
						Button(L10n.TaskSkill.remove) { draft.select(nil, cwd: cwd) }
							.accessibilityIdentifier("automation.prompt.removeSkill")
					}
					.font(.subheadline)
				}
				switch mode {
				case .edit:
					if let shortcut = TaskSkillShortcut(draft.body) {
						TaskSkillSuggestions(shortcut: shortcut, cwd: cwd) {
							draft = $0
							selection = nil
						}
					}
					TextEditor(text: $draft.body, selection: $selection)
						.overlay(alignment: .topLeading) {
							if model.online && draft.body.isEmpty {
								Text(L10n.TaskShortcut.hint).foregroundStyle(.secondary)
									.padding(.horizontal, 5).padding(.vertical, 8).allowsHitTesting(false)
							}
						}
						.font(.body)
						.autocorrectionDisabled()
						.accessibilityLabel(L10n.MouliUI.automationsPromptLabel)
						.accessibilityIdentifier("automation.prompt.draft")
				case .preview:
					ScrollView {
						if draft.body.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
							Text(L10n.TaskPrompt.empty).foregroundStyle(Theme.dim)
								.frame(maxWidth: .infinity, alignment: .leading)
						} else {
							MarkdownView(text: draft.body)
						}
					}
					.accessibilityIdentifier("automation.prompt.rendered")
				}
			}
			.padding(.horizontal)
			.navigationTitle(L10n.MouliUI.automationsPromptLabel)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel) { dismiss() }
						.accessibilityIdentifier("automation.prompt.cancel")
				}
				ToolbarItem(placement: .confirmationAction) {
					Button(L10n.Common.done) {
						apply(draft)
						dismiss()
					}
					.accessibilityIdentifier("automation.prompt.done")
				}
			}
		}
	}
}

private struct AutomationTemplateMenu: View {
	let apply: (RemoteAutomationCreateRequest) -> Void
	@State private var selected: AutomationTemplate?

	var body: some View {
		Menu {
			ForEach(AutomationTemplate.all) { item in
				Button("\(item.draft.name) · \(item.scheduleLabel)") { selected = item }
					.accessibilityIdentifier("automation.template.\(item.id)")
			}
		} label: {
			Label(L10n.TaskTemplate.menu, systemImage: "list.bullet.rectangle")
		}
		.accessibilityIdentifier("automation.templates")
		.alert(selected?.draft.name ?? "", isPresented: Binding(
			get: { selected != nil }, set: { if !$0 { selected = nil } }
		), presenting: selected) { item in
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.TaskTemplate.apply) { apply(item.draft) }
		} message: { item in
			Text(verbatim: [item.scheduleLabel, item.draft.prompt, L10n.TaskTemplate.hint].joined(separator: "\n\n"))
		}
	}
}

private extension AutomationCron.Field {
	var title: String {
		switch self {
		case .minute: L10n.CronPicker.minute
		case .hour: L10n.CronPicker.hour
		case .day: L10n.CronPicker.day
		case .month: L10n.CronPicker.month
		case .weekday: L10n.CronPicker.weekday
		}
	}
}

private struct AutomationCronFields: View {
	@Binding var text: String
	@State private var editing: Choice?

	private struct Choice: Identifiable {
		let plan: AutomationCron
		let field: AutomationCron.Field
		let values: Set<Int>
		var id: Int { field.rawValue }
	}

	var body: some View {
		if let plan = AutomationCron(text) {
			Section {
				ForEach(AutomationCron.Field.allCases, id: \.self) { field in
					let values = plan.selection(for: field)
					let summary = values?.isEmpty == true ? L10n.CronPicker.any : plan[field]
					Button {
						if let values { editing = Choice(plan: plan, field: field, values: values) }
					} label: {
						HStack {
							Text(field.title).layoutPriority(1)
							Spacer()
							Text(verbatim: summary).monospacedDigit().lineLimit(1).truncationMode(.middle)
							if values == nil {
								Text(L10n.CronPicker.textOnly).font(.caption)
							} else {
								Image(systemName: "chevron.right").font(.caption).accessibilityHidden(true)
							}
						}
						.frame(minHeight: 44)
					}
					.disabled(values == nil)
					.accessibilityIdentifier("automation.cron.\(field)")
				}
				if plan.matchesEitherDay {
					Text(L10n.CronPicker.either).font(.caption).foregroundStyle(Theme.dim)
				} else if plan.normalized == "* * * * *" {
					Text(L10n.CronPicker.everyMinute).font(.caption).foregroundStyle(Theme.dim)
				}
			}
			.sheet(item: $editing) { choice in
				AutomationCronPicker(field: choice.field, selected: choice.values) { values in
					if let updated = choice.plan.replacing(choice.field, with: values) { text = updated }
				}
				.presentationDetents([.medium, .large])
			}
		} else if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
			Button(L10n.CronPicker.start) { text = "0 9 * * *" }
				.accessibilityIdentifier("automation.cron.start")
		} else {
			Text(L10n.TaskCron.fields).font(.caption).foregroundStyle(Theme.red)
		}
	}
}

private struct AutomationCronPicker: View {
	@Environment(\.dismiss) private var dismiss
	let field: AutomationCron.Field
	@State private var selected: Set<Int>
	let apply: (Set<Int>) -> Void

	init(field: AutomationCron.Field, selected: Set<Int>, apply: @escaping (Set<Int>) -> Void) {
		self.field = field
		_selected = State(initialValue: selected)
		self.apply = apply
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					Button { selected.removeAll() } label: {
						HStack {
							Text(L10n.CronPicker.any)
							Spacer()
							if selected.isEmpty { Image(systemName: "checkmark") }
						}
					}
					.accessibilityIdentifier("automation.cron.any")
					.accessibilityAddTraits(selected.isEmpty ? .isSelected : [])
				} footer: {
					Text(L10n.CronPicker.hint)
				}
				AutomationNumberGrid(
					values: field.values, selected: $selected, identifier: "automation.cron.value",
					labels: field == .weekday ? L10n.MouliUI.weekdayNames : nil
				)
			}
			.navigationTitle(field.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel) { dismiss() }.accessibilityIdentifier("automation.cron.cancel")
				}
				ToolbarItem(placement: .confirmationAction) {
					Button(L10n.Common.done) { apply(selected); dismiss() }.accessibilityIdentifier("automation.cron.apply")
				}
			}
		}
	}
}

private struct AutomationNumberGrid: View {
	let values: ClosedRange<Int>
	@Binding var selected: Set<Int>
	let identifier: String
	var labels: [String]? = nil

	var body: some View {
		LazyVGrid(columns: [GridItem(.adaptive(minimum: labels == nil ? 44 : 80), spacing: 4)], spacing: 4) {
			ForEach(values, id: \.self) { value in
				let chosen = selected.contains(value)
				Button {
					if !selected.insert(value).inserted { selected.remove(value) }
				} label: {
					Text(verbatim: labels?[value] ?? String(value))
						.font(.body.monospacedDigit())
						.frame(minWidth: 44, minHeight: 44)
						.frame(maxWidth: labels == nil ? nil : .infinity)
						.foregroundStyle(chosen ? Color.white : Color.primary)
						.background(chosen ? Color.accentColor : Color.secondary.opacity(0.1), in: Capsule())
				}
				.buttonStyle(.plain)
				.accessibilityIdentifier("\(identifier).\(value)")
				.accessibilityAddTraits(chosen ? .isSelected : [])
			}
		}
	}
}

private struct AutomationMonthDays: View {
	@Binding var days: Set<Int>
	@Binding var lastDay: Bool

	var body: some View {
		Section {
			AutomationNumberGrid(values: 1...31, selected: $days, identifier: "automation.monthday")
			Toggle(L10n.CalendarPlan.last, isOn: $lastDay)
				.accessibilityIdentifier("automation.lastDay")
			if days.isEmpty && !lastDay {
				Text(L10n.CalendarPlan.choose).font(.caption).foregroundStyle(Theme.red)
			}
		} header: {
			Text(L10n.CalendarPlan.days)
		} footer: {
			Text(L10n.CalendarPlan.hint)
		}
	}
}

private struct AutomationCalendarPreview: View {
	let result: AutomationPreviewResult?
	let custom: Bool
	let retry: () -> Void

	var body: some View {
		Section(L10n.CalendarPlan.next) {
			switch result {
			case nil:
				ProgressView(L10n.CalendarPlan.loading)
			case .ready(let preview):
				Text(verbatim: label(preview))
					.accessibilityIdentifier("automation.preview")
			case .invalid where custom:
				Text(L10n.TaskCron.invalid).font(.caption).foregroundStyle(Theme.red)
					.accessibilityIdentifier("automation.cron.invalid")
			case .invalid, .unavailable:
				Text(L10n.CalendarPlan.failed).font(.caption).foregroundStyle(Theme.dim)
				Button(L10n.Common.retry, action: retry)
					.accessibilityIdentifier("automation.preview.retry")
			}
		}
	}

	private func label(_ preview: AutomationPreview) -> String {
		let formatter = DateFormatter()
		formatter.timeZone = TimeZone(identifier: preview.timeZone)
		formatter.dateStyle = .medium
		formatter.timeStyle = .short
		let date = Date(timeIntervalSince1970: preview.nextRunAt / 1000)
		return "\(formatter.string(from: date)) · \(preview.timeZone)"
	}
}

extension RemoteAutomationPolicy {
	func summary(includeDisabled: Bool) -> String {
		var lines: [String] = []
		if let seconds = precheckTimeoutSeconds {
			lines.append("\(L10n.TaskPolicy.timeout) · \(seconds) \(L10n.TaskRun.seconds)")
		} else if includeDisabled {
			lines.append(L10n.TaskPolicy.noCheck)
		}
		if let webhooks {
			let delivery = switch webhooks.when {
			case .always: L10n.TaskPolicy.always
			case .success: L10n.TaskPolicy.success
			case .failure: L10n.TaskPolicy.failure
			}
			lines.append("\(L10n.TaskPolicy.destinations) · \(webhooks.count) · \(delivery)")
		}
		if notifyClaw { lines.append(L10n.TaskPolicy.claw) }
		if includeDisabled && webhooks == nil && !notifyClaw { lines.append(L10n.TaskPolicy.noAlerts) }
		return lines.joined(separator: "\n")
	}
}

extension RemoteAutomationTask {
	var scheduleLabel: String {
		if let cron = timing?.cron { return "\(L10n.TaskCron.title) · \(cron)" }
		guard let timing, let minute = timing.minute else { return scheduleSummary }
		if timing.scheduleKind == "hourly" {
			return L10n.CalendarPlan.hourly + String(format: " :%02d", minute)
		}
		if timing.scheduleKind == "monthly", let hour = timing.hour, let dates = timing.monthDays {
			var days = dates.map(String.init)
			if timing.lastDay == true { days.append(L10n.CalendarPlan.last) }
			let time = String(format: "%02d:%02d", hour, minute)
			return [L10n.CalendarPlan.monthly, days.joined(separator: ", "), time].joined(separator: " · ")
		}
		return scheduleSummary
	}
}

extension RemoteAutomationModel {
	var taskLabel: String {
		reasoning.map { "\(key) · \(L10n.Chat.level($0))" } ?? key
	}
}

private struct AutomationModelSection: View {
	@Environment(AppModel.self) private var model
	@Binding var selection: RemoteAutomationModel?
	@State private var options: [RemoteModelOption]?
	@State private var loading = true
	@State private var attempt = 0
	@State private var showing = false

	var body: some View {
		Section {
			Button { showing = true } label: {
				LabeledContent(L10n.TaskModel.title, value: selection?.taskLabel ?? L10n.TaskModel.follow)
			}
			.disabled(options?.isEmpty != false)
			.accessibilityIdentifier("automation.model")
			if loading {
				ProgressView(L10n.Chat.modelsLoading)
			} else if let options, !options.isEmpty {
				if let selection, selection.choice.available(in: options) != selection.choice {
					Text(L10n.TaskModel.unavailable).font(.caption).foregroundStyle(Theme.red)
				}
			} else {
				Text(options == nil ? L10n.TaskModel.failed : L10n.TaskModel.empty).font(.caption).foregroundStyle(Theme.dim)
				Button(L10n.Common.retry) { attempt += 1 }
			}
			if selection != nil {
				Button(L10n.TaskModel.follow) { selection = nil }
					.accessibilityIdentifier("automation.model.default")
			}
		} footer: {
			Text(L10n.TaskModel.hint)
		}
		.task(id: attempt) {
			loading = true
			options = await model.automationModels()
			loading = false
		}
		.sheet(isPresented: $showing) {
			if let options {
				ModelSheet(options: options, choice: selection?.choice ?? ModelChoice(), offersDefault: true) { choice in
					selection = choice.modelKey.map { RemoteAutomationModel(key: $0, reasoning: choice.thinkingLevel) }
				}
			}
		}
	}
}

private struct AutomationChatLabel: View {
	let chat: RemoteSessionSummary

	var body: some View {
		VStack(alignment: .leading, spacing: 4) {
			Text(chat.title.isEmpty ? L10n.Home.untitled : chat.title).lineLimit(2)
			if let preview = chat.preview, !preview.isEmpty {
				Text(verbatim: preview).font(.caption).foregroundStyle(Theme.dim).lineLimit(2)
			}
			Text([chat.worktreeLabel, TimeFormat.relative(chat.updatedAt)].compactMap { $0 }.joined(separator: " · "))
				.font(.caption2).foregroundStyle(Theme.dim)
		}
		.frame(maxWidth: .infinity, alignment: .leading)
	}
}

private struct AutomationChatPicker: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var query = ""
	let project: String?
	let choose: (RemoteSessionSummary) -> Void

	var body: some View {
		let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
		let matches = model.sessions.filter { chat in
			chat.allowsAutomation(in: project) && (term.isEmpty || chat.title.localizedCaseInsensitiveContains(term)
				|| chat.preview?.localizedCaseInsensitiveContains(term) == true)
		}
		NavigationStack {
			List {
				if matches.isEmpty && !model.loadingMoreSessions { Text(L10n.AutomationTarget.none).foregroundStyle(Theme.dim) }
				ForEach(matches) { chat in
					Button { choose(chat) } label: { AutomationChatLabel(chat: chat) }
						.buttonStyle(.plain)
						.accessibilityIdentifier("automation.target.\(chat.id)")
				}
				if model.hasMoreSessions {
					if model.loadingMoreSessions { ProgressView() }
					else {
						Button(L10n.AutomationTarget.more) { Task { await model.loadMoreSessions() } }
							.accessibilityIdentifier("automation.earlier")
					}
				}
			}
			.navigationTitle(L10n.AutomationTarget.select)
			.navigationBarTitleDisplayMode(.inline)
			.searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: L10n.AutomationTarget.search)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel) { dismiss() }
				}
			}
		}
	}
}
