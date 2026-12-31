export const REMOTE_PROTOCOL_VERSION = 2 as const;

export type RemoteRole = "mobile" | "desktop" | "relay";
export type RemoteConnectionState =
	| "idle"
	| "connecting"
	| "pending_approval"
	| "online"
	| "recovering"
	| "reconnecting"
	| "closed"
	| "failed";

export interface RemoteCapabilities {
	readonly chat: boolean;
	readonly sessionRead: boolean;
	readonly fileRead?: boolean;
	readonly fileWrite?: boolean;
	readonly projectManagement?: boolean;
	readonly fileReferences?: boolean;
	readonly goalMode?: boolean;
	readonly knowledgeBatch?: boolean;
	readonly queueAttachments?: boolean;
	readonly automationAbort?: boolean;
	readonly knowledgeRecords?: boolean;
	readonly messageDeletion?: boolean;
	readonly sessionTimeline?: boolean;
	readonly sessionExport?: boolean;
	readonly sessionExportHtml?: boolean;
	readonly knowledgeSettings?: boolean;
	readonly automationNotifications?: boolean;
	readonly desktopIntegrations?: boolean;
	readonly sessionTerminal?: boolean;
	readonly sessionDiagnostics?: boolean;
	readonly desktopSsh?: boolean;
	readonly automationBinding?: boolean;
	readonly sessionAgents?: boolean;
	readonly automationModels?: boolean;
	readonly automationCalendar?: boolean;
	readonly automationAgents?: boolean;
	readonly automationDedicated?: boolean;
	readonly automationLatest?: boolean;
	readonly automationRetarget?: boolean;
	readonly automationEvents?: boolean;
	readonly automationProjectHistory?: boolean;
	readonly automationCron?: boolean;
	readonly taskOutput?: boolean;
	readonly fileManagement?: boolean;
	readonly messageVersions?: boolean;
	readonly queueEditing?: boolean;
	readonly teamMembers?: boolean;
	readonly teamManagement?: boolean;
	readonly teamAttachments?: boolean;
	readonly batchCreate?: boolean;
	readonly batchConfiguration?: boolean;
	readonly automationManagement?: boolean;
	readonly approvals?: boolean;
	readonly gitDiff?: boolean;
	readonly terminal?: boolean;
	readonly screen?: boolean;
	readonly input?: boolean;
	readonly toolResult?: boolean;
	readonly actions?: boolean;
	readonly pluginViews?: boolean;
	readonly automations?: boolean;
	readonly memory?: boolean;
	readonly resources?: boolean;
	readonly activity?: boolean;
	readonly knowledge?: boolean;
	readonly teams?: boolean;
	readonly batchTasks?: boolean;
	readonly workspaceAdmin?: boolean;
	readonly chunkedUploads?: boolean;
	readonly sessionSearch?: boolean;
	readonly sessionTags?: boolean;
	readonly advancedSearch?: boolean;
	readonly sessionQueue?: boolean;
}

/**
 * Plaintext handshake. Both identity and ephemeral keys are X25519 public keys
 * encoded as base64url without padding. The relay reads this frame to validate
 * the declared role and to copy the keys into the peer's `hello_ack`; it never
 * sees anything after the handshake in clear.
 */
export interface RemoteHello {
	readonly type: "hello";
	readonly protocolVersion: typeof REMOTE_PROTOCOL_VERSION;
	readonly role: Exclude<RemoteRole, "relay">;
	readonly deviceId: string;
	readonly deviceName: string;
	readonly capabilities: RemoteCapabilities;
	readonly connectionId: string;
	readonly identityKey: string;
	readonly ephemeralKey: string;
}

export interface RemoteHelloAck {
	readonly type: "hello_ack";
	readonly protocolVersion: typeof REMOTE_PROTOCOL_VERSION;
	readonly connectionId: string;
	readonly peerDeviceId: string;
	readonly peerIdentityKey: string;
	readonly peerEphemeralKey: string;
}

/**
 * Sent by an acceptor (the desktop LAN server) when a manual pairing needs the
 * person at the desktop to compare the verification code and approve.
 */
export interface RemotePairingPending {
	readonly type: "pairing_pending";
	readonly connectionId: string;
	readonly peerDeviceId: string;
	readonly peerIdentityKey: string;
}

/** Emitted by a relay or an acceptor when the other endpoint comes or goes. */
export interface RemotePeerStatus {
	readonly type: "peer_status";
	readonly online: boolean;
}

/** Encrypted envelope around any post-handshake frame. */
export interface RemoteSealed {
	readonly type: "sealed";
	readonly nonce: string;
	readonly ciphertext: string;
}

export type RemoteRequestMethod =
	| "project.list"
	| "session.list"
	| "session.create"
	| "session.open"
	| "session.history"
	| "session.search"
	| "session.tags"
	| "session.queue"
	| "session.versions"
	| "session.versions.change"
	| "session.queue.draft"
	| "approval.list"
	| "push.configure"
	| "approval.respond"
	| "session.prompt"
	| "session.upload"
	| "model.list"
	| "skill.list"
	| "session.configure"
	| "session.rename"
	| "session.pin"
	| "session.delete"
	| "session.respond"
	| "session.abort"
	| "session.resume"
	| "diagnostics.snapshot"
	| "file.list"
	| "file.stat"
	| "file.read"
	| "file.references"
	| "session.goal"
	| "knowledge.batch"
	| "session.prompt.recalled"
	| "automation.bind"
	| "automation.abort"
	| "knowledge.records"
	| "session.timeline"
	| "session.export"
	| "knowledge.settings"
	| "automation.notifications"
	| "desktop.integrations"
	| "session.terminal"
	| "session.diagnostics"
	| "desktop.ssh"
	| "session.agents"
	| "session.agent.create"
	| "automation.models"
	| "automation.preview"
	| "automation.dedicate"
	| "automation.latest"
	| "automation.retarget"
	| "session.task.output"
	| "file.manage"
	| "file.edit"
	| "file.save"
	| "project.git.diff"
	| "project.catalog"
	| "project.manage"
	| "project.git.branches"
	| "project.git.change"
	| "screen.subscribe"
	| "tool.result"
	| "action.run"
	| "plugin.views"
	| "plugin.asset"
	| "tool.call"
	| "plugin.call"
	| "automation.list"
	| "automation.toggle"
	| "automation.run"
	| "automation.create"
	| "automation.update"
	| "automation.history"
	| "automation.project.history"
	| "automation.delete"
	| "memory.read"
	| "memory.write"
	| "resource.list"
	| "session.activity"
	| "session.activity.action"
	| "session.plan.respond"
	| "session.retry"
	| "session.compact"
	| "knowledge.list"
	| "knowledge.dir"
	| "knowledge.scan"
	| "knowledge.retry"
	| "knowledge.create"
	| "knowledge.rename"
	| "knowledge.upload"
	| "knowledge.delete"
	| "knowledge.read"
	| "team.catalog"
	| "team.members.update"
	| "team.manage"
	| "team.session.upload"
	| "team.session.get"
	| "team.session.create"
	| "team.session.send"
	| "team.session.abort"
	| "team.session.rename"
	| "team.session.delete"
	| "batch.list"
	| "batch.create"
	| "batch.options"
	| "batch.update"
	| "batch.recover"
	| "batch.action"
	| "session.archive"
	| "session.archived.list"
	| "session.space"
	| "space.create"
	| "space.rename"
	| "space.delete"
	| "skill.uninstall"
	| "skill.toggle"
	| "skill.install"
	| "project.git.status";

export interface RemoteRequest {
	readonly type: "request";
	readonly requestId: string;
	readonly method: RemoteRequestMethod;
	readonly sessionId?: string;
	readonly payload?: unknown;
}

export interface RemoteResponse {
	readonly type: "response";
	readonly requestId: string;
	readonly success: boolean;
	readonly payload?: unknown;
	readonly error?: RemoteError;
}

export type RemoteEventName =
	| "device.status"
	| "device.paired"
	/** The desktop removed this phone's pairing; sent just before the link closes. */
	| "device.revoked"
	| "session.list"
	| "session.state"
	| "session.message"
	| "session.tool"
	| "session.input"
	| "session.resync"
	| "diagnostics.updated"
	/** Sent only to a phone subscribed to the screen, which declared `screen` in its hello. */
	| "screen.status"
	/** Sent only to a phone that subscribed with `cursor: true` and draws the pointer itself. */
	| "screen.cursor"
	/** The plugin view list changed; sent only to a phone that has asked for `plugin.views`, so released apps never see it (ADR-0173). */
	| "plugin.views"
	/** Sent only after this phone opts in with automation.list. Contains no task data. */
	| "automation.changed";

export interface RemoteEvent {
	readonly type: "event";
	readonly eventId: string;
	readonly sequence: number;
	readonly name: RemoteEventName;
	readonly sessionId?: string;
	readonly payload?: unknown;
}

export interface RemoteAck {
	readonly type: "ack";
	readonly sequence: number;
}

export interface RemoteResume {
	readonly type: "resume";
	readonly lastEventSequence: number;
}

export interface RemoteError {
	readonly code:
		| "invalid_frame"
		| "unsupported_version"
		| "unauthorized"
		| "approval_rejected"
		| "not_found"
		| "busy"
		| "request_timeout"
		| "transport_closed"
		| "internal_error"
		/** The file lies outside what the phone may read. */
		| "forbidden"
		/** The file is larger than a phone may preview, or a tool result exceeds `REMOTE_MAX_TOOL_RESULT_CHARS`. */
		| "too_large"
		/** The file changed before saving, between two chunks of one `file.read`, or a `plugin.asset` revision is stale; start again. */
		| "file_changed";
	readonly message: string;
	readonly retryable: boolean;
}

/** Frames that may travel in clear: the handshake and relay-owned status. */
export type RemoteHandshakeFrame = RemoteHello | RemoteHelloAck | RemotePairingPending | RemotePeerStatus;

/** Frames that must travel inside a `sealed` envelope after the handshake. */
export type RemoteSessionFrame = RemoteRequest | RemoteResponse | RemoteEvent | RemoteAck | RemoteResume;

export type RemoteFrame = RemoteHandshakeFrame | RemoteSealed | RemoteSessionFrame;

export interface RemoteDiagnostics {
	readonly state: RemoteConnectionState;
	readonly deviceId: string;
	readonly connectionId: string;
	readonly lastEventSequence: number;
	readonly lastAckSequence: number;
	readonly pendingRequestCount: number;
	readonly reconnectCount: number;
	readonly lastRttMs?: number;
	readonly lastErrorCode?: RemoteError["code"];
}

export interface RemoteLogger {
	debug(message: string, fields?: Record<string, string | number | boolean | undefined>): void;
	info(message: string, fields?: Record<string, string | number | boolean | undefined>): void;
	warn(message: string, fields?: Record<string, string | number | boolean | undefined>): void;
}

export const NOOP_REMOTE_LOGGER: RemoteLogger = {
	debug: () => undefined,
	info: () => undefined,
	warn: () => undefined,
};

export interface RemoteTransport {
	connect(handlers: RemoteTransportHandlers): Promise<void>;
	send(frame: RemoteFrame): Promise<void>;
	/** `reason` is surfaced to the peer where the transport can carry it (WebSocket close reason). */
	close(reason?: string): Promise<void>;
}

export interface RemoteTransportHandlers {
	onFrame(frame: RemoteFrame): void;
	/** `code` is the WebSocket close code where the transport has one. */
	onClose(reason?: string, code?: number): void;
}

export interface RemoteIdentityKeyPair {
	readonly publicKey: Uint8Array;
	readonly secretKey: Uint8Array;
}

/**
 * Decision returned by an acceptor when a peer's plaintext `hello` arrives.
 * `approve` completes the handshake; `pending` asks the person at the acceptor
 * to compare the verification code first; `reject` closes the transport.
 */
export type RemoteHelloDecision =
	| { readonly kind: "approve" }
	| { readonly kind: "pending"; readonly approval: Promise<boolean> }
	| { readonly kind: "reject"; readonly reason: string };

export interface RemoteEventJournalPort {
	nextSequence(): number;
	remember(event: RemoteEvent): void;
	acknowledge(sequence: number): void;
	/** Events newer than `afterSequence`, or `undefined` when they have already been evicted. */
	replay(afterSequence: number): readonly RemoteEvent[] | undefined;
	readonly lastSequence: number;
}

export interface RemoteConnectionOptions {
	readonly role: Exclude<RemoteRole, "relay">;
	readonly deviceId: string;
	readonly deviceName: string;
	readonly capabilities: RemoteCapabilities;
	readonly identity: RemoteIdentityKeyPair;
	/**
	 * `initiate` sends `hello` and waits for `hello_ack` (both relay clients and
	 * the mobile side of a LAN link). `accept` waits for the peer's `hello` and
	 * answers with `hello_ack` (the desktop LAN server).
	 */
	readonly handshake?: "initiate" | "accept";
	/** Pinned peer identity; a peer presenting another key is rejected before any secret is derived. */
	readonly expectedPeerIdentityKey?: Uint8Array;
	/** Acceptor-only hook that decides whether an unknown peer may pair. Defaults to approving pinned peers only. */
	readonly onHello?: (hello: RemoteHello) => Promise<RemoteHelloDecision> | RemoteHelloDecision;
	/** Shared outbound journal so events survive a channel switch. Defaults to a per-connection journal. */
	readonly journal?: RemoteEventJournalPort;
	/** Highest event sequence already received from this peer; sent after the handshake so the peer replays newer ones. */
	readonly resumeFrom?: number;
	readonly connectionId?: string;
	readonly requestTimeoutMs?: number;
	readonly logger?: RemoteLogger;
	readonly now?: () => number;
	readonly randomBytes?: (length: number) => Uint8Array;
}

export interface RemoteConnectionSnapshot extends RemoteDiagnostics {
	readonly peerDeviceId?: string;
	/** The name the peer gave in its hello; only the accepting end hears one. */
	readonly peerDeviceName?: string;
	/** What the peer declared in its hello; only the accepting end hears one. */
	readonly peerCapabilities?: RemoteCapabilities;
	readonly peerIdentityKey?: string;
	/** Six-digit code both ends can display to confirm a manual pairing. */
	readonly verificationCode?: string;
}

export type RemoteConnectionEvent =
	/** Emitted once per handshake after successfully decrypting the peer's first session frame. */
	| { readonly type: "peer-authenticated" }
	| { readonly type: "state"; readonly state: RemoteConnectionState }
	| { readonly type: "remote-request"; readonly request: RemoteRequest }
	| { readonly type: "remote-event"; readonly event: RemoteEvent }
	| { readonly type: "peer-status"; readonly online: boolean }
	/** The transport under this connection ended; `code` is its WebSocket close code, if any. */
	| { readonly type: "transport-closed"; readonly reason?: string; readonly code?: number }
	| { readonly type: "error"; readonly error: RemoteError };
