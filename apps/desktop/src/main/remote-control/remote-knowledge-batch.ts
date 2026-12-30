import { lstat } from "node:fs/promises";
import { join } from "node:path";
import type {
	RemoteKnowledgeDirResponse,
	RemoteKnowledgeEntry,
	RemoteRequestPayloads,
	RemoteResponsePayloads,
} from "@astravia/remote-control";
import { sha256Hex } from "@astravia/remote-control";
import type { KnowledgeService } from "../knowledge/knowledge-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

type Service = Pick<
	KnowledgeService,
	"listDirectory" | "listFileStatuses" | "isProcessing" | "deleteEntry" | "deleteWiki"
>;
type Selection = RemoteRequestPayloads["knowledge.batch"];

function validName(name: string): boolean {
	return (
		Boolean(name.trim()) &&
		!name.startsWith(".") &&
		!/[/\\\0]/.test(name) &&
		(process.platform !== "win32" || !name.includes(":"))
	);
}

function validateDirectory(kbId: string, relPath: string): void {
	if (!validName(kbId) || (relPath && !relPath.split("/").every(validName)))
		throw new RemoteOperationError("invalid_frame", "Invalid knowledge directory");
}

function parseSelection(payload: Record<string, unknown>): Selection {
	const { action, kbId, relPath, items } = payload;
	const invalid = new RemoteOperationError("invalid_frame", "Invalid knowledge selection");
	if (
		(action !== "deleteEntries" && action !== "deleteWiki") ||
		typeof kbId !== "string" ||
		typeof relPath !== "string" ||
		!Array.isArray(items) ||
		items.length < 1 ||
		items.length > 50
	)
		throw invalid;
	validateDirectory(kbId, relPath);
	const prefix = relPath ? `${relPath}/` : "";
	const seen = new Set<string>();
	const parsed = items.map((item: unknown) => {
		if (!item || typeof item !== "object" || !("id" in item) || !("revision" in item)) throw invalid;
		const { id, revision } = item;
		if (
			typeof id !== "string" ||
			!id.startsWith(prefix) ||
			!validName(id.slice(prefix.length)) ||
			seen.has(id) ||
			typeof revision !== "string" ||
			!/^[0-9a-f]{64}$/.test(revision)
		)
			throw invalid;
		seen.add(id);
		return { id, revision };
	});
	return { action, kbId, relPath, items: parsed };
}

async function checkedParent(root: string, kbId: string, relPath: string): Promise<string> {
	let dir = root;
	for (const part of [kbId, ...(relPath ? relPath.split("/") : [])]) {
		dir = join(dir, part);
		const info = await lstat(dir).catch(() => undefined);
		if (!info) throw new RemoteOperationError("not_found", "Knowledge directory unavailable");
		if (!info.isDirectory()) throw new RemoteOperationError("forbidden", "Invalid knowledge directory");
	}
	return dir;
}

async function revisionOf(parent: string, entry: RemoteKnowledgeEntry): Promise<string | undefined> {
	const info = await lstat(join(parent, entry.name), { bigint: true }).catch(() => undefined);
	if (!info || !(entry.type === "directory" ? info.isDirectory() : info.isFile())) return undefined;
	return sha256Hex(
		JSON.stringify([
			parent,
			entry.id,
			entry.type,
			entry.hasWiki,
			entry.status,
			String(info.dev),
			String(info.ino),
			String(info.size),
			String(info.mtimeNs),
			String(info.ctimeNs),
		]),
	);
}

/** Directory listing and selection share a single, non-recursive view of the source library. */
export class RemoteKnowledgeDirectory {
	private working = false;

	constructor(
		private readonly root: () => string,
		private readonly service: () => Service,
	) {}

	async list(kbId: string, relPath: string): Promise<RemoteKnowledgeDirResponse> {
		validateDirectory(kbId, relPath);
		const parent = await checkedParent(this.root(), kbId, relPath);
		const service = this.service();
		const [nodes, statuses] = await Promise.all([
			service.listDirectory(kbId, relPath, "throw"),
			service.listFileStatuses(),
		]);
		const prefix = relPath ? `${relPath}/` : "";
		const base = `${kbId}/${prefix}`;
		const withWiki = new Set<string>();
		for (const [source, status] of Object.entries(statuses)) {
			if (status.wikiPath && source.startsWith(base)) withWiki.add(source.slice(base.length).split("/")[0]);
		}
		const entries = await Promise.all(
			nodes.map(async (node): Promise<RemoteKnowledgeEntry> => {
				const status = node.type === "file" ? statuses[`${kbId}/${node.id}`]?.status : undefined;
				const row: RemoteKnowledgeEntry = {
					id: node.id,
					name: node.name,
					type: node.type,
					size: node.size ?? 0,
					childCount: node.childCount ?? 0,
					...(status ? { status } : {}),
					hasWiki: withWiki.has(node.name),
				};
				if (!validName(node.name) || node.id !== prefix + node.name) return row;
				const revision = await revisionOf(parent, row);
				return revision ? { ...row, revision } : row;
			}),
		);
		return { kbId, relPath, entries };
	}

	async batch(payload: Record<string, unknown>): Promise<RemoteResponsePayloads["knowledge.batch"]> {
		const { action, kbId, relPath, items } = parseSelection(payload);
		const service = this.service();
		const busy = new RemoteOperationError("busy", "Knowledge processing in progress", true);
		if (this.working || service.isProcessing()) throw busy;
		this.working = true;
		try {
			const { entries } = await this.list(kbId, relPath);
			const current = new Map(entries.map((entry) => [entry.id, entry]));
			const applied: string[] = [];
			const failed: string[] = [];
			for (const { id, revision } of items) {
				const entry = current.get(id);
				if (!entry || entry.revision !== revision || (action === "deleteWiki" && !entry.hasWiki)) {
					failed.push(id);
					continue;
				}
				if (action === "deleteEntries") {
					try {
						const parent = await checkedParent(this.root(), kbId, relPath);
						if ((await revisionOf(parent, entry)) !== revision || service.isProcessing()) {
							failed.push(id);
							continue;
						}
						await service.deleteEntry(kbId, id);
					} catch {
						failed.push(id);
						continue;
					}
				}
				applied.push(id);
			}
			if (action === "deleteWiki" && applied.length) {
				// The desktop maintenance operation can interrupt an active processing round. Do not pre-empt it from a phone.
				if (service.isProcessing()) throw busy;
				await service.deleteWiki(kbId, applied);
			}
			return { applied, failed };
		} finally {
			this.working = false;
		}
	}
}
