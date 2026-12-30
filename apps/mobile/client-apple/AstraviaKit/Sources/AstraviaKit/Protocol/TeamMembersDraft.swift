import Foundation

public extension RemoteTeamSummary {
	var canEditMembers: Bool {
		guard let editableRevision, editableRevision > 0,
		      members.contains(where: { $0.id == leaderMemberId }),
		      Set(members.map(\.id)).count == members.count else { return false }
		return members.allSatisfy { ($0.bindingKind == "reference" || $0.bindingKind == "copy") && $0.responsibility != nil }
	}
}

public struct TeamMembersDraft: Sendable {
	public struct Member: Identifiable, Equatable, Sendable {
		public let id: String
		public let name: String
		public let handle: String
		public let profileId: String?
		public var copy: Bool
		public var responsibility: String
	}

	public let team: RemoteTeamSummary
	public var members: [Member]
	public var leader: String

	public init(_ team: RemoteTeamSummary) {
		self.team = team
		self.leader = team.leaderMemberId
		self.members = team.members.map {
			Member(id: $0.id, name: $0.name, handle: $0.handle, profileId: nil,
			       copy: $0.bindingKind == "copy", responsibility: $0.responsibility ?? "")
		}
	}

	public var removed: [RemoteTeamMemberSummary] {
		let retained = Set(members.filter { $0.profileId == nil }.map(\.id))
		return team.members.filter { !retained.contains($0.id) }
	}

	public func canAdd(_ profile: RemoteAgentProfileSummary) -> Bool {
		guard let handle = profile.libraryHandle, !handle.isEmpty else { return false }
		return !members.contains { $0.handle.lowercased() == handle.lowercased() || $0.profileId == profile.id }
	}

	public mutating func add(_ profile: RemoteAgentProfileSummary) {
		guard let handle = profile.libraryHandle, canAdd(profile) else { return }
		members.append(Member(id: "profile:" + profile.id, name: profile.name, handle: handle,
		                      profileId: profile.id, copy: false, responsibility: ""))
	}

	public mutating func remove(_ id: String) {
		members.removeAll { $0.id == id }
		if leader == id { leader = "" }
	}

	public var canSave: Bool {
		guard team.canEditMembers, members.contains(where: { $0.id == leader }),
		      Set(members.map(\.id)).count == members.count else { return false }
		return leader != team.leaderMemberId || members != Self(team).members
	}

	var payload: JSONValue? {
		guard canSave, let revision = team.editableRevision else { return nil }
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
			let previous = team.members.first { $0.id == member.id }?.responsibility ?? ""
			if previous != member.responsibility { row["responsibility"] = .string(member.responsibility) }
			return .object(row)
		}
		return ["teamId": .string(team.id), "expectedRevision": .number(Double(revision)),
		        "members": .array(changes), "removedMemberIds": .array(removed.map { .string($0.id) })]
	}
}
