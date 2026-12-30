import { type CodingAgentGoalSnapshot, isCodingAgentGoalStatus } from "@astravia/coding-agent/session-extensions";
import type { RemoteGoalAction, RemoteResponsePayloads, RemoteSessionGoal } from "@astravia/remote-control";
import { goalStatusReason } from "../../shared/goal-status-reason.js";
import type { DesktopGoalController } from "../conversations/desktop-goal-controller.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { sessionSnippet } from "./remote-transcript.js";

export type RemoteGoals = Pick<DesktopGoalController, "read" | "begin" | "pause" | "clear">;

const MAX_OBJECTIVE = 16_000;
const MAX_DETAIL = 2_000;

export function goalAction(payload: Record<string, unknown>): RemoteGoalAction {
	const { action, objective, goalId, status } = payload;
	if (action === "read") return { action };
	const validId = typeof goalId === "string" && !!goalId.trim();
	if (
		action === "start" &&
		(goalId === undefined || validId) &&
		typeof objective === "string" &&
		objective.trim() &&
		objective.trim().length <= MAX_OBJECTIVE
	)
		return { action, objective: objective.trim(), ...(goalId ? { goalId } : {}) };
	if (
		(action === "pause" || action === "resume" || action === "clear") &&
		validId &&
		typeof status === "string" &&
		isCodingAgentGoalStatus(status)
	)
		return { action, goalId, status };
	throw new RemoteOperationError("invalid_frame", "Invalid goal command");
}

export function presentGoal(goal: CodingAgentGoalSnapshot): RemoteSessionGoal | null {
	if (!goal) return null;
	const { goalId, objective, status, statusDetail, tokensUsed, timeUsedSeconds, continuationCount } = goal;
	const reason = goalStatusReason(statusDetail);
	return {
		goalId,
		objective: sessionSnippet(objective, MAX_OBJECTIVE),
		status,
		tokensUsed,
		timeUsedSeconds,
		continuationCount,
		...(reason ? { reason } : statusDetail ? { detail: sessionSnippet(statusDetail, MAX_DETAIL) } : {}),
		...(objective.length > MAX_OBJECTIVE || (statusDetail?.length ?? 0) > MAX_DETAIL ? { truncated: true } : {}),
	};
}

export async function applyGoal(
	controller: RemoteGoals,
	sessionId: string,
	action: RemoteGoalAction,
	isBusy: () => boolean,
	onFailure: () => void,
): Promise<RemoteResponsePayloads["session.goal"]> {
	const current = await controller.read(sessionId);
	if (action.action === "read") return { status: "ok", goal: presentGoal(current) };
	const conflict = { status: "conflict", goal: presentGoal(current) } as const;
	if (current?.goalId !== action.goalId) return conflict;
	if (action.action === "start") {
		if (current && current.status !== "complete") return conflict;
	} else {
		if (!current || current.status !== action.status) return conflict;
		if (action.action === "pause" && current.status !== "active") return conflict;
		if (action.action === "resume" && (current.status === "active" || current.status === "complete")) return conflict;
	}
	// Pausing or clearing a running goal needs to reach abort even when the turn is busy.
	if (!(current?.status === "active" && (action.action === "pause" || action.action === "clear")) && isBusy())
		return { status: "busy" };
	if (action.action === "clear") return { status: "ok", goal: await controller.clear(sessionId, action.goalId) };
	if (action.action === "pause")
		return { status: "ok", goal: presentGoal(await controller.pause(sessionId, action.goalId)) };
	const { goal, completion } = await controller.begin(
		sessionId,
		action.action === "start" ? action : { action: "resume", goalId: action.goalId },
	);
	void completion.catch(onFailure);
	return { status: "ok", goal: presentGoal(goal) };
}
