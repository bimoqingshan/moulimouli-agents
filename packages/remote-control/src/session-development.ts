/** A phone allocates a fresh view id before opening, so close can also cancel a pending approval. */
export type RemoteTerminalRequest = { readonly terminalId: string } & (
	| { readonly action: "open" | "resize"; readonly cols: number; readonly rows: number }
	| { readonly action: "read"; readonly version: number }
	| { readonly action: "write"; readonly data: string }
	| { readonly action: "close" }
);

export type RemoteTerminalResult =
	| { readonly status: "closed" | "cancelled" | "busy" | "failed" }
	| {
			readonly status: "ready";
			readonly version: number;
			readonly text?: string;
			readonly truncated: boolean;
			readonly exited: boolean;
			readonly backend: "local" | "ssh-helper" | "ssh-tty";
			readonly resize: boolean;
	  };

export interface RemoteSessionDiagnostics {
	readonly requests: readonly {
		readonly at: number;
		readonly provider: string;
		readonly model: string;
		readonly inputTokens: number;
		readonly outputTokens: number;
		readonly cacheRead: number;
		readonly cacheWrite: number;
		readonly stopReason: string;
	}[];
	readonly tools: readonly {
		readonly id: string;
		readonly name: string;
		readonly at: number;
		readonly status: "pending" | "ok" | "error";
		readonly durationMs?: number;
	}[];
	readonly workflows: readonly {
		readonly id: string;
		readonly title: string;
		readonly status: string;
		readonly done?: number;
		readonly total?: number;
	}[];
	readonly requestCount: number;
	readonly toolCount: number;
	readonly workflowCount: number;
	readonly workflowsAvailable: boolean;
}
