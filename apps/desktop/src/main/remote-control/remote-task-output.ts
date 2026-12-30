import { lstat } from "node:fs/promises";
import type { RemoteResponsePayloads } from "@astravia/remote-control";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { MAX_SNAPSHOT_BYTES, RemoteTextSnapshots } from "./remote-text-snapshots.js";

type Command = { readonly id: string; readonly startedAt: number; readonly outputFile: string };

export function taskOutputId(value: unknown): string {
	if (typeof value !== "string" || !value.trim() || value.length > 256)
		throw new RemoteOperationError("invalid_frame", "Invalid command id");
	return value;
}

export class RemoteTaskOutputs {
	private readonly snapshots = new RemoteTextSnapshots();

	clear(deviceId?: string): void {
		this.snapshots.clear(deviceId);
	}

	async read(
		deviceId: string,
		sessionId: string,
		task: Command,
		payload: { readonly offset?: unknown; readonly snapshot?: unknown },
		read: () => Promise<string>,
	): Promise<RemoteResponsePayloads["session.task.output"]> {
		const scope = JSON.stringify([sessionId, task.id, task.startedAt]);
		const page = await this.snapshots.read(deviceId, scope, payload, async (current) => {
			// Local and SSH tasks both use a local spool. Bound reads before invoking the output extension.
			const info = await lstat(task.outputFile).catch(() => undefined);
			const missing = new RemoteOperationError("not_found", "Command output is no longer available");
			if (!info?.isFile() || !current()) throw missing;
			if (info.size > MAX_SNAPSHOT_BYTES)
				throw new RemoteOperationError("too_large", "Command output exceeds the mobile limit");
			const text = await read();
			if (!text && info.size > 0) throw missing;
			return text;
		});
		return { taskId: task.id, ...page };
	}
}
