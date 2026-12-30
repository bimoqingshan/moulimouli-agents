import type { RemoteCapabilities } from "@astravia/remote-control";

/**
 * What this desktop tells every phone in its handshake, on the LAN and through
 * the relay alike. Older desktops drop the link on unknown methods, so phones
 * negotiate file access (ADR-0139), editing and Git review (ADR-0224), search and queues (ADR-0223);
 * likewise `screen.subscribe` only when `screen` is set (ADR-0140), and
 * `tool.result` only when `toolResult` is set, `action.run` only when `actions` is set, and
 * `plugin.views`, `plugin.asset`, `tool.call` and `plugin.call` only when `pluginViews` is set (ADR-0173).
 */
export const DESKTOP_REMOTE_CAPABILITIES: RemoteCapabilities = {
	chat: true,
	sessionRead: true,
	fileRead: true,
	fileWrite: true,
	projectManagement: true,
	fileReferences: true,
	goalMode: true,
	knowledgeBatch: true,
	queueAttachments: true,
	automationAbort: true,
	knowledgeRecords: true,
	messageDeletion: true,
	sessionTimeline: true,
	sessionExport: true,
	automationBinding: true,
	sessionAgents: true,
	automationModels: true,
	automationCalendar: true,
	automationAgents: true,
	automationDedicated: true,
	automationLatest: true,
	automationRetarget: true,
	automationEvents: true,
	automationProjectHistory: true,
	automationCron: true,
	taskOutput: true,
	fileManagement: true,
	messageVersions: true,
	queueEditing: true,
	teamMembers: true,
	batchCreate: true,
	automationManagement: true,
	approvals: true,
	gitDiff: true,
	screen: true,
	toolResult: true,
	actions: true,
	pluginViews: true,
	automations: true,
	memory: true,
	resources: true,
	activity: true,
	knowledge: true,
	teams: true,
	batchTasks: true,
	workspaceAdmin: true,
	chunkedUploads: true,
	sessionSearch: true,
	sessionQueue: true,
};
