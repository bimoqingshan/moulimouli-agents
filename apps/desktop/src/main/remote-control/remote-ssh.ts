import { createHmac, randomBytes } from "node:crypto";
import type { RemoteSshForward, RemoteSshHost, RemoteSshRequest, RemoteSshResult } from "@astravia/remote-control";
import { formatSshProjectUri, isSshProjectUri, normalizeSshHostInput, type SshHost } from "@astravia/ssh-transport";
import { sameProjectPath } from "../projects/project-path.js";
import type { ProjectService } from "../projects/project-service.js";
import type { SshPortForwardService } from "../ssh/port-forward-service.js";
import { SshHostAlreadyExistsError, SshHostInUseError, type SshHostService } from "../ssh/ssh-host-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { readRemoteSshRequest } from "./remote-ssh-input.js";

type Change = Exclude<RemoteSshRequest, { action: "list" }>;
export interface SshApproval {
	readonly change: Change;
	readonly host?: RemoteSshHost;
	readonly forward?: RemoteSshForward;
}

interface Dependencies {
	hosts: Pick<SshHostService, "list" | "create" | "update" | "remove">;
	projects: Pick<ProjectService, "list" | "open">;
	forwards: Pick<SshPortForwardService, "list" | "open" | "close">;
	currentHost(id: string): SshHost | undefined;
	status(id: string): RemoteSshHost["status"];
	hasCredentials(id: string): boolean;
	removeCredentials(id: string): void;
	test(id: string, signal: AbortSignal): Promise<boolean>;
	confirm(approval: SshApproval, signal: AbortSignal): Promise<boolean>;
}

function requireAccess(permitted: boolean): asserts permitted {
	if (!permitted) throw new RemoteOperationError("forbidden", "SSH operation unavailable");
}

class Rejected extends Error {
	constructor(readonly status: "conflict" | "duplicate" | "inUse") {
		super(status);
	}
}

async function snapshot(deps: Dependencies, key: Buffer) {
	const [hosts, projects] = await Promise.all([deps.hosts.list(), deps.projects.list()]);
	// Existing records use the desktop SSH grammar, not the stricter mobile creation form.
	// Ignore unsafe hand-edited targets (including embedded credentials) and their bindings.
	const ssh = hosts.flatMap((host) => {
		if (host.kind === "wsl") return [];
		try {
			const { target } = normalizeSshHostInput(host);
			if (target !== host.target) return [];
			return [{ host, prefix: formatSshProjectUri(host.id, "/") }];
		} catch {
			return [];
		}
	});
	const ids = new Set(ssh.map(({ host }) => host.id));
	const forwards = deps.forwards.list().filter((row) => ids.has(row.hostId));
	const paths = [...projects.projects, ...projects.archivedProjects]
		.map((project) => project.path)
		.filter(isSshProjectUri);
	const rows: RemoteSshHost[] = ssh.map(({ host, prefix }) => {
		const projectCount = paths.filter((path) => path.startsWith(prefix)).length;
		const targetEditable =
			host.source === "manual" &&
			host.authMethod !== "password" &&
			!host.identityFile &&
			!host.credentialRef &&
			!projectCount &&
			!forwards.some((row) => row.hostId === host.id) &&
			!deps.hasCredentials(host.id);
		return {
			id: host.id,
			label: host.label,
			target: host.target,
			port: host.port,
			status: deps.status(host.id),
			projectCount,
			targetEditable,
		};
	});
	const bindings: RemoteSshForward[] = forwards.map(({ hostId, remotePort, localPort, source, status, label }) => ({
		hostId,
		remotePort,
		localPort,
		source,
		status,
		...(source === "manual" && label ? { label } : {}),
	}));
	// Runtime connectivity can change during a test. Only config, project ownership and actual bindings affect consent.
	const revision = createHmac("sha256", key)
		.update(JSON.stringify([hosts, paths, rows.map((row) => row.targetEditable), forwards]))
		.digest("hex");
	return { hosts, paths, page: { status: "ready", revision, hosts: rows, forwards: bindings } as const };
}
type Snapshot = Awaited<ReturnType<typeof snapshot>>;

function approvalFor(change: Change, { page, paths }: Snapshot): SshApproval {
	if (change.revision !== page.revision) throw new Rejected("conflict");
	const host = page.hosts.find((row) => row.id === change.hostId);
	if (change.action === "saveHost") {
		if (change.hostId !== undefined) {
			requireAccess(!!host);
			requireAccess(host.targetEditable || (host.target === change.target && host.port === change.port));
		}
		if (
			host?.target !== change.target &&
			page.hosts.some((row) => row.id !== change.hostId && row.target === change.target)
		)
			throw new Rejected("duplicate");
		return { change, host };
	}
	requireAccess(!!host);
	if (change.action === "removeHost" && (host.projectCount || page.forwards.some((row) => row.hostId === host.id)))
		throw new Rejected("inUse");
	if (change.action === "addProject") {
		const path = formatSshProjectUri(host.id, change.remotePath);
		if (paths.some((existing) => sameProjectPath(existing, path))) throw new Rejected("duplicate");
	}
	if (!("remotePort" in change)) return { change, host };
	const forward = page.forwards.find((row) => row.hostId === host.id && row.remotePort === change.remotePort);
	if (change.action === "openForward") {
		if (forward) throw new Rejected("duplicate");
	} else {
		requireAccess(!!forward && forward.source !== "plugin" && forward.status !== "reconnecting");
		if (change.action === "retryForward") requireAccess(forward.status === "failed");
	}
	return { change, host, forward };
}

async function execute(
	deps: Dependencies,
	approved: SshApproval,
	catalog: Snapshot,
	check: () => void,
	signal: AbortSignal,
): Promise<RemoteSshResult> {
	const { change, forward } = approved;
	const previous = catalog.hosts.find((host) => host.id === change.hostId);
	const guardHosts = (hosts: readonly SshHost[]) => {
		check();
		if (JSON.stringify(hosts) !== JSON.stringify(catalog.hosts)) throw new Rejected("conflict");
	};
	const guardHost = (current: SshHost | undefined) => {
		check();
		if (!current || JSON.stringify(current) !== JSON.stringify(previous)) throw new Rejected("conflict");
	};
	switch (change.action) {
		case "saveHost": {
			const input = { label: change.label, target: change.target, port: change.port };
			if (!previous) await deps.hosts.create(input, guardHosts);
			else await deps.hosts.update(previous.id, { ...previous, ...input }, guardHosts);
			break;
		}
		case "removeHost":
			await deps.hosts.remove(change.hostId, guardHosts);
			deps.removeCredentials(change.hostId);
			break;
		case "testHost": {
			const ok = await deps.test(change.hostId, signal);
			check();
			return { status: "tested", ok };
		}
		case "addProject": {
			const uri = formatSshProjectUri(change.hostId, change.remotePath);
			await deps.projects.open(uri, change.name, (current) => {
				guardHost(current.sshHosts?.find((host) => host.id === change.hostId));
				if ([...current.projects, ...current.archivedProjects].some((row) => sameProjectPath(row.path, uri)))
					throw new Rejected("duplicate");
			});
			break;
		}
		case "openForward":
		case "retryForward": {
			const opened = await deps.forwards.open(
				{
					hostId: change.hostId,
					remotePort: change.remotePort,
					localPort: change.action === "openForward" ? change.localPort : forward?.localPort,
					label: change.action === "openForward" ? change.label : forward?.label,
					source: forward?.source ?? "manual",
				},
				{ loopbackOnly: true, signal, check: () => guardHost(deps.currentHost(change.hostId)) },
			);
			return { status: "changed", localPort: opened.localPort };
		}
		case "closeForward":
			await deps.forwards.close(change.hostId, change.remotePort);
			break;
	}
	return { status: "changed" };
}

export function remoteSsh(deps: Dependencies) {
	const key = randomBytes(32);
	let pending = false;
	return async (payload: unknown, allowed: () => boolean, signal: AbortSignal): Promise<RemoteSshResult> => {
		const check = () => requireAccess(!signal.aborted && allowed());
		check();
		const request = readRemoteSshRequest(payload);
		const needsApproval = request.action !== "list";
		if (needsApproval && pending) throw new RemoteOperationError("busy", "An SSH operation is pending", true);
		if (needsApproval) pending = true;
		try {
			const initial = await snapshot(deps, key);
			check();
			if (!needsApproval) return initial.page;
			if (!(await deps.confirm(approvalFor(request, initial), signal))) return { status: "cancelled" };
			check();
			const current = await snapshot(deps, key);
			check();
			const approved = approvalFor(request, current);
			return await execute(deps, approved, current, check, signal);
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			if (error instanceof Rejected) return { status: error.status };
			if (error instanceof SshHostAlreadyExistsError) return { status: "duplicate" };
			if (error instanceof SshHostInUseError) return { status: "inUse" };
			// SSH diagnostics can contain local paths, prompts or remote process output.
			return request.action === "testHost" ? { status: "tested", ok: false } : { status: "failed" };
		} finally {
			if (needsApproval) pending = false;
		}
	};
}
