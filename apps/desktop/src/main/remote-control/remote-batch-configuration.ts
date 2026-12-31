import { isAbsolute } from "node:path";
import type {
	RemoteBatchConfiguration,
	RemoteBatchCreateRequest,
	RemoteBatchRecovery,
	RemoteBatchRevision,
	RemoteBatchUpdateRequest,
} from "@astravia/remote-control";
import { MAX_PROJECT_SKILLS } from "../batch-tasks/batch-project-skills.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

function invalid(): never {
	throw new RemoteOperationError("invalid_frame", "Invalid batch project settings");
}

function strings(value: unknown): value is string[] {
	return (
		Array.isArray(value) &&
		value.every((item) => typeof item === "string" && item.trim().length > 0) &&
		new Set(value).size === value.length
	);
}

export function readBatchRevision(payload: Record<string, unknown>): RemoteBatchRevision {
	const { projectId, updatedAt } = payload;
	if (
		typeof projectId !== "string" ||
		!projectId ||
		typeof updatedAt !== "number" ||
		!Number.isSafeInteger(updatedAt) ||
		updatedAt <= 0
	)
		return invalid();
	return { projectId, updatedAt };
}

function configuration(value: unknown): RemoteBatchConfiguration {
	if (!value || typeof value !== "object" || Array.isArray(value)) return invalid();
	const { modelKey, skills, timeoutMinutes, notifyEnabled, artifactPatterns } = value as Record<string, unknown>;
	if (
		(modelKey !== undefined && (typeof modelKey !== "string" || !modelKey.trim())) ||
		!strings(skills) ||
		skills.length > MAX_PROJECT_SKILLS ||
		typeof timeoutMinutes !== "number" ||
		!Number.isInteger(timeoutMinutes) ||
		timeoutMinutes < 1 ||
		timeoutMinutes > 10_080 ||
		typeof notifyEnabled !== "boolean" ||
		!strings(artifactPatterns)
	)
		return invalid();
	return { modelKey, skills, timeoutMinutes, notifyEnabled, artifactPatterns };
}

function fields(payload: Record<string, unknown>, known: ReadonlySet<string>) {
	const { prompt, concurrency, folders } = payload;
	if (
		typeof prompt !== "string" ||
		!prompt.trim() ||
		typeof concurrency !== "number" ||
		!Number.isInteger(concurrency) ||
		concurrency < 1 ||
		concurrency > 64 ||
		!strings(folders) ||
		!folders.every(isAbsolute)
	)
		return invalid();
	if (folders.some((folder) => !known.has(folder))) {
		throw new RemoteOperationError("not_found", "A selected source project is no longer available");
	}
	return { prompt: prompt.trim(), concurrency, folders };
}

export function readBatchCreate(
	payload: Record<string, unknown>,
	known: ReadonlySet<string>,
): RemoteBatchCreateRequest {
	const name = typeof payload.name === "string" ? payload.name.trim() : "";
	const { executionMode } = payload;
	if (
		!name ||
		name === "." ||
		name === ".." ||
		/[\\/:]|\p{Cc}/u.test(name) ||
		(executionMode !== "sandbox" && executionMode !== "full-access")
	)
		return invalid();
	const settings = fields(payload, known);
	if (!settings.folders.length) return invalid();
	return {
		...settings,
		name,
		executionMode,
		...(payload.configuration === undefined ? {} : { configuration: configuration(payload.configuration) }),
	};
}

export function readBatchUpdate(
	payload: Record<string, unknown>,
	known: ReadonlySet<string>,
): RemoteBatchUpdateRequest {
	const { executionMode } = payload;
	if (executionMode !== "sandbox" && executionMode !== "full-access" && executionMode !== "inherit") return invalid();
	const revision = readBatchRevision(payload);
	const settings = fields(payload, known);
	if (settings.folders.includes(revision.projectId)) return invalid();
	return { ...revision, ...settings, executionMode, configuration: configuration(payload.configuration) };
}

export function readBatchRecovery(payload: Record<string, unknown>): RemoteBatchRecovery {
	const revision = readBatchRevision(payload);
	const { action, taskId, taskIds, text } = payload;
	if (action === "resume" && typeof taskId === "string" && taskId && typeof text === "string" && text.trim()) {
		return { ...revision, action, taskId, text: text.trim() };
	}
	if ((action === "reset" || action === "retry") && strings(taskIds) && taskIds.length)
		return { ...revision, action, taskIds };
	return invalid();
}
