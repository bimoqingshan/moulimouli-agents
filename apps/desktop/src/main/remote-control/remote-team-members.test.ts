import { type AgentTeamDocument, createAgentTeamFixture } from "@astravia/agent-team";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AgentTeamStore } from "../agent-teams/agent-team-store.js";
import { registerPresetPluginBlueprints } from "../agent-teams/preset-plugin-blueprints.testing.js";
import { sessionAgentCatalog, teamMemberCatalog, updateRemoteTeamMembers } from "./remote-team-members.js";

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
