import type { CodingAgentSubagentSnapshot } from "@astravia/coding-agent/session-extensions";
import type { RemoteSessionDiagnostics } from "@astravia/remote-control";
import type { HistoryEntry } from "@astravia/runtime-core";

const LIMIT = 100;
function label(value: string) {
	return value.slice(0, 160).replace(/[\uD800-\uDBFF]$/, "");
}

/** Metadata only: never copy the raw request, tool arguments, results or workflow files. */
export function sessionDiagnostics(
	history: readonly HistoryEntry[],
	agents: readonly CodingAgentSubagentSnapshot[] | undefined,
): RemoteSessionDiagnostics {
	const requests: RemoteSessionDiagnostics["requests"][number][] = [];
	const tools: RemoteSessionDiagnostics["tools"][number][] = [];
	const results = new Map<string, { at: number; error: boolean }>();
	let requestCount = 0;
	let toolCount = 0;
	// Walking the current branch backwards keeps the latest rows and pairs the nearest result with its call.
	for (let index = history.length - 1; index >= 0; index--) {
		const entry = history[index]!;
		if (entry.type !== "message") continue;
		const { message } = entry;
		if (message.role === "toolResult" && tools.length < LIMIT) {
			results.set(message.toolCallId, { at: message.timestamp, error: message.isError });
			continue;
		}
		if (message.role !== "assistant") continue;
		requestCount++;
		if (requests.length < LIMIT) {
			const { usage, provider, model, stopReason, timestamp } = message;
			requests.push({
				at: timestamp,
				provider: label(provider),
				model: label(model),
				stopReason,
				inputTokens: usage.input,
				outputTokens: usage.output,
				cacheRead: usage.cacheRead,
				cacheWrite: usage.cacheWrite,
			});
		}
		for (let i = message.content.length - 1; i >= 0; i--) {
			const part = message.content[i]!;
			if (part.type !== "toolCall") continue;
			toolCount++;
			if (tools.length === LIMIT) continue;
			const result = results.get(part.id);
			results.delete(part.id);
			tools.push({
				id: label(part.id),
				name: label(part.name),
				at: message.timestamp,
				status: result ? (result.error ? "error" : "ok") : "pending",
				...(result && result.at >= message.timestamp ? { durationMs: result.at - message.timestamp } : {}),
			});
		}
	}
	const workflows = agents?.filter((task) => task.agentType === "workflow").sort((a, b) => b.startedAt - a.startedAt);
	return {
		requests,
		tools,
		requestCount,
		toolCount,
		workflowsAvailable: agents !== undefined,
		workflowCount: workflows?.length ?? 0,
		workflows:
			workflows?.slice(0, LIMIT).map((task) => ({
				id: task.id,
				title: label(task.title?.trim() || task.taskName),
				status: task.status,
				...(task.todoProgress ? { done: task.todoProgress.done, total: task.todoProgress.total } : {}),
			})) ?? [],
	};
}
