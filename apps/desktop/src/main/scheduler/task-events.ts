import type { AutomationTaskEvent } from "../../shared/automation.js";
import type { SchedulerService } from "./scheduler-service.js";

type Listener = (event: AutomationTaskEvent) => void;

const listeners = new Set<Listener>();

/** Edits originate in the service. Runs and missed records also occur without a renderer. */
export function onTaskEvent(service: Pick<SchedulerService, "onTasksChanged">, listener: Listener): () => void {
	const stop = service.onTasksChanged(() => listener({ type: "tasks.changed" }));
	listeners.add(listener);
	return () => {
		stop();
		listeners.delete(listener);
	};
}

export function emitTaskEvent(event: AutomationTaskEvent): void {
	for (const listener of listeners) listener(event);
}
