import { randomUUID } from "node:crypto";
import type { RemoteResponsePayloads } from "@astravia/remote-control";
import { RemoteOperationError } from "./remote-error-mapping.js";

// Even a page made entirely of escaped control characters fits a sealed frame.
const PAGE = 128 * 1024;
export const MAX_SNAPSHOT_BYTES = 4 * 1024 * 1024;

interface TextSnapshot {
	readonly scope: string;
	readonly snapshot: string;
	readonly text: string;
	offset: number;
}

/** One pending read per phone per feature. A new first page replaces the previous snapshot. */
export class RemoteTextSnapshots {
	private readonly pending = new Map<string, TextSnapshot | symbol>();

	clear(deviceId?: string): void {
		if (deviceId === undefined) this.pending.clear();
		else this.pending.delete(deviceId);
	}

	async read(
		deviceId: string,
		scope: string,
		payload: { readonly offset?: unknown; readonly snapshot?: unknown },
		read: (current: () => boolean) => Promise<string> | string,
	): Promise<RemoteResponsePayloads["session.export"]> {
		const { offset = 0, snapshot } = payload;
		if (
			typeof offset !== "number" ||
			!Number.isSafeInteger(offset) ||
			offset < 0 ||
			(offset === 0 ? snapshot !== undefined : typeof snapshot !== "string" || !snapshot)
		) {
			throw new RemoteOperationError("invalid_frame", "Invalid text cursor");
		}
		const missing = new RemoteOperationError("not_found", "Snapshot is no longer available");
		let entry = this.pending.get(deviceId);
		if (offset === 0) {
			// A newer refresh or disconnect invalidates this read even if the source is still loading.
			const ticket = Symbol();
			this.pending.set(deviceId, ticket);
			try {
				const current = () => this.pending.get(deviceId) === ticket;
				const text = await read(current);
				if (!current()) throw missing;
				if (Buffer.byteLength(text, "utf8") > MAX_SNAPSHOT_BYTES)
					throw new RemoteOperationError("too_large", "Text exceeds the mobile limit");
				entry = { scope, snapshot: randomUUID(), text, offset };
			} finally {
				if (this.pending.get(deviceId) === ticket) this.pending.delete(deviceId);
			}
		} else if (!entry || typeof entry === "symbol" || entry.snapshot !== snapshot || entry.scope !== scope) {
			throw missing;
		}
		if (entry.offset !== offset) throw new RemoteOperationError("invalid_frame", "Unexpected text offset");
		const total = entry.text.length;
		let end = Math.min(total, offset + PAGE);
		if (end < total && entry.text.codePointAt(end - 1)! > 0xffff) end--;
		const text = entry.text.slice(offset, end);
		if (end < total) {
			entry.offset = end;
			this.pending.set(deviceId, entry);
		} else this.pending.delete(deviceId);
		return { snapshot: entry.snapshot, offset, total, text };
	}
}
