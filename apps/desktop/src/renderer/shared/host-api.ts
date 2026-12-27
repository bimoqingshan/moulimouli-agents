import type { DesktopApi } from "@preload/api";
import { wrapHostApiConfigCache } from "./lib/config-cache";

function bindHostAccess(value: unknown, hostAccessToken: string | undefined, owner?: object): unknown {
	if (hostAccessToken === undefined) return value;
	if (typeof value === "function") {
		return (...args: unknown[]) =>
			Reflect.apply(value as (...fnArgs: unknown[]) => unknown, owner, [hostAccessToken, ...args]);
	}
	if (Array.isArray(value)) return value.map((item) => bindHostAccess(item, hostAccessToken, value));
	if (value === null || typeof value !== "object") return value;

	const facade: Record<string, unknown> = {};
	for (const [key, nestedValue] of Object.entries(value)) {
		facade[key] = bindHostAccess(nestedValue, hostAccessToken, value);
	}
	return facade;
}

export function createHostApi(rawApi: DesktopApi | undefined): DesktopApi | undefined {
	if (!rawApi || typeof rawApi !== "object") return undefined;
	const hostAccessToken = rawApi.hostAccess?.claim();
	return wrapHostApiConfigCache(bindHostAccess(rawApi, hostAccessToken) as DesktopApi);
}

export const hostApi = createHostApi(typeof window === "undefined" ? undefined : window.astravia) as DesktopApi;
