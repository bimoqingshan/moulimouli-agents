import SwiftUI
import AstraviaKit

/// One project's sessions, filtered by status; New Session starts in this project.
struct ProjectView: View {
	let cwd: String
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var filter: SessionFilter
	@State private var deleting: RemoteSessionSummary?
	@State private var scheduling: RemoteSessionSummary?
	@State private var selectedTask: TaskDestination?
	@State private var depth = ScrollDepth()

	private struct TaskDestination: Hashable {
		let project: AutomationProjectScope
		let id: String
	}

	init(cwd: String) {
		self.cwd = cwd
		_filter = State(initialValue: SessionFilter(kind: .project, projectCwd: cwd))
	}

	private var name: String {
		model.sessions.first { $0.projectCwd == cwd }?.projectName
			?? model.projects.first { $0.cwd == cwd }?.name
			?? URL(fileURLWithPath: cwd).lastPathComponent
	}

	private var supportsTasks: Bool { model.online && model.paired && model.link.desktop?.automations == true }

	private func taskSummary(_ overview: AutomationProjectOverview) -> String {
		switch model.automationLoad {
		case .failed: return L10n.TaskOverview.failed
		case .loading, .idle: return L10n.TaskOverview.loading
		case .ready:
			guard overview.total > 0 else { return L10n.TaskOverview.empty }
			var counts = [
				"\(L10n.TaskOverview.total) \(overview.total)",
				"\(L10n.TaskFilter.enabled) \(overview.enabled)",
				"\(L10n.TaskOverview.running) \(overview.running)",
			]
			if overview.incomplete > 0 { counts.append("\(L10n.TaskOverview.incomplete) \(overview.incomplete)") }
			return counts.joined(separator: " · ")
		}
	}

	@ViewBuilder private var projectTasks: some View {
		if supportsTasks, let project = AutomationProjectScope.choices(projects: model.projects, tasks: model.automations).first(where: { $0.cwd == cwd }) {
			let overview = project.overview(of: model.automations)
			NavigationLink {
				AutomationsView(initialProject: project)
			} label: {
				Label {
					VStack(alignment: .leading, spacing: 4) {
						Text(L10n.MouliUI.automationsTitle).font(.subheadline.weight(.semibold))
						Text(taskSummary(overview))
							.font(.caption).foregroundStyle(Theme.dim)
					}
				} icon: {
					Image(systemName: "clock").foregroundStyle(Theme.blue)
				}
			}
			.accessibilityIdentifier("project.automations")
			.listRowBackground(Color.clear)
			ForEach(overview.featured) { task in
				Button {
					selectedTask = TaskDestination(project: project, id: task.id)
				} label: {
					HStack(spacing: 10) {
						VStack(alignment: .leading, spacing: 3) {
							Text(task.name).font(.subheadline.weight(.medium)).lineLimit(1)
							Text(task.lastRunDate.map {
								"\(L10n.TaskTime.last) · \($0.formatted(date: .abbreviated, time: .shortened))"
							} ?? L10n.ProjectTask.never)
							.font(.caption).foregroundStyle(Theme.dim)
						}
						Spacer(minLength: 4)
						Text(task.running ? L10n.TaskOverview.running : task.listStatus)
							.font(.caption).foregroundStyle(task.running ? Theme.blue : Theme.dim)
						Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.faint).accessibilityHidden(true)
					}
					.frame(minHeight: 44).contentShape(Rectangle())
				}
				.buttonStyle(.plain)
				.accessibilityIdentifier("project.task.\(task.id)")
			}
		}
	}

	var body: some View {
		let rows = filter.apply(model.sessions, conversationCwd: model.conversationCwd)
		List {
			projectTasks
			Section {
				SessionCardRows(rows: rows, showsProject: false, deleting: $deleting, scheduling: $scheduling)
				if rows.isEmpty, model.sessionsLoaded {
					Group {
						if filter.status == nil {
							ContentUnavailableView(L10n.Home.empty, systemImage: "tray", description: Text(L10n.Home.emptyDescription))
						} else {
							ContentUnavailableView {
								Label(L10n.Home.emptyFiltered, systemImage: "line.3.horizontal.decrease.circle")
							} description: {
								Text(L10n.Home.emptyFilteredDescription)
							} actions: {
								Button(L10n.Home.clearFilters) { withAnimation { filter.status = nil } }
							}
						}
					}
					.bareRow(top: 24)
				}
				MoreDesktopSessionsButton()
			} header: {
				FilterBar(filter: $filter, showsProject: false).pinnedFilterHeader(depth)
			}
		}
		.listStyle(.plain)
		.scrollContentBackground(.hidden)
		.background { GlowBackdrop(depth: depth) }
		.trackScrollDepth(depth)
		.animation(.snappy, value: rows.map(\.id))
		.task(id: supportsTasks ? model.automationChanges : nil) {
			if supportsTasks { await model.refreshAutomations() }
		}
		.refreshable {
			async let sessions: Void = model.refreshSessions(reloadOlder: true)
			if supportsTasks { await model.refreshAutomations() }
			await sessions
		}
		.sessionDeleteDialog($deleting, model: model)
		.sessionAutomationEditor($scheduling, model: model)
		.navigationDestination(item: $selectedTask) { selection in
			AutomationsView(initialProject: selection.project, taskID: selection.id)
		}
		.onChange(of: model.desktop?.pairingId) { _, _ in selectedTask = nil }
		.navigationTitle(name)
		.navigationBarTitleDisplayMode(.large)
		.safeAreaBar(edge: .bottom) {
			NewSessionButton { router.startNewSession(in: cwd) }
		}
	}
}
