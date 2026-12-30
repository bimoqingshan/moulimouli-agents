import { randomUUID } from "node:crypto";
import type { RemoteUploadProgress } from "@astravia/remote-control";
import { REMOTE_MAX_FILE_BYTES, REMOTE_MAX_UPLOAD_BYTES } from "@astravia/remote-control";
import { RemoteOperationError } from "./remote-error-mapping.js";

interface Pending {
	readonly deviceId: string;
	readonly target: string;
	readonly bytes: Buffer;
	readonly timer: ReturnType<typeof setTimeout>;
	offset: number;
}

const INACTIVITY_MS = 60_000;
// Each active transfer reserves at most the 10 MiB preview budget.
const MAX_ACTIVE = 4;

function invalid(): never {
	throw new RemoteOperationError("invalid_frame", "Invalid upload data or chunk order");
}

function decode(data: unknown): Buffer {
	if (typeof data !== "string" || !data || data.length > 4 * Math.ceil(REMOTE_MAX_UPLOAD_BYTES / 3)) invalid();
	const bytes = Buffer.from(data, "base64");
	if (!bytes.length || bytes.length > REMOTE_MAX_UPLOAD_BYTES || bytes.toString("base64") !== data) invalid();
	return bytes;
}

/** Only a complete file may reach a session upload writer or knowledge import. */
export class RemoteUploadChunks {
	private readonly active = new Map<string, Pending>();

	accept(
		payload: Record<string, unknown>,
		deviceId: string | undefined,
		target: readonly string[],
	): Buffer | RemoteUploadProgress {
		const chunk = payload.chunk;
		if (chunk === undefined) return decode(payload.data);
		if (!deviceId || payload.data !== undefined || typeof chunk !== "object" || !chunk || Array.isArray(chunk))
			invalid();
		const { transferId, offset, total, data, cancel } = chunk as Record<string, unknown>;
		const identity = JSON.stringify(target);
		const current = typeof transferId === "string" ? this.active.get(transferId) : undefined;
		if (transferId !== undefined && (!current || current.deviceId !== deviceId || current.target !== identity)) {
			throw new RemoteOperationError("not_found", "Transfer is no longer available");
		}
		if (cancel === true && typeof transferId === "string") {
			this.discard(transferId);
			return { cancelled: true };
		}
		if (
			cancel !== undefined ||
			typeof total !== "number" ||
			!Number.isSafeInteger(total) ||
			total < 1 ||
			total > REMOTE_MAX_FILE_BYTES ||
			offset !== (current?.offset ?? 0) ||
			(current && current.bytes.length !== total)
		)
			invalid();
		const bytes = decode(data);
		const end = offset + bytes.length;
		if (end > total) invalid();
		if (!current && end === total) return bytes;
		const id = typeof transferId === "string" ? transferId : randomUUID();
		let transfer = current;
		if (!transfer) {
			if (this.active.size >= MAX_ACTIVE)
				throw new RemoteOperationError("busy", "Too many concurrent uploads", true);
			transfer = {
				deviceId,
				target: identity,
				bytes: Buffer.alloc(total),
				offset: 0,
				timer: setTimeout(() => this.discard(id), INACTIVITY_MS).unref(),
			};
			this.active.set(id, transfer);
		}
		bytes.copy(transfer.bytes, offset);
		transfer.offset = end;
		if (end === total) {
			this.discard(id);
			return transfer.bytes;
		}
		transfer.timer.refresh();
		return { transferId: id, nextOffset: end };
	}

	clear(deviceId?: string): void {
		for (const [id, transfer] of this.active) {
			if (deviceId === undefined || deviceId === transfer.deviceId) this.discard(id);
		}
	}

	private discard(id: string): void {
		clearTimeout(this.active.get(id)?.timer);
		this.active.delete(id);
	}
}
