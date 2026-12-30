import {
	type AgentTeamDocument,
	listLibraryAgentProfiles,
	normalizeMentionHandle,
	type TeamDefinition,
	type UpdateTeamMemberInput,
} from "@astravia/agent-team";
import type {
	RemoteAgentProfileSummary,
	RemoteResponsePayloads,
	RemoteTeamCatalogResponse,
	RemoteTeamMemberChange,
	RemoteTeamMembersRequest,
} from "@astravia/remote-control";
import type { AgentTeamStore } from "../agent-teams/agent-team-store.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

function summarizeProfile(agent: AgentTeamDocument["agents"][number]): RemoteAgentProfileSummary {
	return {
		id: agent.id,
		name: agent.name,
		role: "",
		description: agent.description,
		...(agent.scope.kind === "library" ? { libraryHandle: agent.mentionHandle } : {}),
	};
}

export function sessionAgentCatalog(doc: AgentTeamDocument): readonly RemoteAgentProfileSummary[] {
	return listLibraryAgentProfiles(doc).map(summarizeProfile);
}

export function teamMemberCatalog(doc: AgentTeamDocument): Pick<RemoteTeamCatalogResponse, "agents" | "teams"> {
	const profiles = new Map(doc.agents.map((agent) => [agent.id, agent]));
	return {
		agents: doc.agents.map(summarizeProfile),
		teams: doc.teams.map((team) => ({
			id: team.id,
			name: team.name,
			description: team.description,
			leaderMemberId: team.leaderMemberId,
			...(team.source ? {} : { editableRevision: team.revision }),
			members: team.members.map((member) => {
				const profile = profiles.get(member.binding.agentProfileId);
				return {
					id: member.id,
					handle: member.handle,
					name: profile?.name ?? member.handle,
					role: member.assignment?.responsibility ?? profile?.description ?? "",
					bindingKind: member.binding.kind,
					responsibility: member.assignment?.responsibility ?? "",
					isLeader: member.id === team.leaderMemberId,
				};
			}),
		})),
	};
}

function invalid(): never {
	throw new RemoteOperationError("invalid_frame", "Invalid team member selection");
}

function record(value: unknown): value is Record<string, unknown> {
	return typeof value === "object" && value !== null && !Array.isArray(value);
}

function identifier(value: unknown): value is string {
	return typeof value === "string" && value.trim().length > 0;
}

function readChange(input: unknown): RemoteTeamMemberChange {
	if (!record(input) || typeof input.leader !== "boolean") return invalid();
	const { kind, leader, responsibility, memberId, agentProfileId, bindingKind } = input;
	if (responsibility !== undefined && typeof responsibility !== "string") return invalid();
	if (kind === "existing" && identifier(memberId)) return { kind, leader, responsibility, memberId };
	if (kind === "new" && identifier(agentProfileId) && (bindingKind === "reference" || bindingKind === "copy")) {
		return { kind, leader, responsibility, agentProfileId, bindingKind };
	}
	return invalid();
}

function readMembers(payload: unknown): RemoteTeamMembersRequest {
	if (!record(payload)) return invalid();
	const { teamId, expectedRevision, removedMemberIds, members } = payload;
	if (
		!identifier(teamId) ||
		typeof expectedRevision !== "number" ||
		!Number.isSafeInteger(expectedRevision) ||
		expectedRevision < 1 ||
		!Array.isArray(removedMemberIds) ||
		!removedMemberIds.every(identifier) ||
		!Array.isArray(members)
	)
		return invalid();
	const changes = members.map(readChange);
	if (changes.filter((item) => item.leader).length !== 1) return invalid();
	return { teamId, expectedRevision, removedMemberIds, members: changes };
}

function resolveMembers(
	doc: AgentTeamDocument,
	team: TeamDefinition,
	request: RemoteTeamMembersRequest,
): UpdateTeamMemberInput[] {
	const remaining = new Map(team.members.map((member) => [member.id, member]));
	for (const id of request.removedMemberIds) {
		if (!remaining.delete(id)) return invalid();
	}
	const library = new Map(listLibraryAgentProfiles(doc).map((profile) => [profile.id, profile]));
	const handles = new Set<string>();
	const next = request.members.map((change): UpdateTeamMemberInput => {
		const { leader, responsibility } = change;
		if (change.kind === "existing") {
			const existing = remaining.get(change.memberId);
			if (!existing || handles.has(normalizeMentionHandle(existing.handle))) return invalid();
			remaining.delete(existing.id);
			handles.add(normalizeMentionHandle(existing.handle));
			// An assignment replaces both fields in the store. Never send private instructions to the phone.
			return {
				kind: "existing",
				memberId: existing.id,
				leader,
				...(responsibility === undefined ? {} : { assignment: { ...existing.assignment, responsibility } }),
			};
		}
		const profile = library.get(change.agentProfileId);
		if (!profile || handles.has(normalizeMentionHandle(profile.mentionHandle))) return invalid();
		handles.add(normalizeMentionHandle(profile.mentionHandle));
		return {
			kind: "new",
			agentProfileId: profile.id,
			bindingKind: change.bindingKind,
			leader,
			...(responsibility === undefined ? {} : { assignment: { responsibility } }),
		};
	});
	// A partial catalog or dropped row must never imply deletion of a team-owned profile.
	if (remaining.size) return invalid();
	return next;
}

export async function updateRemoteTeamMembers(
	store: Pick<AgentTeamStore, "read" | "updateTeam">,
	payload: unknown,
): Promise<RemoteResponsePayloads["team.members.update"]> {
	const request = readMembers(payload);
	const doc = await store.read();
	const team = doc.teams.find((candidate) => candidate.id === request.teamId);
	if (!team) throw new RemoteOperationError("not_found", "Team not found");
	if (team.source) throw new RemoteOperationError("forbidden", "Provider-managed teams are read-only");
	if (team.revision !== request.expectedRevision) return { conflict: true };
	const members = resolveMembers(doc, team, request);
	try {
		await store.updateTeam(team.id, {
			expectedRevision: request.expectedRevision,
			name: team.name,
			description: team.description,
			members,
		});
		return { saved: true };
	} catch (error) {
		// The store checks the revision again inside its serialized mutation.
		const latest = (await store.read()).teams.find((candidate) => candidate.id === team.id);
		if (latest?.revision !== request.expectedRevision) return { conflict: true };
		throw error;
	}
}
