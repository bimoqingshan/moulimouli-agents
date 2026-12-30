import SwiftUI
import AstraviaKit

struct TeamMembersEditor: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var draft: TeamMembersDraft
	@State private var confirming = false
	@State private var saving = false
	@State private var problem: WorkspaceSaveResult?

	init(team: RemoteTeamSummary) {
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
					Text(draft.team.name).font(.headline)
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
			.navigationTitle(L10n.TeamEditor.title)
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
			.alert(L10n.TeamEditor.confirm, isPresented: $confirming) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.TeamEditor.confirmAction, role: .destructive) { save() }
			} message: {
				Text(removalMessage)
			}
		}
	}

	private func save() {
		guard !saving else { return }
		saving = true
		problem = nil
		let selection = draft
		Task {
			let result = await model.updateTeamMembers(selection)
			saving = false
			if result == .saved { dismiss() }
			else { problem = result }
		}
	}
}
