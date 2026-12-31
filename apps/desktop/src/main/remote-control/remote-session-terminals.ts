import type { RemoteTerminalResult } from "@astravia/remote-control";
import type { Terminal } from "@xterm/xterm";
import { z } from "zod";
import type { TerminalService } from "../terminal/terminal-service.js";
import type { TerminalSession } from "../terminal/terminal-session.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

const terminalId = z.string().uuid();
const size = { cols: z.number().int().min(20).max(240), rows: z.number().int().min(4).max(80) };
const request = z.discriminatedUnion("action", [
	z.object({ action: z.literal("open"), terminalId, ...size }).strict(),
	z.object({ action: z.literal("read"), terminalId, version: z.number().int().nonnegative() }).strict(),
	z.object({ action: z.literal("write"), terminalId, data: z.string().min(1).max(4096) }).strict(),
	z.object({ action: z.literal("resize"), terminalId, ...size }).strict(),
	z.object({ action: z.literal("close"), terminalId }).strict(),
]);
type Command = z.infer<typeof request>;

interface Scope {
	readonly deviceId: string;
	readonly sessionKey: string;
	readonly cwd: string;
	readonly available: () => boolean;
	readonly access: () => Promise<boolean>;
}

interface Lease {
	readonly scope: Scope;
	readonly viewId: string;
	readonly controller: AbortController;
	timeout?: ReturnType<typeof setTimeout>;
	screen?: TerminalScreen;
}

/** Use the same emulator as the desktop without attaching a DOM, clipboard or link handler. */
class TerminalScreen {
	private version = 1;
	private exited = false;
	private truncated = false;
	private readonly unsubscribe: () => void;
	constructor(
		readonly session: TerminalSession,
		private readonly terminal: Terminal,
	) {
		const initial = session.replay();
		this.truncated = initial.truncated;
		this.unsubscribe = session.subscribe((event) => {
			if (event.kind === "data") this.append(event.data);
			if (event.kind === "exit") this.markExit();
		});
		if (initial.data) this.append(initial.data);
		if (session.hasExited) this.markExit();
	}
	private append(data: string) {
		this.terminal.write(data, () => {
			this.version++;
			if (this.terminal.buffer.active.baseY >= this.terminal.options.scrollback!) this.truncated = true;
		});
	}
	private markExit() {
		// Let the parser consume the last bytes before the phone stops polling.
		this.terminal.write("", () => {
			this.exited = true;
			this.version++;
		});
	}
	dispose() {
		this.unsubscribe();
		this.terminal.dispose();
	}
	snapshot(previous?: number): RemoteTerminalResult {
		const result = {
			status: "ready" as const,
			version: this.version,
			exited: this.exited,
			backend: this.session.backendKind,
			resize: this.session.backendKind !== "ssh-tty",
		};
		if (previous === this.version) return { ...result, truncated: this.truncated };
		const buffer = this.terminal.buffer.active;
		const lines: string[] = [];
		let length = 0;
		for (let i = buffer.length - 1; i >= 0; i--) {
			const line = buffer.getLine(i)!.translateToString(true);
			if (length + line.length + 1 > 64 * 1024) {
				this.truncated = true;
				break;
			}
			if (line || lines.length || i <= buffer.baseY + buffer.cursorY) {
				lines.push(line);
				length += line.length + 1;
			}
		}
		return { ...result, text: lines.reverse().join("\n"), truncated: this.truncated };
	}
	resize(cols: number, rows: number) {
		this.session.resize(cols, rows);
		this.terminal.resize(cols, rows);
		this.version++;
	}
}

/** Each phone owns one new PTY. A client-supplied view id is never used to look up a desktop terminal. */
export class RemoteSessionTerminals {
	private readonly leases = new Map<string, Lease>();
	constructor(
		private readonly service: Pick<TerminalService, "open" | "get" | "dispose">,
		private readonly confirm: (deviceId: string, cwd: string, signal: AbortSignal) => Promise<boolean>,
	) {}
	forgetDevice(deviceId: string) {
		const lease = this.leases.get(deviceId);
		if (lease) this.release(lease);
	}
	forgetSession(key: string) {
		for (const lease of this.leases.values()) if (lease.scope.sessionKey === key) this.release(lease);
	}
	stop() {
		for (const lease of this.leases.values()) this.release(lease);
	}
	private release(lease: Lease) {
		const { deviceId } = lease.scope;
		if (this.leases.get(deviceId) !== lease) return;
		this.leases.delete(deviceId);
		clearTimeout(lease.timeout);
		lease.controller.abort();
		if (lease.screen) {
			lease.screen.dispose();
			this.service.dispose(lease.screen.session.id);
		}
	}
	private arm(lease: Lease, ms: number) {
		clearTimeout(lease.timeout);
		lease.timeout = setTimeout(() => this.release(lease), ms);
		lease.timeout.unref();
	}
	private async active(lease: Lease) {
		const { scope, controller } = lease;
		return (
			!controller.signal.aborted &&
			scope.available() &&
			(await scope.access()) &&
			!controller.signal.aborted &&
			scope.available()
		);
	}
	async handle(raw: unknown, scope: Scope): Promise<RemoteTerminalResult> {
		const parsed = request.safeParse(raw);
		if (!parsed.success) throw new RemoteOperationError("invalid_frame", "Invalid terminal request");
		const input = parsed.data;
		const current = this.leases.get(scope.deviceId);
		if (input.action === "open") {
			if (current) return { status: "busy" };
			return this.open(scope, input);
		}
		if (!current || current.viewId !== input.terminalId || current.scope.sessionKey !== scope.sessionKey)
			return { status: "closed" };
		if (input.action === "close") {
			this.release(current);
			return { status: "closed" };
		}
		const screen = current.screen;
		if (!screen) return { status: "busy" };
		try {
			if (!(await this.active(current))) {
				this.release(current);
				return { status: "closed" };
			}
			// Mobile backgrounding can lose the final close even though the phone remains paired.
			this.arm(current, 45_000);
			if (input.action === "read") return screen.snapshot(input.version);
			if (screen.session.hasExited) return screen.snapshot();
			if (input.action === "write") screen.session.write(input.data);
			if (input.action === "resize") {
				if (screen.session.backendKind === "ssh-tty")
					throw new RemoteOperationError("invalid_frame", "Fixed terminal size");
				screen.resize(input.cols, input.rows);
			}
			return screen.snapshot();
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			this.release(current);
			return { status: "failed" };
		}
	}
	private async open(scope: Scope, input: Extract<Command, { action: "open" }>): Promise<RemoteTerminalResult> {
		const lease: Lease = { scope, viewId: input.terminalId, controller: new AbortController() };
		this.leases.set(scope.deviceId, lease);
		this.arm(lease, 115_000);
		let id: string | undefined;
		try {
			if (!(await this.active(lease))) return { status: "closed" };
			if (!(await this.confirm(scope.deviceId, scope.cwd, lease.controller.signal))) return { status: "cancelled" };
			const { Terminal } = await import("@xterm/xterm");
			if (!(await this.active(lease))) return { status: "closed" };
			const { cols, rows } = input;
			// This service belongs to the mirror only. No renderer can take ownership of its sessions.
			const opened = await this.service.open(0, { cwd: scope.cwd, cols, rows });
			id = opened.terminalId;
			if (!(await this.active(lease))) return { status: "closed" };
			const session = this.service.get(id);
			if (!session) return { status: "failed" };
			lease.screen = new TerminalScreen(session, new Terminal({ cols, rows, scrollback: 400, disableStdin: true }));
			this.arm(lease, 45_000);
			return lease.screen.snapshot();
		} catch {
			return { status: lease.controller.signal.aborted ? "closed" : "failed" };
		} finally {
			if (!lease.screen) {
				if (id) this.service.dispose(id);
				this.release(lease);
			}
		}
	}
}
