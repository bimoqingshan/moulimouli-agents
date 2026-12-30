import type { RemoteApproval, RemoteApprovalValue, RemoteResponsePayloads } from "@astravia/remote-control";
import type { ActionApprovalBroker } from "../app-actions/approval-broker.js";
import type { DesktopMcpElicitationBroker } from "../conversations/mcp-elicitation-broker.js";
import type { DesktopSandboxAuthorizationBroker } from "../conversations/sandbox-authorization-broker.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

// Only built-in actions with a complete, non-credential JSON input can be accepted unedited.
const REVIEWABLE_ACTIONS = new Set([
	"appearance.theme",
	"general.manage",
	"shortcuts.manage",
	"skills.manage",
	"projects.manage",
	"scheduler.task",
	"scheduler.execution",
	"knowledge.manage",
	"downloads.manage",
	"batch-tasks.project",
	"batch-tasks.task",
	"batch-tasks.execution",
]);
const PRIVATE_INPUT =
	/password|passphrase|secret|authorization\s*[:=]|bearer\s+|api[_ -]?key|access[_ -]?token|refresh[_ -]?token|private[_ -]?key|credential|密码|口令|密钥|令牌/i;
const MAX_ITEM_BYTES = 24 * 1024;
const PAGE_SIZE = 16;

type SessionLookup = (runtimeId: string) => { sessionId: string; sessionTitle: string } | undefined;

function review(item: RemoteApproval, requiresDesktop = false): RemoteApproval {
	if (!requiresDesktop) {
		const json = JSON.stringify(item);
		if (Buffer.byteLength(json) <= MAX_ITEM_BYTES && !PRIVATE_INPUT.test(json)) return item;
	}
	return {
		requestId: item.requestId,
		kind: item.kind,
		title: "",
		sessionId: item.sessionId,
		desktopOnly: true,
	};
}

function formContent(input: unknown): input is Record<string, RemoteApprovalValue> {
	return (
		typeof input === "object" &&
		input !== null &&
		!Array.isArray(input) &&
		Object.values(input).every(
			(value) =>
				typeof value === "string" ||
				typeof value === "boolean" ||
				(typeof value === "number" && Number.isFinite(value)) ||
				(Array.isArray(value) && value.every((option) => typeof option === "string")),
		)
	);
}

/** Live projection only. Approval ownership and the original arguments stay on the desktop. */
export class RemoteApprovalInbox {
	constructor(
		private readonly sandbox: DesktopSandboxAuthorizationBroker,
		private readonly mcp: DesktopMcpElicitationBroker,
		private readonly actions: Pick<ActionApprovalBroker, "listPending" | "respond" | "onChanged">,
	) {}

	onChanged(listener: (opened: boolean) => void): () => void {
		const stops = [this.sandbox.onChanged(listener), this.mcp.onChanged(listener), this.actions.onChanged(listener)];
		return () => {
			for (const stop of stops) stop();
		};
	}

	private *pending(lookup: SessionLookup): Generator<RemoteApproval> {
		for (const request of this.sandbox.listPending()) {
			const session = lookup(request.sessionId);
			if (!session) continue;
			yield review(
				{
					...session,
					kind: "sandbox",
					requestId: request.requestId,
					title: request.toolName,
					message: request.message,
					scope: request.capability,
					target: request.resolvedTarget,
					details: JSON.stringify(
						{ target: request.target, grantRoot: request.grantRoot, command: request.command },
						null,
						2,
					),
				},
				request.sensitive,
			);
		}
		for (const request of this.mcp.listPending()) {
			const session = lookup(request.sessionId);
			if (!session) continue;
			yield review(
				{
					...session,
					kind: "mcp",
					requestId: request.requestId,
					title: request.serverName,
					message: request.message,
					fields: request.mode === "form" ? request.fields : undefined,
				},
				request.mode !== "form" || request.fields.some((field) => /token|passwd|验证码/i.test(field.key)),
			);
		}
		for (const request of this.actions.listPending()) {
			if (request.expiresAt <= Date.now()) continue;
			yield review(
				{
					kind: "action",
					requestId: request.approvalId,
					title: request.title,
					message: request.summary,
					target: request.actionId,
					scope: request.permission,
					expiresAt: request.expiresAt,
					details: JSON.stringify(request.input, null, 2),
				},
				!REVIEWABLE_ACTIONS.has(request.actionId),
			);
		}
	}

	list(lookup: SessionLookup, offset: unknown = 0): RemoteResponsePayloads["approval.list"] {
		if (typeof offset !== "number" || !Number.isSafeInteger(offset) || offset < 0) {
			throw new RemoteOperationError("invalid_frame", "Invalid inbox offset");
		}
		let index = 0;
		const items: RemoteApproval[] = [];
		for (const item of this.pending(lookup)) {
			if (index++ < offset) continue;
			if (items.length === PAGE_SIZE) return { items, nextOffset: offset + items.length };
			items.push(item);
		}
		return { items };
	}

	respond(
		lookup: SessionLookup,
		sessionId: string | undefined,
		payload: Record<string, unknown>,
	): RemoteResponsePayloads["approval.respond"] {
		const { requestId, kind, decision, content } = payload;
		if (
			typeof requestId !== "string" ||
			!requestId ||
			(decision !== "deny" && decision !== "allow_once") ||
			(kind !== "sandbox" && kind !== "mcp" && kind !== "action") ||
			Object.keys(payload).some((key) => !["requestId", "kind", "decision", "content"].includes(key)) ||
			(content !== undefined && (kind !== "mcp" || decision !== "allow_once" || !formContent(content)))
		) {
			throw new RemoteOperationError("invalid_frame", "Invalid approval answer");
		}
		for (const item of this.pending(lookup)) {
			if (item.kind !== kind || item.requestId !== requestId || item.sessionId !== sessionId) continue;
			if (item.desktopOnly) throw new RemoteOperationError("forbidden", "Requires approval on the desktop");
			const accepted = decision === "allow_once";
			if (kind === "action") {
				if (this.actions.respond(requestId, accepted)) return { responded: true };
				break;
			}
			const result =
				kind === "sandbox"
					? this.sandbox.respond(requestId, decision)
					: this.mcp.respond(
							requestId,
							accepted ? { action: "accept", content: content ?? {} } : { action: "decline" },
						);
			if (result === "invalid") throw new RemoteOperationError("invalid_frame", "Check the form fields");
			if (result === "accepted") return { responded: true };
			break;
		}
		throw new RemoteOperationError("not_found", "Approval is no longer pending");
	}
}
