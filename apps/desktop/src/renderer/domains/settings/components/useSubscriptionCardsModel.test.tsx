// @vitest-environment jsdom
import { Provider, createStore } from "jotai";
import type { ReactNode } from "react";
import { cleanup, fireEvent, render, renderHook, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("react-i18next", () => ({
	useTranslation: () => ({
		t: (key: string, params?: Record<string, unknown>) =>
			params && "count" in params ? `${key}:${String(params.count)}` : key,
	}),
}));
vi.mock("@shared/store/model-catalog", () => ({
	modelCatalog: { revalidate: vi.fn(async () => undefined) },
}));

import { remoteProvidersAtom, subscriptionStatusAtom } from "@shared/store/atoms";
import { SubscriptionActions } from "./SubscriptionActions";
import { SubscriptionCards } from "./SubscriptionCards";
import { selectPrimaryCloudProvider, useSubscriptionCardsModel } from "./useSubscriptionCardsModel";

const openExternal = vi.fn(async (_url: string) => undefined);
const cloudRequest = vi.fn();
const handoffUrl = "https://portal.example.com/auth/handoff?token=abc&next=%2Fsubscriptions";
const handoffResponse = { ok: true, status: 200, code: 0, data: { url: handoffUrl, expires_in: 120 } };

function wrapper({ children }: { readonly children: ReactNode }): JSX.Element {
	return <Provider store={createStore()}>{children}</Provider>;
}

describe("useSubscriptionCardsModel 升级入口", () => {
	beforeEach(() => {
		openExternal.mockClear();
		cloudRequest.mockReset();
		Object.defineProperty(window, "astravia", {
			configurable: true,
			value: {
				cloud: { request: cloudRequest },
				subscription: { getStatus: vi.fn(async () => ({ status: null })) },
				shell: { openExternal },
			},
		});
	});
	afterEach(() => {
		cleanup();
		vi.clearAllMocks();
	});

	it("点击升级套餐时请求跳转到订阅页，并使用系统浏览器打开后端返回的地址", async () => {
		cloudRequest.mockResolvedValue(handoffResponse);
		render(<SubscriptionActions />, { wrapper });
		fireEvent.click(screen.getByRole("button", { name: "upgradePlan" }));
		expect(cloudRequest).toHaveBeenCalledWith({
			path: "/auth/web-handoff",
			method: "POST",
			body: { next: "/subscriptions" },
		});
		await waitFor(() => expect(openExternal).toHaveBeenCalledWith(handoffUrl));
	});

	it("申请交接码失败时不打开空地址并提示错误", async () => {
		const warn = vi.spyOn(console, "error").mockImplementation(() => {});
		cloudRequest.mockRejectedValue(new Error("network down"));
		const { result } = renderHook(() => useSubscriptionCardsModel(), { wrapper });
		result.current.actions.upgrade?.();
		await waitFor(() => expect(warn).toHaveBeenCalled());
		expect(openExternal).not.toHaveBeenCalled();
		warn.mockRestore();
	});

	it("交接码尚未返回时重复点击不会重复申请", async () => {
		let resolveHandoff: ((value: typeof handoffResponse) => void) | undefined;
		cloudRequest.mockReturnValue(
			new Promise((resolve) => {
				resolveHandoff = resolve;
			}),
		);
		const { result } = renderHook(() => useSubscriptionCardsModel(), { wrapper });
		result.current.actions.upgrade?.();
		result.current.actions.upgrade?.();
		expect(cloudRequest).toHaveBeenCalledTimes(1);
		resolveHandoff?.(handoffResponse);
		await waitFor(() => expect(openExternal).toHaveBeenCalledTimes(1));
	});
});

describe("selectPrimaryCloudProvider 远程主服务商选择", () => {
	const model = (id: string) => ({ id });

	it("支持 BFF 下发自定义 provider key（如 newapi-gateway）", () => {
		const custom = { models: [model("gpt-5")] };
		expect(selectPrimaryCloudProvider({ "newapi-gateway": custom })).toBe(custom);
	});

	it("同时存在 moulimouli-cloud 与 astravia-go 时优先 moulimouli-cloud", () => {
		const mouli = { models: [model("claude-sonnet-4-6")] };
		const legacy = { models: [model("opus-5")] };
		expect(
			selectPrimaryCloudProvider({
				"astravia-go": legacy,
				"moulimouli-cloud": mouli,
			}),
		).toBe(mouli);
	});

	it("仅存在旧 astravia-go key 时保持兼容", () => {
		const legacy = { models: [model("opus-5")] };
		expect(selectPrimaryCloudProvider({ "astravia-go": legacy })).toBe(legacy);
	});

	it("优先选择带模型的条目，空目录返回 undefined", () => {
		const emptyPreferred = { models: [] };
		const populatedCustom = { models: [model("deepseek-v3")] };
		expect(
			selectPrimaryCloudProvider({
				"moulimouli-cloud": emptyPreferred,
				"newapi-cloud": populatedCustom,
			}),
		).toBe(populatedCustom);
		expect(selectPrimaryCloudProvider({})).toBeUndefined();
	});
});

describe("SubscriptionCards 可用模型列表集成", () => {
	beforeEach(() => {
		Object.defineProperty(window, "astravia", {
			configurable: true,
			value: {
				subscription: { getStatus: vi.fn(async () => ({ status: null })) },
				shell: { openExternal },
			},
		});
	});

	afterEach(() => {
		cleanup();
		vi.clearAllMocks();
	});

	it("默认仅展示前 5 个模型与总数，支持展开查看全部并再次收起", () => {
		const store = createStore();
		store.set(subscriptionStatusAtom, {
			active: true,
			go_enabled: true,
			windows: [],
		} as never);
		store.set(remoteProvidersAtom, {
			"moulimouli-cloud": {
				models: Array.from({ length: 7 }, (_, index) => ({
					id: `cloud-model-${index + 1}`,
					name: `Cloud Model ${index + 1}`,
				})),
			},
		} as never);

		render(
			<Provider store={store}>
				<SubscriptionCards />
			</Provider>,
		);

		expect(screen.getByRole("heading", { name: "availableModels" })).toBeTruthy();
		expect(screen.getByText("7")).toBeTruthy();

		for (let i = 1; i <= 5; i++) {
			expect(screen.getByText(`Cloud Model ${i}`)).toBeTruthy();
		}
		expect(screen.queryByText("Cloud Model 6")).toBeNull();
		expect(screen.queryByText("Cloud Model 7")).toBeNull();

		const expandButton = screen.getByRole("button", { name: "expandMoreModels:2" });
		expect(expandButton.getAttribute("aria-expanded")).toBe("false");

		fireEvent.click(expandButton);

		expect(screen.getByText("Cloud Model 6")).toBeTruthy();
		expect(screen.getByText("Cloud Model 7")).toBeTruthy();
		const collapseButton = screen.getByRole("button", { name: "collapseMoreModels" });
		expect(collapseButton.getAttribute("aria-expanded")).toBe("true");

		fireEvent.click(collapseButton);

		expect(screen.queryByText("Cloud Model 6")).toBeNull();
		expect(screen.queryByText("Cloud Model 7")).toBeNull();
		expect(screen.getByRole("button", { name: "expandMoreModels:2" }).getAttribute("aria-expanded")).toBe("false");
	});

	it("包含多类模型时渲染分类筛选标签并支持按分类切换展示", () => {
		const store = createStore();
		store.set(subscriptionStatusAtom, {
			active: true,
			go_enabled: true,
			windows: [],
		} as never);
		store.set(remoteProvidersAtom, {
			"moulimouli-cloud": {
				models: [
					{ id: "claude-sonnet-4-6", name: "Claude Sonnet 4.6", category: "text" },
					{ id: "gpt-image-2", name: "GPT Image 2", category: "image" },
					{ id: "seedance-2.5-flash-w", name: "Seedance 2.5 Flash", category: "video" },
				],
			},
		} as never);

		render(
			<Provider store={store}>
				<SubscriptionCards />
			</Provider>,
		);

		const videoTab = screen.getByRole("tab", { name: /modelCategory\.video/ });
		fireEvent.click(videoTab);

		expect(videoTab.getAttribute("aria-selected")).toBe("true");
		expect(screen.getByText("Seedance 2.5 Flash")).toBeTruthy();
		expect(screen.queryByText("Claude Sonnet 4.6")).toBeNull();
		expect(screen.queryByText("GPT Image 2")).toBeNull();
	});
});
