import type { useNavigate } from "@tanstack/react-router";
import { useEffect } from "react";

export function useNotificationNavigation(
	openSession: (cwd: string, path: string) => Promise<void>,
	navigate: ReturnType<typeof useNavigate>,
) {
	useEffect(
		() =>
			window.astravia.notification.onNavigate((payload) => {
				switch (payload.type) {
					case "agent-turn-complete":
					case "agent-question-pending":
						void openSession(payload.cwd, payload.sessionPath);
						break;
					case "remote-settings":
						void navigate({ to: "/settings/$tab", params: { tab: "remote" } });
						break;
					case "integration-settings":
						if (payload.kind === "provider") {
							void navigate({
								to: "/settings/$tab",
								params: { tab: "models" },
								search: { section: "models-providers" },
							});
						} else if (payload.kind === "mcp" || payload.kind === "plugin") {
							void navigate({
								to: "/abilities",
								search: { scope: "mine", ...(payload.id ? { detail: `${payload.kind}:${payload.id}` } : {}) },
							});
						}
						break;
				}
			}),
		[openSession, navigate],
	);
}
