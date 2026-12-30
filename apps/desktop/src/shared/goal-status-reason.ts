/** Stable codes for the built-in runtime explanations. Custom goal text is shown verbatim. */
export type GoalStatusReason =
	| "executionFailed"
	| "noProgress"
	| "restored"
	| "sessionResumeFailed"
	| "sessionStartFailed";

const REASONS = new Map<string, GoalStatusReason>([
	["Restored after the session stopped; resume explicitly to continue", "restored"],
	["Execution failed for three consecutive goal turns; review the failure before resuming", "executionFailed"],
	[
		"No observable progress was produced for three consecutive goal continuations; review the goal before resuming",
		"noProgress",
	],
	["The session could not start", "sessionStartFailed"],
	["The session could not resume", "sessionResumeFailed"],
] as const);

export function goalStatusReason(detail: string | undefined): GoalStatusReason | undefined {
	return detail ? REASONS.get(detail.trim()) : undefined;
}
