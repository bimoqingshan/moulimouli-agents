// @vitest-environment jsdom
import type { CodingAgentSandboxAuthorizationFunctionRequest } from "@astravia/coding-agent/function-extensions";
import { act, renderHook } from "@testing-library/react";
import { useAtomValue } from "jotai";
import { expect, it, vi } from "vitest";
import { sandboxPermissionDrawerAtom } from "../shared/store/ui-atoms";
import { useSandboxApprovals } from "./useSandboxApprovals";

it("drops queued and visible decisions handled elsewhere and ignores stale clicks", () => {
	let show!: (request: CodingAgentSandboxAuthorizationFunctionRequest) => void;
	let close!: (event: { requestId: string }) => void;
	const respondToSandboxGrant = vi.fn();
	vi.stubGlobal("astravia", { session: {
		onSandboxGrantRequest: (fn: typeof show) => { show = fn; return vi.fn(); },
		onSandboxGrantResolved: (fn: typeof close) => { close = fn; return vi.fn(); },
		respondToSandboxGrant,
	} });
	const hook = renderHook(() => {
		useSandboxApprovals();
		return useAtomValue(sandboxPermissionDrawerAtom);
	});
	try {
		act(() => {
			for (const requestId of ["a", "b", "c"]) show({ requestId, sessionId: "s", toolName: "write",
				capability: "file.write", target: "file", resolvedTarget: "/file", title: "Grant", message: "Write", sensitive: false });
		});
		const first = hook.result.current;
		expect(first?.requestId).toBe("a");
		act(() => { close({ requestId: "b" }); close({ requestId: "a" }); first?.onConfirm(); });
		expect(hook.result.current?.requestId).toBe("c");
		expect(respondToSandboxGrant).not.toHaveBeenCalled();
		act(() => hook.result.current?.onCancel());
		expect(respondToSandboxGrant).toHaveBeenCalledWith("c", "deny");
		expect(hook.result.current).toBeNull();
	} finally {
		hook.unmount();
		vi.unstubAllGlobals();
	}
});
