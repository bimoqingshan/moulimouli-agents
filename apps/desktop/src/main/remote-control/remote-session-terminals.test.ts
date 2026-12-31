import { tmpdir } from "node:os";
import { describe, expect, it, vi } from "vitest";
import { probeLocalPty, spawnLocalPty } from "../terminal/local-pty-backend.js";
import type { TerminalBackend } from "../terminal/terminal-backend.js";
import { TerminalService } from "../terminal/terminal-service.js";
import { RemoteSessionTerminals } from "./remote-session-terminals.js";

const terminalId = "4685c5cc-dab1-4fe3-8107-19d72a6d10a0";
const open = { action: "open", cols: 80, rows: 24 };
const scope = { deviceId: "phone", sessionKey: "work", cwd: tmpdir(), available: () => true, access: async () => true };
const send = (host: RemoteSessionTerminals, input: object) => host.handle({ ...input, terminalId }, scope);

function deferred<T>() {
	let resolve!: (value: T) => void;
	const promise = new Promise<T>((accept) => {
		resolve = accept;
	});
	return { promise, resolve };
}

function backend() {
	const kill = vi.fn();
	const resize = vi.fn();
	let output: (value: string) => void;
	let exit: () => void;
	const pty: TerminalBackend = {
		kill,
		resize,
		write: (value) => output(value),
		foregroundProcess: () => undefined,
		onData: (handler) => {
			output = handler;
			return () => {};
		},
		onExit: (handler) => {
			exit = () => handler({ exitCode: 0 });
			return () => {};
		},
	};
	return { pty, kill, resize, finish: () => exit() };
}

describe("mobile terminal", () => {
	it("renders control sequences, polls only changes, resizes and retains the last frame after exit", async () => {
		const source = backend();
		const service = new TerminalService({
			localFactory: { open: async () => source.pty },
			readShellPath: () => undefined,
		});
		const host = new RemoteSessionTerminals(service, async () => true);
		try {
			await expect(send(host, open)).resolves.toMatchObject({ status: "ready", text: "", resize: true });
			await send(host, { action: "write", data: "\u001b[31mprogress 1\rprogress 2\u001b[0m\r\n" });
			const read = () => send(host, { action: "read", version: 0 });
			await vi.waitFor(async () => expect(await read()).toMatchObject({ text: "progress 2\n", exited: false }));
			const page = await read();
			if (page.status !== "ready") throw new Error("Unexpected exit");
			expect(await send(host, { action: "read", version: page.version })).not.toHaveProperty("text");
			await send(host, { action: "resize", cols: 40, rows: 24 });
			expect(source.resize).toHaveBeenCalledWith(40, 24);
			await send(host, { action: "write", data: `${"🦉".repeat(1100)}\r\nFinished` });
			source.finish();
			await vi.waitFor(async () =>
				expect(await read()).toMatchObject({ text: expect.stringContaining("Finished"), exited: true }),
			);
			expect(await send(host, { action: "close" })).toEqual({ status: "closed" });
			expect(service.size).toBe(0);
			expect(source.kill).not.toHaveBeenCalled();
		} finally {
			host.stop();
		}
	});
	it("keeps the truncation notice on unchanged polls when the text limit is reached before scrollback", async () => {
		const source = backend();
		const service = new TerminalService({
			localFactory: { open: async () => source.pty },
			readShellPath: () => undefined,
		});
		const host = new RemoteSessionTerminals(service, async () => true);
		try {
			await send(host, { ...open, cols: 240 });
			const line = `${"x".repeat(239)}\r\n`;
			source.pty.write(`${line.repeat(300)}Last line`);
			const page = await vi.waitFor(async () => {
				const frame = await send(host, { action: "read", version: 0 });
				if (frame.status !== "ready" || !frame.text?.endsWith("Last line")) throw new Error("Pending output");
				return frame;
			});
			expect(page.truncated).toBe(true);
			expect(page.text?.length).toBeLessThanOrEqual(64 * 1024);
			const poll = await send(host, { action: "read", version: page.version });
			expect(poll).not.toHaveProperty("text");
			expect(poll).toMatchObject({ status: "ready", truncated: true });
		} finally {
			host.stop();
		}
	});
	it("cancels a pending prompt and discards a PTY that finished starting after disconnect", async () => {
		const source = backend();
		const creating = deferred<TerminalBackend>();
		const entered = deferred<void>();
		const service = new TerminalService({
			localFactory: {
				open: () => {
					entered.resolve();
					return creating.promise;
				},
			},
			readShellPath: () => undefined,
		});
		const prompt = deferred<boolean>();
		const confirm = vi.fn(() => prompt.promise);
		const host = new RemoteSessionTerminals(service, confirm);
		const waiting = send(host, open);
		await vi.waitFor(() => expect(confirm).toHaveBeenCalledOnce());
		await send(host, { action: "close" });
		prompt.resolve(true);
		expect(await waiting).toEqual({ status: "closed" });
		const opening = send(host, open);
		await entered.promise;
		host.forgetDevice("phone");
		creating.resolve(source.pty);
		await expect(opening).resolves.toEqual({ status: "closed" });
		expect(source.kill).toHaveBeenCalledOnce();
		expect(service.size).toBe(0);
	});
	it("releases the unrefreshed lease without ever falling back to a local terminal for SSH", async () => {
		const source = backend();
		const local = vi.fn(async () => source.pty);
		const service = new TerminalService({
			localFactory: { open: local },
			remoteFactory: { open: async () => ({ backend: source.pty, degraded: true }) },
		});
		const host = new RemoteSessionTerminals(service, async () => true);
		vi.useFakeTimers();
		try {
			const result = await host.handle({ ...open, terminalId }, { ...scope, cwd: "ssh://demo/work" });
			expect(result).toMatchObject({ status: "ready", backend: "ssh-tty", resize: false });
			expect(local).not.toHaveBeenCalled();
			await expect(send(host, { action: "resize", cols: 120, rows: 24 })).rejects.toMatchObject({
				code: "invalid_frame",
			});
			vi.advanceTimersByTime(40_000);
			expect(await send(host, { action: "read", version: 0 })).toMatchObject({ status: "ready" });
			vi.advanceTimersByTime(44_999);
			expect(service.size).toBe(1);
			vi.advanceTimersByTime(1);
			expect(service.size).toBe(0);
			expect(source.kill).toHaveBeenCalledOnce();
		} finally {
			host.stop();
			vi.useRealTimers();
		}
	});
	it.runIf(process.platform !== "win32" && probeLocalPty().available)(
		"round-trips two inputs through a real isolated PTY without starting a login shell",
		async () => {
			const service = new TerminalService({
				readShellPath: () => undefined,
				localFactory: {
					open: async ({ cwd, cols, rows }) =>
						spawnLocalPty({ file: "/bin/cat", args: [], cwd, cols, rows, env: { TERM: "xterm-256color" } }),
				},
			});
			const host = new RemoteSessionTerminals(service, async () => true);
			try {
				await expect(send(host, open)).resolves.toMatchObject({ status: "ready", backend: "local" });
				for (const data of ["first", "second"]) {
					await send(host, { action: "write", data: `${data}\r` });
					await vi.waitFor(async () =>
						expect(await send(host, { action: "read", version: 0 })).toMatchObject({
							text: expect.stringContaining(data),
						}),
					);
				}
				await send(host, { action: "write", data: "\u0004" });
				await vi.waitFor(async () =>
					expect(await send(host, { action: "read", version: 0 })).toMatchObject({
						exited: true,
						text: expect.stringMatching(/first[\s\S]*second/),
					}),
				);
			} finally {
				host.stop();
			}
		},
	);
});
