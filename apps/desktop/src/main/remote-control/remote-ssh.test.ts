import type { SshHost } from "@astravia/ssh-transport";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DEFAULT_NOTIFICATION_PREFERENCES } from "../../shared/notification-preferences.js";
import type { DesktopConfig } from "../config/desktop-config-store.js";
import { ProjectService } from "../projects/project-service.js";
import { type PortForwardConnection, SshPortForwardService } from "../ssh/port-forward-service.js";
import { SshHostService } from "../ssh/ssh-host-service.js";
import { remoteSsh, type SshApproval } from "./remote-ssh.js";

vi.mock("../logger.js", () => ({ getAppLogger: () => ({ info: vi.fn(), warn: vi.fn(), error: vi.fn() }) }));
vi.mock("../ssh/ssh-runtime.js", () => ({ getSshConnection: vi.fn() }));
vi.mock("../ssh/ssh-events.js", () => ({ broadcastSshPortForwards: vi.fn() }));

const services = new Set<SshPortForwardService>();
afterEach(() => {
	for (const service of services) service.dispose();
	services.clear();
});

function fixture() {
	const state = {
		allowed: true,
		hosts: [
			{ id: "work", label: "Office", target: "me@office", source: "manual" },
			{
				id: "locked",
				label: "Lab",
				target: "lab",
				identityFile: "/private/path",
				credentialRef: "private-ref",
				source: "manual",
			},
			{ id: "password", label: "Other", target: "other", authMethod: "password", source: "manual" },
			{ id: "distro", kind: "wsl", label: "Linux", target: "linux", source: "manual" },
		] as SshHost[],
	};
	const config: DesktopConfig = {
		schemaVersion: 2,
		projects: [],
		archivedProjects: [],
		workspacePath: "/private/workspace",
		defaultExecutionMode: "sandbox",
		notificationPreferences: DEFAULT_NOTIFICATION_PREFERENCES,
	};
	const currentHost = (id: string) => state.hosts.find((host) => host.id === id);
	let counter = 0;
	const readHosts = vi.fn(async () => state.hosts);
	const hosts = new SshHostService({
		readHosts,
		writeHosts: async (next) => {
			state.hosts = next;
		},
		broadcastChanged: vi.fn(),
		invalidateConnection: vi.fn(),
		countProjectsOnHost: async (id) =>
			[...config.projects, ...config.archivedProjects].filter((row) => row.path.startsWith(`ssh://${id}/`)).length,
		generateId: () => `new-${++counter}`,
	});
	const allowProjectRoot = vi.fn();
	const checkDirectory = vi.fn(async (_path: string) => false);
	const readConfig = async () => ({ ...config, sshHosts: state.hosts });
	const projects = new ProjectService({
		allowProjectRoot,
		createDirectory: vi.fn(),
		isKnownSshHost: async (id) => !!currentHost(id),
		readConfig,
		isExistingNonDirectory: checkDirectory,
		broadcastChanged: vi.fn(),
		updateConfig: async (update) => {
			const next = await update(await readConfig());
			config.projects = next.projects;
			config.archivedProjects = next.archivedProjects;
			return next;
		},
	});
	const occupied = new Set<number>();
	const forwardPort = vi.fn<PortForwardConnection["forwardPort"]>(async () => {});
	const cancelPortForward = vi.fn<PortForwardConnection["cancelPortForward"]>(async () => {});
	const forwards = new SshPortForwardService({
		connect: async () => ({ forwardPort, cancelPortForward }),
		isLocalPortBusy: async (port) => occupied.has(port),
		allocateLocalPort: async () => 41233,
	});
	services.add(forwards);
	const stored = new Set(["password"]);
	const test = vi.fn(async (_id: string, _signal: AbortSignal) => true);
	const confirm = vi.fn(async (_approval: SshApproval, _signal: AbortSignal) => true);
	const controller = new AbortController();
	const handler = remoteSsh({
		hosts,
		projects,
		forwards,
		status: () => "disconnected",
		currentHost,
		hasCredentials: (id) => stored.has(id),
		removeCredentials: (id) => {
			stored.delete(id);
		},
		test,
		confirm,
	});
	const call = (payload: unknown) => handler(payload, () => state.allowed, controller.signal);
	async function list() {
		const result = await call({ action: "list" });
		if (result.status !== "ready") throw new Error(result.status);
		return result;
	}
	const change = async (request: object) => call({ ...request, revision: (await list()).revision });
	return {
		state,
		config,
		stored,
		hosts,
		readHosts,
		checkDirectory,
		allowProjectRoot,
		forwards,
		occupied,
		forwardPort,
		cancelPortForward,
		confirm,
		controller,
		test,
		call,
		list,
		change,
	};
}

const save = { action: "saveHost", label: "Dev", target: "dev@staging", port: 2222 };
const open = { action: "openForward", hostId: "work", remotePort: 3000, label: "Preview" };
const project = { action: "addProject", hostId: "work", remotePath: "/srv//my project/", name: "Work" };
const close = { action: "closeForward", hostId: "work", remotePort: 3000 };
const retry = { ...close, action: "retryForward" };
const forbidden = { code: "forbidden" };

describe("paired desktop SSH management", () => {
	it("registers, edits, tests and removes a host with a fresh approved revision for each operation", async () => {
		const h = fixture();
		expect(await h.change(save)).toEqual({ status: "changed" });
		const host = (await h.list()).hosts.find((row) => row.target === save.target)!;
		expect(host).toMatchObject({ label: "Dev", port: 2222, targetEditable: true, status: "disconnected" });
		expect(await h.change(save)).toEqual({ status: "duplicate" });
		await h.change({ ...save, hostId: host.id, target: "dev2", port: undefined });
		expect(await h.hosts.get(host.id)).toEqual({ id: host.id, label: "Dev", target: "dev2", source: "manual" });
		expect(await h.change({ action: "testHost", hostId: host.id })).toEqual({ status: "tested", ok: true });
		expect(h.test).toHaveBeenCalledWith(host.id, h.controller.signal);
		h.stored.add(host.id);
		expect((await h.list()).hosts.find((row) => row.id === host.id)?.targetEditable).toBe(false);
		expect(await h.change({ action: "removeHost", hostId: host.id })).toEqual({ status: "changed" });
		expect(await h.hosts.get(host.id)).toBeUndefined();
		expect(h.stored.has(host.id)).toBe(false);
	});

	it("omits secrets and WSL, never repoints credentialed hosts, and retains desktop authentication on rename", async () => {
		const h = fixture();
		const page = await h.list();
		expect(page.hosts.map((row) => row.id)).toEqual(["work", "locked", "password"]);
		expect(JSON.stringify(page)).not.toMatch(/private|credentialRef|authMethod|identityFile/);
		for (const id of ["locked", "password"]) {
			const previous = await h.hosts.get(id);
			await expect(h.change({ ...save, hostId: id })).rejects.toMatchObject(forbidden);
			await h.change({ action: "saveHost", hostId: id, target: previous!.target, label: "Renamed" });
			expect(await h.hosts.get(id)).toEqual({ ...previous, label: "Renamed" });
		}
		for (const hostId of ["missing", "distro"]) {
			await expect(h.change({ action: "testHost", hostId })).rejects.toMatchObject(forbidden);
			await expect(h.change({ ...open, hostId })).rejects.toMatchObject(forbidden);
		}
		expect(h.test).not.toHaveBeenCalled();
		h.test.mockRejectedValueOnce(new Error("private SSH diagnostic"));
		expect(await h.change({ action: "testHost", hostId: "work" })).toEqual({ status: "tested", ok: false });
	});

	it("uses the existing host grammar for listing and rejects a malformed persisted target and its bindings", async () => {
		const h = fixture();
		h.state.hosts.push(
			{ id: "alias", label: "A".repeat(160), target: "office.team-1", source: "ssh-config" },
			{ id: "realm", label: "Remote", target: "dev@realm@office", source: "manual" },
			{ id: "bad", label: "user:private@host", target: "user:private@host", source: "manual" },
			{ id: "control", label: "Unknown", target: "host\nprivate", source: "manual" },
			{ id: "bad/private", label: "Private", target: "private", source: "manual" },
		);
		await h.forwards.open({ hostId: "bad", remotePort: 8080, source: "manual", label: "private" });
		const page = await h.list();
		expect(page.hosts.map((row) => row.id)).toEqual(["work", "locked", "password", "alias", "realm"]);
		expect(page.forwards).toEqual([]);
		expect(JSON.stringify(page)).not.toMatch(/private/i);
		await expect(h.change({ action: "testHost", hostId: "bad" })).rejects.toMatchObject(forbidden);
		await expect(h.change({ action: "removeHost", hostId: "control" })).rejects.toMatchObject(forbidden);
		expect(h.confirm).not.toHaveBeenCalled();
	});

	it("registers the canonical SSH project, and protects both active and archived ownership", async () => {
		const h = fixture();
		const path = "ssh://work/srv/my project";
		expect(await h.change(project)).toEqual({ status: "changed" });
		expect(h.config.projects).toEqual([{ path, name: "Work" }]);
		expect(h.allowProjectRoot).toHaveBeenCalledWith(path);
		expect(h.checkDirectory).toHaveBeenCalledWith(path);
		expect((await h.list()).hosts[0]).toMatchObject({ projectCount: 1, targetEditable: false });
		await expect(h.change({ ...save, hostId: "work" })).rejects.toMatchObject(forbidden);
		h.config.archivedProjects.push(...h.config.projects.splice(0));
		expect(await h.change(project)).toEqual({ status: "duplicate" });
		expect(await h.change({ action: "removeHost", hostId: "work" })).toEqual({ status: "inUse" });
		expect(h.config.projects).toHaveLength(0);
		expect((await h.list()).hosts[0]?.projectCount).toBe(1);
	});

	it("forwards only to computer loopback, reports the actual port, retries a broken binding and cancels the same mapping", async () => {
		const h = fixture();
		h.occupied.add(3000);
		expect(await h.change(open)).toEqual({ status: "changed", localPort: 41233 });
		expect(h.forwardPort).toHaveBeenCalledWith(41233, 3000, h.controller.signal, true);
		expect((await h.list()).forwards).toEqual([
			{ hostId: "work", remotePort: 3000, localPort: 41233, label: "Preview", source: "manual", status: "active" },
		]);
		expect(await h.change({ ...open, localPort: 4500 })).toEqual({ status: "duplicate" });
		expect(await h.change({ action: "removeHost", hostId: "work" })).toEqual({ status: "inUse" });
		await expect(h.change(retry)).rejects.toMatchObject(forbidden);
		h.forwardPort.mockRejectedValueOnce(new Error("private error"));
		await h.forwards.verify();
		expect(h.forwardPort).toHaveBeenLastCalledWith(41233, 3000, undefined, true);
		const failed = await h.list();
		expect(failed.forwards[0]?.status).toBe("failed");
		expect(JSON.stringify(failed)).not.toContain("private");
		expect(await h.change(retry)).toEqual({ status: "changed", localPort: 41233 });
		expect(h.forwardPort).toHaveBeenLastCalledWith(41233, 3000, h.controller.signal, true);
		expect(await h.change(close)).toEqual({ status: "changed" });
		expect(h.cancelPortForward).toHaveBeenLastCalledWith(41233, 3000, true);
		expect((await h.list()).forwards).toEqual([]);
	});

	it("keeps the original loopback restriction during desktop remapping and automatic recovery", async () => {
		const h = fixture();
		await h.change(open);
		await h.forwards.open({ hostId: "work", localPort: 42123, remotePort: 3000 });
		expect(h.forwardPort).toHaveBeenLastCalledWith(42123, 3000, undefined, true);
		expect(h.cancelPortForward).toHaveBeenLastCalledWith(3000, 3000, true);
		await h.forwards.verify();
		expect(h.forwardPort).toHaveBeenLastCalledWith(42123, 3000, undefined, true);
		expect(await h.change(close)).toEqual({ status: "changed" });
		expect(h.cancelPortForward).toHaveBeenLastCalledWith(42123, 3000, true);
	});

	it("does not take over a plugin binding, copy process labels or silently change an explicit port", async () => {
		const h = fixture();
		h.occupied.add(5000);
		expect(await h.change({ ...open, localPort: 5000 })).toEqual({ status: "failed" });
		expect(h.forwardPort).not.toHaveBeenCalled();
		await h.forwards.open({ hostId: "work", remotePort: 3000, source: "plugin", label: "private process" });
		const page = await h.list();
		expect(page.forwards[0]).toMatchObject({ source: "plugin" });
		expect(JSON.stringify(page)).not.toContain("private");
		await expect(h.change(close)).rejects.toMatchObject(forbidden);
		expect(await h.change(open)).toEqual({ status: "duplicate" });
		expect(h.cancelPortForward).not.toHaveBeenCalled();
	});

	it("rejects raw credentials, options, file access, relative paths and invalid ports at the wire boundary", async () => {
		const h = fixture();
		for (const request of [
			{ ...save, target: "-oOption" },
			{ ...save, target: "user@@host" },
			{ ...save, target: "host:22" },
			{ ...save, target: "a\nb" },
			{ ...save, password: "not-accepted" },
			{ ...save, identityFile: "/private/path" },
			{ ...save, authMethod: "password" },
			{ ...save, port: 0 },
			{ ...open, remotePort: 65536 },
			{ ...open, localPort: -1 },
			{ ...open, bindAddress: "0.0.0.0" },
			{ ...project, remotePath: "relative" },
			{ ...project, remotePath: "/a/../b" },
			{ ...project, hostId: "x/y" },
			{ action: "listListeningPorts", hostId: "work" },
			{ action: "listRemoteDirectory", hostId: "work" },
			{ action: "testHost", hostId: "work", command: "run" },
		])
			await expect(h.change(request)).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(h.call(save)).rejects.toMatchObject({ code: "invalid_frame" });
		expect(h.confirm).not.toHaveBeenCalled();
	});

	it("requires paired access and a fresh revision through confirmation, and rejects concurrent mutations", async () => {
		const h = fixture();
		h.state.allowed = false;
		await expect(h.call({ action: "list" })).rejects.toMatchObject(forbidden);
		h.state.allowed = true;
		h.confirm.mockResolvedValueOnce(false);
		expect(await h.change(save)).toEqual({ status: "cancelled" });
		const { revision } = await h.list();
		h.confirm.mockImplementationOnce(async ({ change }) => {
			await expect(h.call(change)).rejects.toMatchObject({ code: "busy" });
			h.state.hosts[1] = { ...h.state.hosts[1]!, identityFile: "/private/changed" };
			return true;
		});
		expect(await h.call({ ...save, revision })).toEqual({ status: "conflict" });
		expect(await h.call({ ...save, revision })).toEqual({ status: "conflict" });
		h.confirm.mockImplementationOnce(async () => {
			h.controller.abort();
			return true;
		});
		await expect(h.change(save)).rejects.toMatchObject(forbidden);
		expect(h.state.hosts).toHaveLength(4);
	});
	it("cancels late SSH completion before publishing a listening port or registering a project", async () => {
		const h = fixture();
		h.forwardPort.mockImplementationOnce(async () => {
			h.state.allowed = false;
		});
		await expect(h.change(open)).rejects.toMatchObject(forbidden);
		expect(h.cancelPortForward).toHaveBeenCalledWith(3000, 3000, true);
		expect(h.forwards.list()).toHaveLength(0);
		h.state.allowed = true;
		h.checkDirectory.mockImplementationOnce(async () => {
			h.controller.abort();
			return false;
		});
		await expect(h.change(project)).rejects.toMatchObject(forbidden);
		expect(h.config.projects).toHaveLength(0);
		expect(h.allowProjectRoot).not.toHaveBeenCalled();
	});
	it("detects a host replacement while waiting for project authorization", async () => {
		const h = fixture();
		h.checkDirectory.mockImplementationOnce(async () => {
			h.state.hosts[0] = { ...h.state.hosts[0]!, target: "other-host" };
			return false;
		});
		expect(await h.change(project)).toEqual({ status: "conflict" });
		expect(h.config.projects).toHaveLength(0);
	});
});
