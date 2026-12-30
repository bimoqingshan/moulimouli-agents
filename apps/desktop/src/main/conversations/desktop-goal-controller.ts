import {
	CODING_AGENT_GOAL_CLEAR,
	CODING_AGENT_GOAL_CREATE,
	CODING_AGENT_GOAL_STATE_READ,
	CODING_AGENT_GOAL_UPDATE,
	type CodingAgentGoalSnapshot,
	type CodingAgentGoalState,
} from "@astravia/coding-agent/session-extensions";
import type { RuntimeHost } from "@astravia/runtime-core";

type GoalRuntimeHost = Pick<RuntimeHost, "abort" | "continue" | "getState" | "invokeSessionExtension">;

/** Desktop 用户动作的唯一编排点；IPC 只校验并转发。 */
export class DesktopGoalController {
	constructor(private readonly runtime: GoalRuntimeHost) {}

	read(sessionId: string): Promise<CodingAgentGoalSnapshot> {
		return this.runtime.invokeSessionExtension(sessionId, CODING_AGENT_GOAL_STATE_READ, undefined);
	}

	async start(sessionId: string, objective: string): Promise<CodingAgentGoalState> {
		const { goal, completion } = await this.begin(sessionId, { action: "start", objective });
		await completion;
		return goal;
	}

	/** Remote callers acknowledge persistence immediately. IPC still awaits the turn. */
	async begin(
		sessionId: string,
		command: { action: "start"; objective: string } | { action: "resume"; goalId: string },
	) {
		const goal =
			command.action === "start"
				? await this.runtime.invokeSessionExtension(sessionId, CODING_AGENT_GOAL_CREATE, {
						objective: command.objective,
					})
				: await this.runtime.invokeSessionExtension(sessionId, CODING_AGENT_GOAL_UPDATE, {
						goalId: command.goalId,
						status: "active",
					});
		return { goal, completion: this.continueGoal(sessionId, goal.goalId, command.action) };
	}

	private async continueGoal(sessionId: string, goalId: string, action: "start" | "resume"): Promise<void> {
		try {
			if (action === "resume" || !this.runtime.getState(sessionId).isStreaming)
				await this.runtime.continue(sessionId);
		} catch (error) {
			// The user may have paused or removed the goal while the turn was running.
			await this.runtime
				.invokeSessionExtension(sessionId, CODING_AGENT_GOAL_UPDATE, {
					goalId,
					status: "paused",
					statusDetail: action === "start" ? "The session could not start" : "The session could not resume",
				})
				.catch(() => undefined);
			throw error;
		}
	}

	async pause(sessionId: string, goalId: string): Promise<CodingAgentGoalState> {
		const goal = await this.runtime.invokeSessionExtension(sessionId, CODING_AGENT_GOAL_UPDATE, {
			goalId,
			status: "paused",
		});
		if (this.runtime.getState(sessionId).isStreaming) await this.runtime.abort(sessionId);
		return goal;
	}

	async resume(sessionId: string, goalId: string): Promise<CodingAgentGoalState> {
		const { goal, completion } = await this.begin(sessionId, { action: "resume", goalId });
		await completion;
		return goal;
	}

	async clear(sessionId: string, goalId: string): Promise<null> {
		const result = await this.runtime.invokeSessionExtension(sessionId, CODING_AGENT_GOAL_CLEAR, { goalId });
		if (this.runtime.getState(sessionId).isStreaming) await this.runtime.abort(sessionId);
		return result;
	}
}
