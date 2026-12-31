import { type AgentTeamDocument, createAgentTeamFixture } from "@astravia/agent-team";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AgentTeamStore } from "../agent-teams/agent-team-store.js";
import { registerPresetPluginBlueprints } from "../agent-teams/preset-plugin-blueprints.testing.js";
import {
	manageRemoteTeam,
	sessionAgentCatalog,
	teamMemberCatalog,
	updateRemoteTeamMembers,
} from "./remote-team-members.js";

vi.mock("../logger.js", () => ({
	getAppLogger: () => ({ info: vi.fn(), warn: vi.fn(), error: vi.fn(), debug: vi.fn() }),
}));

async function setup() {
	let document: AgentTeamDocument = createAgentTeamFixture();
	let id = 0;
	const store = new AgentTeamStore({
		repository: {
			read: async () => structuredClone(document),
			write: async (next) => {
				document = structuredClone(next);
			},
		},
		createId: () => `custom-${++id}`,
	});
	const [first, second, third] = document.agents;
	if (!first || !second || !third) throw new Error("Missing library fixture");
	const team = await store.createTeam({
		name: "Review",
		description: "Check the release",
		maxAutomaticRetries: 0,
		members: [
			{
				agentProfileId: first.id,
				handle: first.mentionHandle,
				bindingKind: "reference",
				leader: true,
				assignment: { responsibility: "Approve", instructions: "Private workflow" },
			},
			{ agentProfileId: second.id, handle: second.mentionHandle, bindingKind: "copy", leader: false },
		],
	});
	const [keep, remove] = team.members;
	if (!keep || !remove) throw new Error("Missing fixture team");
	const retained = { kind: "existing", memberId: keep.id, leader: false, responsibility: "Review" };
	const added = { kind: "new", agentProfileId: third.id, bindingKind: "copy", leader: true };
	const request = {
		teamId: team.id,
		expectedRevision: team.revision,
		members: [retained, added],
		removedMemberIds: [remove.id],
	};
	return { store, team, keep, remove, retained, added, request, first, second, third, read: () => document };
}

describe("remote team members", () => {
	beforeEach(() => registerPresetPluginBlueprints());
	it("creates, edits and retires an expert and a team, requiring a fresh review of affected teams", async () => {
		const { store, read, third, remove } = await setup();
		const manage = (input: unknown) => manageRemoteTeam(store, input);
		const profile = { name: "Release planner", mentionHandle: "@planner-new", description: "Schedule releases" };
		await expect(manage({ action: "createAgent", ...profile })).resolves.toEqual({ saved: true });
		const agent = read().agents.find((item) => item.mentionHandle === "planner-new");
		if (!agent) throw new Error("Profile not saved");
		const agentProfileId = agent.id;
		await expect(
			manage({
				action: "updateAgent",
				agentProfileId,
				expectedRevision: 1,
				...profile,
				name: "Planner",
				systemPrompt: "ignored",
			}),
		).resolves.toEqual({ saved: true });
		expect(read().agents.find((item) => item.id === agentProfileId)).toMatchObject({
			name: "Planner",
			revision: 2,
			abilities: agent.abilities,
		});
		expect(JSON.stringify(read())).not.toContain("ignored");
		const fields = { name: "Mobile", description: "Delivery", maxAutomaticRetries: 1 };
		const member = { kind: "new", leader: true, bindingKind: "reference", agentProfileId };
		for (const patch of [
			{ maxAutomaticRetries: 11 },
			{ members: [{ ...member, agentProfileId: remove.binding.agentProfileId }] },
			{ members: [] },
			{ members: [{ ...member, leader: false }] },
		]) {
			await expect(manage({ action: "createTeam", ...fields, members: [member], ...patch })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		}
		await expect(
			manage({
				action: "createTeam",
				...fields,
				members: [member, { ...member, leader: false, agentProfileId: third.id, bindingKind: "copy" }],
			}),
		).resolves.toEqual({ saved: true });
		const team = read().teams.find((item) => item.name === "Mobile");
		if (!team) throw new Error("Team not saved");
		const target = { teamId: team.id, expectedRevision: 1 };
		const reviewedTeams = () =>
			teamMemberCatalog(read()).agents.find((item) => item.id === agentProfileId)?.deleteImpact;
		expect(reviewedTeams()).toMatchObject([
			{ teamId: team.id, teamRevision: 1, deletesTeam: false, nextLeaderName: third.name },
		]);
		const stale = { action: "deleteAgent", agentProfileId, expectedRevision: 2, reviewedTeams: reviewedTeams() };
		await expect(
			manage({
				action: "updateTeam",
				...target,
				...fields,
				name: "Delivery",
				maxAutomaticRetries: 0,
				removedMemberIds: [],
				members: team.members.map((item) => ({
					kind: "existing",
					memberId: item.id,
					leader: item.id === team.leaderMemberId,
				})),
			}),
		).resolves.toEqual({ saved: true });
		expect(read().teams.find((item) => item.id === team.id)).toMatchObject({
			name: "Delivery",
			maxAutomaticRetries: 0,
		});
		await expect(manage(stale)).resolves.toEqual({ conflict: true });
		await expect(manage({ ...stale, reviewedTeams: reviewedTeams() })).resolves.toEqual({ saved: true });
		expect(read().agents.some((item) => item.id === agentProfileId)).toBe(false);
		const updated = read().teams.find((item) => item.id === team.id);
		expect(updated?.members).toHaveLength(1);
		expect(updated?.leaderMemberId).toBe(team.members[1]?.id);
		await expect(manage({ action: "deleteTeam", ...target })).resolves.toEqual({ conflict: true });
		await expect(manage({ action: "deleteTeam", ...target, expectedRevision: updated?.revision })).resolves.toEqual({
			saved: true,
		});
		expect(read().teams.some((item) => item.id === team.id)).toBe(false);
		expect(read().agents.some((item) => item.id === team.members[1]?.binding.agentProfileId)).toBe(false);
	});
	it("keeps private instructions and tools intact when two phones edit the same profile", async () => {
		const { store, read } = await setup();
		const [blueprint] = await store.listBlueprints();
		if (!blueprint) throw new Error("Missing blueprint");
		const profile = await store.createAgent({
			name: "Writer",
			mentionHandle: "writer-new",
			blueprintId: blueprint.id,
		});
		const original = await store.updateAgent(profile.id, {
			expectedRevision: 1,
			name: profile.name,
			description: "Editor",
			mentionHandle: profile.mentionHandle,
			systemPrompt: "Keep local",
			avatar: "avatar.png",
			abilities: { ...profile.abilities, skills: ["draft"] },
		});
		const change = {
			action: "updateAgent",
			agentProfileId: profile.id,
			expectedRevision: original.revision,
			name: "Coordinator",
			description: "Coordinate",
			mentionHandle: profile.mentionHandle,
			abilities: {},
			systemPrompt: "Replace",
		};
		const outcomes = await Promise.all([
			manageRemoteTeam(store, change),
			manageRemoteTeam(store, { ...change, name: "Another" }),
		]);
		expect(outcomes).toEqual([{ saved: true }, { conflict: true }]);
		expect(read().agents.find((item) => item.id === profile.id)).toMatchObject({
			name: "Coordinator",
			systemPrompt: "Keep local",
			abilities: original.abilities,
			avatar: original.avatar,
		});
		expect(JSON.stringify(teamMemberCatalog(read()))).not.toContain("Keep local");
	});

	it("offers only library profiles for standalone chats without exposing instructions or private copies", async () => {
		const { read, first, remove } = await setup();
		const profiles = sessionAgentCatalog(read());
		expect(profiles.find((profile) => profile.id === first.id)).toEqual({
			id: first.id,
			name: first.name,
			libraryHandle: first.mentionHandle,
			description: first.description,
			role: "",
		});
		expect(profiles.some((profile) => profile.id === remove.binding.agentProfileId)).toBe(false);
		expect(JSON.stringify(profiles)).not.toContain("Private workflow");
	});

	it("changes leadership, assignments and copies through the desktop store without exposing private instructions", async () => {
		const { store, team, request, keep, remove, first, second, third, read } = await setup();
		const catalog = teamMemberCatalog(read());
		expect(catalog.agents.find((profile) => profile.id === first.id)?.libraryHandle).toBe(first.mentionHandle);
		expect(
			catalog.agents.find((profile) => profile.id === remove.binding.agentProfileId)?.libraryHandle,
		).toBeUndefined();
		expect(catalog.teams.find((entry) => entry.id === team.id)).toMatchObject({
			editableRevision: 1,
			members: [{ responsibility: "Approve" }, { bindingKind: "copy" }],
		});
		expect(JSON.stringify(catalog)).not.toContain("Private workflow");
		await expect(updateRemoteTeamMembers(store, request)).resolves.toEqual({ saved: true });
		const saved = read().teams.find((entry) => entry.id === team.id);
		expect(saved).toMatchObject({
			revision: 2,
			name: team.name,
			description: team.description,
			maxAutomaticRetries: 0,
			members: [
				{ id: keep.id, assignment: { responsibility: "Review", instructions: "Private workflow" } },
				{ binding: { kind: "copy" }, handle: third.mentionHandle },
			],
		});
		expect(saved?.leaderMemberId).toBe(saved?.members[1]?.id);
		expect(read().agents.some((profile) => profile.id === remove.binding.agentProfileId)).toBe(false);
		expect(read().agents.some((profile) => profile.id === second.id)).toBe(true);
		await expect(updateRemoteTeamMembers(store, request)).resolves.toEqual({ conflict: true });
	});

	it("rejects omitted members, incomplete edits, duplicate handles, unrecognized bindings, copy sources and invalid leaders", async () => {
		const { store, team, retained, added, remove, first, request, read } = await setup();
		const before = read();
		for (const patch of [
			{ removedMemberIds: [] },
			{ removedMemberIds: [remove.id, remove.id] },
			{ removedMemberIds: [remove.id, retained.memberId] },
			{ members: [] },
			{ members: [retained] },
			{ members: [{ ...retained, leader: true }, added] },
			{ members: [retained, { ...added, leader: "yes" }] },
			{ members: [retained, { ...added, bindingKind: "unknown" }] },
			{ members: [retained, { ...added, agentProfileId: first.id }] },
			{ members: [retained, { ...added, agentProfileId: remove.binding.agentProfileId }] },
			{ members: [retained, { ...added, responsibility: 123 }] },
			{ members: [{ ...retained, memberId: "gone" }, added] },
		]) {
			await expect(updateRemoteTeamMembers(store, { ...request, ...patch })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		}
		expect(read()).toBe(before);
		const provided = { ...team, source: { kind: "plugin" as const, pluginId: "sample" } };
		const doc = { ...before, teams: [provided] };
		expect(teamMemberCatalog(doc).teams[0]?.editableRevision).toBeUndefined();
		await expect(
			updateRemoteTeamMembers({ read: async () => doc, updateTeam: store.updateTeam.bind(store) }, request),
		).rejects.toMatchObject({ code: "forbidden" });
	});

	it("allows one concurrent save and clears the public responsibility without clearing the private instructions", async () => {
		const { store, request, retained, added, read } = await setup();
		const input = {
			...request,
			members: [
				{ ...retained, responsibility: "", instructions: "Discard" },
				{ ...added, bindingKind: "reference" },
			],
		};
		const writes = await Promise.all([updateRemoteTeamMembers(store, input), updateRemoteTeamMembers(store, input)]);
		expect(writes).toEqual([{ saved: true }, { conflict: true }]);
		const saved = read().teams.find((team) => team.id === request.teamId);
		expect(saved?.members[0]?.assignment).toEqual({ instructions: "Private workflow" });
		expect(saved?.members[1]?.binding.kind).toBe("reference");
	});
});
