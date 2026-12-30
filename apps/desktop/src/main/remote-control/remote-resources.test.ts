import type { RemoteFileInfo } from "@astravia/remote-control";
import type { HistoryEntry } from "@astravia/runtime-core";
import { describe, expect, it } from "vitest";
import {
	classifyRemoteResourceCategory,
	collectRemoteResources,
	extractSessionResourceCandidates,
} from "./remote-resources.js";

function userEntry(text: string, timestamp: number): HistoryEntry {
	return {
		type: "message",
		message: { role: "user", content: text, timestamp },
	};
}

function assistantEntry(
	content: Array<
		| { type: "text"; text: string }
		| { type: "toolCall"; id: string; name: string; arguments: Record<string, unknown> }
	>,
	timestamp: number,
): HistoryEntry {
	return {
		type: "message",
		message: {
			role: "assistant",
			content,
			timestamp,
			model: "test-model",
			provider: "test",
			api: "openai-responses",
			usage: {
				input: 0,
				output: 0,
				cacheRead: 0,
				cacheWrite: 0,
				totalTokens: 0,
				cost: { input: 0, output: 0, cacheRead: 0, cacheWrite: 0, total: 0 },
			},
			stopReason: "stop",
		},
	};
}

function toolResultEntry(toolCallId: string, toolName: string, text: string, timestamp: number): HistoryEntry {
	return {
		type: "message",
		message: {
			role: "toolResult",
			toolCallId,
			toolName,
			content: [{ type: "text", text }],
			isError: false,
			timestamp,
		},
	};
}

describe("classifyRemoteResourceCategory", () => {
	it("classifies image, video, document, code, and other files consistently", () => {
		expect(classifyRemoteResourceCategory("banner.png", "image/png")).toBe("image");
		expect(classifyRemoteResourceCategory("clip.mp4", "video/mp4")).toBe("video");
		expect(classifyRemoteResourceCategory("deck.html", "text/html", "slides")).toBe("document");
		expect(classifyRemoteResourceCategory("report.pdf", "application/pdf")).toBe("document");
		expect(classifyRemoteResourceCategory("notes.md", "text/markdown")).toBe("document");
		expect(classifyRemoteResourceCategory("app.tsx", "text/plain")).toBe("code");
		expect(classifyRemoteResourceCategory("config.json", "application/json")).toBe("code");
		expect(classifyRemoteResourceCategory("archive.zip", "application/zip")).toBe("other");
	});
});

describe("extractSessionResourceCandidates", () => {
	it("extracts upload, tool_media, tool_file, and reply_link candidates and deduplicates by priority", () => {
		const history: HistoryEntry[] = [
			userEntry("Check [spec](docs/spec.md) and ~/.astravia/remote-uploads/photo.png", 1000),
			assistantEntry(
				[
					{ type: "toolCall", id: "t1", name: "write", arguments: { file_path: "src/index.ts", ignored: "dir/" } },
					{ type: "text", text: "Updated [spec](docs/spec.md#L12) and see https://example.com" },
				],
				2000,
			),
			toolResultEntry(
				"t1",
				"generate_image",
				'<astravia-images>[{"path":"~/.astravia/remote-uploads/photo.png","name":"photo.png"}]</astravia-images>',
				3000,
			),
		];

		const candidates = extractSessionResourceCandidates(history);
		const byPath = new Map(candidates.map((c) => [c.rawPath, c]));

		expect(byPath.get("docs/spec.md")?.origin).toBe("upload");
		expect(byPath.get("~/.astravia/remote-uploads/photo.png")?.origin).toBe("tool_media");
		expect(byPath.get("src/index.ts")?.origin).toBe("tool_file");
		expect(byPath.has("https://example.com")).toBe(false);
		expect(byPath.has("dir/")).toBe(false);
	});
});

describe("collectRemoteResources", () => {
	it("filters missing, directory, and blocked paths, deduplicates per session, and sorts newest first", async () => {
		const sessionA = {
			summary: {
				id: "s-a",
				projectCwd: "/proj/a",
				projectName: "Project A",
				title: "UI Revamp",
				updatedAt: 5000,
				status: "idle" as const,
				live: false,
			},
			cwd: "/proj/a",
		};
		const files: Record<string, RemoteFileInfo> = {
			"hero.png": {
				name: "hero.png",
				path: "hero.png",
				displayPath: "hero.png",
				isDirectory: false,
				size: 1200,
				modifiedAt: 4000,
				mimeType: "image/png",
			},
			"src/main.ts": {
				name: "main.ts",
				path: "src/main.ts",
				displayPath: "src/main.ts",
				isDirectory: false,
				size: 800,
				modifiedAt: 6000,
				mimeType: "text/plain",
			},
			folder: {
				name: "folder",
				path: "folder",
				displayPath: "folder",
				isDirectory: true,
				size: 0,
				modifiedAt: 9000,
				mimeType: "inode/directory",
			},
		};
		const history: HistoryEntry[] = [
			assistantEntry(
				[
					{ type: "toolCall", id: "1", name: "read", arguments: { path: "~/.ssh/id_rsa" } },
					{ type: "toolCall", id: "2", name: "read", arguments: { path: "missing.txt" } },
					{ type: "toolCall", id: "3", name: "read", arguments: { path: "folder" } },
					{ type: "toolCall", id: "4", name: "write", arguments: { path: "src/main.ts" } },
					{ type: "text", text: "Preview [hero](hero.png) and [hero again](hero.png)" },
				],
				4500,
			),
		];

		const items = await collectRemoteResources(
			[sessionA],
			() => history,
			async (_cwd, target) => {
				if (target.includes(".ssh")) throw new Error("forbidden");
				return files[target];
			},
		);

		expect(items).toHaveLength(2);
		expect(items[0]?.name).toBe("main.ts");
		expect(items[0]?.category).toBe("code");
		expect(items[1]?.name).toBe("hero.png");
		expect(items[1]?.category).toBe("image");

		const onlyImages = await collectRemoteResources(
			[sessionA],
			() => history,
			async (_cwd, target) => (target.includes(".ssh") ? undefined : files[target]),
			{ request: { category: "image", query: "revamp" } },
		);
		expect(onlyImages).toHaveLength(1);
		expect(onlyImages[0]?.name).toBe("hero.png");
	});
});
