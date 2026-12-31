import Foundation

public extension RemoteTeamSummary {
	var canEditMembers: Bool {
		guard let editableRevision, editableRevision > 0,
		      members.contains(where: { $0.id == leaderMemberId }),
		      Set(members.map(\.id)).count == members.count else { return false }
		return members.allSatisfy { ($0.bindingKind == "reference" || $0.bindingKind == "copy") && $0.responsibility != nil }
	}
}

public struct TeamMembersDraft: Sendable, Equatable {
	public struct Member: Identifiable, Equatable, Sendable {
		public let id: String
		public let name: String
		public let handle: String
		public let profileId: String?
		public var copy: Bool
		public var responsibility: String
	}

	public let team: RemoteTeamSummary?
	public var name: String
	public var description: String
	public var retries: Int
	public var members: [Member]
	public var leader: String

	public init(_ team: RemoteTeamSummary? = nil) {
		self.team = team
		name = team?.name ?? ""
		description = team?.description ?? ""
		retries = team?.maxAutomaticRetries ?? 2
		self.leader = team?.leaderMemberId ?? ""
		self.members = (team?.members ?? []).map {
			Member(id: $0.id, name: $0.name, handle: $0.handle, profileId: nil,
			       copy: $0.bindingKind == "copy", responsibility: $0.responsibility ?? "")
		}
	}

	public var removed: [RemoteTeamMemberSummary] {
		let retained = Set(members.filter { $0.profileId == nil }.map(\.id))
		return (team?.members ?? []).filter { !retained.contains($0.id) }
	}

	public func canAdd(_ profile: RemoteAgentProfileSummary) -> Bool {
		guard members.count < 32, let handle = profile.libraryHandle, !handle.isEmpty else { return false }
		return !members.contains { $0.handle.lowercased() == handle.lowercased() || $0.profileId == profile.id }
	}

	public mutating func add(_ profile: RemoteAgentProfileSummary) {
		guard let handle = profile.libraryHandle, canAdd(profile) else { return }
		if team == nil && members.isEmpty { leader = "profile:" + profile.id }
		members.append(Member(id: "profile:" + profile.id, name: profile.name, handle: handle,
		                      profileId: profile.id, copy: false, responsibility: ""))
	}

	public mutating func remove(_ id: String) {
		members.removeAll { $0.id == id }
		if leader == id { leader = "" }
	}

	public var canSave: Bool {
		guard members.contains(where: { $0.id == leader }), Set(members.map(\.id)).count == members.count,
		      members.allSatisfy({ $0.responsibility.utf16.count <= 2048 }) else { return false }
		if team == nil || team?.maxAutomaticRetries != nil {
			guard !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, name.utf16.count <= 128,
			      description.utf16.count <= 64_000, (0...10).contains(retries) else { return false }
		}
		guard let team else { return true }
		return team.canEditMembers && (self != Self(team))
	}

	func payload(management: Bool) -> JSONValue? {
		guard canSave else { return nil }
		let changes: [JSONValue] = members.map { member in
			var row: [String: JSONValue] = ["leader": .bool(member.id == leader)]
			if let profileId = member.profileId {
				row["kind"] = "new"
				row["agentProfileId"] = .string(profileId)
				row["bindingKind"] = .string(member.copy ? "copy" : "reference")
			} else {
				row["kind"] = "existing"
				row["memberId"] = .string(member.id)
			}
			let previous = team?.members.first { $0.id == member.id }?.responsibility ?? ""
			if previous != member.responsibility { row["responsibility"] = .string(member.responsibility) }
			return .object(row)
		}
		var fields: [String: JSONValue] = ["members": .array(changes)]
		if let team, let revision = team.editableRevision {
			fields["teamId"] = .string(team.id)
			fields["expectedRevision"] = .number(Double(revision))
			fields["removedMemberIds"] = .array(removed.map { .string($0.id) })
		}
		if management {
			fields["action"] = .string(team == nil ? "createTeam" : "updateTeam")
			fields["name"] = .string(name)
			fields["description"] = .string(description)
			fields["maxAutomaticRetries"] = .number(Double(retries))
		} else if team == nil || name != team?.name || description != team?.description || retries != (team?.maxAutomaticRetries ?? 2) {
			return nil
		}
		return .object(fields)
	}
}

public struct AgentProfileDraft: Equatable, Sendable {
	public let original: RemoteAgentProfileSummary?
	public var name: String
	public var handle: String
	public var description: String

	public init(_ original: RemoteAgentProfileSummary? = nil) {
		self.original = original
		name = original?.name ?? ""
		handle = original?.libraryHandle ?? ""
		description = original?.description ?? ""
	}

	public var canSave: Bool {
		!name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && name.utf16.count <= 128 &&
			!handle.trimmingCharacters(in: CharacterSet(charactersIn: "@")).isEmpty &&
			!handle.contains(where: \.isWhitespace) && handle.utf16.count <= 256 && description.utf16.count <= 64_000 &&
			(original == nil || self != Self(original))
	}
}

public enum TeamChange: Sendable {
	case save(AgentProfileDraft)
	case deleteAgent(RemoteAgentProfileSummary)
	case deleteTeam(RemoteTeamSummary)

	var payload: JSONValue? {
		var fields: [String: JSONValue] = [:]
		switch self {
		case let .deleteTeam(team):
			guard team.canEditMembers, let revision = team.editableRevision else { return nil }
			return ["action": "deleteTeam", "teamId": .string(team.id), "expectedRevision": .number(Double(revision))]
		case let .deleteAgent(profile):
			guard let impact = profile.deleteImpact else { return nil }
			fields["action"] = "deleteAgent"
			fields["reviewedTeams"] = .array(impact.map {
				["teamId": .string($0.teamId), "teamRevision": .number(Double($0.teamRevision))]
			})
		case let .save(draft):
			guard draft.canSave else { return nil }
			fields["action"] = .string(draft.original == nil ? "createAgent" : "updateAgent")
			fields["name"] = .string(draft.name)
			fields["description"] = .string(draft.description)
			fields["mentionHandle"] = .string(draft.handle)
		}
		if let profile {
			guard profile.libraryHandle != nil, let revision = profile.editableRevision else { return nil }
			fields["agentProfileId"] = .string(profile.id)
			fields["expectedRevision"] = .number(Double(revision))
		}
		return .object(fields)
	}

	var profile: RemoteAgentProfileSummary? {
		switch self {
		case let .save(draft): draft.original
		case let .deleteAgent(profile): profile
		case .deleteTeam: nil
		}
	}
}
