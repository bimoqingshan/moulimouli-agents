/** Only configured SSH hosts. Credentials, identity files and raw SSH output stay on desktop. */
export interface RemoteSshHost {
	readonly id: string;
	readonly label: string;
	readonly target: string;
	readonly port?: number;
	readonly status: "disconnected" | "connecting" | "connected" | "unverifiable";
	readonly projectCount: number;
	readonly targetEditable: boolean;
}

export interface RemoteSshForward {
	readonly hostId: string;
	readonly remotePort: number;
	readonly localPort: number;
	readonly label?: string;
	readonly source: "manual" | "detected" | "plugin";
	readonly status: "active" | "reconnecting" | "failed";
}

export type RemoteSshRequest =
	| { readonly action: "list" }
	| ({ readonly revision: string } & (
			| {
					readonly action: "saveHost";
					readonly hostId?: string;
					readonly label: string;
					readonly target: string;
					readonly port?: number;
			  }
			| { readonly action: "removeHost" | "testHost"; readonly hostId: string }
			| {
					readonly action: "addProject";
					readonly hostId: string;
					readonly remotePath: string;
					readonly name?: string;
			  }
			| {
					readonly action: "openForward";
					readonly hostId: string;
					readonly remotePort: number;
					readonly localPort?: number;
					readonly label?: string;
			  }
			| { readonly action: "closeForward" | "retryForward"; readonly hostId: string; readonly remotePort: number }
	  ));

export type RemoteSshResult =
	| {
			readonly status: "ready";
			readonly revision: string;
			readonly hosts: readonly RemoteSshHost[];
			readonly forwards: readonly RemoteSshForward[];
	  }
	| { readonly status: "tested"; readonly ok: boolean }
	| { readonly status: "changed"; readonly localPort?: number }
	| { readonly status: "cancelled" | "conflict" | "duplicate" | "inUse" | "failed" };
