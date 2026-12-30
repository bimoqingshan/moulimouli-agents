import { mkdtemp, rm, symlink, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { RemoteTaskOutputs } from "./remote-task-output.js";

let folder: string;
const contents = "x".repeat(128 * 1024 + 10);
beforeEach(async () => {
	folder = await mkdtemp(join(tmpdir(), "command-log-"));
	await writeFile(join(folder, "log"), contents);
});
afterEach(async () => rm(folder, { recursive: true, force: true }));

it.each(["refresh", "offline"])("invalidates in-flight command reads after %s", async (change) => {
	const outputs = new RemoteTaskOutputs();
	const task = { id: "build", startedAt: 1, outputFile: join(folder, "log") };
	let notifyRead!: () => void;
	const ready = new Promise<void>((resolve) => {
		notifyRead = resolve;
	});
	let release!: (text: string) => void;
	const paused = new Promise<string>((resolve) => {
		release = resolve;
	});
	const older = outputs.read("phone", "chat", task, {}, () => {
		notifyRead();
		return paused;
	});
	await ready;
	const newer =
		change === "refresh" ? await outputs.read("phone", "chat", task, {}, async () => `${contents}new`) : undefined;
	if (!newer) outputs.clear("phone");
	release(contents);
	await expect(older).rejects.toMatchObject({ code: "not_found" });
	if (newer) {
		const next = await outputs.read(
			"phone",
			"chat",
			task,
			{ offset: newer.text.length, snapshot: newer.snapshot },
			async () => "",
		);
		expect(newer.text + next.text).toBe(`${contents}new`);
	}
});

it.skipIf(process.platform === "win32")("does not follow a replacement link in the output spool", async () => {
	const outputFile = join(folder, "other");
	await symlink(join(folder, "log"), outputFile);
	const read = vi.fn(async () => contents);
	await expect(
		new RemoteTaskOutputs().read("phone", "chat", { id: "build", startedAt: 1, outputFile }, {}, read),
	).rejects.toMatchObject({ code: "not_found" });
	expect(read).not.toHaveBeenCalled();
});
