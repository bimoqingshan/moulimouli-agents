import AVKit
import QuickLook
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import WebKit
import AstraviaKit

// MARK: - Automations

private extension AutomationListFilter {
	var title: String {
		switch self {
		case .all: L10n.MouliUI.searchTabAll
		case .enabled: L10n.TaskFilter.enabled
		case .paused: L10n.TaskFilter.paused
		case .done: L10n.TaskFilter.done
		}
	}
}

extension RemoteAutomationTask {
	var listStatus: String {
		if running { return "" }
		switch suspendedReason {
		case "session-deleted": return L10n.TaskFilter.sessionDeleted
		case "project-removed": return L10n.TaskFilter.projectRemoved
		default: return listCategory.title
		}
	}
}

private extension AutomationProjectScope {
	var label: String {
		if isConversation { return L10n.Home.conversation }
		return name.isEmpty || name == cwd ? cwd : "\(name) · \(cwd)"
	}
}

private struct AutomationHistorySelection: Identifiable {
	let id: AutomationHistorySource
	let title: String
}

struct AutomationsView: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var createOpen = false
	@State private var deleting: RemoteAutomationTask?
	@State private var editing: RemoteAutomationTask?
	@State private var notifying: RemoteAutomationTask?
	@State private var history: AutomationHistorySelection?
	@State private var query = ""
	@State private var filter = AutomationListFilter.all
	@State private var scope: AutomationProjectScope?
	@State private var focusedTaskID: String?

	init(initialProject: AutomationProjectScope? = nil, taskID: String? = nil) {
		_scope = State(initialValue: initialProject)
		_focusedTaskID = State(initialValue: taskID)
	}

	private var supported: Bool { model.link.desktop?.automations == true }
	private var canManage: Bool { model.paired && model.online && supported }

	private var projectControl: some View {
		let options = AutomationProjectScope.choices(projects: model.projects, tasks: model.automations)
		return HStack {
			Menu {
				Button(L10n.TaskScope.all) { scope = nil }
				ForEach(options, id: \.cwd) { project in
					Button(project.label) { scope = project }
				}
			} label: {
				HStack {
					Text(scope?.label ?? L10n.TaskScope.all).lineLimit(1).truncationMode(.middle)
					Image(systemName: "chevron.down").font(.caption)
				}
				.font(.subheadline.weight(.medium))
				.frame(minHeight: 44)
			}
			.accessibilityIdentifier("automation.scope")
			if let scope, model.link.desktop?.automationProjectHistory == true,
			   model.projects.contains(where: { $0.cwd == scope.cwd }) {
				Spacer(minLength: 8)
				Button(L10n.TaskScopeHistory.title) {
					history = AutomationHistorySelection(id: .project(scope.cwd), title: scope.label)
				}
				.font(.subheadline)
				.layoutPriority(1)
				.accessibilityIdentifier("automation.projectHistory")
			}
		}
		.buttonStyle(.borderless)
	}

	@ViewBuilder private var refreshFailure: some View {
		if model.automationLoad == .failed {
			HStack {
				Text(L10n.TaskOverview.failed).font(.subheadline)
				Spacer()
				Button(L10n.TaskOverview.retry) { Task { await model.refreshAutomations() } }
			}
		}
	}

	private func taskCard(_ task: RemoteAutomationTask) -> some View {
		VStack(alignment: .leading, spacing: 8) {
			HStack {
				VStack(alignment: .leading, spacing: 2) {
					Text(task.name).font(.headline)
					let meta = [task.listStatus, task.scheduleLabel, task.projectName].filter { !$0.isEmpty }.joined(separator: " · ")
					if !meta.isEmpty {
						Text(meta).font(.caption).foregroundStyle(Theme.dim)
					}
				}
				Spacer()
				Toggle(task.name, isOn: Binding(
					get: { task.enabled },
					set: { next in Task { _ = await model.toggleAutomation(task.id, enabled: next) } }
				))
				.labelsHidden()
				.accessibilityIdentifier("automation.toggle.\(task.id)")
			}
			AutomationRunTimes(task: task)
			if task.agentProfileId != nil && task.boundSessionId == nil {
				Label(task.agentName ?? L10n.TaskAgent.unavailable, systemImage: "person.crop.circle")
					.font(.caption).foregroundStyle(Theme.dim)
					.accessibilityIdentifier("automation.agent.\(task.id)")
			}
			if let choice = task.model {
				Label(choice.taskLabel, systemImage: "cpu").font(.caption).foregroundStyle(Theme.dim)
					.accessibilityIdentifier("automation.model.\(task.id)")
			}
			let instruction = AutomationInstruction(task.prompt)
			if let skill = instruction.skill {
				Label("\(L10n.TaskSkill.title) · \(skill.name)", systemImage: "sparkles")
					.font(.caption).foregroundStyle(Theme.dim)
					.accessibilityIdentifier("automation.skill.\(task.id)")
			}
			if !instruction.body.isEmpty {
				if focusedTaskID != nil {
					MarkdownView(text: instruction.body)
				} else {
					Text(instruction.body)
						.font(.subheadline)
						.foregroundStyle(Theme.dim)
						.lineLimit(2)
				}
			}
			if let summary = task.policy?.summary(includeDisabled: false), !summary.isEmpty {
				Text(summary)
					.font(.caption).foregroundStyle(Theme.dim)
					.accessibilityIdentifier("automation.policy.\(task.id)")
			}
			AutomationChatLink(task: task)
				.id(model.desktop?.pairingId)
			AutomationRunControls(task: task)
				.id(model.desktop?.pairingId)
			if model.link.desktop?.automationNotifications == true {
				Button(L10n.TaskNotifications.title, systemImage: "bell") { notifying = task }
					.font(.caption.weight(.medium))
					.disabled(!model.online)
					.accessibilityIdentifier("automation.notifications.\(task.id)")
			}
			if model.link.desktop?.automationManagement == true {
				HStack {
					Button(L10n.Scheduled.history, systemImage: "clock.arrow.circlepath") {
						history = AutomationHistorySelection(id: .task(task.id), title: task.name)
					}
					.accessibilityIdentifier("automation.history.\(task.id)")
					Spacer()
					if task.updatedAt != nil && task.targetMode != nil {
						Button(L10n.Scheduled.edit, systemImage: "pencil") { editing = task }
							.accessibilityIdentifier("automation.edit.\(task.id)")
					}
				}
				.font(.caption.weight(.medium))
			}
		}
		.buttonStyle(.borderless)
		.padding(.vertical, 4)
		.swipeActions(edge: .trailing) {
			Button(L10n.Cloud.delete, role: .destructive) { deleting = task }
		}
	}

	private func detail(in project: AutomationProjectScope, id: String) -> some View {
		List {
			HStack {
				Text(project.label).lineLimit(2).truncationMode(.middle)
				Spacer()
				Button(L10n.ProjectTask.all) { focusedTaskID = nil }
					.buttonStyle(.borderless).layoutPriority(1)
					.accessibilityIdentifier("automation.all")
			}
			.font(.subheadline)
			refreshFailure
			if let task = project.task(id: id, in: model.automations) {
				taskCard(task)
			} else if model.automationLoad == .ready {
				Text(L10n.ProjectTask.missing)
					.accessibilityIdentifier("automation.missing")
			} else if model.automationLoad != .failed {
				ProgressView()
			}
		}
		.listStyle(.insetGrouped)
		.refreshable { await model.refreshAutomations() }
	}

	var body: some View {
		Group {
			if !model.paired || !model.online {
				featureNotice(
					symbol: "qrcode.viewfinder",
					message: L10n.MouliUI.automationsNotConnected,
					actionTitle: L10n.Cloud.drawerPairQR
				) { router.openPairing() }
			} else if !supported {
				featureNotice(symbol: "clock", message: L10n.MouliUI.automationsUnsupportedDesktop)
			} else if let focusedTaskID, let scope {
				detail(in: scope, id: focusedTaskID)
			} else if model.automations.isEmpty {
				VStack {
					projectControl
					switch model.automationLoad {
					case .loading, .idle:
						ProgressView()
					case .failed:
						featureNotice(symbol: "exclamationmark.triangle", message: L10n.TaskOverview.failed, actionTitle: L10n.TaskOverview.retry) {
							Task { await model.refreshAutomations() }
						}
					case .ready:
						featureNotice(
							symbol: "clock",
							message: scope == nil ? L10n.MouliUI.automationsEmpty : L10n.TaskOverview.empty,
							hint: L10n.MouliUI.automationsEmptyHint,
							actionTitle: L10n.MouliUI.automationsNew
						) { createOpen = true }
					}
				}
			} else {
				let visible = filter.matching(model.automations, query: query, projectCwd: scope?.cwd)
				List {
					projectControl
					refreshFailure
					Picker(L10n.TaskFilter.status, selection: $filter) {
						ForEach(AutomationListFilter.allCases, id: \.self) { choice in
							Text(choice.title).tag(choice)
						}
					}
					.pickerStyle(.segmented)
					.accessibilityIdentifier("automation.filter")
					if visible.isEmpty {
						ContentUnavailableView {
							let emptyProject = scope != nil && filter == .all && query.isEmpty
							Label(emptyProject ? L10n.TaskOverview.empty : L10n.TaskFilter.noMatch, systemImage: emptyProject ? "clock" : "magnifyingglass")
						} actions: {
							if scope != nil && filter == .all && query.isEmpty {
								Button(L10n.MouliUI.automationsNew) { createOpen = true }
							}
							Button(L10n.TaskFilter.reset) {
								query = ""
								filter = .all
								scope = nil
							}
							.accessibilityIdentifier("automation.reset")
						}
					}
					ForEach(visible) { task in taskCard(task) }
				}
				.listStyle(.insetGrouped)
				.searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: L10n.TaskFilter.search)
				.refreshable { await model.refreshAutomations() }
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(focusedTaskID == nil ? L10n.MouliUI.automationsTitle : L10n.ProjectTask.detail)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			if canManage && focusedTaskID == nil {
				ToolbarItem(placement: .topBarTrailing) {
					Button { createOpen = true } label: { Image(systemName: "plus") }
						.accessibilityLabel(L10n.MouliUI.automationsNew)
						.accessibilityIdentifier("automation.new")
				}
			}
		}
		.task(id: canManage ? model.automationChanges : nil) {
			if canManage { await model.refreshAutomations() }
		}
		.onChange(of: model.desktop?.pairingId) { _, _ in
			createOpen = false
			query = ""
			filter = .all
			scope = nil
			editing = nil
			notifying = nil
			focusedTaskID = nil
			history = nil
			deleting = nil
		}
		.sheet(isPresented: $createOpen) {
			AutomationEditor(projects: model.projects, initialProjectCwd: scope?.creationCwd) { req in
				guard await model.createAutomation(req) else { return .failed }
				if !req.enabled, filter == .enabled || filter == .done { filter = .paused }
				return .saved
			}
		}
		.sheet(item: $notifying) { task in
			TaskNotificationsSheet(task: task)
		}
		.sheet(item: $editing) { task in
			AutomationEditor(projects: model.projects, editing: task) { req in
				await model.updateAutomation(task, with: req)
			}
		}
		.sheet(item: $history) { selection in
			AutomationHistoryView(source: selection.id, title: selection.title) { id in
				history = nil
				router.show(id)
			}
		}
		.alert(deleting?.name ?? "", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deleting = nil }
			Button(L10n.Cloud.delete, role: .destructive) {
				if let id = deleting?.id {
					Task { _ = await model.deleteAutomation(id) }
				}
				deleting = nil
			}
		} message: {
			Text(L10n.MouliUI.automationsDeleteConfirm)
		}
	}
}

private struct AutomationRunTimes: View {
	let task: RemoteAutomationTask

	var body: some View {
		if let last = task.lastRunDate {
			line(L10n.TaskTime.last, last)
				.accessibilityIdentifier("automation.last.\(task.id)")
		}
		let now = Date.now
		if let next = task.upcomingRun(after: now) {
			TimelineView(.explicit(AutomationCountdown.ticks(from: now, through: next))) { tick in
				if let countdown = AutomationCountdown(remaining: next.timeIntervalSince(tick.date)) {
					line("\(L10n.TaskTime.next) · \(countdown.label)", next)
						.accessibilityIdentifier("automation.next.\(task.id)")
				}
			}
			.id(next)
		}
	}

	private func line(_ label: String, _ date: Date) -> some View {
		let time = date.formatted(.dateTime.year().month().day().hour().minute().timeZone(.localizedGMT(.short)))
		return Text(verbatim: "\(label) · \(time)").font(.caption).foregroundStyle(Theme.dim)
	}
}

private struct AutomationChatLink: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	let task: RemoteAutomationTask
	@State private var looking = false
	@State private var problem: String?

	var body: some View {
		if let id = task.boundSessionId, let chat = model.session(id), chat.worktree?.removed != true {
			Button { router.show(id) } label: {
				Label([L10n.AutomationTarget.open, chat.title].filter { !$0.isEmpty }.joined(separator: " · "), systemImage: "bubble.left")
					.lineLimit(2)
			}
			.font(.caption.weight(.medium))
			.accessibilityIdentifier("automation.bound.\(task.id)")
		} else if task.awaitingSession && model.link.desktop?.automationDedicated == true {
			Text(L10n.DedicatedTask.pending).font(.caption).foregroundStyle(Theme.dim)
				.accessibilityIdentifier("automation.pending.\(task.id)")
		} else if model.link.desktop?.automationLatest == true,
		          task.boundSessionId != nil || (task.targetMode == "new-session" && (task.lastRunAt != nil || task.running)) {
			Button { problem = nil; looking = true } label: {
				let title = task.boundSessionId == nil ? L10n.LatestRun.open : L10n.AutomationTarget.open
				Label(looking ? L10n.LatestRun.looking : title, systemImage: "bubble.left")
			}
			.font(.caption.weight(.medium))
			.accessibilityIdentifier("automation.latest.\(task.id)")
			.disabled(looking)
			.task(id: looking) {
				guard looking else { return }
				let result = await model.latestAutomationSession(task)
				looking = false
				guard !Task.isCancelled else { return }
				switch result {
				case .available(let id): router.show(id)
				case .unavailable: problem = L10n.LatestRun.missing
				case .failed: problem = L10n.LatestRun.failed
				}
			}
			if let problem { Text(problem).font(.caption).foregroundStyle(Theme.red) }
		} else if task.targetMode == "same-session" {
			Text(L10n.AutomationTarget.sameSession).font(.caption).foregroundStyle(Theme.dim)
		}
	}
}

private struct AutomationRunControls: View {
	@Environment(AppModel.self) private var model
	let task: RemoteAutomationTask
	@State private var pending: RemoteAutomationTask?
	@State private var submitting = false
	@State private var stopNotice: String?
	@State private var startAccepted: Bool?

	private var starting: Bool { model.startingAutomations.contains(task.id) }

	private var canStop: Bool { model.online && task.running && task.runId != nil && model.link.desktop?.automationAbort == true }

	var body: some View {
		HStack {
			if task.running {
				Text(L10n.MouliUI.automationsRunning).font(.caption).foregroundStyle(Theme.blue)
			} else if let status = task.lastStatus, !status.isEmpty {
				// The task summary groups failed and aborted executions. Run history distinguishes them.
				Text(status == "failed" ? L10n.AutomationStop.incomplete : automationStatus(status))
					.font(.caption).foregroundStyle(Theme.dim)
			}
			Spacer()
			if canStop {
				Button(L10n.AutomationStop.action, systemImage: "stop.fill", role: .destructive) {
					pending = task
				}
				.disabled(submitting)
				.accessibilityIdentifier("automation.stop.\(task.id)")
			} else {
				Button(starting ? L10n.TaskStart.sending : L10n.MouliUI.automationsRunNow, systemImage: "play.fill") {
					pending = task
				}
				.disabled(task.running || starting || submitting)
				.accessibilityIdentifier("automation.run.\(task.id)")
			}
		}
		.font(.caption.weight(.medium))
		.onChange(of: task) { _, next in
			pending = nil
			startAccepted = nil
			if next.running { stopNotice = nil }
		}
		.onChange(of: starting) { _, active in if active { pending = nil } }
		.onChange(of: canStop) { _, allowed in if !allowed { pending = nil } }
		.alert(pending?.name ?? "", isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }), presenting: pending) { original in
			Button(L10n.Common.cancel, role: .cancel) { pending = nil }
			if original.running {
				Button(L10n.AutomationStop.action, role: .destructive) {
					submitting = true
					Task {
						defer { submitting = false }
						switch await model.stopAutomation(original) {
						case .requested: stopNotice = L10n.AutomationStop.requested
						case .changed: stopNotice = L10n.AutomationStop.changed
						case .failed: stopNotice = L10n.AutomationStop.failed
						}
					}
				}
			} else {
				Button(L10n.MouliUI.automationsRunNow) {
					stopNotice = nil
					startAccepted = nil
					Task {
						let accepted = await model.runAutomation(original)
						guard model.automations.contains(original) else { return }
						startAccepted = accepted
					}
				}
			}
		} message: { original in
			if original.running {
				Text(L10n.AutomationStop.warning)
			} else {
				let path = original.projectCwd
				let name = original.projectName
				let project = [name, name == path ? "" : path].filter { !$0.isEmpty }.joined(separator: " · ")
				Text(project.isEmpty ? L10n.TaskStart.warning : "\(project)\n\n\(L10n.TaskStart.warning)")
			}
		}
		if let startAccepted {
			Text(startAccepted ? L10n.TaskStart.accepted : L10n.TaskStart.unconfirmed)
				.font(.caption).foregroundStyle(Theme.dim)
				.accessibilityIdentifier("automation.run.notice.\(task.id)")
		} else if let stopNotice {
			Text(stopNotice).font(.caption).foregroundStyle(Theme.dim)
				.accessibilityIdentifier("automation.stop.notice.\(task.id)")
		}
	}
}

// MARK: - Abilities (Plugins & Skills)

struct AbilitiesView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var tab = 0
	@State private var filter = "all"
	@State private var query = ""
	@State private var uninstalling: RemoteSkillOption?

	private var filteredMarket: [CloudMarketSkill] {
		let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		return cloud.marketSkills.filter { item in
			let matchType = filter == "all" || item.type.lowercased() == filter
			let matchQ = q.isEmpty || item.name.lowercased().contains(q) || item.description.lowercased().contains(q)
			return matchType && matchQ
		}
	}

	private var computerSkills: [RemoteSkillOption] {
		let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		let all = model.skillCatalog(cwd: nil).options ?? []
		guard !q.isEmpty else { return all }
		return all.filter { $0.displayName.lowercased().contains(q) || $0.description.lowercased().contains(q) }
	}

	var body: some View {
		VStack(spacing: 10) {
			if model.link.desktop?.desktopIntegrations == true {
				NavigationLink {
					DesktopIntegrationsView()
				} label: {
					Label(L10n.Integrations.title, systemImage: "puzzlepiece.extension")
						.font(.subheadline.weight(.medium))
						.frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
				}
				.padding(.horizontal)
				.disabled(!model.online)
				.accessibilityIdentifier("abilities.integrations")
			}
			Picker("", selection: $tab) {
				Text(L10n.MouliUI.abilitiesTabMarket).tag(0)
				Text(L10n.MouliUI.abilitiesTabComputer).tag(1)
			}
			.pickerStyle(.segmented)
			.padding(.horizontal, 16)

			if tab == 0 {
				ScrollView(.horizontal, showsIndicators: false) {
					HStack(spacing: 8) {
						ForEach([
							("all", L10n.MouliUI.abilitiesFilterAll),
							("skill", L10n.MouliUI.abilitiesFilterSkill),
							("plugin", L10n.MouliUI.abilitiesFilterPlugin),
							("mcp", L10n.MouliUI.abilitiesFilterMcp),
							("bundle", L10n.MouliUI.abilitiesFilterBundle),
						], id: \.0) { key, title in
							Button {
								filter = key
							} label: {
								Text(title)
									.font(.caption.weight(.medium))
									.foregroundStyle(filter == key ? Theme.pillInk : Theme.ink)
									.padding(.horizontal, 14)
									.padding(.vertical, 7)
									.background(filter == key ? Theme.pill : Theme.card, in: .capsule)
							}
						}
					}
					.padding(.horizontal, 16)
				}
			}

			if tab == 0 {
				if filteredMarket.isEmpty {
					Spacer()
					Text(L10n.MouliUI.abilitiesEmpty).foregroundStyle(Theme.dim)
					Spacer()
				} else {
					List(filteredMarket) { item in
						HStack(spacing: 12) {
							SettingsIconBadge(systemName: "square.stack.3d.up", color: badgeColor(for: item.type), size: 36)
							VStack(alignment: .leading, spacing: 2) {
								Text(item.name).font(.headline).lineLimit(1)
								if !item.description.isEmpty {
									Text(item.description).font(.caption).foregroundStyle(Theme.dim).lineLimit(2)
								}
								let meta = [item.type.uppercased(), item.version.isEmpty ? nil : "v\(item.version)", item.author.isEmpty ? nil : item.author].compactMap { $0 }.joined(separator: " · ")
								Text(meta).font(.caption2).foregroundStyle(Theme.faint)
							}
							Spacer()
							Button(L10n.MouliUI.abilitiesUseNow) {
								cloud.setMode(.cloud, persist: true)
								cloud.newConversation()
								cloud.setDraftText(item.prompt.isEmpty ? item.description : item.prompt)
								router.activeFeature = nil
								router.showSettings = false
							}
							.buttonStyle(.borderedProminent)
							.controlSize(.small)
						}
						.padding(.vertical, 2)
						.contextMenu {
							if model.paired && model.online && model.link.desktop?.workspaceAdmin == true && item.type.lowercased() == "skill" {
								Button(L10n.MouliUI.skillInstallToComputer, systemImage: "arrow.down.circle") {
									Task { _ = await model.installMarketSkill(slug: item.slug) }
								}
							}
						}
					}
					.listStyle(.insetGrouped)
					.scrollContentBackground(.hidden)
				}
			} else if !model.paired {
				Spacer()
				Text(L10n.MouliUI.abilitiesComputerOffline).foregroundStyle(Theme.dim)
				Spacer()
			} else if computerSkills.isEmpty {
				Spacer()
				Text(L10n.MouliUI.abilitiesEmpty).foregroundStyle(Theme.dim)
				Spacer()
			} else {
				List(computerSkills) { skill in
					HStack(spacing: 12) {
						SettingsIconBadge(systemName: "wand.and.stars", color: skill.enabled ? MouliBadgeColors.blue : MouliBadgeColors.slate, size: 36)
						VStack(alignment: .leading, spacing: 2) {
							Text(skill.displayName)
								.font(.headline)
								.foregroundStyle(skill.enabled ? Theme.ink : Theme.dim)
								.lineLimit(1)
							if !skill.description.isEmpty {
								Text(skill.description).font(.caption).foregroundStyle(Theme.dim).lineLimit(2)
							}
							if !skill.source.isEmpty {
								let stateLabel = skill.enabled ? L10n.MouliUI.skillEnabled : L10n.MouliUI.skillDisabled
								Text("\(skill.source) · \(stateLabel)").font(.caption2).foregroundStyle(Theme.faint)
							}
						}
						Spacer()
						if model.link.desktop?.workspaceAdmin == true && skill.source != "builtin" {
							Toggle("", isOn: Binding(
								get: { skill.enabled },
								set: { _ in Task { _ = await model.toggleSkill(name: skill.name) } }
							))
							.labelsHidden()
						}
					}
					.swipeActions(edge: .trailing) {
						if model.link.desktop?.workspaceAdmin == true && skill.source != "builtin" {
							Button(L10n.MouliUI.skillUninstall, role: .destructive) {
								uninstalling = skill
							}
						}
					}
					.contextMenu {
						if model.link.desktop?.workspaceAdmin == true && skill.source != "builtin" {
							Button(skill.enabled ? L10n.MouliUI.skillDisabled : L10n.MouliUI.skillEnabled, systemImage: "power") {
								Task { _ = await model.toggleSkill(name: skill.name) }
							}
							Button(L10n.MouliUI.skillUninstall, systemImage: "trash", role: .destructive) {
								uninstalling = skill
							}
						}
					}
				}
				.listStyle(.insetGrouped)
				.scrollContentBackground(.hidden)
				.alert(uninstalling?.displayName ?? "", isPresented: Binding(get: { uninstalling != nil }, set: { if !$0 { uninstalling = nil } })) {
					Button(L10n.Common.cancel, role: .cancel) { uninstalling = nil }
					Button(L10n.MouliUI.skillUninstall, role: .destructive) {
						if let name = uninstalling?.name {
							Task { _ = await model.uninstallSkill(name: name) }
						}
						uninstalling = nil
					}
				} message: {
					Text(L10n.MouliUI.skillUninstallConfirm)
				}
			}
		}
		.searchable(text: $query, prompt: L10n.MouliUI.abilitiesSearchHint)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.abilitiesTitle)
		.navigationBarTitleDisplayMode(.inline)
		.task(id: tab) {
			if tab == 1 && model.paired && model.online {
				await model.loadSkills(cwd: nil)
			}
		}
	}

	private func badgeColor(for type: String) -> Color {
		switch type {
		case "plugin": MouliBadgeColors.violet
		case "mcp": MouliBadgeColors.teal
		case "bundle": MouliBadgeColors.orange
		default: MouliBadgeColors.blue
		}
	}
}

// MARK: - Memory

struct MemoryView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@State private var cloudDraft = ""
	@State private var scope = "user"
	@State private var selectedProjectCwd: String?
	@State private var notice: String?

	private var projects: [RemoteProjectSummary] { model.projects.filter { !$0.isConversation } }

	var body: some View {
		Form {
			if let notice {
				Section {
					Text(notice).font(.footnote).foregroundStyle(Theme.green)
				}
			}

			Section(L10n.MouliUI.memoryCloudSection) {
				Toggle(isOn: Binding(
					get: { cloud.cloudMemoryEnabled },
					set: { cloud.setCloudMemoryEnabled($0) }
				)) {
					Text(L10n.MouliUI.memoryCloudEnable)
				}
				Text(L10n.MouliUI.memoryCloudHint)
					.font(.caption)
					.foregroundStyle(Theme.dim)
				TextEditor(text: $cloudDraft)
					.frame(minHeight: 110)
				Button(L10n.Common.save) {
					cloud.setCloudMemoryText(cloudDraft.trimmingCharacters(in: .whitespacesAndNewlines))
					notice = L10n.MouliUI.memorySaved
				}
				.frame(maxWidth: .infinity)
			}

			Section(L10n.MouliUI.memoryDesktopSection) {
				if !model.paired || !model.online || model.link.desktop?.memory != true {
					Text(L10n.MouliUI.memoryDesktopOffline)
						.font(.subheadline)
						.foregroundStyle(Theme.dim)
				} else {
					if !projects.isEmpty {
						Picker("", selection: $scope) {
							Text(L10n.MouliUI.memoryScopeUser).tag("user")
							Text(L10n.MouliUI.memoryScopeProject).tag("project")
						}
						.pickerStyle(.segmented)
					}
					if scope == "project" && !projects.isEmpty {
						Picker(L10n.Home.pickProject, selection: $selectedProjectCwd) {
							Text(L10n.Home.pickProject).tag(String?.none)
							ForEach(projects, id: \.cwd) { project in
								Text("\(project.name) · \(project.cwd)").tag(Optional(project.cwd))
							}
						}
						.accessibilityIdentifier("memory.project")
						if let cwd = selectedProjectCwd, projects.contains(where: { $0.cwd == cwd }) {
							DesktopMemoryEditor(cwd: cwd).id(cwd)
						}
					} else {
						DesktopMemoryEditor(cwd: nil)
					}
				}
			}
		}
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.memoryTitle)
		.navigationBarTitleDisplayMode(.inline)
		.onAppear {
			cloudDraft = cloud.cloudMemoryText
		}
		.task(id: model.online) {
			if model.online { await model.refreshProjects() }
		}
	}
}

/// The editor is keyed by the chosen project. A previous read or save must
/// never populate an editor for another project, even when switching back.
private struct DesktopMemoryEditor: View {
	let cwd: String?
	@Environment(AppModel.self) private var model
	@State private var draft = ""
	@State private var ready = false
	@State private var saving = false
	@State private var saved: Bool?

	var body: some View {
		Group {
			if ready && model.memoryProjectCwd == cwd {
				TextEditor(text: $draft)
					.frame(minHeight: 130)
					.disabled(saving)
					.onChange(of: draft) { _, _ in saved = nil }
					.accessibilityIdentifier("memory.editor")
				Button(L10n.Common.save) {
					let content = draft
					saving = true
					Task {
						saved = await model.saveMemory(scope: cwd == nil ? "user" : "project", content: content, cwd: cwd)
						saving = false
					}
				}
				.frame(maxWidth: .infinity)
				.disabled(saving)
				.accessibilityIdentifier("memory.save")
				if let saved {
					Text(saved ? L10n.MouliUI.memorySaved : L10n.MouliUI.memorySaveFailed)
						.font(.footnote)
						.foregroundStyle(saved ? Theme.green : Theme.red)
				}
			} else if model.loadingMemory {
				ProgressView()
			} else {
				Button(L10n.Common.retry) { Task { await load() } }
			}
		}
		.task { await load() }
	}

	private func load() async {
		await model.loadMemory(cwd: cwd)
		guard !Task.isCancelled, model.memoryProjectCwd == cwd,
		      let file = cwd == nil ? model.memory?.user : model.memory?.project else { return }
		draft = file.content
		ready = true
	}
}

// MARK: - Global Search

struct GlobalSearchView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var query = ""
	@State private var tab = 0
	@State private var desktopSearch = DesktopSessionSearch()
	@State private var filters = DesktopSearchFilters()
	@State private var showFilters = false

	var body: some View {
		let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		let includesDesktop = tab == 0 || tab == 2
		let advanced = includesDesktop && model.online && model.link.desktop?.advancedSearch == true && model.link.desktop?.sessionSearch == true
		let activeFilters = advanced ? filters : DesktopSearchFilters()
		let cloudHits = !activeFilters.active && (tab == 0 || tab == 1) && !q.isEmpty
			? cloud.conversations.filter { $0.title.lowercased().contains(q) || $0.lastMessagePreview.lowercased().contains(q) }
			: []
		let request = DesktopSessionSearch.Request(query, model: model, enabled: includesDesktop, filters: activeFilters)
		let status = desktopSearch.status(for: request)
		let desktopHits = desktopSearch.hits(for: request, in: model.sessions)
		let desktopKey = model.desktop?.desktopIdentityKey
		let projectHits = !activeFilters.active && (tab == 0 || tab == 3) && !q.isEmpty
			? model.projects.filter { !$0.isConversation && ($0.name.lowercased().contains(q) || $0.cwd.lowercased().contains(q)) }
			: []

		VStack(spacing: 10) {
			Picker("", selection: $tab) {
				Text(L10n.MouliUI.searchTabAll).tag(0)
				Text(L10n.MouliUI.searchTabCloud).tag(1)
				Text(L10n.MouliUI.searchTabComputer).tag(2)
				Text(L10n.MouliUI.searchTabProjects).tag(3)
			}
			.pickerStyle(.segmented)
			.padding(.horizontal, 16)

			if advanced {
				HStack {
					Button(L10n.SessionTags.filter, systemImage: "line.3.horizontal.decrease.circle") { showFilters = true }
						.accessibilityIdentifier("search.filters")
					if filters.active { Button(L10n.SessionTags.clear) { filters = DesktopSearchFilters() } }
				}
				.font(.subheadline)
			}
			if q.isEmpty && !activeFilters.active {
				Spacer()
				Text(includesDesktop && model.online && model.link.desktop?.sessionSearch == true ? L10n.MouliUI.searchMessages : L10n.MouliUI.searchEmptyPrompt)
					.font(.subheadline)
					.foregroundStyle(Theme.dim)
					.multilineTextAlignment(.center)
					.padding(.horizontal, 32)
				Spacer()
			} else if cloudHits.isEmpty && desktopHits.isEmpty && projectHits.isEmpty {
				Spacer()
				searchFeedback(status, request: request, empty: true)
				if includesDesktop, !activeFilters.active, status == .idle || status == .failed { MoreDesktopSessionsButton() }
				Spacer()
			} else {
				List {
					if !cloudHits.isEmpty {
						Section(L10n.MouliUI.searchTabCloud) {
							ForEach(cloudHits) { conv in
								Button {
									cloud.setMode(.cloud, persist: true)
									cloud.selectConversation(conv.id)
									router.activeFeature = nil
									router.showSettings = false
								} label: {
									HStack(spacing: 12) {
										SettingsIconBadge(systemName: "bubble.left", color: MouliBadgeColors.blue, size: 32)
										VStack(alignment: .leading, spacing: 2) {
											Text(conv.title.isEmpty ? L10n.Cloud.untitled : conv.title).foregroundStyle(Theme.ink).lineLimit(1)
											if let name = cloud.workspace(conv.workspaceId)?.name {
												Label(name, systemImage: "folder").font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
											}
											if !conv.lastMessagePreview.isEmpty {
												Text(conv.lastMessagePreview).font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
											}
										}
									}
								}
							}
						}
					}
					if !desktopHits.isEmpty || status != .idle {
						Section(L10n.MouliUI.searchTabComputer) {
							ForEach(desktopHits) { hit in
								let session = hit.session
								Button {
									if model.prepareSearchHit(hit, from: desktopKey) { router.show(session.id) }
								} label: {
									HStack(spacing: 12) {
										SettingsIconBadge(systemName: "desktopcomputer", color: MouliBadgeColors.teal, size: 32)
										VStack(alignment: .leading, spacing: 2) {
											Text(session.title.isEmpty ? (session.preview ?? L10n.Home.untitled) : session.title).foregroundStyle(Theme.ink).lineLimit(1)
											if !hit.snippet.isEmpty {
												Text(hit.snippet).font(.subheadline).foregroundStyle(Theme.ink).lineLimit(3)
											}
											Text(session.projectName).font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
										}
									}
								}
								.accessibilityIdentifier("search.desktop.\(hit.id)")
							}
							searchFeedback(status, request: request, empty: false)
						}
					}
					if !projectHits.isEmpty {
						Section(L10n.MouliUI.searchTabProjects) {
							ForEach(projectHits, id: \.cwd) { proj in
								NavigationLink {
									ProjectView(cwd: proj.cwd)
								} label: {
									HStack(spacing: 12) {
										SettingsIconBadge(systemName: "folder", color: MouliBadgeColors.orange, size: 32)
										VStack(alignment: .leading, spacing: 2) {
											Text(proj.name).lineLimit(1)
											Text(proj.cwd).font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
										}
									}
								}
								.accessibilityIdentifier("search.project.\(proj.cwd)")
							}
						}
					}
					if includesDesktop, !activeFilters.active, status == .idle || status == .failed { MoreDesktopSessionsButton() }
				}
				.listStyle(.insetGrouped)
				.scrollContentBackground(.hidden)
			}
		}
		.sheet(isPresented: $showFilters) {
			if let desktopKey {
				SessionTagsView(sessionId: nil, desktopKey: desktopKey, apply: { filters = $0 }, filters: filters)
			}
		}
		.onChange(of: desktopKey) { _, _ in filters = DesktopSearchFilters(); showFilters = false }
		.task(id: request) { await desktopSearch.search(request, using: model) }
		.searchable(text: $query, prompt: L10n.MouliUI.searchPlaceholder)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.searchTitle)
		.navigationBarTitleDisplayMode(.inline)
	}

	@ViewBuilder
	private func searchFeedback(_ status: DesktopSessionSearch.Status, request: DesktopSessionSearch.Request, empty: Bool) -> some View {
		switch status {
		case .loading:
			ProgressView(L10n.MouliUI.searchLoading)
		case .failed:
			VStack {
				Text(L10n.MouliUI.searchFailed).foregroundStyle(Theme.dim)
				Button(L10n.Common.retry) {
					Task { await desktopSearch.search(request, using: model, delay: .zero) }
				}
			}
		case .tooLong:
			Text(L10n.MouliUI.searchTooLong).foregroundStyle(Theme.dim)
		case let .loaded(result) where result.hasMore:
			if model.link.desktop?.advancedSearch == true && !result.results.isEmpty {
				if desktopSearch.pageFailed { Text(L10n.SessionTags.searchFailed).foregroundStyle(Theme.dim) }
				Button(desktopSearch.pageFailed ? L10n.Common.retry : L10n.SessionTags.more) {
					Task { await desktopSearch.more(request, using: model) }
				}
				.disabled(desktopSearch.paging)
				.accessibilityIdentifier("search.more")
			} else {
				Text(L10n.MouliUI.searchLimit).font(.footnote).foregroundStyle(Theme.dim)
			}
		case .idle, .loaded:
			if empty { Text(L10n.MouliUI.searchNoResults).foregroundStyle(Theme.dim) }
		}
	}
}

// MARK: - Appearance & Font Size

struct AppearanceSettingsView: View {
	@Environment(CloudChatModel.self) private var cloud

	var body: some View {
		let factor = cloud.textScale.factor
		Form {
			Section(L10n.MouliUI.appearancePreviewHeader) {
				VStack(spacing: 12) {
					HStack {
						Spacer()
						Text(L10n.MouliUI.appearancePreviewUser)
							.font(.system(size: 15 * factor))
							.foregroundStyle(.white)
							.padding(.horizontal, 14)
							.padding(.vertical, 10)
							.background(Theme.userBubble, in: .rect(cornerRadius: 18))
					}
					HStack(alignment: .top, spacing: 10) {
						MouliBrandAvatar(size: 28, showBackdrop: true)
						Text(L10n.MouliUI.appearancePreviewAssistant)
							.font(.system(size: 15 * factor))
							.foregroundStyle(Theme.ink)
							.padding(.horizontal, 14)
							.padding(.vertical, 10)
							.background(Theme.card2, in: .rect(cornerRadius: 18))
						Spacer(minLength: 0)
					}
				}
				.padding(.vertical, 6)
			}

			Section(L10n.MouliUI.appearanceFontSize) {
				Picker("", selection: Binding(
					get: { cloud.textScale },
					set: { cloud.setTextScale($0) }
				)) {
					Text(L10n.MouliUI.appearanceFontSmall).tag(ChatTextScale.small)
					Text(L10n.MouliUI.appearanceFontStandard).tag(ChatTextScale.standard)
					Text(L10n.MouliUI.appearanceFontLarge).tag(ChatTextScale.large)
					Text(L10n.MouliUI.appearanceFontXLarge).tag(ChatTextScale.extraLarge)
				}
				.pickerStyle(.segmented)
			}

			Section(L10n.MouliUI.appearanceTitle) {
				Picker("", selection: Binding(
					get: { cloud.themeMode },
					set: { cloud.setThemeMode($0) }
				)) {
					Text(L10n.MouliUI.appearanceThemeSystem).tag(AppThemeMode.system)
					Text(L10n.MouliUI.appearanceThemeLight).tag(AppThemeMode.light)
					Text(L10n.MouliUI.appearanceThemeDark).tag(AppThemeMode.dark)
				}
				.pickerStyle(.segmented)
			}
		}
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.appearanceTitle)
		.navigationBarTitleDisplayMode(.inline)
	}
}

// MARK: - Voice & Read Aloud

struct VoiceSettingsView: View {
	@Environment(CloudChatModel.self) private var cloud

	var body: some View {
		let playing = ReadAloud.shared.turnId == "voice.sample"
		Form {
			Section {
				Toggle(L10n.MouliUI.voiceAutoRead, isOn: Binding(
					get: { cloud.voiceAutoRead },
					set: { enabled in
						cloud.setVoiceAutoRead(enabled)
						UserDefaults.standard.set(enabled, forKey: ReadAloud.autoReadKey)
					}
				))
				Text(L10n.MouliUI.voiceAutoReadHint)
					.font(.caption)
					.foregroundStyle(Theme.dim)
			}

			Section(L10n.MouliUI.voiceRateHeader) {
				Picker("", selection: Binding(
					get: { cloud.voiceRate },
					set: { cloud.setVoiceRate($0) }
				)) {
					Text("0.8x").tag(Float(0.8))
					Text("1.0x").tag(Float(1.0))
					Text("1.2x").tag(Float(1.2))
					Text("1.4x").tag(Float(1.4))
				}
				.pickerStyle(.segmented)

				Button {
					ReadAloud.shared.toggle(turnId: "voice.sample", markdown: L10n.MouliUI.voiceSampleText, rate: cloud.voiceRate)
				} label: {
					HStack {
						Spacer()
						Label(playing ? L10n.MouliUI.voiceTestStop : L10n.MouliUI.voiceTestButton, systemImage: playing ? "stop.fill" : "speaker.wave.2.fill")
						Spacer()
					}
				}
			}
		}
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.voiceTitle)
		.navigationBarTitleDisplayMode(.inline)
		.onDisappear { ReadAloud.shared.stop() }
	}
}

// MARK: - Computer & Remote Control

struct ComputerSettingsView: View {
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(Router.self) private var router
	@State private var confirmUnpair = false

	var body: some View {
		List {
			Section {
				if let desktop = model.desktop, model.paired {
					VStack(spacing: 10) {
						SettingsIconBadge(systemName: "desktopcomputer", color: model.online ? MouliBadgeColors.green : MouliBadgeColors.blue, size: 54)
						Text(desktop.desktopName).font(.title3.weight(.semibold))
						Text(linkSummary)
							.font(.subheadline)
							.foregroundStyle(model.online ? Theme.green : Theme.dim)
					}
					.frame(maxWidth: .infinity)
					.padding(.vertical, 8)
					if model.online {
						LabeledContent(L10n.Settings.latency, value: latency)
						LabeledContent(L10n.Settings.load, value: load)
					}
					Button { router.openRemote() } label: {
						Label(L10n.Remote.title, systemImage: "display")
					}
					Button(L10n.Settings.rescan) { router.openPairing() }
				} else {
					Button { router.openPairing() } label: {
						Label(L10n.Settings.scanToConnect, systemImage: "qrcode.viewfinder")
					}
				}
			}

			if cloud.authenticated && !cloud.onlineDesktops.isEmpty {
				Section(L10n.Cloud.settingsComputersHeader) {
					ForEach(cloud.onlineDesktops) { desktop in
						HStack {
							VStack(alignment: .leading, spacing: 2) {
								Text(desktop.deviceName)
								if !desktop.osLabel.isEmpty {
									Text(desktop.osLabel).font(.caption).foregroundStyle(Theme.dim)
								}
							}
							Spacer()
							if cloud.pairingDesktopId == desktop.deviceId {
								ProgressView().controlSize(.small)
							} else {
								Button(L10n.Cloud.drawerConnect) {
									Task {
										if let uri = await cloud.pairWithOnlineDesktop(desktop.deviceId) {
											cloud.setMode(.computer, persist: true)
											_ = await model.pairWithCode(uri)
										}
									}
								}
								.buttonStyle(.bordered)
								.controlSize(.small)
							}
						}
					}
				}
			}

			if model.paired {
				Section {
					Button(L10n.Settings.unpair, role: .destructive) { confirmUnpair = true }
						.frame(maxWidth: .infinity)
				} footer: {
					Text(L10n.Settings.unpairHint)
				}
			}
		}
		.listStyle(.insetGrouped)
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.computerSettingsTitle)
		.navigationBarTitleDisplayMode(.inline)
		.alert(L10n.Settings.unpair, isPresented: $confirmUnpair) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Settings.unpair, role: .destructive) { model.unpair() }
		} message: {
			Text(L10n.Settings.unpairConfirm)
		}
	}

	private var linkSummary: String {
		switch LinkIndicator(model.link) {
		case .online:
			guard let channel = model.link.channel else { return L10n.Common.online }
			return "\(L10n.Common.online) · \(channel.label)"
		case .connecting: return L10n.Link.connecting
		case let .reconnecting(attempt): return L10n.Link.reconnecting(attempt)
		case .offline: return L10n.Common.offline
		}
	}

	private var latency: String {
		guard let rtt = model.link.rttMs, rtt > 0 else { return "—" }
		return L10n.Link.latency(Int(rtt.rounded()))
	}

	private var load: String {
		let running = Int(model.link.desktop?.runningSessionCount ?? 0)
		return running > 0 ? L10n.Settings.loadValue(running) : L10n.Settings.loadIdle
	}
}

private func featureNotice(
	symbol: String,
	message: String,
	hint: String? = nil,
	actionTitle: String? = nil,
	action: (() -> Void)? = nil
) -> some View {
	VStack(spacing: 12) {
		Image(systemName: symbol)
			.font(.system(size: 36))
			.foregroundStyle(Theme.dim)
		Text(message)
			.font(.headline)
			.multilineTextAlignment(.center)
		if let hint {
			Text(hint)
				.font(.subheadline)
				.foregroundStyle(Theme.dim)
				.multilineTextAlignment(.center)
		}
		if let actionTitle, let action {
			Button(actionTitle, action: action)
				.buttonStyle(.borderedProminent)
				.padding(.top, 4)
		}
	}
	.padding(28)
	.background(Theme.card, in: .rect(cornerRadius: 22))
	.padding(24)
}

// MARK: - Resource Library

struct ResourceLibraryView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var sourceFilter: ResourceSourceFilter = .all
	@State private var category: ResourceCategory = .all
	@State private var groupMode: ResourceGroupMode = .timeline
	@State private var query = ""
	@State private var previewCloudItem: ResourceLibraryItem?
	@State private var previewDesktopItem: ResourceLibraryItem?
	@State private var deletingItem: ResourceLibraryItem?

	private var allItems: [ResourceLibraryItem] {
		ResourceLibraryCatalog.merge(cloud: cloud.cloudResources, desktop: model.resources)
	}

	private var counts: [ResourceCategory: Int] {
		ResourceLibraryCatalog.counts(for: allItems, source: sourceFilter, query: query)
	}

	private var filteredItems: [ResourceLibraryItem] {
		ResourceLibraryCatalog.filter(allItems, source: sourceFilter, category: category, query: query)
	}

	private var groupedItems: [ResourceConversationGroup] {
		ResourceLibraryCatalog.groupByConversation(filteredItems)
	}

	private var useMediaGrid: Bool {
		groupMode == .timeline && (category == .image || category == .video)
	}

	private var isLoading: Bool {
		(cloud.loadingResources || model.loadingResources) && allItems.isEmpty
	}

	private var computerHint: String? {
		guard sourceFilter == .all || sourceFilter == .computer else { return nil }
		if !model.paired || !model.online {
			return L10n.MouliUI.resourcesComputerOfflineHint
		}
		if model.link.desktop?.resources != true {
			return L10n.MouliUI.resourcesComputerUnsupportedHint
		}
		return nil
	}

	var body: some View {
		VStack(spacing: 10) {
			Picker("", selection: $sourceFilter) {
				Text(L10n.MouliUI.resourcesSourceAll).tag(ResourceSourceFilter.all)
				Text(L10n.MouliUI.resourcesSourceCloud).tag(ResourceSourceFilter.cloud)
				Text(L10n.MouliUI.resourcesSourceComputer).tag(ResourceSourceFilter.computer)
			}
			.pickerStyle(.segmented)
			.padding(.horizontal, 16)

			ScrollView(.horizontal, showsIndicators: false) {
				HStack(spacing: 8) {
					ForEach(ResourceCategory.allCases) { cat in
						let count = counts[cat] ?? 0
						Button {
							category = cat
						} label: {
							HStack(spacing: 5) {
								Text(categoryLabel(cat))
									.font(.caption.weight(.medium))
								if count > 0 {
									Text("\(count)")
										.font(.caption2.weight(.semibold))
										.opacity(0.75)
								}
							}
							.foregroundStyle(category == cat ? Theme.pillInk : Theme.ink)
							.padding(.horizontal, 13)
							.padding(.vertical, 7)
							.background(category == cat ? Theme.pill : Theme.card, in: .capsule)
						}
						.buttonStyle(.plain)
					}
				}
				.padding(.horizontal, 16)
			}

			if let hint = computerHint, sourceFilter == .computer {
				Text(hint)
					.font(.caption)
					.foregroundStyle(Theme.dim)
					.padding(.horizontal, 16)
					.frame(maxWidth: .infinity, alignment: .leading)
			}

			if isLoading {
				Spacer()
				ProgressView()
				Spacer()
			} else if filteredItems.isEmpty {
				Spacer()
				featureNotice(
					symbol: "tray.full",
					message: L10n.MouliUI.resourcesEmpty,
					hint: computerHint ?? L10n.MouliUI.resourcesEmptyHint
				)
				Spacer()
			} else if useMediaGrid {
				ScrollView {
					LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
						ForEach(filteredItems) { item in
							mediaGridCard(item)
						}
					}
					.padding(.horizontal, 16)
					.padding(.vertical, 8)
				}
				.refreshable { await refreshAll() }
			} else if groupMode == .conversation {
				List {
					ForEach(groupedItems) { group in
						Section {
							ForEach(group.items) { item in
								resourceRow(item)
							}
						} header: {
							HStack(spacing: 8) {
								Image(systemName: group.source == .cloud ? "cloud" : "laptopcomputer")
									.font(.caption)
								Text(group.title.isEmpty ? L10n.Cloud.untitled : group.title)
									.lineLimit(1)
								Spacer()
								Text(L10n.MouliUI.resourcesItemsCount(group.items.count))
									.font(.caption2)
									.foregroundStyle(Theme.faint)
								if !group.conversationId.isEmpty {
									Button(L10n.MouliUI.resourcesOpenConversation) {
										openConversation(source: group.source, conversationId: group.conversationId)
									}
									.font(.caption.weight(.medium))
								}
							}
						}
					}
				}
				.listStyle(.insetGrouped)
				.scrollContentBackground(.hidden)
				.refreshable { await refreshAll() }
			} else {
				List {
					if let hint = computerHint {
						Section {
							Text(hint)
								.font(.caption)
								.foregroundStyle(Theme.dim)
						}
					}
					Section {
						ForEach(filteredItems) { item in
							resourceRow(item)
						}
					}
				}
				.listStyle(.insetGrouped)
				.scrollContentBackground(.hidden)
				.refreshable { await refreshAll() }
			}
		}
		.searchable(text: $query, prompt: L10n.MouliUI.resourcesSearchPlaceholder)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.resourcesTitle)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			ToolbarItem(placement: .topBarLeading) {
				Menu {
					Button {
						groupMode = .timeline
					} label: {
						Label(L10n.MouliUI.resourcesGroupTimeline, systemImage: groupMode == .timeline ? "checkmark" : "clock")
					}
					Button {
						groupMode = .conversation
					} label: {
						Label(L10n.MouliUI.resourcesGroupConversation, systemImage: groupMode == .conversation ? "checkmark" : "bubble.left.and.bubble.right")
					}
				} label: {
					Image(systemName: groupMode == .conversation ? "list.bullet.indent" : "clock")
				}
			}
			ToolbarItem(placement: .topBarTrailing) {
				Button {
					Task { await refreshAll() }
				} label: {
					Image(systemName: "arrow.clockwise")
				}
			}
		}
		.task(id: "\(cloud.authenticated)-\(model.online)-\(model.link.desktop?.resources == true)") {
			await refreshAll()
		}
		.sheet(item: $previewCloudItem) { item in
			CloudResourcePreviewSheet(item: item)
		}
		.sheet(item: $previewDesktopItem) { item in
			NavigationStack {
				FilePreviewScreen(sessionId: item.conversationId, path: item.desktopPath, title: item.displayName)
					.toolbar {
						ToolbarItem(placement: .topBarTrailing) {
							Button(L10n.Common.close, systemImage: "xmark") { previewDesktopItem = nil }
						}
					}
			}
			.presentationDragIndicator(.visible)
			.presentationSizing(.page)
		}
		.alert(deletingItem?.displayName ?? "", isPresented: Binding(get: { deletingItem != nil }, set: { if !$0 { deletingItem = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingItem = nil }
			Button(L10n.MouliUI.resourcesDelete, role: .destructive) {
				if let id = deletingItem?.cloudAssetId, !id.isEmpty {
					Task { _ = await cloud.deleteCloudResource(id) }
				}
				deletingItem = nil
			}
		} message: {
			Text(L10n.MouliUI.resourcesDeleteConfirm)
		}
	}

	private func refreshAll() async {
		async let cloudTask: Void = cloud.refreshCloudResources()
		async let desktopTask: Void = model.refreshResources()
		_ = await (cloudTask, desktopTask)
	}

	private func openItem(_ item: ResourceLibraryItem) {
		switch item.source {
		case .computer:
			previewDesktopItem = item
		case .cloud:
			previewCloudItem = item
		}
	}

	private func openConversation(source: ResourceSource, conversationId: String) {
		guard !conversationId.isEmpty else { return }
		switch source {
		case .cloud:
			router.activeFeature = nil
			cloud.setMode(.cloud, persist: true)
			cloud.selectConversation(conversationId)
		case .computer:
			router.show(conversationId)
		}
	}

	@ViewBuilder
	private func resourceRow(_ item: ResourceLibraryItem) -> some View {
		Button {
			openItem(item)
		} label: {
			HStack(spacing: 12) {
				resourceThumbnail(item, size: 42)
				VStack(alignment: .leading, spacing: 3) {
					Text(item.displayName)
						.font(.subheadline.weight(.medium))
						.foregroundStyle(Theme.ink)
						.lineLimit(1)
						.truncationMode(.middle)
					let metaParts: [String] = [
						item.source == .cloud ? L10n.MouliUI.resourcesSourceCloud : L10n.MouliUI.resourcesSourceComputer,
						item.sizeBytes > 0 ? FileIcon.size(Double(item.sizeBytes)) : "",
						item.createdAtMs > 0 ? TimeFormat.relative(Double(item.createdAtMs)) : "",
					].filter { !$0.isEmpty }
					Text(metaParts.joined(separator: " · "))
						.font(.caption2)
						.foregroundStyle(Theme.dim)
						.lineLimit(1)
					if groupMode == .timeline, !item.conversationTitle.isEmpty {
						Text(item.conversationTitle)
							.font(.caption2)
							.foregroundStyle(Theme.faint)
							.lineLimit(1)
					}
				}
				Spacer(minLength: 4)
				Text(originLabel(item.origin))
					.font(.caption2)
					.foregroundStyle(Theme.dim)
					.padding(.horizontal, 8)
					.padding(.vertical, 3)
					.background(Theme.card2, in: .capsule)
			}
			.contentShape(.rect)
		}
		.buttonStyle(.plain)
		.contextMenu {
			if !item.conversationId.isEmpty {
				Button(L10n.MouliUI.resourcesOpenConversation, systemImage: "bubble.left") {
					openConversation(source: item.source, conversationId: item.conversationId)
				}
			}
			if item.source == .cloud, item.deletable, !item.cloudAssetId.isEmpty {
				Button(L10n.MouliUI.resourcesDelete, systemImage: "trash", role: .destructive) {
					deletingItem = item
				}
			}
		}
		.swipeActions(edge: .trailing) {
			if item.source == .cloud, item.deletable, !item.cloudAssetId.isEmpty {
				Button(L10n.MouliUI.resourcesDelete, role: .destructive) {
					deletingItem = item
				}
			}
		}
	}

	private func mediaGridCard(_ item: ResourceLibraryItem) -> some View {
		Button {
			openItem(item)
		} label: {
			VStack(alignment: .leading, spacing: 6) {
				ZStack(alignment: .bottomTrailing) {
					if item.source == .cloud, item.category == .image {
						if let url = URL(string: item.cloudAssetUrl), !item.cloudAssetUrl.isEmpty {
							AsyncImage(url: url) { phase in
								if let image = phase.image {
									image.resizable().scaledToFill()
								} else {
									categoryPlaceholder(item)
								}
							}
						} else if let img = decodeInlineResourceImage(item.cloudDataUrl) {
							Image(uiImage: img).resizable().scaledToFill()
						} else {
							categoryPlaceholder(item)
						}
					} else {
						categoryPlaceholder(item)
					}
					Text(item.source == .cloud ? L10n.MouliUI.resourcesSourceCloud : L10n.MouliUI.resourcesSourceComputer)
						.font(.system(size: 10, weight: .medium))
						.foregroundStyle(.white)
						.padding(.horizontal, 6)
						.padding(.vertical, 2)
						.background(.black.opacity(0.6), in: .capsule)
						.padding(6)
				}
				.frame(height: 128)
				.frame(maxWidth: .infinity)
				.clipped()
				.background(Theme.card2)
				.clipShape(.rect(cornerRadius: 12))

				Text(item.displayName)
					.font(.caption.weight(.medium))
					.foregroundStyle(Theme.ink)
					.lineLimit(1)
				Text(item.conversationTitle.isEmpty ? TimeFormat.relative(Double(item.createdAtMs)) : item.conversationTitle)
					.font(.caption2)
					.foregroundStyle(Theme.dim)
					.lineLimit(1)
			}
			.padding(8)
			.background(Theme.card, in: .rect(cornerRadius: 16))
		}
		.buttonStyle(.plain)
		.contextMenu {
			if !item.conversationId.isEmpty {
				Button(L10n.MouliUI.resourcesOpenConversation, systemImage: "bubble.left") {
					openConversation(source: item.source, conversationId: item.conversationId)
				}
			}
			if item.source == .cloud, item.deletable, !item.cloudAssetId.isEmpty {
				Button(L10n.MouliUI.resourcesDelete, systemImage: "trash", role: .destructive) {
					deletingItem = item
				}
			}
		}
	}

	@ViewBuilder
	private func resourceThumbnail(_ item: ResourceLibraryItem, size: CGFloat) -> some View {
		if item.source == .cloud, item.category == .image {
			if let url = URL(string: item.cloudAssetUrl), !item.cloudAssetUrl.isEmpty {
				AsyncImage(url: url) { phase in
					if let image = phase.image {
						image.resizable().scaledToFill()
					} else {
						SettingsIconBadge(systemName: categorySymbol(item.category), color: categoryColor(item.category), size: size)
					}
				}
				.frame(width: size, height: size)
				.clipShape(.rect(cornerRadius: 10))
			} else if let img = decodeInlineResourceImage(item.cloudDataUrl) {
				Image(uiImage: img)
					.resizable()
					.scaledToFill()
					.frame(width: size, height: size)
					.clipShape(.rect(cornerRadius: 10))
			} else {
				SettingsIconBadge(systemName: categorySymbol(item.category), color: categoryColor(item.category), size: size)
			}
		} else {
			SettingsIconBadge(systemName: categorySymbol(item.category), color: categoryColor(item.category), size: size)
		}
	}

	private func categoryPlaceholder(_ item: ResourceLibraryItem) -> some View {
		ZStack {
			categoryColor(item.category).opacity(0.14)
			Image(systemName: categorySymbol(item.category))
				.font(.system(size: 28))
				.foregroundStyle(categoryColor(item.category))
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
	}

	private func categoryLabel(_ category: ResourceCategory) -> String {
		switch category {
		case .all: L10n.MouliUI.resourcesCategoryAll
		case .image: L10n.MouliUI.resourcesCategoryImage
		case .video: L10n.MouliUI.resourcesCategoryVideo
		case .document: L10n.MouliUI.resourcesCategoryDocument
		case .code: L10n.MouliUI.resourcesCategoryCode
		case .other: L10n.MouliUI.resourcesCategoryOther
		}
	}

	private func categorySymbol(_ category: ResourceCategory) -> String {
		switch category {
		case .all: "tray.full"
		case .image: "photo"
		case .video: "film"
		case .document: "doc.richtext"
		case .code: "chevron.left.forwardslash.chevron.right"
		case .other: "doc"
		}
	}

	private func categoryColor(_ category: ResourceCategory) -> Color {
		switch category {
		case .all: MouliBadgeColors.slate
		case .image: MouliBadgeColors.blue
		case .video: MouliBadgeColors.violet
		case .document: MouliBadgeColors.orange
		case .code: MouliBadgeColors.teal
		case .other: MouliBadgeColors.slate
		}
	}

	private func originLabel(_ origin: ResourceOrigin) -> String {
		switch origin {
		case .upload: L10n.MouliUI.resourcesOriginUpload
		case .generated, .toolMedia: L10n.MouliUI.resourcesOriginGenerated
		case .toolFile, .replyLink: L10n.MouliUI.resourcesOriginFile
		}
	}
}

private func decodeInlineResourceImage(_ dataUrl: String) -> UIImage? {
	guard dataUrl.hasPrefix("data:"), let comma = dataUrl.firstIndex(of: ",") else { return nil }
	let encoded = String(dataUrl[dataUrl.index(after: comma)...])
	guard let data = Data(base64Encoded: encoded) else { return nil }
	return UIImage(data: data)
}

struct CloudResourcePreviewSheet: View {
	let item: ResourceLibraryItem
	var signedFile = false
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.dismiss) private var dismiss
	@State private var localURL: URL?
	@State private var textPreview: String?
	@State private var imagePreview: UIImage?
	@State private var htmlPreview: String?
	@State private var loading = false
	@State private var loadError: String?

	var body: some View {
		NavigationStack {
			Group {
				if loading {
					ProgressView(L10n.Files.loading)
				} else if let loadError {
					ContentUnavailableView(loadError, systemImage: "exclamationmark.triangle")
				} else if !signedFile, item.category == .video, let url = URL(string: item.cloudAssetUrl), !item.cloudAssetUrl.isEmpty {
					VideoPlayer(player: AVPlayer(url: url))
						.ignoresSafeArea(edges: .bottom)
				} else if let imagePreview {
					ScrollView([.horizontal, .vertical]) {
						Image(uiImage: imagePreview)
							.resizable()
							.scaledToFit()
							.frame(maxWidth: .infinity)
					}
				} else if let htmlPreview {
					ResourceHTMLWebView(html: htmlPreview)
				} else if let textPreview {
					if ["md", "markdown", "mdx"].contains(FileNames.extensionOf(item.name)) {
						ScrollView {
							MarkdownView(text: textPreview)
								.padding(20)
						}
					} else {
						ScrollView {
							Text(textPreview)
								.font(.system(size: 13, design: .monospaced))
								.textSelection(.enabled)
								.frame(maxWidth: .infinity, alignment: .leading)
								.padding(16)
						}
					}
				} else if let localURL {
					ResourceQuickLookView(url: localURL)
				} else {
					ContentUnavailableView(L10n.Files.unsupported, systemImage: FileIcon.symbol(for: item.name))
				}
			}
			.frame(maxWidth: .infinity, maxHeight: .infinity)
			.background(Theme.page)
			.navigationTitle(item.displayName)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.close) { dismiss() }
				}
				if let localURL {
					ToolbarItem(placement: .topBarTrailing) {
						ShareLink(item: localURL) {
							Image(systemName: "square.and.arrow.up")
						}
						.accessibilityLabel(L10n.MouliUI.resourcesShare)
					}
				}
			}
			.task { await loadContent() }
		}
		.presentationDragIndicator(.visible)
		.presentationSizing(.page)
	}

	private func loadContent() async {
		if !signedFile && item.category == .video && !item.cloudAssetUrl.isEmpty {
			return
		}
		loading = true
		defer { loading = false }

		if !item.cloudTextContent.isEmpty {
			let data = Data(item.cloudTextContent.utf8)
			localURL = try? writeTempResource(name: item.name, data: data)
			let ext = FileNames.extensionOf(item.name)
			if item.kind == "html" || item.kind == "slides" || ext == "html" || ext == "htm" {
				htmlPreview = item.cloudTextContent
			} else {
				textPreview = item.cloudTextContent
			}
			return
		}

		if let inlineImg = decodeInlineResourceImage(item.cloudDataUrl) {
			imagePreview = inlineImg
			if let png = inlineImg.pngData() {
				localURL = try? writeTempResource(name: item.name, data: png)
			}
			return
		}

		let targetURL = !item.cloudPreviewUrl.isEmpty && ["pptx", "docx", "xlsx"].contains(item.kind)
			? item.cloudPreviewUrl
			: item.cloudAssetUrl
		guard !targetURL.isEmpty else {
			loadError = L10n.Files.notFound
			return
		}

		do {
			let data = try await cloud.downloadCloudAssetData(url: targetURL, signed: signedFile)
			let saved = try writeTempResource(name: item.name, data: data)
			localURL = saved
			let ext = FileNames.extensionOf(item.name)
			if item.category == .image, let img = UIImage(data: data) {
				imagePreview = img
			} else if (item.kind == "html" || item.kind == "slides" || ext == "html" || ext == "htm"),
			          let text = FileText.decode(data)
			{
				if signedFile { textPreview = text }
				else { htmlPreview = text }
			} else if (item.category == .code || ["md", "markdown", "mdx", "txt"].contains(ext)),
			          let text = FileText.decode(data)
			{
				textPreview = text
			}
		} catch {
			loadError = error.localizedDescription
		}
	}

	private func writeTempResource(name: String, data: Data) throws -> URL {
		let dir = FileManager.default.temporaryDirectory
			.appendingPathComponent("cloud-resources", isDirectory: true)
			.appendingPathComponent(UUID().uuidString, isDirectory: true)
		try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
		let safeName = name.split(separator: "/").last.map(String.init) ?? "resource"
		let fileURL = dir.appendingPathComponent(safeName)
		try data.write(to: fileURL, options: .atomic)
		return fileURL
	}
}

private struct ResourceHTMLWebView: UIViewRepresentable {
	let html: String

	func makeUIView(context: Context) -> WKWebView {
		let config = WKWebViewConfiguration()
		config.websiteDataStore = .nonPersistent()
		let webView = WKWebView(frame: .zero, configuration: config)
		webView.loadHTMLString(html, baseURL: nil)
		return webView
	}

	func updateUIView(_ uiView: WKWebView, context: Context) {}
}

private struct ResourceQuickLookView: UIViewControllerRepresentable {
	let url: URL

	func makeCoordinator() -> Coordinator { Coordinator(url: url) }

	func makeUIViewController(context: Context) -> QLPreviewController {
		let controller = QLPreviewController()
		controller.dataSource = context.coordinator
		return controller
	}

	func updateUIViewController(_ uiViewController: QLPreviewController, context: Context) {
		context.coordinator.url = url
		uiViewController.reloadData()
	}

	final class Coordinator: NSObject, QLPreviewControllerDataSource {
		var url: URL
		init(url: URL) { self.url = url }
		func numberOfPreviewItems(in controller: QLPreviewController) -> Int { 1 }
		func previewController(_ controller: QLPreviewController, previewItemAt index: Int) -> QLPreviewItem {
			url as NSURL
		}
	}
}

// MARK: - Knowledge Base

private struct KnowledgeRecordsLink: View {
	@Environment(AppModel.self) private var model
	@State private var showing = false

	var body: some View {
		if model.online, model.link.desktop?.knowledge == true, model.link.desktop?.knowledgeRecords == true {
			Button { showing = true } label: {
				Label(L10n.KnowledgeRecords.title, systemImage: "clock.arrow.circlepath")
					.font(.subheadline.weight(.medium))
					.frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
					.padding(.horizontal)
			}
			.background(.bar)
			.accessibilityIdentifier("knowledge.records")
			.sheet(isPresented: $showing) { KnowledgeRecordsView() }
		}
	}
}

private struct KnowledgeRecordsView: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var record: RemoteKnowledgeRecord?
	@State private var loading = true
	@State private var failed = false
	@State private var cursor: String?

	var body: some View {
		NavigationStack {
			VStack(spacing: 0) {
				HStack {
					Button(L10n.KnowledgeRecords.older) { show(record?.olderId) }
						.disabled(record?.olderId == nil)
						.accessibilityIdentifier("knowledge.records.older")
					Spacer()
					Button(L10n.KnowledgeRecords.latest) { show(nil) }
						.accessibilityIdentifier("knowledge.records.latest")
					Spacer()
					Button(L10n.KnowledgeRecords.newer) { show(record?.newerId) }
						.disabled(record?.newerId == nil)
						.accessibilityIdentifier("knowledge.records.newer")
				}
				.disabled(loading)
				.padding(.horizontal)
				.frame(minHeight: 44)
				if loading { ProgressView().padding(8) }
				if failed {
					VStack(spacing: 6) {
						Text(L10n.KnowledgeRecords.failed)
						Button(L10n.Common.retry) { show(cursor) }
					}
					.font(.subheadline).padding()
				}
				List {
					Text(L10n.KnowledgeRecords.scope).font(.footnote).foregroundStyle(.secondary)
					if let record {
						Section(Date(timeIntervalSince1970: record.updatedAt / 1000).formatted(date: .abbreviated, time: .standard)) {
							if record.truncated { Text(L10n.KnowledgeRecords.truncated).font(.footnote) }
							if record.items.isEmpty { Text(L10n.KnowledgeRecords.noDetails) }
							ForEach(record.items.indices, id: \.self) { index in
								let item = record.items[index]
								VStack(alignment: .leading, spacing: 6) {
									Text(title(item.kind))
										.font(.subheadline.weight(.medium))
										.foregroundStyle(item.kind == .reply ? Theme.dim : Theme.red)
									if !item.text.isEmpty { Text(item.text).textSelection(.enabled) }
								}
							}
						}
					} else if !failed && !loading {
						Text(L10n.KnowledgeRecords.empty)
					}
				}
				.id(record?.id)
			}
			.navigationTitle(L10n.KnowledgeRecords.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .confirmationAction) {
					Button(L10n.Common.close) { dismiss() }.accessibilityIdentifier("knowledge.records.close")
				}
			}
			.task(id: loading) {
				guard loading else { return }
				let result = await model.knowledgeRecord(cursor)
				guard !Task.isCancelled else { return }
				switch result {
				case .loaded(let page): record = page
				case .empty: record = nil
				case .failed: failed = true
				}
				loading = false
			}
		}
	}

	private func show(_ id: String?) {
		cursor = id
		failed = false
		loading = true
	}

	private func title(_ kind: RemoteKnowledgeRecord.Item.Kind) -> String {
		switch kind {
		case .reply: L10n.KnowledgeRecords.reply
		case .tool: L10n.KnowledgeRecords.tool
		case .auth: L10n.KnowledgeRecords.auth
		case .billing: L10n.KnowledgeRecords.billing
		case .rate: L10n.KnowledgeRecords.rate
		case .context: L10n.KnowledgeRecords.context
		case .model: L10n.KnowledgeRecords.model
		case .network: L10n.KnowledgeRecords.network
		case .timeout: L10n.KnowledgeRecords.timeout
		case .aborted: L10n.KnowledgeRecords.aborted
		case .error: L10n.KnowledgeRecords.error
		}
	}
}

struct KnowledgeBaseView: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var createOpen = false
	@State private var newBaseName = ""
	@State private var deletingBase: RemoteKnowledgeBase?
	@State private var renamingBase: RemoteKnowledgeBase?
	@State private var renameBaseDraft = ""
	@State private var showSettings = false

	private var supported: Bool { model.paired && model.online && model.link.desktop?.knowledge == true }

	var body: some View {
		Group {
			if !supported {
				featureNotice(symbol: "books.vertical", message: L10n.MouliUI.knowledgeOffline, actionTitle: L10n.Cloud.drawerPairQR) {
					router.openPairing()
				}
			} else if model.loadingKnowledge && model.knowledgeBases.isEmpty {
				ProgressView()
			} else if model.knowledgeBases.isEmpty {
				featureNotice(symbol: "books.vertical", message: L10n.MouliUI.knowledgeEmpty)
			} else {
				List {
					if model.knowledgeProcessing {
						Section {
							HStack(spacing: 10) {
								ProgressView().controlSize(.small)
								Text(L10n.MouliUI.knowledgeScanning).font(.subheadline).foregroundStyle(Theme.blue)
							}
						}
					}
					Section {
						ForEach(model.knowledgeBases) { base in
							NavigationLink {
								KnowledgeDirView(model: model, kbId: base.id, relPath: "", title: base.name)
							} label: {
								HStack(spacing: 12) {
									SettingsIconBadge(systemName: base.isDefault ? "person.crop.square" : "books.vertical", color: MouliBadgeColors.teal, size: 36)
									VStack(alignment: .leading, spacing: 2) {
										Text(base.name).font(.headline)
										Text(L10n.MouliUI.resourcesItemsCount(base.fileCount)).font(.caption).foregroundStyle(Theme.dim)
									}
								}
							}
							.accessibilityIdentifier("knowledge.base.\(base.id)")
							.swipeActions(edge: .trailing) {
								if !base.isDefault {
									Button(L10n.Cloud.delete, role: .destructive) { deletingBase = base }
									Button(L10n.MouliUI.knowledgeRename) {
										renamingBase = base
										renameBaseDraft = base.name
									}
									.tint(Theme.blue)
								}
							}
						}
					}
				}
				.listStyle(.insetGrouped)
				.refreshable { await model.refreshKnowledge() }
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.background(Theme.pageSettings.ignoresSafeArea())
		.safeAreaInset(edge: .top, spacing: 0) {
			HStack(spacing: 0) {
				KnowledgeRecordsLink().id(model.desktop?.pairingId)
				if supported, model.link.desktop?.knowledgeSettings == true {
					Button { showSettings = true } label: {
						Label(L10n.KnowledgeSettings.title, systemImage: "gearshape")
							.font(.subheadline.weight(.medium))
							.frame(maxWidth: .infinity, minHeight: 44)
					}
					.accessibilityIdentifier("knowledge.settings")
				}
			}
			.background(.bar)
		}
		.sheet(isPresented: $showSettings) { KnowledgeSettingsSheet() }
		.navigationTitle(L10n.MouliUI.knowledgeTitle)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			if supported {
				ToolbarItem(placement: .topBarTrailing) {
					HStack {
						Button {
							Task { _ = await model.retryFailedKnowledge() }
						} label: {
							Image(systemName: "exclamationmark.arrow.circlepath")
						}
						.accessibilityLabel(L10n.MouliUI.knowledgeRetryFailed)
						Button {
							Task { _ = await model.scanKnowledge() }
						} label: {
							Image(systemName: "arrow.triangle.2.circlepath")
						}
						.accessibilityLabel(L10n.MouliUI.knowledgeScan)
						Button {
							newBaseName = ""
							createOpen = true
						} label: {
							Image(systemName: "plus")
						}
						.accessibilityLabel(L10n.MouliUI.knowledgeNewBase)
					}
				}
			}
		}
		.task(id: supported) {
			if supported { await model.refreshKnowledge() }
		}
		.alert(L10n.MouliUI.knowledgeNewBase, isPresented: $createOpen) {
			TextField(L10n.MouliUI.knowledgeBaseName, text: $newBaseName)
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Common.save) {
				let name = newBaseName.trimmingCharacters(in: .whitespacesAndNewlines)
				if !name.isEmpty { Task { _ = await model.createKnowledgeBase(name: name) } }
			}
		}
		.alert(deletingBase?.name ?? "", isPresented: Binding(get: { deletingBase != nil }, set: { if !$0 { deletingBase = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingBase = nil }
			Button(L10n.Cloud.delete, role: .destructive) {
				if let id = deletingBase?.id { Task { _ = await model.deleteKnowledge(kbId: id) } }
				deletingBase = nil
			}
		} message: {
			Text(L10n.MouliUI.knowledgeDeleteConfirm)
		}
		.alert(L10n.MouliUI.knowledgeRename, isPresented: Binding(get: { renamingBase != nil }, set: { if !$0 { renamingBase = nil } })) {
			TextField(L10n.MouliUI.knowledgeBaseName, text: $renameBaseDraft)
			Button(L10n.Common.cancel, role: .cancel) { renamingBase = nil }
			Button(L10n.Common.save) {
				if let id = renamingBase?.id {
					let next = renameBaseDraft.trimmingCharacters(in: .whitespacesAndNewlines)
					if !next.isEmpty { Task { _ = await model.renameKnowledge(kbId: id, newName: next) } }
				}
				renamingBase = nil
			}
		}
	}
}

private struct KnowledgeDirView: View {
	let kbId: String
	let relPath: String
	let title: String
	@Environment(AppModel.self) private var model
	@State private var directory: KnowledgeDirectory
	@State private var confirming = false

	init(model: AppModel, kbId: String, relPath: String, title: String) {
		self.kbId = kbId
		self.relPath = relPath
		self.title = title
		_directory = State(initialValue: KnowledgeDirectory(model: model, kbId: kbId, relPath: relPath))
	}

	@State private var previewTarget: (entry: RemoteKnowledgeEntry, wiki: Bool)?
	@State private var deletingEntry: RemoteKnowledgeEntry?
	@State private var renamingEntry: RemoteKnowledgeEntry?
	@State private var renameDraft = ""
	@State private var importerOpen = false
	@State private var uploadError: String?

	var body: some View {
		VStack(spacing: 0) {
			if directory.loadFailed {
				HStack {
					Text(L10n.KnowledgeBatch.loadFailed).font(.subheadline)
					Spacer()
					Button(L10n.Common.retry) { Task { await directory.load() } }
				}
				.padding()
			}
			if directory.working { ProgressView().padding(8) }
			if directory.loading && directory.entries.isEmpty {
				ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
			} else if directory.entries.isEmpty && !directory.loadFailed {
				ContentUnavailableView(L10n.MouliUI.knowledgeEmpty, systemImage: "doc")
			} else {
				List {
					if let notice = directory.notice {
						Text(notice).font(.footnote).foregroundStyle(.secondary)
							.accessibilityIdentifier("knowledge.notice")
					}
					ForEach(directory.entries) { entry in
						row(entry)
					}
				}
				.listStyle(.plain)
				.refreshable { await directory.load() }
				.disabled(directory.working)
			}
			if directory.entries.isEmpty, let notice = directory.notice, !directory.loadFailed {
				Text(notice).font(.footnote).foregroundStyle(.secondary).padding()
			}
			if directory.selecting { selectionBar }
		}
		.safeAreaInset(edge: .top, spacing: 0) {
			if !directory.selecting { KnowledgeRecordsLink().id(model.desktop?.pairingId) }
		}
		.navigationTitle(title)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			ToolbarItemGroup(placement: .topBarTrailing) {
				if directory.selecting {
					Button(L10n.Common.cancel) { directory.finishSelection() }
						.disabled(directory.working)
						.accessibilityIdentifier("knowledge.cancel")
				} else {
					if directory.canManage, !directory.selectable.isEmpty {
						Button(L10n.KnowledgeBatch.select) { directory.startSelection() }
							.disabled(directory.loading || directory.working)
							.accessibilityIdentifier("knowledge.select")
					}
					Button { importerOpen = true } label: { Image(systemName: "plus.doc") }
						.disabled(directory.working)
						.accessibilityLabel(L10n.MouliUI.knowledgeUpload)
				}
			}
		}
		.onChange(of: model.link.desktop?.knowledgeBatch) { _, enabled in
			if enabled != true { directory.finishSelection(); confirming = false }
		}
		.alert(directory.pending?.title ?? "", isPresented: $confirming, presenting: directory.pending) { batch in
			Button(L10n.Common.cancel, role: .cancel) { directory.cancel() }
			Button(batch.action == .deleteWiki ? L10n.KnowledgeBatch.wiki : L10n.KnowledgeBatch.sources, role: .destructive) {
				Task { await directory.confirm() }
			}
		} message: { batch in Text(batch.message) }
		.fileImporter(isPresented: $importerOpen, allowedContentTypes: [.item]) { result in
			guard case let .success(url) = result else { return }
			let name = url.lastPathComponent
			let desktop = model.desktop?.desktopIdentityKey
			let limit = PromptDraft.maxAttachmentBytes
			Task {
				let data: Data
				do {
					data = try await Task.detached(priority: .userInitiated) {
						try AttachmentFile.read(url, maxBytes: limit)
					}.value
				} catch PromptAttachmentError.tooLarge {
					uploadError = L10n.MouliUI.knowledgeUploadTooLarge
					return
				} catch {
					uploadError = L10n.Common.unknownError
					return
				}
				guard let desktop, model.desktop?.desktopIdentityKey == desktop else { return }
				if await model.uploadKnowledgeFile(kbId: kbId, name: name, data: data) {
					await directory.load()
				} else {
					uploadError = model.lastError ?? L10n.Common.unknownError
					model.clearError()
				}
			}
		}
		.alert(uploadError ?? "", isPresented: Binding(get: { uploadError != nil }, set: { if !$0 { uploadError = nil } })) {
			Button(L10n.Common.confirm, role: .cancel) { uploadError = nil }
		}
		.alert(L10n.MouliUI.knowledgeRename, isPresented: Binding(get: { renamingEntry != nil }, set: { if !$0 { renamingEntry = nil } })) {
			TextField(L10n.MouliUI.knowledgeBaseName, text: $renameDraft)
			Button(L10n.Common.cancel, role: .cancel) { renamingEntry = nil }
			Button(L10n.Common.save) {
				if let entry = renamingEntry {
					let next = renameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
					if !next.isEmpty {
						Task {
							if await model.renameKnowledge(kbId: kbId, newName: next, relPath: entry.id) { await directory.load() }
						}
					}
				}
				renamingEntry = nil
			}
		}
		.task { await directory.load() }
		.sheet(isPresented: Binding(get: { previewTarget != nil }, set: { if !$0 { previewTarget = nil } })) {
			if let target = previewTarget {
				KnowledgeFilePreviewSheet(kbId: kbId, entry: target.entry, initialWiki: target.wiki)
			}
		}
		.alert(deletingEntry?.name ?? "", isPresented: Binding(get: { deletingEntry != nil }, set: { if !$0 { deletingEntry = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingEntry = nil }
			Button(L10n.Cloud.delete, role: .destructive) {
				if let id = deletingEntry?.id {
					Task {
						if await model.deleteKnowledge(kbId: kbId, relPath: id) { await directory.load() }
					}
				}
				deletingEntry = nil
			}
		} message: {
			Text(L10n.MouliUI.knowledgeDeleteConfirm)
		}
	}

	private func prepare(_ change: KnowledgeChange, entry: RemoteKnowledgeEntry? = nil) {
		directory.prepare(change, entry: entry)
		confirming = directory.pending != nil
	}

	private var selectionBar: some View {
		VStack(spacing: 10) {
			HStack {
				Text(L10n.KnowledgeBatch.selected(directory.selected.count)).font(.subheadline.weight(.medium))
				Spacer()
				if directory.selectable.count <= KnowledgeDirectory.limit {
					Button(directory.selected.count == directory.selectable.count ? L10n.KnowledgeBatch.clear : L10n.KnowledgeBatch.all) {
						directory.toggleAll()
					}
					.accessibilityIdentifier("knowledge.all")
				} else {
					Text(L10n.KnowledgeBatch.limit).font(.caption).foregroundStyle(.secondary)
				}
			}
			HStack(spacing: 14) {
				Button(L10n.KnowledgeBatch.wiki) { prepare(.deleteWiki) }
					.disabled(directory.wikiCount == 0)
					.accessibilityIdentifier("knowledge.wiki")
				Spacer()
				Button(L10n.KnowledgeBatch.sources, role: .destructive) { prepare(.deleteEntries) }
					.disabled(directory.selected.isEmpty)
					.accessibilityIdentifier("knowledge.sources")
			}
			.buttonStyle(.bordered)
		}
		.padding(.horizontal, 16).padding(.vertical, 12)
		.background(.bar)
		.disabled(directory.working || directory.loading || !directory.canManage)
	}

	@ViewBuilder private func row(_ entry: RemoteKnowledgeEntry) -> some View {
		if directory.selecting {
			let checked = directory.selected.contains(entry.id)
			Button { directory.toggle(entry) } label: {
				HStack(spacing: 10) {
					Image(systemName: checked ? "checkmark.circle.fill" : "circle").foregroundStyle(Theme.blue)
					rowLabel(entry)
				}
				.contentShape(Rectangle())
			}
			.buttonStyle(.plain)
			.disabled(entry.revision == nil || !directory.canManage || directory.loading)
			.accessibilityAddTraits(checked ? .isSelected : [])
			.accessibilityIdentifier("knowledge.pick.\(entry.id)")
		} else {
			Group {
				if entry.isDirectory {
					NavigationLink {
						KnowledgeDirView(model: model, kbId: kbId, relPath: entry.id, title: entry.name)
					} label: { rowLabel(entry) }
				} else {
					Button { previewTarget = (entry, entry.hasWiki) } label: { rowLabel(entry) }
						.buttonStyle(.plain)
				}
			}
			.contextMenu {
				if !entry.isDirectory {
					Button(L10n.MouliUI.knowledgeViewRaw) { previewTarget = (entry, false) }
					if entry.hasWiki { Button(L10n.MouliUI.knowledgeViewWiki) { previewTarget = (entry, true) } }
				}
				if directory.canManage, entry.hasWiki, entry.revision != nil {
					Button(L10n.KnowledgeBatch.wiki, systemImage: "doc.badge.minus") { prepare(.deleteWiki, entry: entry) }
				}
				Button(L10n.MouliUI.knowledgeRename, systemImage: "pencil") {
					renamingEntry = entry
					renameDraft = entry.name
				}
				if model.link.desktop?.knowledgeBatch == true {
					Button(L10n.Cloud.delete, role: .destructive) { prepare(.deleteEntries, entry: entry) }
						.disabled(!directory.canManage || entry.revision == nil)
				} else if !entry.isDirectory {
					Button(L10n.Cloud.delete, role: .destructive) { deletingEntry = entry }
				}
			}
		}
	}

	private func rowLabel(_ entry: RemoteKnowledgeEntry) -> some View {
		HStack(spacing: 12) {
			Image(systemName: entry.isDirectory ? "folder.fill" : FileIcon.symbol(for: entry.name))
				.foregroundStyle(entry.isDirectory ? Theme.blue : Theme.dim)
			VStack(alignment: .leading, spacing: 2) {
				Text(entry.name).font(.subheadline.weight(.medium)).foregroundStyle(Theme.ink).lineLimit(1)
				if !entry.isDirectory {
					Text(statusLabel(entry.status)).font(.caption2).foregroundStyle(statusColor(entry.status))
				}
			}
			Spacer()
			if entry.isDirectory { Text(entry.childCount.formatted()).font(.caption).foregroundStyle(Theme.dim) }
			if entry.hasWiki {
				Text(L10n.MouliUI.knowledgeViewWiki)
					.font(.caption2.weight(.medium))
					.foregroundStyle(Theme.blue)
					.padding(.horizontal, 8).padding(.vertical, 3)
					.background(Theme.blue.opacity(0.12), in: .capsule)
			}
		}
	}

	private func statusLabel(_ status: String?) -> String {
		switch status {
		case "processed": L10n.MouliUI.knowledgeStatusProcessed
		case "stale": L10n.MouliUI.knowledgeStatusStale
		case "failed": L10n.MouliUI.knowledgeStatusFailed
		default: L10n.MouliUI.knowledgeStatusUnprocessed
		}
	}

	private func statusColor(_ status: String?) -> Color {
		switch status {
		case "processed": Theme.green
		case "stale": .orange
		case "failed": Theme.red
		default: Theme.dim
		}
	}
}

private struct KnowledgeFilePreviewSheet: View {
	let kbId: String
	let entry: RemoteKnowledgeEntry
	let initialWiki: Bool
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var showWiki = false
	@State private var file: RemoteKnowledgeReadResponse?
	@State private var localURL: URL?
	@State private var loading = false

	var body: some View {
		NavigationStack {
			Group {
				if loading {
					ProgressView()
				} else if let file, let data = file.data {
					if let img = UIImage(data: data), file.mimeType.hasPrefix("image/") {
						ScrollView([.horizontal, .vertical]) {
							Image(uiImage: img)
								.resizable()
								.scaledToFit()
								.frame(maxWidth: .infinity)
						}
					} else if let text = FileText.decode(data),
					          (file.isWiki || file.mimeType.hasPrefix("text/") || ["md", "markdown", "mdx", "json", "xml", "yaml", "yml", "txt", "csv"].contains(FileNames.extensionOf(file.name)))
					{
						ScrollView {
							if file.isWiki || ["md", "markdown", "mdx"].contains(FileNames.extensionOf(file.name)) {
								MarkdownView(text: text).padding(16)
							} else {
								Text(text)
									.font(.system(size: 13, design: .monospaced))
									.textSelection(.enabled)
									.frame(maxWidth: .infinity, alignment: .leading)
									.padding(16)
							}
						}
					} else if let localURL {
						ResourceQuickLookView(url: localURL)
					} else {
						ContentUnavailableView(L10n.Files.unsupported, systemImage: "doc")
					}
				} else {
					ContentUnavailableView(L10n.Files.unsupported, systemImage: "doc")
				}
			}
			.navigationTitle(entry.name)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) { Button(L10n.Common.close) { dismiss() } }
				ToolbarItem(placement: .topBarTrailing) {
					HStack {
						if let localURL {
							ShareLink(item: localURL) {
								Image(systemName: "square.and.arrow.up")
							}
						}
						if entry.hasWiki {
							Picker("", selection: $showWiki) {
								Text(L10n.MouliUI.knowledgeViewWiki).tag(true)
								Text(L10n.MouliUI.knowledgeViewRaw).tag(false)
							}
							.pickerStyle(.segmented)
							.frame(width: 140)
						}
					}
				}
			}
			.onAppear { showWiki = initialWiki && entry.hasWiki }
			.task(id: showWiki) {
				loading = true
				defer { loading = false }
				let loaded = await model.readKnowledgeFile(kbId: kbId, relPath: entry.id, wiki: showWiki)
				file = loaded
				if let loaded, let data = loaded.data {
					let dir = FileManager.default.temporaryDirectory
						.appendingPathComponent("kb-preview", isDirectory: true)
						.appendingPathComponent(UUID().uuidString, isDirectory: true)
					try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
					let safeName = loaded.name.split(separator: "/").last.map(String.init) ?? "file"
					let url = dir.appendingPathComponent(safeName)
					if (try? data.write(to: url, options: .atomic)) != nil {
						localURL = url
					}
				}
			}
		}
		.presentationDragIndicator(.visible)
		.presentationSizing(.page)
	}
}

// MARK: - Agent Teams

struct AgentTeamsView: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var tab = 0
	@State private var editingTeam: RemoteTeamSummary?
	@State private var creatingTeam = false
	@State private var editingAgent: RemoteAgentProfileSummary?
	@State private var creatingAgent = false
	@State private var activeSession: RemoteTeamSessionSummary?
	@State private var renamingSession: RemoteTeamSessionSummary?
	@State private var renameSessionDraft = ""
	@State private var deletingSession: RemoteTeamSessionSummary?

	private var supported: Bool { model.paired && model.online && model.link.desktop?.teams == true }

	var body: some View {
		VStack(spacing: 10) {
			if !supported {
				Spacer()
				featureNotice(symbol: "person.3", message: L10n.MouliUI.teamsOffline, actionTitle: L10n.Cloud.drawerPairQR) {
					router.openPairing()
				}
				Spacer()
			} else {
				Picker("", selection: $tab) {
					Text(L10n.MouliUI.teamsTabTeams).tag(0)
					Text(L10n.MouliUI.teamsTabSessions).tag(1)
					Text(L10n.MouliUI.teamsTabAgents).tag(2)
				}
				.pickerStyle(.segmented)
				.padding(.horizontal, 16)

				if model.loadingTeams && model.agentTeams.isEmpty && model.teamSessions.isEmpty {
					Spacer()
					ProgressView()
					Spacer()
				} else if tab == 0 {
					if model.agentTeams.isEmpty {
						Spacer(); Text(L10n.MouliUI.teamsEmpty).foregroundStyle(Theme.dim); Spacer()
					} else {
						List(model.agentTeams) { team in
							VStack(alignment: .leading, spacing: 8) {
								HStack {
									Text(team.name).font(.headline)
									Spacer()
									Button(L10n.MouliUI.teamsNewSession) {
										Task {
											if let snap = await model.createTeamSession(teamId: team.id) {
												activeSession = snap.session
											}
										}
									}
									.buttonStyle(.borderedProminent)
									.controlSize(.small)
								}
								if (model.link.desktop?.teamMembers == true || model.link.desktop?.teamManagement == true) && team.canEditMembers {
									Button(model.link.desktop?.teamManagement == true ? L10n.TeamEditor.manageTeam : L10n.TeamEditor.title, systemImage: "person.2.badge.gearshape") { editingTeam = team }
										.buttonStyle(.borderless)
										.accessibilityIdentifier("team.edit.\(team.id)")
								}
								if !team.description.isEmpty {
									Text(team.description).font(.caption).foregroundStyle(Theme.dim)
								}
								ScrollView(.horizontal, showsIndicators: false) {
									HStack(spacing: 6) {
										ForEach(team.members) { member in
											Text(member.isLeader ? "\(member.name) · \(L10n.MouliUI.teamsLeader)" : member.name)
												.font(.caption2.weight(.medium))
												.padding(.horizontal, 8)
												.padding(.vertical, 3)
												.background(Theme.card2, in: .capsule)
										}
									}
								}
							}
							.padding(.vertical, 4)
						}
						.listStyle(.insetGrouped)
						.scrollContentBackground(.hidden)
						.refreshable { await model.refreshTeams() }
					}
				} else if tab == 1 {
					if model.teamSessions.isEmpty {
						Spacer(); Text(L10n.MouliUI.teamsEmpty).foregroundStyle(Theme.dim); Spacer()
					} else {
						List(model.teamSessions) { session in
							Button {
								activeSession = session
							} label: {
								VStack(alignment: .leading, spacing: 2) {
									Text(session.title.isEmpty ? session.teamName : session.title).font(.headline).foregroundStyle(Theme.ink)
									Text(session.teamName).font(.caption).foregroundStyle(Theme.dim)
								}
							}
							.contextMenu {
								Button(L10n.MouliUI.teamsRenameSession, systemImage: "pencil") {
									renamingSession = session
									renameSessionDraft = session.title
								}
								Button(L10n.MouliUI.teamsDeleteSession, systemImage: "trash", role: .destructive) {
									deletingSession = session
								}
							}
							.swipeActions(edge: .trailing) {
								Button(L10n.MouliUI.teamsDeleteSession, role: .destructive) {
									deletingSession = session
								}
								Button(L10n.MouliUI.teamsRenameSession) {
									renamingSession = session
									renameSessionDraft = session.title
								}
								.tint(Theme.blue)
							}
						}
						.listStyle(.insetGrouped)
						.scrollContentBackground(.hidden)
						.refreshable { await model.refreshTeams() }
					}
				} else {
					if model.agentProfiles.isEmpty {
						Spacer(); Text(L10n.MouliUI.teamsEmpty).foregroundStyle(Theme.dim); Spacer()
					} else {
						List(model.agentProfiles) { agent in
							HStack(spacing: 12) {
								SettingsIconBadge(systemName: "person.fill", color: MouliBadgeColors.violet, size: 36)
								VStack(alignment: .leading, spacing: 2) {
									Text(agent.name).font(.headline)
									if let handle = agent.libraryHandle { Text("@" + handle).font(.caption) }
									if !agent.description.isEmpty {
										Text(agent.description).font(.caption).foregroundStyle(Theme.dim).lineLimit(2)
									}
								}
								if model.link.desktop?.teamManagement == true, agent.editableRevision != nil, agent.libraryHandle != nil {
									Spacer()
									Button(L10n.TeamEditor.editAgent, systemImage: "pencil") { editingAgent = agent }
										.labelStyle(.iconOnly)
										.accessibilityIdentifier("agent.edit.\(agent.id)")
								}
							}
						}
						.listStyle(.insetGrouped)
						.scrollContentBackground(.hidden)
					}
				}
			}
		}
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.teamsTitle)
		.navigationBarTitleDisplayMode(.inline)
		.task(id: supported) {
			if supported { await model.refreshTeams() }
		}
		.toolbar {
			if supported, model.link.desktop?.teamManagement == true, tab != 1 {
				ToolbarItem(placement: .topBarTrailing) {
					Button(tab == 0 ? L10n.TeamEditor.createTeam : L10n.TeamEditor.createAgent, systemImage: "plus") {
						if tab == 0 { creatingTeam = true } else { creatingAgent = true }
					}
					.accessibilityIdentifier(tab == 0 ? "team.create" : "agent.create")
				}
			}
		}
		.sheet(isPresented: $creatingTeam) { TeamMembersEditor() }
		.sheet(isPresented: $creatingAgent) { AgentProfileEditor() }
		.sheet(item: $editingAgent) { agent in AgentProfileEditor(agent) }
		.sheet(item: $editingTeam) { team in TeamMembersEditor(team: team) }
		.sheet(item: $activeSession) { session in
			TeamChatSheet(session: session)
		}
		.alert(L10n.MouliUI.teamsRenameSession, isPresented: Binding(get: { renamingSession != nil }, set: { if !$0 { renamingSession = nil } })) {
			TextField(L10n.MouliUI.teamsRenameSession, text: $renameSessionDraft)
			Button(L10n.Common.cancel, role: .cancel) { renamingSession = nil }
			Button(L10n.Common.save) {
				if let s = renamingSession {
					let next = renameSessionDraft.trimmingCharacters(in: .whitespacesAndNewlines)
					if !next.isEmpty {
						Task { _ = await model.renameTeamSession(sessionId: s.id, title: next, coordinationSessionPath: s.coordinationSessionPath) }
					}
				}
				renamingSession = nil
			}
		}
		.alert(deletingSession?.title ?? "", isPresented: Binding(get: { deletingSession != nil }, set: { if !$0 { deletingSession = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingSession = nil }
			Button(L10n.MouliUI.teamsDeleteSession, role: .destructive) {
				if let s = deletingSession {
					Task { _ = await model.deleteTeamSession(sessionId: s.id, coordinationSessionPath: s.coordinationSessionPath) }
				}
				deletingSession = nil
			}
		} message: {
			Text(L10n.MouliUI.teamsDeleteConfirm)
		}
	}
}

private struct TeamChatSheet: View {
	let session: RemoteTeamSessionSummary
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var snapshot: RemoteTeamSessionSnapshot?
	@State private var draft = PromptDraft()
	@State private var attaching = false
	@State private var sendFailed = false
	@State private var sending = false

	private var teamMembers: [RemoteTeamMemberSummary] {
		model.agentTeams.first { $0.id == session.teamId }?.members ?? []
	}

	var body: some View {
		NavigationStack {
			VStack(spacing: 0) {
				if let activities = snapshot?.activities, !activities.isEmpty {
					ScrollView(.horizontal, showsIndicators: false) {
						HStack(spacing: 6) {
							ForEach(activities) { act in
								Text("\(act.memberName) · \(act.status)")
									.font(.caption2.weight(.medium))
									.foregroundStyle(act.status == "running" ? Theme.blue : Theme.dim)
									.padding(.horizontal, 8)
									.padding(.vertical, 4)
									.background(Theme.card2, in: .capsule)
							}
						}
						.padding(.horizontal, 14)
						.padding(.vertical, 6)
					}
				}
				ScrollView {
					LazyVStack(alignment: .leading, spacing: 10) {
						ForEach(snapshot?.messages ?? []) { msg in
							VStack(alignment: msg.role == "user" ? .trailing : .leading, spacing: 3) {
								if let sender = msg.senderName, !sender.isEmpty {
									Text(sender).font(.caption2.weight(.semibold)).foregroundStyle(Theme.dim)
								}
								if msg.role == "user" {
									ForEach(msg.attachmentNames.indices, id: \.self) { index in
										Label(msg.attachmentNames[index], systemImage: "paperclip").font(.caption)
									}
									if !msg.content.isEmpty {
										Text(msg.content)
											.font(.subheadline)
											.padding(.horizontal, 12)
											.padding(.vertical, 8)
											.background(Theme.userBubble, in: .rect(cornerRadius: 14))
											.foregroundStyle(.white)
									}
								} else {
									MarkdownView(text: msg.content)
										.padding(.horizontal, 12)
										.padding(.vertical, 8)
										.background(Theme.card2, in: .rect(cornerRadius: 14))
								}
							}
							.frame(maxWidth: .infinity, alignment: msg.role == "user" ? .trailing : .leading)
						}
					}
					.padding(16)
				}
				if !teamMembers.isEmpty {
					ScrollView(.horizontal, showsIndicators: false) {
						HStack(spacing: 6) {
							ForEach(teamMembers) { member in
								Button("@\(member.handle)") {
									draft.text += (draft.text.isEmpty || draft.text.hasSuffix(" ") ? "" : " ") + "@\(member.handle) "
								}
								.font(.caption)
								.buttonStyle(.bordered)
								.disabled(sending)
								.controlSize(.mini)
							}
						}
						.padding(.horizontal, 14)
						.padding(.vertical, 4)
					}
				}
				if sendFailed { Text(L10n.TeamEditor.sendFailed).font(.footnote).foregroundStyle(Theme.red) }
				if !draft.attachments.isEmpty {
					AttachmentStrip(attachments: draft.attachments) { draft.remove($0) }.disabled(sending)
				}
				HStack(spacing: 8) {
					if model.link.desktop?.teamAttachments == true {
						Button(L10n.Chat.attach, systemImage: "paperclip") { attaching = true }
							.labelStyle(.iconOnly)
							.disabled(draft.attachments.count >= PromptDraft.maxAttachments)
							.accessibilityIdentifier("team.attach")
					}
					TextField(L10n.MouliUI.teamsMessagePlaceholder, text: $draft.text, axis: .vertical)
						.textFieldStyle(.roundedBorder)
						.lineLimit(1...4)
					Button(L10n.MouliUI.teamsSend) {
						let text = draft.trimmedText
						let mentions = teamMessageMentions(text: text, members: teamMembers)
						let targetIds = mentions.map(\.participantId)
						sending = true
						sendFailed = false
						Task {
							defer { sending = false }
							guard await model.sendTeamMessage(sessionId: session.id, text: text, targetMemberIds: targetIds, memberMentions: mentions, attachments: draft.attachments) else {
								sendFailed = true
								return
							}
							draft = PromptDraft()
							snapshot = await model.getTeamSession(sessionId: session.id, coordinationSessionPath: session.coordinationSessionPath)
						}
					}
					.buttonStyle(.borderedProminent)
					.disabled(!model.online || draft.isEmpty)
				}
				.disabled(sending)
				.sheet(isPresented: $attaching) { AttachmentSheet(draft: $draft, onSkills: nil) }
				.padding(12)
			}
			.navigationTitle(session.title.isEmpty ? session.teamName : session.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) { Button(L10n.Common.close) { dismiss() } }
				ToolbarItem(placement: .topBarTrailing) {
					HStack {
						Button {
							Task {
								snapshot = await model.getTeamSession(sessionId: session.id, coordinationSessionPath: session.coordinationSessionPath)
							}
						} label: {
							Image(systemName: "arrow.clockwise")
						}
						Button(L10n.MouliUI.teamsStop) {
							Task { await model.abortTeamSession(sessionId: session.id) }
						}
					}
				}
			}
			.task {
				while !Task.isCancelled {
					snapshot = await model.getTeamSession(sessionId: session.id, coordinationSessionPath: session.coordinationSessionPath)
					try? await Task.sleep(for: .milliseconds(2500))
				}
			}
		}
		.presentationDragIndicator(.visible)
		.presentationSizing(.page)
	}
}

// MARK: - Batch Tasks

struct BatchTasksView: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var creatingBatch = false
	@State private var deletingProject: RemoteBatchProjectSummary?
	@State private var deletingTask: (projectId: String, task: RemoteBatchTaskItem)?

	private var supported: Bool { model.paired && model.online && model.link.desktop?.batchTasks == true }

	var body: some View {
		Group {
			if !supported {
				featureNotice(symbol: "checklist", message: L10n.MouliUI.batchOffline, actionTitle: L10n.Cloud.drawerPairQR) {
					router.openPairing()
				}
			} else if model.loadingBatch && model.batchProjects.isEmpty {
				ProgressView()
			} else if model.batchProjects.isEmpty {
				featureNotice(symbol: "checklist", message: L10n.MouliUI.batchEmpty)
			} else {
				List {
					ForEach(model.batchProjects) { project in
						Section {
							VStack(alignment: .leading, spacing: 8) {
								if project.executionMode == "full-access" {
									Text(L10n.BatchEditor.full).font(.caption).foregroundStyle(Theme.red)
								} else if project.executionMode == "sandbox" {
									Text(L10n.BatchEditor.sandbox).font(.caption).foregroundStyle(Theme.dim)
								}
								ProgressView(value: Double(project.completed), total: Double(max(1, project.total))) {
									Text(L10n.MouliUI.batchProgressSummary(project.completed, project.total, project.running, project.failed))
										.font(.caption)
										.foregroundStyle(Theme.dim)
								}
								HStack(spacing: 8) {
									Button(L10n.MouliUI.batchStart) {
										Task { _ = await model.runBatchAction(action: "start_project", projectId: project.id) }
									}
									.buttonStyle(.borderedProminent)
									.controlSize(.small)
									Button(L10n.MouliUI.batchStop) {
										Task { _ = await model.runBatchAction(action: "stop_project", projectId: project.id) }
									}
									.buttonStyle(.bordered)
									.controlSize(.small)
									Button(L10n.MouliUI.batchReset) {
										Task { _ = await model.runBatchAction(action: "reset_project", projectId: project.id) }
									}
									.buttonStyle(.bordered)
									.controlSize(.small)
									Spacer()
									Button(role: .destructive) {
										deletingProject = project
									} label: {
										Image(systemName: "trash")
									}
									.buttonStyle(.borderless)
									.accessibilityLabel(L10n.MouliUI.batchDeleteProject)
								}
								if model.link.desktop?.batchConfiguration == true {
									BatchProjectActions(project: project)
								}
							}
							.padding(.vertical, 4)
							ForEach(project.tasks) { task in
								HStack {
									VStack(alignment: .leading, spacing: 2) {
										Text(task.name).font(.subheadline).lineLimit(1)
										if let err = task.error, !err.isEmpty {
											Text(err).font(.caption2).foregroundStyle(Theme.red).lineLimit(2)
										}
									}
									Spacer()
									if let sid = task.sessionId, !sid.isEmpty {
										Button {
											router.show(sid)
										} label: {
											Image(systemName: "bubble.left")
										}
										.buttonStyle(.borderless)
										.accessibilityLabel(L10n.MouliUI.batchOpenSession)
									}
									Text(task.status).font(.caption2).foregroundStyle(Theme.dim)
									if task.status == "failed" {
										Button(L10n.MouliUI.batchRetry) {
											Task { _ = await model.runBatchAction(action: "retry_task", projectId: project.id, taskId: task.id) }
										}
										.controlSize(.mini)
										.buttonStyle(.bordered)
									} else if task.status == "paused", model.link.desktop?.batchConfiguration == true {
										BatchResumeActions(project: project, task: task)
									} else if task.status == "paused" {
										Button(L10n.MouliUI.batchResume) {
											Task { _ = await model.runBatchAction(action: "resume_task", projectId: project.id, taskId: task.id) }
										}
										.controlSize(.mini)
										.buttonStyle(.borderedProminent)
									} else if task.status == "running" {
										Button(L10n.MouliUI.batchStop) {
											Task { _ = await model.runBatchAction(action: "stop_task", projectId: project.id, taskId: task.id) }
										}
										.controlSize(.mini)
										.buttonStyle(.bordered)
									} else if task.status == "pending" {
										Button(L10n.MouliUI.batchRun) {
											Task { _ = await model.runBatchAction(action: "run_task", projectId: project.id, taskId: task.id) }
										}
										.controlSize(.mini)
										.buttonStyle(.bordered)
									}
								}
								.swipeActions(edge: .trailing) {
									if task.status != "running" {
										Button(L10n.MouliUI.batchDeleteTask, role: .destructive) {
											deletingTask = (project.id, task)
										}
									}
								}
							}
						} header: {
							Text(project.name)
						}
					}
				}
				.listStyle(.insetGrouped)
				.refreshable { await model.refreshBatchProjects() }
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.batchTitle)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			if supported && model.link.desktop?.batchCreate == true {
				ToolbarItem(placement: .topBarTrailing) {
					Button { creatingBatch = true } label: { Image(systemName: "plus") }
						.accessibilityLabel(L10n.BatchEditor.title)
						.accessibilityIdentifier("batch.new")
				}
			}
		}
		.sheet(isPresented: $creatingBatch) { BatchProjectEditor() }
		.task(id: supported) {
			guard supported else { return }
			await model.refreshBatchProjects()
			while !Task.isCancelled {
				try? await Task.sleep(for: .milliseconds(3000))
				if model.batchProjects.contains(where: { $0.running > 0 }) {
					await model.refreshBatchProjects()
				}
			}
		}
		.alert(deletingProject?.name ?? "", isPresented: Binding(get: { deletingProject != nil }, set: { if !$0 { deletingProject = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingProject = nil }
			Button(L10n.MouliUI.batchDeleteProject, role: .destructive) {
				if let pid = deletingProject?.id {
					Task { _ = await model.runBatchAction(action: "delete_project", projectId: pid) }
				}
				deletingProject = nil
			}
		} message: {
			Text(L10n.MouliUI.batchDeleteConfirm)
		}
		.alert(deletingTask?.task.name ?? "", isPresented: Binding(get: { deletingTask != nil }, set: { if !$0 { deletingTask = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingTask = nil }
			Button(L10n.MouliUI.batchDeleteTask, role: .destructive) {
				if let target = deletingTask {
					Task { _ = await model.runBatchAction(action: "delete_task", projectId: target.projectId, taskId: target.task.id) }
				}
				deletingTask = nil
			}
		} message: {
			Text(L10n.MouliUI.batchDeleteConfirm)
		}
	}
}

// MARK: - Archived Sessions

struct ArchivedSessionsView: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router

	private var supported: Bool { model.paired && model.online && model.link.desktop?.workspaceAdmin == true }

	var body: some View {
		Group {
			if !supported {
				featureNotice(symbol: "archivebox", message: L10n.MouliUI.archivedOffline, actionTitle: L10n.Cloud.drawerPairQR) {
					router.openPairing()
				}
			} else if model.loadingArchived && model.archivedSessions.isEmpty {
				ProgressView()
			} else if model.archivedSessions.isEmpty {
				featureNotice(symbol: "archivebox", message: L10n.MouliUI.archivedEmpty)
			} else {
				List(model.archivedSessions) { item in
					HStack {
						VStack(alignment: .leading, spacing: 2) {
							Text(item.title).font(.headline).lineLimit(1)
							if item.archivedAt > 0 {
								Text(TimeFormat.relative(item.archivedAt)).font(.caption).foregroundStyle(Theme.dim)
							}
						}
						Spacer()
						Button(L10n.MouliUI.archivedRestore) {
							Task { _ = await model.unarchiveSession(path: item.path) }
						}
						.buttonStyle(.bordered)
						.controlSize(.small)
					}
				}
				.listStyle(.insetGrouped)
				.refreshable { await model.refreshArchivedSessions() }
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.archivedTitle)
		.navigationBarTitleDisplayMode(.inline)
		.task(id: supported) {
			if supported { await model.refreshArchivedSessions() }
		}
	}
}
