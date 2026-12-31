import SwiftUI
import AstraviaKit

struct TeamMembersEditor: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var draft: TeamMembersDraft
	@State private var confirming = false
	@State private var deleting = false
	@State private var saving = false
	@State private var problem: WorkspaceSaveResult?

	init(team: RemoteTeamSummary? = nil) {
		_draft = State(initialValue: TeamMembersDraft(team))
	}

	private var removalMessage: String {
		let removed = draft.removed
		let names = removed.map { "\($0.name) @\($0.handle)" }.joined(separator: "\n")
		let warning = removed.contains { $0.bindingKind == "copy" } ? "\n" + L10n.TeamEditor.deletesCopy : ""
		return L10n.TeamEditor.removal + warning + "\n\n" + names
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					if model.link.desktop?.teamManagement == true {
						TextField(L10n.TeamEditor.name, text: $draft.name)
							.accessibilityIdentifier("team.name")
						TextField(L10n.TeamEditor.details, text: $draft.description, axis: .vertical)
						Stepper(value: $draft.retries, in: 0...10) {
							LabeledContent(L10n.TeamEditor.retries, value: draft.retries.formatted())
						}
					} else {
						Text(draft.name).font(.headline)
					}
					Text(L10n.TeamEditor.hint).font(.caption).foregroundStyle(Theme.dim)
				}
				ForEach($draft.members) { $member in
					Section {
						HStack {
							VStack(alignment: .leading) {
								Text(member.name).font(.headline)
								Text("@\(member.handle)").font(.caption).foregroundStyle(Theme.dim)
							}
							Spacer()
							if draft.leader == member.id {
								Label(L10n.MouliUI.teamsLeader, systemImage: "star.fill").font(.caption)
							} else {
								Button(L10n.TeamEditor.lead) { draft.leader = member.id }
									.buttonStyle(.bordered)
									.accessibilityIdentifier("team.leader.\(member.id)")
							}
						}
						TextField(L10n.TeamEditor.responsibility, text: $member.responsibility, axis: .vertical)
							.lineLimit(1...4)
							.accessibilityIdentifier("team.role.\(member.id)")
						if member.profileId != nil {
							Toggle(L10n.TeamEditor.copy, isOn: $member.copy)
							Text(member.copy ? L10n.TeamEditor.copyHint : L10n.TeamEditor.reference)
								.font(.caption).foregroundStyle(Theme.dim)
						} else {
							Text(member.copy ? L10n.TeamEditor.copy : L10n.TeamEditor.reference)
								.font(.caption).foregroundStyle(Theme.dim)
						}
						Button(L10n.TeamEditor.remove, role: .destructive) { draft.remove(member.id) }
							.accessibilityIdentifier("team.remove.\(member.id)")
					}
				}
				Section(L10n.TeamEditor.add) {
					let available = model.agentProfiles.filter(draft.canAdd)
					if available.isEmpty {
						Text(L10n.TeamEditor.empty).foregroundStyle(Theme.dim)
					}
					ForEach(available) { profile in
						Button {
							draft.add(profile)
						} label: {
							Label("\(profile.name) @\(profile.libraryHandle ?? "")", systemImage: "plus.circle")
						}
						.accessibilityIdentifier("team.add.\(profile.id)")
					}
				}
				if draft.team != nil, model.link.desktop?.teamManagement == true {
					Button(L10n.TeamEditor.deleteTeam, role: .destructive) { deleting = true }
						.disabled(!model.online || problem == .conflict)
						.accessibilityIdentifier("team.delete")
				}
			}
			.disabled(saving)
			.safeAreaInset(edge: .bottom) {
				if problem != nil || draft.leader.isEmpty {
					Text(problem == .conflict ? L10n.TeamEditor.conflict : problem == .failed ? L10n.TeamEditor.failed : L10n.TeamEditor.missing)
						.font(.footnote).foregroundStyle(Theme.red).padding().frame(maxWidth: .infinity)
						.background(.regularMaterial)
				}
			}
			.interactiveDismissDisabled(saving)
			.navigationTitle(draft.team == nil ? L10n.TeamEditor.createTeam :
				model.link.desktop?.teamManagement == true ? L10n.TeamEditor.manageTeam : L10n.TeamEditor.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(saving)
				}
				ToolbarItem(placement: .topBarTrailing) {
					Button(L10n.Common.save) {
						if draft.removed.isEmpty { save() } else { confirming = true }
					}
					.disabled(saving || problem == .conflict || !model.online || !draft.canSave)
					.accessibilityIdentifier("team.save")
				}
			}
			.alert(L10n.TeamEditor.deleteTeam, isPresented: $deleting) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.TeamEditor.deleteTeam, role: .destructive) {
					if let team = draft.team { save(deleting: team) }
				}
			} message: {
				Text((draft.team?.name ?? "") + "\n" + L10n.TeamEditor.teamWarning)
			}
			.alert(L10n.TeamEditor.confirm, isPresented: $confirming) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.TeamEditor.confirmAction, role: .destructive) { save() }
			} message: {
				Text(removalMessage)
			}
		}
	}

	private func save(deleting team: RemoteTeamSummary? = nil) {
		guard !saving else { return }
		saving = true
		problem = nil
		let selection = draft
		Task {
			let result: WorkspaceSaveResult
			if let team { result = await model.manageTeam(.deleteTeam(team)) }
			else { result = await model.updateTeamMembers(selection) }
			saving = false
			if result == .saved { dismiss() }
			else { problem = result }
		}
	}
}

struct AgentProfileEditor: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var draft: AgentProfileDraft
	@State private var deleting = false
	@State private var saving = false
	@State private var problem: WorkspaceSaveResult?

	init(_ profile: RemoteAgentProfileSummary? = nil) {
		_draft = State(initialValue: AgentProfileDraft(profile))
	}

	private var deletionSummary: String {
		let impacts = (draft.original?.deleteImpact ?? []).map { row in
			if row.deletesTeam { return row.teamName + " · " + L10n.TeamEditor.willDelete }
			if let leader = row.nextLeaderName { return row.teamName + " · " + L10n.TeamEditor.newLeader + " " + leader }
			return row.teamName
		}
		return ([draft.original?.name ?? "", L10n.TeamEditor.agentWarning] + impacts).joined(separator: "\n")
	}

	var body: some View {
		NavigationStack {
			Form {
				Section {
					TextField(L10n.TeamEditor.name, text: $draft.name).accessibilityIdentifier("agent.name")
					TextField(L10n.TeamEditor.handle, text: $draft.handle)
						.textInputAutocapitalization(.never).autocorrectionDisabled()
						.accessibilityIdentifier("agent.handle")
					TextField(L10n.TeamEditor.details, text: $draft.description, axis: .vertical)
						.accessibilityIdentifier("agent.description")
				} footer: {
					Text(L10n.TeamEditor.agentHint)
				}
				if let problem {
					Text(problem == .conflict ? L10n.TeamEditor.conflict : L10n.TeamEditor.failed)
						.foregroundStyle(Theme.red)
				}
				if draft.original?.deleteImpact != nil {
					Button(L10n.TeamEditor.deleteAgent, role: .destructive) { deleting = true }
						.disabled(!model.online || problem == .conflict)
						.accessibilityIdentifier("agent.delete")
				}
			}
			.disabled(saving)
			.interactiveDismissDisabled(saving)
			.navigationTitle(draft.original == nil ? L10n.TeamEditor.createAgent : L10n.TeamEditor.editAgent)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(saving)
				}
				ToolbarItem(placement: .topBarTrailing) {
					Button(L10n.Common.save) { submit(.save(draft)) }
						.disabled(!draft.canSave || !model.online || saving || problem == .conflict)
						.accessibilityIdentifier("agent.save")
				}
			}
			.alert(L10n.TeamEditor.deleteAgent, isPresented: $deleting) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.TeamEditor.deleteAgent, role: .destructive) {
					if let profile = draft.original { submit(.deleteAgent(profile)) }
				}
			} message: {
				Text(deletionSummary)
			}
		}
	}

	private func submit(_ change: TeamChange) {
		guard !saving else { return }
		saving = true
		Task {
			let outcome = await model.manageTeam(change)
			saving = false
			if outcome == .saved { dismiss() } else { problem = outcome }
		}
	}
}
