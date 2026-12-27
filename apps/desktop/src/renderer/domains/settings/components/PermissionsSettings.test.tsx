// @vitest-environment jsdom
import type { PermissionsSnapshot } from "@preload/api";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import zhSettings from "../../../../shared/i18n/locales/zh/settings.json";

vi.mock("react-i18next", () => ({
	useTranslation: () => ({
		t: (key: keyof typeof zhSettings) => zhSettings[key] ?? key,
	}),
}));

const { PermissionsSettings } = await import("./PermissionsSettings.js");

function makeSnapshot(overrides: Partial<PermissionsSnapshot> = {}): PermissionsSnapshot {
	return {
		fullDiskAccess: "granted",
		accessibility: "denied",
		screenRecording: "denied",
		notifications: "unknown",
		...overrides,
	};
}

function stubBridge(options: {
	checkAll: () => Promise<PermissionsSnapshot>;
	openPane?: () => Promise<void>;
	resetHelper?: () => Promise<PermissionsSnapshot>;
	openOnboarding?: () => Promise<void>;
}) {
	const checkAll = vi.fn(options.checkAll);
	const openPane = vi.fn(options.openPane ?? (async () => undefined));
	const resetHelper = vi.fn(options.resetHelper ?? (async () => makeSnapshot()));
	const openOnboarding = vi.fn(options.openOnboarding ?? (async () => undefined));

	vi.stubGlobal("astravia", {
		permissions: {
			checkAll,
			openPane,
			resetHelper,
		},
		appshot: {
			openOnboarding,
		},
	});

	return { checkAll, openPane, resetHelper, openOnboarding };
}

describe("PermissionsSettings", () => {
	beforeEach(() => {
		vi.stubGlobal("astravia", undefined);
		Object.defineProperty(document, "visibilityState", {
			configurable: true,
			value: "visible",
		});
	});

	afterEach(() => {
		cleanup();
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it("shows permission descriptions naming MouliMouli Computer Use and recovery card when denied", async () => {
		stubBridge({ checkAll: async () => makeSnapshot() });

		render(<PermissionsSettings />);

		await waitFor(() => expect(screen.getByText(zhSettings.permHelperRecoveryTitle)).toBeTruthy());
		expect(screen.getByText(zhSettings.permAccessibilityDesc)).toBeTruthy();
		expect(screen.getByText(zhSettings.permScreenRecordingDesc)).toBeTruthy();
		expect(screen.getByText(zhSettings.permAccessibilityDesc).textContent).toContain("MouliMouli Computer Use");
		expect(screen.getByText(zhSettings.permScreenRecordingDesc).textContent).toContain("MouliMouli Computer Use");
	});

	it("resets stale helper permissions, displays confirmation notice, and opens the onboarding guide", async () => {
		const bridge = stubBridge({
			checkAll: async () => makeSnapshot(),
			resetHelper: async () => makeSnapshot({ accessibility: "denied", screenRecording: "denied" }),
		});

		render(<PermissionsSettings />);
		await waitFor(() => expect(screen.getByRole("button", { name: zhSettings.permHelperReset })).toBeTruthy());

		fireEvent.click(screen.getByRole("button", { name: zhSettings.permHelperReset }));
		await waitFor(() => expect(bridge.resetHelper).toHaveBeenCalledTimes(1));
		await waitFor(() => expect(screen.getByText(zhSettings.permHelperResetDone)).toBeTruthy());

		fireEvent.click(screen.getByRole("button", { name: zhSettings.appshotSetupPermissions }));
		await waitFor(() => expect(bridge.openOnboarding).toHaveBeenCalledTimes(1));
	});

	it("polls while visible and hides the recovery card once both helper permissions are granted", async () => {
		vi.useFakeTimers();
		let current = makeSnapshot();
		const bridge = stubBridge({
			checkAll: async () => current,
		});

		render(<PermissionsSettings />);
		await act(async () => {
			await Promise.resolve();
		});

		expect(bridge.checkAll).toHaveBeenCalledTimes(1);
		expect(screen.getByText(zhSettings.permHelperRecoveryTitle)).toBeTruthy();

		current = makeSnapshot({ accessibility: "granted", screenRecording: "granted" });
		await act(async () => {
			await vi.advanceTimersByTimeAsync(1500);
		});

		expect(bridge.checkAll).toHaveBeenCalledTimes(2);
		expect(screen.queryByText(zhSettings.permHelperRecoveryTitle)).toBeNull();
	});
});
