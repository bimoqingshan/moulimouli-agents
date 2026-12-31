import type { RemoteModelOption } from "./api.js";

type IntegrationKind = "plugin" | "mcp" | "provider";
export interface RemoteIntegrationItem {
	readonly kind: IntegrationKind;
	readonly id: string;
	readonly name: string;
	readonly enabled: boolean;
	readonly editable: boolean;
	readonly removable: boolean;
	readonly toggleable: boolean;
	readonly urlEditable?: boolean;
	readonly type?: string;
	readonly version?: string;
	readonly startupTimeout?: number;
	readonly models?: readonly string[];
	readonly defaultModel?: string;
}

/** Existing URLs and all credentials stay on the host. Edits without a URL retain the current endpoint. */
export type RemoteIntegrationRequest =
	| { readonly action: "list" }
	| { readonly action: "configure"; readonly kind: IntegrationKind; readonly id?: string }
	| ({ readonly revision: string } & (
			| { readonly action: "installPlugin" }
			| {
					readonly action: "setEnabled";
					readonly kind: IntegrationKind;
					readonly id: string;
					readonly enabled: boolean;
			  }
			| { readonly action: "test" | "remove"; readonly kind: IntegrationKind; readonly id: string }
			| { readonly action: "setDefault"; readonly id: string; readonly model: string }
			| {
					readonly action: "saveMcp";
					readonly create: boolean;
					readonly id: string;
					readonly type: "http" | "sse";
					readonly url?: string;
					/** Milliseconds. */
					readonly startupTimeout: number;
			  }
			| {
					readonly action: "saveProvider";
					readonly create: boolean;
					readonly id: string;
					readonly name: string;
					readonly api: "openai-completions" | "openai-responses" | "anthropic-messages";
					readonly url?: string;
					readonly models: readonly string[];
			  }
	  ));

export type RemoteIntegrationResult =
	| { readonly status: "ready"; readonly revision: string; readonly items: readonly RemoteIntegrationItem[] }
	| { readonly status: "tested"; readonly ok: boolean; readonly toolCount?: number }
	| { readonly status: "changed" | "cancelled" | "conflict" | "failed" };

interface KnowledgeOptions {
	readonly enabled: boolean;
	readonly intervalMinutes: number;
	readonly concurrency: number;
	readonly modelKey: string;
	readonly reasoningLevel: string;
}
export interface RemoteKnowledgeSettings extends KnowledgeOptions {
	readonly revision: string;
	readonly models: readonly RemoteModelOption[];
}
export type RemoteKnowledgeSettingsRequest =
	| { readonly action: "get" }
	| { readonly action: "test"; readonly modelKey: string }
	| ({ readonly action: "save"; readonly revision: string } & KnowledgeOptions);

export type RemoteKnowledgeSettingsResult =
	| { readonly status: "ready" | "saved"; readonly settings: RemoteKnowledgeSettings }
	| { readonly status: "tested"; readonly ok: boolean }
	| { readonly status: "conflict" | "cancelled" };

interface AutomationDelivery {
	readonly id: string;
	readonly updatedAt: number;
	readonly notifyClaw: boolean;
	readonly notification: {
		readonly webhookIds: readonly string[];
		readonly when: "always" | "success" | "failure";
		readonly template: string;
	} | null;
}
export interface RemoteAutomationNotifications extends AutomationDelivery {
	readonly webhooks: readonly { readonly id: string; readonly name: string; readonly enabled: boolean }[];
}
export type RemoteAutomationNotificationsRequest =
	| { readonly action: "get"; readonly id: string }
	| ({ readonly action: "save" } & AutomationDelivery);

export type RemoteAutomationNotificationsResult =
	| { readonly status: "ready" | "saved"; readonly settings: RemoteAutomationNotifications }
	| { readonly status: "conflict" | "cancelled" };
