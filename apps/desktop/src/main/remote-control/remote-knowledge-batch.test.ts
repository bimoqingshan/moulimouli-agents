import { mkdir, mkdtemp, readFile, rm, symlink, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import * as knowledge from "@astravia/runtime-knowledge";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { deleteKnowledgeEntry, listKnowledgeDir } from "../knowledge/raws-fs.js";
import { getKnowledgeFileStatuses } from "../knowledge/status.js";
import { deleteWikiForEntries } from "../knowledge/wiki-ops.js";
import { RemoteKnowledgeDirectory } from "./remote-knowledge-batch.js";

const fixture = vi.hoisted(() => ({ root: "" }));
vi.mock("../knowledge/knowledge-layout.js", () => ({ getKnowledgeRoot: () => fixture.root }));
vi.mock("../logger.js", () => ({ getAppLogger: () => ({ warn: vi.fn(), info: vi.fn() }) }));
vi.mock("../i18n/index.js", () => ({ mainT: (key: string) => key }));
vi.mock("../ipc/fs.js", () => ({ KB_PROCESSING_CWD: "", KB_PROCESSING_SESSION_DIR: "" }));
vi.mock("../knowledge/poller.js", () => ({
	runKnowledgeMaintenance: (fn: (root: string) => Promise<void>) => fn(fixture.root),
}));

const raws = () => knowledge.rawsDir(fixture.root);
const source = (id: string) => join(raws(), "library", id);
const service = {
	isProcessing: vi.fn(() => false),
	listDirectory: listKnowledgeDir,
	listFileStatuses: getKnowledgeFileStatuses,
	deleteEntry: vi.fn(deleteKnowledgeEntry),
	deleteWiki: vi.fn(deleteWikiForEntries),
};
const directory = new RemoteKnowledgeDirectory(raws, () => service);

beforeEach(async () => {
	vi.clearAllMocks();
	fixture.root = await mkdtemp(join(tmpdir(), "remote-library-"));
	await knowledge.ensureKnowledgeDirs(fixture.root);
	await mkdir(source("notes"), { recursive: true });
	for (const [index, id] of ["a.md", "b.md", "notes/one.md", "notes/two.md"].entries()) {
		await writeFile(source(id), id);
		await knowledge.writeWikiPage(
			fixture.root,
			`wiki-${index}.md`,
			{
				id,
				source: id,
				source_path: `library/${id}`,
				source_hash: "original",
				tags: [],
				title: id,
				summary: "",
				created_at: "2026-01-01",
				updated_at: "2026-01-01",
				orphaned_at: null,
			},
			"# Wiki",
		);
	}
	await knowledge.rebuildAllCaches(fixture.root);
});

afterEach(async () => {
	await rm(fixture.root, { recursive: true, force: true });
});

async function selection(...ids: string[]) {
	const { entries } = await directory.list("library", "");
	return ids.map((id) => {
		const entry = entries.find((item) => item.id === id);
		expect(entry?.hasWiki).toBe(true);
		return { id, revision: entry?.revision };
	});
}

it("clears just selected wiki pages including a folder, preserves all sources and rebuilds the index", async () => {
	const items = await selection("a.md", "notes");
	const change = { action: "deleteWiki", kbId: "library", relPath: "", items };
	expect(await directory.batch(change)).toEqual({ applied: ["a.md", "notes"], failed: [] });
	expect(service.deleteWiki).toHaveBeenCalledTimes(1);
	expect(service.deleteEntry).not.toHaveBeenCalled();
	expect((await knowledge.readManifest(fixture.root)).pages.map((page) => page.source_path)).toEqual(["library/b.md"]);
	expect(await readFile(source("a.md"), "utf8")).toBe("a.md");
	expect(await readFile(source("notes/one.md"), "utf8")).toBe("notes/one.md");
	expect((await directory.list("library", "")).entries.filter(({ hasWiki }) => hasWiki).map(({ id }) => id)).toEqual([
		"b.md",
	]);
	expect(await directory.batch(change)).toEqual({ applied: [], failed: ["a.md", "notes"] });
});

it("checks versions, reports individual failures and supports retrying only the original failures", async () => {
	const items = await selection("a.md", "b.md", "notes");
	await writeFile(source("a.md"), "updated");
	service.deleteEntry.mockRejectedValueOnce(new Error("denied"));
	const change = { action: "deleteEntries", kbId: "library", relPath: "", items };
	expect(await directory.batch(change)).toEqual({ applied: ["notes"], failed: ["a.md", "b.md"] });
	expect(await readFile(source("a.md"), "utf8")).toBe("updated");
	expect(await readFile(source("b.md"), "utf8")).toBe("b.md");
	expect(await directory.batch({ ...change, items: [items[1]] })).toEqual({ applied: ["b.md"], failed: [] });
	expect((await directory.list("library", "")).entries.map(({ id }) => id)).toEqual(["a.md"]);
});

it("rejects mixed directories, roots, aliases, duplicate and unbounded batches before any write", async () => {
	const items = await selection("a.md");
	const bad = (patch: object) =>
		directory.batch({ kbId: "library", relPath: "", action: "deleteEntries", items, ...patch });
	for (const id of ["", ".", "..", "/a.md", "../b.md", "notes/one.md", "notes\\one.md", ".hidden"]) {
		await expect(bad({ items: [...items, { ...items[0], id }] })).rejects.toMatchObject({ code: "invalid_frame" });
	}
	for (const patch of [
		{ kbId: "../library" },
		{ relPath: ".." },
		{ items: [] },
		{ items: [...items, ...items] },
		{ action: "delete" },
		{ items: Array.from({ length: 51 }, (_, i) => ({ ...items[0], id: `${i}.md` })) },
	]) {
		await expect(bad(patch)).rejects.toMatchObject({ code: "invalid_frame" });
	}
	service.isProcessing.mockReturnValueOnce(true);
	await expect(bad({ action: "deleteWiki" })).rejects.toMatchObject({ code: "busy" });
	expect(service.deleteEntry).not.toHaveBeenCalled();
	expect(service.deleteWiki).not.toHaveBeenCalled();
});

it("will not follow a replaced directory into another library", async () => {
	const { entries } = await directory.list("library", "notes");
	const other = join(raws(), "other");
	await mkdir(other);
	await writeFile(join(other, "one.md"), "kept");
	await rm(source("notes"), { recursive: true });
	await symlink(other, source("notes"), process.platform === "win32" ? "junction" : "dir");
	await expect(
		directory.batch({
			kbId: "library",
			relPath: "notes",
			action: "deleteEntries",
			items: entries.map(({ id, revision }) => ({ id, revision })),
		}),
	).rejects.toMatchObject({ code: "forbidden" });
	expect(await readFile(join(other, "one.md"), "utf8")).toBe("kept");
});

it("reports a folder disappearing during a mobile refresh instead of confirming an empty directory", async () => {
	const disappearing = new RemoteKnowledgeDirectory(raws, () => ({
		...service,
		listFileStatuses: async () => ({}),
		listDirectory: async (...args: Parameters<typeof listKnowledgeDir>) => {
			await rm(source("notes"), { recursive: true });
			return listKnowledgeDir(...args);
		},
	}));
	await expect(disappearing.list("library", "notes")).rejects.toMatchObject({ code: "ENOENT" });
	expect(await listKnowledgeDir("library", "notes")).toEqual([]);
});

it.skipIf(process.platform === "win32")(
	"preserves legal names with colons when opening an existing directory",
	async () => {
		await mkdir(source("Docs: Q2"));
		await writeFile(source("Docs: Q2/report.md"), "Q2");
		const { entries } = await directory.list("library", "Docs: Q2");
		expect(entries).toMatchObject([{ id: "Docs: Q2/report.md", revision: expect.any(String) }]);
	},
);

it("keeps a second maintenance operation out while a batch is applying", async () => {
	const items = await selection("a.md");
	const change = { action: "deleteWiki", kbId: "library", relPath: "", items };
	let notify!: () => void;
	const entered = new Promise<void>((resolve) => {
		notify = resolve;
	});
	let resume!: () => void;
	const gate = new Promise<void>((resolve) => {
		resume = resolve;
	});
	service.deleteWiki.mockImplementationOnce(async (kbId, paths) => {
		notify();
		await gate;
		return deleteWikiForEntries(kbId, paths);
	});
	const first = directory.batch(change);
	await entered;
	try {
		await expect(directory.batch({ ...change, action: "deleteEntries" })).rejects.toMatchObject({ code: "busy" });
	} finally {
		resume();
	}
	expect(await first).toEqual({ applied: ["a.md"], failed: [] });
	expect(await readFile(source("a.md"), "utf8")).toBe("a.md");
});
