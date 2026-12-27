// @vitest-environment jsdom
import { activeSessionAtom, SELECTED_MODEL_STORAGE_KEY, selectedModelAtom } from "@shared/store/atoms";
import { localModelsConfigAtom, remoteProvidersAtom, remoteProvidersLoadedAtom } from "@shared/store/model-catalog-atoms";
import { dismissToast, toastsAtom } from "@shared/store/toast-atoms";
import { act, renderHook } from "@testing-library/react";
import { getDefaultStore } from "jotai";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useNewSessionModelDefault } from "./useNewSessionModelDefault";

const translate = (key: string, params?: Record<string, string>): string =>
	params
		? `${key}${Object.entries(params)
				.map(([name, value]) => ` ${name}=${value}`)
				.join("")}`
		: key;

vi.mock("react-i18next", () => ({
	useTranslation: () => ({ t: translate }),
}));

const models = {
	providers: { local: { models: [{ id: "first" }, { id: "second" }] } },
};

beforeEach(() => {
	vi.useFakeTimers();
	vi.stubEnv("ASTRAVIA_CLOUD_ENABLED", "");
	localStorage.clear();
	const store = getDefaultStore();
	for (const toast of store.get(toastsAtom)) dismissToast(toast.id);
	store.set(toastsAtom, []);
	store.set(activeSessionAtom, null);
	store.set(selectedModelAtom, null);
	store.set(localModelsConfigAtom, null);
	store.set(remoteProvidersAtom, {});
	store.set(remoteProvidersLoadedAtom, false);
});

afterEach(() => {
	const store = getDefaultStore();
	for (const toast of store.get(toastsAtom)) dismissToast(toast.id);
	store.set(toastsAtom, []);
	vi.useRealTimers();
	vi.unstubAllEnvs();
});

describe("new session model initialization", () => {
	it("uses the fixed model after the catalog loads and leaves a later composer choice alone", () => {
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, "local/second");
		const store = getDefaultStore();
		renderHook(({ enabled }: { enabled: boolean }) => useNewSessionModelDefault(enabled), {
			initialProps: { enabled: true },
		});

		act(() => store.set(localModelsConfigAtom, { ...models, defaultModel: "local/first" }));
		expect(store.get(selectedModelAtom)).toBe("local/first");

		act(() => store.set(selectedModelAtom, "local/second"));
		act(() => store.set(localModelsConfigAtom, { ...models, defaultModel: "local/first" }));
		expect(store.get(selectedModelAtom)).toBe("local/second");
		expect(localStorage.getItem(SELECTED_MODEL_STORAGE_KEY)).toBe("local/second");
	});

	it("resolves a fallback when the remembered model was removed and shows the reason", () => {
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, "old/gone");
		const store = getDefaultStore();
		renderHook(() => useNewSessionModelDefault(true));

		act(() => store.set(localModelsConfigAtom, models));

		expect(store.get(selectedModelAtom)).toBe("local/first");
		const toast = store.get(toastsAtom).at(-1);
		expect(toast).toMatchObject({ variant: "info" });
		expect(toast?.message).toContain("old/gone");
		expect(toast?.message).toContain("local/first");

		act(() => {
			vi.advanceTimersByTime(4000);
		});
		expect(store.get(toastsAtom)).toEqual([]);
	});

	it("restores the previous session model when leaving the ordinary chat target", () => {
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, "local/second");
		const store = getDefaultStore();
		store.set(activeSessionAtom, { cwd: "/workspace", runtimeId: "runtime", sessionPath: "/sessions/current.jsonl" });
		store.set(selectedModelAtom, "local/second");
		const { rerender } = renderHook(({ enabled }: { enabled: boolean }) => useNewSessionModelDefault(enabled), {
			initialProps: { enabled: true },
		});

		act(() => store.set(localModelsConfigAtom, { ...models, defaultModel: "local/first" }));
		expect(store.get(selectedModelAtom)).toBe("local/first");

		rerender({ enabled: false });
		expect(store.get(selectedModelAtom)).toBe("local/second");

		rerender({ enabled: true });
		expect(store.get(selectedModelAtom)).toBe("local/first");
	});

	it("keeps a manual composer choice when switching targets", () => {
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, "local/second");
		const store = getDefaultStore();
		store.set(activeSessionAtom, { cwd: "/workspace", runtimeId: "runtime", sessionPath: "/sessions/current.jsonl" });
		store.set(selectedModelAtom, "local/second");
		const { rerender } = renderHook(({ enabled }: { enabled: boolean }) => useNewSessionModelDefault(enabled), {
			initialProps: { enabled: true },
		});

		act(() => store.set(localModelsConfigAtom, { ...models, defaultModel: "local/first" }));
		act(() => store.set(selectedModelAtom, "local/second"));
		rerender({ enabled: false });
		expect(store.get(selectedModelAtom)).toBe("local/second");

		rerender({ enabled: true });
		expect(store.get(selectedModelAtom)).toBe("local/second");
	});

	it("waits for remote providers on cloud cold start before declaring a remembered cloud model unavailable", () => {
		vi.stubEnv("ASTRAVIA_CLOUD_ENABLED", "true");
		const cloudModel = "moulimouli-cloud/deepseek-v4.1-flash-1214";
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, cloudModel);
		const store = getDefaultStore();
		store.set(selectedModelAtom, cloudModel);
		renderHook(() => useNewSessionModelDefault(true));

		act(() => store.set(localModelsConfigAtom, { providers: {} }));
		expect(store.get(selectedModelAtom)).toBe(cloudModel);
		expect(store.get(toastsAtom)).toEqual([]);

		act(() => {
			store.set(remoteProvidersAtom, {
				"moulimouli-cloud": { models: [{ id: "deepseek-v4.1-flash-1214" }] },
			});
			store.set(remoteProvidersLoadedAtom, true);
		});
		expect(store.get(selectedModelAtom)).toBe(cloudModel);
		expect(store.get(toastsAtom)).toEqual([]);
	});

	it("falls back and shows a toast only after remote providers finish loading when a cloud model is truly gone", () => {
		vi.stubEnv("ASTRAVIA_CLOUD_ENABLED", "true");
		const cloudModel = "moulimouli-cloud/removed-model";
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, cloudModel);
		const store = getDefaultStore();
		store.set(selectedModelAtom, cloudModel);
		renderHook(() => useNewSessionModelDefault(true));

		act(() => store.set(localModelsConfigAtom, { providers: {} }));
		expect(store.get(selectedModelAtom)).toBe(cloudModel);
		expect(store.get(toastsAtom)).toEqual([]);

		act(() => {
			store.set(remoteProvidersAtom, {});
			store.set(remoteProvidersLoadedAtom, true);
		});
		expect(store.get(selectedModelAtom)).toBeNull();
		const toast = store.get(toastsAtom).at(-1);
		expect(toast).toMatchObject({ variant: "info" });
		expect(toast?.message).toContain(cloudModel);
	});

	it("falls back to an available local model after remote providers load when a cloud model is gone", () => {
		vi.stubEnv("ASTRAVIA_CLOUD_ENABLED", "true");
		const cloudModel = "moulimouli-cloud/removed-model";
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, cloudModel);
		const store = getDefaultStore();
		store.set(selectedModelAtom, cloudModel);
		renderHook(() => useNewSessionModelDefault(true));

		act(() => store.set(localModelsConfigAtom, models));
		expect(store.get(selectedModelAtom)).toBe(cloudModel);
		expect(store.get(toastsAtom)).toEqual([]);

		act(() => {
			store.set(remoteProvidersAtom, {});
			store.set(remoteProvidersLoadedAtom, true);
		});
		expect(store.get(selectedModelAtom)).toBe("local/first");
		const toast = store.get(toastsAtom).at(-1);
		expect(toast).toMatchObject({ variant: "info" });
		expect(toast?.message).toContain(cloudModel);
		expect(toast?.message).toContain("local/first");
	});

	it("selects a local remembered model immediately without waiting for remote providers", () => {
		vi.stubEnv("ASTRAVIA_CLOUD_ENABLED", "true");
		localStorage.setItem(SELECTED_MODEL_STORAGE_KEY, "local/second");
		const store = getDefaultStore();
		renderHook(() => useNewSessionModelDefault(true));

		act(() => store.set(localModelsConfigAtom, models));
		expect(store.get(selectedModelAtom)).toBe("local/second");
		expect(store.get(toastsAtom)).toEqual([]);
	});

	it("waits for remote providers before picking the first available remote chat model when local is empty", () => {
		vi.stubEnv("ASTRAVIA_CLOUD_ENABLED", "true");
		const store = getDefaultStore();
		renderHook(() => useNewSessionModelDefault(true));

		act(() => store.set(localModelsConfigAtom, { providers: {} }));
		expect(store.get(selectedModelAtom)).toBeNull();
		expect(store.get(toastsAtom)).toEqual([]);

		act(() => {
			store.set(remoteProvidersAtom, {
				"moulimouli-cloud": {
					models: [
						{ id: "gpt-image-2", category: "image" },
						{ id: "deepseek-v4.1-flash-1214", category: "text" },
					],
				},
			});
			store.set(remoteProvidersLoadedAtom, true);
		});
		expect(store.get(selectedModelAtom)).toBe("moulimouli-cloud/deepseek-v4.1-flash-1214");
		expect(store.get(toastsAtom)).toEqual([]);
	});
});
