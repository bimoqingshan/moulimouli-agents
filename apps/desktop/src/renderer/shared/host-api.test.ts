// @vitest-environment jsdom
import type { DesktopApi } from "@preload/api";
import { afterEach, describe, expect, it, vi } from "vitest";
import { createHostAccessGate } from "../../preload/host-access.js";

const originalAstravia = Object.getOwnPropertyDescriptor(window, "astravia");

function restoreWindowAstravia(): void {
	if (originalAstravia) {
		Object.defineProperty(window, "astravia", originalAstravia);
	} else {
		delete (window as unknown as { astravia?: unknown }).astravia;
	}
}

afterEach(() => {
	restoreWindowAstravia();
	vi.resetModules();
});

describe("host-api", () => {
	it("returns undefined without throwing when window.astravia is absent", async () => {
		delete (window as unknown as { astravia?: unknown }).astravia;
		vi.resetModules();

		const mod = await import("./host-api.js");
		expect(mod.hostApi).toBeUndefined();
		expect(mod.createHostApi(undefined)).toBeUndefined();
	});

	it("claims the host access token once, binds protected methods, and caches config.get()", async () => {
		let getCalls = 0;
		const configSnapshot = { schemaVersion: 1, projects: [], archivedProjects: [], workspacePath: "/ws" };
		const gate = createHostAccessGate({
			config: {
				get: async () => {
					getCalls += 1;
					return configSnapshot;
				},
			},
		});
		Object.defineProperty(window, "astravia", {
			configurable: true,
			value: {
				...gate.api,
				hostAccess: gate.hostAccess,
			} as unknown as DesktopApi,
		});
		vi.resetModules();

		const { hostApi } = await import("./host-api.js");
		expect(hostApi).toBeDefined();
		expect(await hostApi.config.get()).toEqual(configSnapshot);
		expect(await hostApi.config.get()).toEqual(configSnapshot);
		expect(getCalls).toBe(1);
		expect(() => gate.hostAccess.claim()).toThrow("already been claimed");
	});
});
