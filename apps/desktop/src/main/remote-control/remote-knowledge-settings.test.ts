import { beforeEach, expect, it, vi } from "vitest";
import type { DesktopConfig, KnowledgeBaseConfig } from "../config/desktop-config-store.js";
import { KnowledgeService } from "../knowledge/knowledge-service.js";
import { remoteKnowledgeSettings } from "./remote-knowledge-settings.js";

const disk = vi.hoisted(() => ({ processing: {} as KnowledgeBaseConfig, reload: vi.fn(), beforeWrite: () => {} }));
vi.mock("../logger.js", () => ({ getAppLogger: () => ({ info: vi.fn() }) }));
vi.mock("../app-monitor/app-monitor-service.js", () => ({}));
vi.mock("../knowledge/poller.js", () => ({
	reloadKnowledgePoller: disk.reload,
	scheduleKnowledgeBaseCurrentSnapshot: vi.fn(),
}));
vi.mock("../knowledge/raws-fs.js", () => ({}));
vi.mock("../knowledge/status.js", () => ({}));
vi.mock("../knowledge/wiki-ops.js", () => ({}));
vi.mock("../config/desktop-config-store.js", async (importOriginal) => {
	const actual = await importOriginal<{ normalizeKnowledgeBase: (data: unknown) => KnowledgeBaseConfig }>();
	return {
		normalizeKnowledgeBase: actual.normalizeKnowledgeBase,
		readDesktopConfig: async () => ({ knowledgeBase: disk.processing }),
		updateDesktopConfig: async (
			update: (value: Pick<DesktopConfig, "knowledgeBase">) => Pick<DesktopConfig, "knowledgeBase">,
		) => {
			disk.beforeWrite();
			disk.processing = update({ knowledgeBase: disk.processing }).knowledgeBase ?? {};
		},
	};
});

beforeEach(() => {
	disk.processing = { enabled: false, ocrConcurrency: 2 };
	disk.beforeWrite = () => {};
	disk.reload.mockReset();
});

const option = {
	key: "acme/family/model",
	provider: "acme",
	name: "Model",
	thinkingLevels: ["low", "high"],
	supportsImage: true,
};
const edit = {
	action: "save",
	enabled: true,
	modelKey: option.key,
	reasoningLevel: "high",
	intervalMinutes: 10,
	concurrency: 4,
};

function editor() {
	let accepted = true;
	let allowed = true;
	const probe = vi.fn(async () => ({ ok: true, message: "sensitive network diagnostics" }));
	const service = new KnowledgeService();
	const handle = remoteKnowledgeSettings({
		service: () => service,
		models: () => [option],
		confirm: async () => accepted,
		probe,
	});
	const request = (payload: unknown) => handle(payload, () => allowed, new AbortController().signal);
	const read = async () => {
		const result = await request({ action: "get" });
		if (result.status !== "ready") throw new Error("Could not load settings");
		return result.settings;
	};
	return {
		request,
		read,
		probe,
		approve: (next: boolean) => {
			accepted = next;
		},
		disconnect: () => {
			allowed = false;
		},
	};
}

it("probes the selected endpoint and persists the matching model, level and poller controls", async () => {
	const { request, read, probe, approve } = editor();
	const before = await read();
	expect(before).toMatchObject({ models: [option], enabled: false, concurrency: 3, intervalMinutes: 5 });
	const save = { ...edit, revision: before.revision };
	approve(false);
	await expect(request({ action: "test", modelKey: option.key })).resolves.toEqual({ status: "cancelled" });
	expect(probe).not.toHaveBeenCalled();
	await expect(request(save)).resolves.toEqual({ status: "cancelled" });
	expect(await read()).toEqual(before);
	approve(true);
	await expect(request({ action: "test", modelKey: option.key })).resolves.toEqual({ status: "tested", ok: true });
	expect(probe).toHaveBeenCalledWith({ provider: "acme", model: "family/model" });
	await expect(request(save)).resolves.toMatchObject({ status: "saved" });
	const after = await read();
	expect(after).toMatchObject({
		modelKey: option.key,
		reasoningLevel: "high",
		enabled: true,
		intervalMinutes: 10,
		concurrency: 4,
	});
	expect(disk.processing.ocrConcurrency).toBe(2);
	expect(disk.reload).toHaveBeenCalledOnce();
	await expect(request(save)).resolves.toEqual({ status: "conflict" });
	await expect(
		request({
			...save,
			revision: after.revision,
			enabled: false,
			modelKey: "",
			reasoningLevel: "",
			intervalMinutes: 0,
		}),
	).resolves.toMatchObject({
		status: "saved",
		settings: { enabled: false, modelKey: "", reasoningLevel: "", intervalMinutes: 0 },
	});
	expect(disk.processing.processingModelKey).toBeUndefined();
});

it("rejects unsupported settings and aborts at commit if a desktop edit or disconnect wins", async () => {
	const { request, read, disconnect } = editor();
	const save = { ...edit, revision: (await read()).revision };
	for (const patch of [
		{ modelKey: "other/key" },
		{ modelKey: "" },
		{ reasoningLevel: "other" },
		{ intervalMinutes: 7 },
		{ concurrency: 5 },
		{ enabled: 0 },
		{ apiKey: "hidden" },
	]) {
		await expect(request({ ...save, ...patch })).rejects.toThrow();
	}
	disk.beforeWrite = () => {
		disk.processing.agentConcurrency = 2;
	};
	await expect(request(save)).resolves.toEqual({ status: "conflict" });
	disk.beforeWrite = disconnect;
	await expect(request({ ...save, revision: (await read()).revision })).rejects.toMatchObject({ code: "forbidden" });
	expect(disk.processing.agentConcurrency).toBe(2);
	expect(disk.reload).not.toHaveBeenCalled();
});
