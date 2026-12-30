import type {
	CodingAgentSandboxAuthorizationDecision,
	CodingAgentSandboxAuthorizationFunctionRequest,
} from "@astravia/coding-agent/function-extensions";
import { useSetAtom } from "jotai";
import { useEffect } from "react";
import { sandboxPermissionDrawerAtom } from "../shared/store/ui-atoms";

export function useSandboxApprovals(): void {
	const setDrawer = useSetAtom(sandboxPermissionDrawerAtom);
	useEffect(() => {
		const session = window.astravia.session;
		const queue: CodingAgentSandboxAuthorizationFunctionRequest[] = [];
		const showFirst = () => {
			const request = queue[0];
			if (!request) {
				setDrawer(null);
				return;
			}
			const submit = (answer: CodingAgentSandboxAuthorizationDecision) => {
				if (queue[0] !== request) return;
				void session.respondToSandboxGrant(request.requestId, answer);
				queue.shift();
				showFirst();
			};
			setDrawer({
				requestId: request.requestId,
				runtimeId: request.sessionId,
				title: request.title,
				message: request.message,
				sensitive: request.sensitive,
				onConfirm: () => submit("allow_once"),
				onCancel: () => submit("deny"),
				onAllowSession: request.sensitive ? undefined : () => submit("allow_session"),
			});
		};
		const stopRequests = session.onSandboxGrantRequest((request) => {
			if (queue.push(request) === 1) showFirst();
		});
		const stopResolved = session.onSandboxGrantResolved(({ requestId }) => {
			const index = queue.findIndex((entry) => entry.requestId === requestId);
			if (index < 0) return;
			queue.splice(index, 1);
			if (index === 0) showFirst();
		});
		return () => {
			stopRequests();
			stopResolved();
			if (queue.length) setDrawer(null);
		};
	}, [setDrawer]);
}
