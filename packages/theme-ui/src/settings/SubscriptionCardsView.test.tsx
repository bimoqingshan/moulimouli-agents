// @vitest-environment happy-dom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
	DEFAULT_VISIBLE_MODELS,
	SubscriptionCardsView,
	type RemoteModel,
	type SubscriptionCardsViewModel,
} from "./SubscriptionCardsView";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

let root: Root | undefined;
let container: HTMLElement | undefined;

beforeEach(() => {
	container = document.createElement("div");
	document.body.append(container);
	root = createRoot(container);
});

afterEach(() => {
	act(() => {
		root?.unmount();
	});
	container?.remove();
	root = undefined;
	container = undefined;
});

function createModels(count: number): RemoteModel[] {
	return Array.from({ length: count }, (_, index) => ({
		id: `model-${index + 1}`,
		name: `Model ${index + 1}`,
	}));
}

function createModel(models: RemoteModel[]): SubscriptionCardsViewModel {
	return {
		actions: { refresh: vi.fn(async () => undefined) },
		expiry: null,
		goProvider: { models },
		labels: {
			availableModels: "可用模型",
			collapseModels: "收起",
			expandModels: (count) => `展开其余 ${count} 个模型`,
			expiryDate: (date) => `到期日 ${date}`,
			freeModel: "免费",
			modelMultiplier: (value) => `${value}×`,
			refresh: "刷新",
			refreshing: "刷新中",
			thinking: "思考",
			unlimitedQuota: "无限额度",
			updated: "已更新",
			vision: "视觉",
		},
		refreshing: false,
		showGoCard: true,
		windows: [],
	};
}

function renderView(models: RemoteModel[]): HTMLElement {
	act(() => {
		root?.render(<SubscriptionCardsView model={createModel(models)} />);
	});
	return container as HTMLElement;
}

describe("SubscriptionCardsView 可用模型折叠展示", () => {
	it("超过默认上限时展示标题与总数，默认只显示前 5 个并支持展开/收起", () => {
		const el = renderView(createModels(8));

		const section = el.querySelector("section");
		expect(section).not.toBeNull();
		expect(section?.querySelector("h3")?.textContent).toBe("可用模型");
		expect(section?.textContent).toContain("8");

		for (let i = 1; i <= DEFAULT_VISIBLE_MODELS; i++) {
			expect(section?.textContent).toContain(`Model ${i}`);
		}
		for (let i = DEFAULT_VISIBLE_MODELS + 1; i <= 8; i++) {
			expect(section?.textContent).not.toContain(`Model ${i}`);
		}

		const toggleButton = section?.querySelector<HTMLButtonElement>("button");
		expect(toggleButton).not.toBeNull();
		expect(toggleButton?.getAttribute("aria-expanded")).toBe("false");
		expect(toggleButton?.textContent).toContain("展开其余 3 个模型");

		const listId = toggleButton?.getAttribute("aria-controls");
		const listEl = listId ? el.querySelector(`#${CSS.escape(listId)}`) : null;
		expect(listEl).not.toBeNull();
		expect(listEl?.className).not.toContain("overflow-y-auto");

		act(() => {
			toggleButton?.click();
		});

		expect(toggleButton?.getAttribute("aria-expanded")).toBe("true");
		expect(toggleButton?.textContent).toContain("收起");
		expect(listEl?.className).toContain("overflow-y-auto");
		for (let i = 1; i <= 8; i++) {
			expect(section?.textContent).toContain(`Model ${i}`);
		}

		act(() => {
			toggleButton?.click();
		});

		expect(toggleButton?.getAttribute("aria-expanded")).toBe("false");
		expect(toggleButton?.textContent).toContain("展开其余 3 个模型");
		expect(listEl?.className).not.toContain("overflow-y-auto");
		expect(section?.textContent).not.toContain("Model 6");
	});

	it("模型数等于 5 时展示全部模型且不显示展开/收起按钮", () => {
		const el = renderView(createModels(5));

		const section = el.querySelector("section");
		expect(section?.querySelector("h3")?.textContent).toBe("可用模型");
		expect(section?.textContent).toContain("5");
		for (let i = 1; i <= 5; i++) {
			expect(section?.textContent).toContain(`Model ${i}`);
		}
		expect(section?.querySelector("button")).toBeNull();
	});

	it("模型列表为空时不渲染可用模型区块", () => {
		const el = renderView([]);

		expect(el.querySelector("section")).toBeNull();
	});

	it("展开后模型数量缩减到阈值以内时移除按钮并取消滚动样式", () => {
		const el = renderView(createModels(8));

		const toggleButton = el.querySelector<HTMLButtonElement>("button");
		const listId = toggleButton?.getAttribute("aria-controls");
		expect(toggleButton).not.toBeNull();

		act(() => {
			toggleButton?.click();
		});

		const expandedListEl = listId ? el.querySelector(`#${CSS.escape(listId)}`) : null;
		expect(expandedListEl?.className).toContain("overflow-y-auto");

		renderView(createModels(3));

		const section = el.querySelector("section");
		expect(section?.textContent).toContain("3");
		expect(section?.textContent).toContain("Model 1");
		expect(section?.textContent).toContain("Model 2");
		expect(section?.textContent).toContain("Model 3");
		expect(section?.textContent).not.toContain("Model 4");
		expect(section?.querySelector("button")).toBeNull();

		const shrunkListEl = listId ? el.querySelector(`#${CSS.escape(listId)}`) : null;
		expect(shrunkListEl?.className).not.toContain("overflow-y-auto");
	});
});
