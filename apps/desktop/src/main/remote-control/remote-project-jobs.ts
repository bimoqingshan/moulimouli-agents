import { randomUUID } from "node:crypto";
import type { RemoteProjectJob, RemoteProjectResult } from "@astravia/remote-control";
import type { ProjectAccess } from "./remote-project-management.js";

interface ActiveJob {
	controller: AbortController;
	owner: string;
}

export interface ProjectJobContext {
	id: string;
	signal: AbortSignal;
	check(): void;
	begin(): void;
}

type Complete = Pick<RemoteProjectJob, "name" | "missingSources">;

/** Native pickers can outlive a request. Only the initiating phone sees the outcome. */
export class RemoteProjectJobs {
	private readonly reports = new Map<string, { job: RemoteProjectJob; projectId?: string }>();
	private active?: ActiveJob;

	get busy(): boolean {
		return Boolean(this.active);
	}

	current(deviceId: string, projectId?: string): RemoteProjectJob | undefined {
		const report = this.reports.get(deviceId);
		return !projectId || report?.projectId === projectId ? report?.job : undefined;
	}

	start(
		access: ProjectAccess,
		kind: RemoteProjectJob["kind"],
		name: string | undefined,
		run: (job: ProjectJobContext) => Promise<Complete | undefined>,
		projectId?: string,
	): RemoteProjectResult {
		if (this.active) return { status: "busy" };
		const id = randomUUID();
		const owner = access.deviceId;
		const controller = new AbortController();
		const signal = controller.signal;
		const report = (status: RemoteProjectJob["status"], result?: Complete) => {
			if (!signal.aborted) this.reports.set(owner, { job: { id, kind, name, status, ...result }, projectId });
		};
		const check = () => {
			signal.throwIfAborted();
			if (!access.allowed()) throw new Error("Project permission revoked");
		};
		check();
		this.active = { controller, owner };
		report("confirming");
		void run({
			id,
			signal,
			check,
			begin: () => {
				check();
				report("running");
			},
		})
			.then((result) => {
				if (signal.aborted) return;
				report(result ? "done" : "declined", result);
				if (result) access.changed();
			})
			.catch(() => report("failed"))
			.finally(() => {
				if (this.active?.controller === controller) this.active = undefined;
			});
		return { status: "pending" };
	}

	cancel(deviceId?: string, cloneId?: string): boolean {
		const job = this.active;
		if (!job || (deviceId !== undefined && job.owner !== deviceId)) return false;
		const report = this.reports.get(job.owner);
		if (!report || (cloneId !== undefined && (report.job.kind !== "clone" || report.job.id !== cloneId)))
			return false;
		this.reports.set(job.owner, { ...report, job: { ...report.job, status: "cancelled" } });
		this.active = undefined;
		job.controller.abort();
		return true;
	}
}
