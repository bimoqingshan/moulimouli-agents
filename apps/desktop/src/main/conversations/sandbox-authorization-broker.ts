import type {
	CodingAgentSandboxAuthorizationDecision,
	CodingAgentSandboxAuthorizationFunctionRequest,
} from "@astravia/coding-agent/function-extensions";

import { DesktopInteractionBroker } from "./desktop-interaction-broker.js";

export class DesktopSandboxAuthorizationBroker extends DesktopInteractionBroker<
	CodingAgentSandboxAuthorizationFunctionRequest,
	CodingAgentSandboxAuthorizationDecision
> {
	constructor() {
		super("deny");
	}

	readonly handle = (request: CodingAgentSandboxAuthorizationFunctionRequest, signal?: AbortSignal) =>
		this.waitFor(request, signal);
}

const sharedSandboxAuthorizationBroker = new DesktopSandboxAuthorizationBroker();

export function getDesktopSandboxAuthorizationBroker(): DesktopSandboxAuthorizationBroker {
	return sharedSandboxAuthorizationBroker;
}
