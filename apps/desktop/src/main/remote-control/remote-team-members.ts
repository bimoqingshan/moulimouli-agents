import {
	type AgentTeamDocument,
	DEFAULT_TEAM_AUTOMATIC_RETRIES,
	isTeamRetryLimit,
	listLibraryAgentProfiles,
	normalizeMentionHandle,
	previewAgentProfileDelete,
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
		agents: doc.agents.map((profile) => {
			const summary = summarizeProfile(profile);
			if (profile.scope.kind !== "library" || profile.source) return summary;
			const deleteImpact = previewAgentProfileDelete(doc, profile.id).teams.map(
				({ teamId, teamRevision, teamName, deletesTeam, nextLeaderName }) => ({
					teamId,
					teamRevision,
					teamName,
					deletesTeam,
					nextLeaderName,
				}),
			);
			return { ...summary, editableRevision: profile.revision, deleteImpact };
		}),
		teams: doc.teams.map((team) => ({
			id: team.id,
			name: team.name,
			description: team.description,
			leaderMemberId: team.leaderMemberId,
			maxAutomaticRetries: team.maxAutomaticRetries ?? DEFAULT_TEAM_AUTOMATIC_RETRIES,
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
	throw new RemoteOperationError("invalid_frame", "Invalid team or agent change");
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
	if (responsibility !== undefined && (typeof responsibility !== "string" || responsibility.length > 2048))
		return invalid();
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
		!Array.isArray(members) ||
		members.length > 32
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
	fields?: { name: string; description: string; maxAutomaticRetries: number },
): Promise<RemoteResponsePayloads["team.members.update"]> {
	const request = readMembers(payload);
	const doc = await store.read();
	const team = doc.teams.find((candidate) => candidate.id === request.teamId);
	if (!team) throw new RemoteOperationError("not_found", "Team not found");
	if (team.source) throw new RemoteOperationError("forbidden", "Provider-managed teams are read-only");
	if (team.revision !== request.expectedRevision) return { conflict: true };
	const members = resolveMembers(doc, team, request);
	return commitChange(
		store,
		(latest) =>
			latest.teams.some((candidate) => candidate.id === team.id && candidate.revision === request.expectedRevision),
		() =>
			store.updateTeam(team.id, {
				expectedRevision: request.expectedRevision,
				name: team.name,
				description: team.description,
				...fields,
				members,
			}),
	);
}

async function commitChange(
	store: Pick<AgentTeamStore, "read">,
	isCurrent: (doc: AgentTeamDocument) => boolean,
	save: () => Promise<unknown>,
): Promise<RemoteResponsePayloads["team.manage"]> {
	try {
		await save();
		return { saved: true };
	} catch (error) {
		// A second device can win the store's serialized revision check after the initial read.
		if (!isCurrent(await store.read())) return { conflict: true };
		throw error;
	}
}

function readDescription(input: Record<string, unknown>) {
	const { name, description } = input;
	if (!identifier(name) || name.trim().length > 128 || typeof description !== "string" || description.length > 64_000)
		return invalid();
	return { name: name.trim(), description };
}

function revision(value: unknown): number {
	if (typeof value !== "number" || !Number.isSafeInteger(value) || value < 1) return invalid();
	return value;
}

type ManagementStore = Pick<
	AgentTeamStore,
	| "read"
	| "listBlueprints"
	| "createAgent"
	| "updateAgent"
	| "deleteAgent"
	| "createTeam"
	| "updateTeam"
	| "deleteTeam"
>;

function profileFields(input: Record<string, unknown>) {
	if (!identifier(input.mentionHandle)) return invalid();
	const mentionHandle = normalizeMentionHandle(input.mentionHandle);
	if (!mentionHandle || mentionHandle.length > 256 || /\s/u.test(mentionHandle)) return invalid();
	return { ...readDescription(input), mentionHandle };
}

async function manageAgent(
	store: ManagementStore,
	input: Record<string, unknown>,
): Promise<RemoteResponsePayloads["team.manage"]> {
	if (input.action === "createAgent") {
		const fields = profileFields(input);
		const [blueprint] = await store.listBlueprints();
		if (!blueprint) throw new RemoteOperationError("not_found", "No agent blueprint is available");
		await store.createAgent({ ...fields, blueprintId: blueprint.id });
		return { saved: true };
	}
	const doc = await store.read();
	const profile = listLibraryAgentProfiles(doc).find((entry) => entry.id === input.agentProfileId);
	if (!profile) throw new RemoteOperationError("not_found", "Library profile not found");
	if (profile.source) throw new RemoteOperationError("forbidden", "Provider-managed profiles are read-only");
	if (revision(input.expectedRevision) !== profile.revision) return { conflict: true };
	const current = (latest: AgentTeamDocument) =>
		latest.agents.some((entry) => entry.id === profile.id && entry.revision === profile.revision);
	if (input.action === "updateAgent") {
		const fields = profileFields(input);
		return commitChange(store, current, () =>
			store.updateAgent(profile.id, {
				...fields,
				expectedRevision: profile.revision,
				avatar: profile.avatar,
				abilities: profile.abilities,
			}),
		);
	}
	if (!Array.isArray(input.reviewedTeams)) return invalid();
	const reviewed = input.reviewedTeams.map((item) => {
		if (!record(item) || !identifier(item.teamId)) return invalid();
		return [item.teamId, revision(item.teamRevision)] as const;
	});
	const ids = reviewed.map(([id]) => id);
	const expectedTeamRevisions = Object.fromEntries(reviewed);
	if (new Set(ids).size !== ids.length) return invalid();
	const matchesReview = (latest: AgentTeamDocument) => {
		const affected = previewAgentProfileDelete(latest, profile.id).teams;
		return (
			affected.length === ids.length &&
			affected.every((team) => expectedTeamRevisions[team.teamId] === team.teamRevision)
		);
	};
	if (!matchesReview(doc)) return { conflict: true };
	if (doc.teams.some((team) => team.source && ids.includes(team.id)))
		throw new RemoteOperationError("forbidden", "Provider-managed teams are read-only");
	return commitChange(
		store,
		(latest) => current(latest) && matchesReview(latest),
		() =>
			store.deleteAgent(profile.id, {
				expectedRevision: profile.revision,
				expectedTeamIds: ids,
				expectedTeamRevisions,
			}),
	);
}

export async function manageRemoteTeam(
	store: ManagementStore,
	payload: unknown,
): Promise<RemoteResponsePayloads["team.manage"]> {
	if (!record(payload)) return invalid();
	const { action, teamId, maxAutomaticRetries } = payload;
	switch (action) {
		case "createAgent":
		case "updateAgent":
		case "deleteAgent":
			return manageAgent(store, payload);
		case "deleteTeam": {
			const team = (await store.read()).teams.find((item) => item.id === teamId);
			if (!team) throw new RemoteOperationError("not_found", "Team not found");
			if (team.source) throw new RemoteOperationError("forbidden", "Provider-managed teams are read-only");
			if (team.revision !== revision(payload.expectedRevision)) return { conflict: true };
			return commitChange(
				store,
				(latest) => latest.teams.some((item) => item.id === team.id && item.revision === team.revision),
				() => store.deleteTeam(team.id, { expectedRevision: team.revision }),
			);
		}
		case "createTeam":
		case "updateTeam": {
			if (!isTeamRetryLimit(maxAutomaticRetries)) return invalid();
			const fields = { ...readDescription(payload), maxAutomaticRetries };
			if (action === "updateTeam") return updateRemoteTeamMembers(store, payload, fields);
			if (!Array.isArray(payload.members) || payload.members.length > 32) return invalid();
			const library = new Map(listLibraryAgentProfiles(await store.read()).map((profile) => [profile.id, profile]));
			const members = payload.members.map((item) => {
				const change = readChange(item);
				if (change.kind !== "new") return invalid();
				const { agentProfileId, bindingKind, leader, responsibility } = change;
				const profile = library.get(agentProfileId);
				if (!profile) return invalid();
				library.delete(agentProfileId);
				return {
					agentProfileId,
					bindingKind,
					leader,
					handle: profile.mentionHandle,
					...(responsibility ? { assignment: { responsibility } } : {}),
				};
			});
			if (members.filter((member) => member.leader).length !== 1) return invalid();
			await store.createTeam({ ...fields, members });
			return { saved: true };
		}
		default:
			return invalid();
	}
}
