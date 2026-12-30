import { type GoalStatusReason, goalStatusReason } from "../../../../shared/goal-status-reason.js";

export type GoalStatusDetailKey = `goalMode.statusDetail.${GoalStatusReason}`;

/** 已知原因返回 i18n 键，未知返回 undefined，由调用方回落到原文。 */
export function goalStatusDetailKey(detail: string | undefined): GoalStatusDetailKey | undefined {
	const reason = goalStatusReason(detail);
	return reason ? `goalMode.statusDetail.${reason}` : undefined;
}
