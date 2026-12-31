// @vitest-environment jsdom
import { EventEmitter } from "node:events";
import { renderHook } from "@testing-library/react";
import type { IpcRenderer } from "electron";
import { afterEach, expect, it, vi } from "vitest";
import { createNotificationApi } from "../../preload/apis/notification.js";
import { useNotificationNavigation } from "./useNotificationNavigation";

afterEach(() => vi.unstubAllGlobals());

it("routes paired integrations through the existing notification bridge without accepting arbitrary paths", () => {
	const ipc = new EventEmitter();
	const send = (payload: unknown) => ipc.emit("astravia:notification:navigate", {}, payload);
	vi.stubGlobal("astravia", createNotificationApi(ipc as unknown as IpcRenderer));
	const navigate = vi.fn(async () => {});
	const open = vi.fn(async () => {});
	const { unmount } = renderHook(() => useNotificationNavigation(open, navigate));
	send({ type: "integration-settings", kind: "mcp", id: "web" });
	expect(navigate).toHaveBeenLastCalledWith({ to: "/abilities", search: { scope: "mine", detail: "mcp:web" } });
	send({ type: "integration-settings", kind: "plugin", id: "notes" });
	expect(navigate).toHaveBeenLastCalledWith({ to: "/abilities", search: { scope: "mine", detail: "plugin:notes" } });
	send({ type: "integration-settings", kind: "mcp" });
	expect(navigate).toHaveBeenLastCalledWith({ to: "/abilities", search: { scope: "mine" } });
	send({ type: "integration-settings", kind: "provider", id: "work" });
	expect(navigate).toHaveBeenLastCalledWith({
		to: "/settings/$tab",
		params: { tab: "models" },
		search: { section: "models-providers" },
	});
	navigate.mockClear();
	send({ type: "integration-settings", kind: "https://example.test" });
	expect(navigate).not.toHaveBeenCalled();
	send({ type: "remote-settings" });
	expect(navigate).toHaveBeenCalledWith({ to: "/settings/$tab", params: { tab: "remote" } });
	send({ type: "agent-question-pending", cwd: "/project", sessionPath: "session" });
	expect(open).toHaveBeenCalledWith("/project", "session");
	unmount();
	expect(send({ type: "integration-settings", kind: "plugin" })).toBe(false);
});
