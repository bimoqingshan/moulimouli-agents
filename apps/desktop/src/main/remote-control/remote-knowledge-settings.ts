import { createHash } from "node:crypto";
import type {
	RemoteKnowledgeSettings,
	RemoteKnowledgeSettingsRequest,
	RemoteKnowledgeSettingsResult,
	RemoteModelOption,
} from "@astravia/remote-control";
import { z } from "zod";
import type { KnowledgeBaseConfig } from "../config/desktop-config-store.js";
import type { KnowledgeService } from "../knowledge/knowledge-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

type Change = Exclude<RemoteKnowledgeSettingsRequest, { action: "get" }>;

interface Host {
	readonly service: () => Pick<KnowledgeService, "getProcessing" | "setProcessing">;
	readonly models: () => readonly RemoteModelOption[];
	readonly confirm: (change: Change, signal: AbortSignal) => Promise<boolean>;
	readonly probe: (ref: { provider: string; model: string }) => Promise<{ ok: boolean }>;
}

function project(config: KnowledgeBaseConfig) {
	const values = {
		enabled: config.enabled === true,
		intervalMinutes: config.pollIntervalMinutes ?? 5,
		concurrency: config.agentConcurrency ?? 3,
		modelKey: config.processingModelKey ?? "",
		reasoningLevel: config.processingModelReasoningLevel ?? "",
	};
	return { ...values, revision: createHash("sha256").update(JSON.stringify(values)).digest("hex") };
}

function invalid(): never {
	throw new RemoteOperationError("invalid_frame", "Invalid knowledge settings");
}
const request = z.discriminatedUnion("action", [
	z.object({ action: z.literal("get") }).strict(),
	z.object({ action: z.literal("test"), modelKey: z.string().min(1) }).strict(),
	z
		.object({
			action: z.literal("save"),
			revision: z.string().min(1),
			enabled: z.boolean(),
			intervalMinutes: z.number().refine((value) => [0, 3, 5, 10, 30].includes(value)),
			concurrency: z.number().refine((value) => [1, 2, 3, 4, 6, 8].includes(value)),
			modelKey: z.string(),
			reasoningLevel: z.string(),
		})
		.strict(),
]);

function checkSelection(change: Change, models: readonly RemoteModelOption[]) {
	if (!change.modelKey) {
		if (change.action === "save" && change.reasoningLevel) invalid();
		return;
	}
	const selected = models.find((model) => model.key === change.modelKey);
	if (!selected) throw new RemoteOperationError("not_found", "Knowledge model unavailable");
	if (change.action === "save" && change.reasoningLevel && !selected.thinkingLevels.includes(change.reasoningLevel))
		invalid();
}

class SettingsChanged extends Error {}

export function remoteKnowledgeSettings(host: Host) {
	const snapshot = (config: KnowledgeBaseConfig): RemoteKnowledgeSettings => ({
		...project(config),
		models: host.models(),
	});
	return async (raw: unknown, allowed: () => boolean, signal: AbortSignal): Promise<RemoteKnowledgeSettingsResult> => {
		const parsed = request.safeParse(raw);
		if (!parsed.success) return invalid();
		const change: RemoteKnowledgeSettingsRequest = parsed.data;
		const service = host.service();
		const current = await service.getProcessing();
		if (!allowed()) return { status: "cancelled" };
		if (change.action === "get") return { status: "ready", settings: snapshot(current) };
		if (change.action === "save" && change.revision !== project(current).revision) return { status: "conflict" };
		checkSelection(change, host.models());
		if (!(await host.confirm(change, signal)) || !allowed()) return { status: "cancelled" };
		if (change.action === "test") {
			checkSelection(change, host.models());
			const slash = change.modelKey.indexOf("/");
			if (slash < 1 || slash === change.modelKey.length - 1) return invalid();
			const { ok } = await host.probe({
				provider: change.modelKey.slice(0, slash),
				model: change.modelKey.slice(slash + 1),
			});
			return { status: "tested", ok };
		}
		try {
			const updated = await service.setProcessing(
				{
					enabled: change.enabled,
					pollIntervalMinutes: change.intervalMinutes,
					agentConcurrency: change.concurrency,
					processingModelKey: change.modelKey || null,
					processingModelReasoningLevel: change.reasoningLevel || null,
				},
				(latest) => {
					// The desktop may change either the model library or the settings while its dialog is open.
					if (!allowed()) throw new RemoteOperationError("forbidden", "Phone disconnected");
					if (project(latest).revision !== change.revision) throw new SettingsChanged();
					checkSelection(change, host.models());
				},
			);
			return { status: "saved", settings: snapshot(updated) };
		} catch (error) {
			if (error instanceof SettingsChanged) return { status: "conflict" };
			throw error;
		}
	};
}
