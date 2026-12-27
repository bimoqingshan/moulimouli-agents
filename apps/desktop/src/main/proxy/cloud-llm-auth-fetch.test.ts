import type { FetchFunction } from "@astravia/ai";
import { describe, expect, it, vi } from "vitest";
import type { CloudBridge } from "../cloud-bridge.js";
import { createCloudLlmFetchWrapper, isCloudLlmModel } from "./cloud-llm-auth-fetch.js";

const SERVER_URL = "https://api.moulimouli.com/api/v1";

function makeBridge(overrides: Partial<CloudBridge> = {}): CloudBridge {
	return {
		fetchRemoteProviders: vi.fn(async () => ({ providers: {} })),
		requestGateway: vi.fn(async () => ({ ok: false, status: 0, code: -1, message: "unused" })),
		tryRefreshAccessToken: vi.fn(async () => ({ status: "ok" as const, accessToken: "fresh-jwt" })),
		notifyUnauthorized: vi.fn(),
		isSignedIn: () => true,
		...overrides,
	};
}

const CLOUD_MODEL = {
	api: "openai-completions",
	provider: "moulimouli-cloud",
	baseUrl: "https://api.moulimouli.com/llm/v1",
} as never;

describe("isCloudLlmModel", () => {
	it("matches same-origin /llm/v1 endpoints only", () => {
		expect(isCloudLlmModel({ baseUrl: "https://api.moulimouli.com/llm/v1" }, SERVER_URL)).toBe(true);
		expect(isCloudLlmModel({ baseUrl: "https://api.moulimouli.com/llm/v1/chat/completions" }, SERVER_URL)).toBe(true);
		expect(isCloudLlmModel({ baseUrl: "https://api.moulimouli.com/api/v1" }, SERVER_URL)).toBe(false);
		expect(isCloudLlmModel({ baseUrl: "https://api.deepseek.com/llm/v1" }, SERVER_URL)).toBe(false);
		expect(isCloudLlmModel({ baseUrl: "https://api.moulimouli.com/llm/v10" }, SERVER_URL)).toBe(false);
		expect(isCloudLlmModel({ baseUrl: "not-a-url" }, SERVER_URL)).toBe(false);
	});
});

describe("createCloudLlmFetchWrapper", () => {
	it("passes through non-cloud models without wrapping", () => {
		const baseFetch = vi.fn(async () => new Response("ok")) as unknown as FetchFunction;
		const wrap = createCloudLlmFetchWrapper({ serverUrl: SERVER_URL, getBridge: () => makeBridge() });
		expect(
			wrap(
				{ api: "openai-completions", provider: "deepseek", baseUrl: "https://api.deepseek.com/v1" } as never,
				baseFetch,
			),
		).toBe(baseFetch);
	});

	it("refreshes the JWT and retries once with updated headers on 401", async () => {
		const bridge = makeBridge();
		const seenAuth: Array<string | null> = [];
		const seenApiKey: Array<string | null> = [];
		const inner = vi.fn(async (_input: Parameters<FetchFunction>[0], init?: Parameters<FetchFunction>[1]) => {
			const headers = new Headers(init?.headers);
			seenAuth.push(headers.get("authorization"));
			seenApiKey.push(headers.get("x-api-key"));
			return seenAuth.length === 1 ? new Response("expired", { status: 401 }) : new Response("ok", { status: 200 });
		}) as unknown as FetchFunction;

		const wrapped = createCloudLlmFetchWrapper({ serverUrl: SERVER_URL, getBridge: () => bridge })(
			CLOUD_MODEL,
			inner,
		);
		const res = await wrapped?.("https://api.moulimouli.com/llm/v1/chat/completions", {
			method: "POST",
			headers: { Authorization: "Bearer stale-jwt", "x-api-key": "stale-jwt", "Content-Type": "application/json" },
			body: JSON.stringify({ model: "deepseek-v4.1-flash-1214" }),
		});

		expect(res?.status).toBe(200);
		expect(bridge.tryRefreshAccessToken).toHaveBeenCalledOnce();
		expect(bridge.notifyUnauthorized).not.toHaveBeenCalled();
		expect(seenAuth).toEqual(["Bearer stale-jwt", "Bearer fresh-jwt"]);
		expect(seenApiKey).toEqual(["stale-jwt", "fresh-jwt"]);
	});

	it("notifies unauthorized without retrying when refresh returns unauthorized", async () => {
		const bridge = makeBridge({
			tryRefreshAccessToken: vi.fn(async () => ({ status: "unauthorized" as const })),
		});
		const inner = vi.fn(async () => new Response("expired", { status: 401 })) as unknown as FetchFunction;

		const wrapped = createCloudLlmFetchWrapper({ serverUrl: SERVER_URL, getBridge: () => bridge })(
			CLOUD_MODEL,
			inner,
		);
		const res = await wrapped?.("https://api.moulimouli.com/llm/v1/chat/completions", {
			method: "POST",
			body: "{}",
		});

		expect(res?.status).toBe(401);
		expect(inner).toHaveBeenCalledOnce();
		expect(bridge.notifyUnauthorized).toHaveBeenCalledOnce();
	});

	it("keeps session and does not retry when refresh fails transiently", async () => {
		const bridge = makeBridge({
			tryRefreshAccessToken: vi.fn(async () => ({ status: "transient" as const })),
		});
		const inner = vi.fn(async () => new Response("expired", { status: 401 })) as unknown as FetchFunction;

		const wrapped = createCloudLlmFetchWrapper({ serverUrl: SERVER_URL, getBridge: () => bridge })(
			CLOUD_MODEL,
			inner,
		);
		const res = await wrapped?.("https://api.moulimouli.com/llm/v1/chat/completions", {
			method: "POST",
			body: "{}",
		});

		expect(res?.status).toBe(401);
		expect(inner).toHaveBeenCalledOnce();
		expect(bridge.notifyUnauthorized).not.toHaveBeenCalled();
	});

	it("does not loop or notify unauthorized when the single retry still returns 401", async () => {
		const bridge = makeBridge();
		const inner = vi.fn(async () => new Response("upstream bad key", { status: 401 })) as unknown as FetchFunction;

		const wrapped = createCloudLlmFetchWrapper({ serverUrl: SERVER_URL, getBridge: () => bridge })(
			CLOUD_MODEL,
			inner,
		);
		const res = await wrapped?.("https://api.moulimouli.com/llm/v1/chat/completions", {
			method: "POST",
			body: "{}",
		});

		expect(res?.status).toBe(401);
		expect(inner).toHaveBeenCalledTimes(2);
		expect(bridge.tryRefreshAccessToken).toHaveBeenCalledOnce();
		expect(bridge.notifyUnauthorized).not.toHaveBeenCalled();
	});

	it("skips retry for non-replayable ReadableStream bodies", async () => {
		const bridge = makeBridge();
		const inner = vi.fn(async () => new Response("expired", { status: 401 })) as unknown as FetchFunction;

		const wrapped = createCloudLlmFetchWrapper({ serverUrl: SERVER_URL, getBridge: () => bridge })(
			CLOUD_MODEL,
			inner,
		);
		const stream = new ReadableStream({
			start(c) {
				c.close();
			},
		});
		const res = await wrapped?.("https://api.moulimouli.com/llm/v1/chat/completions", {
			method: "POST",
			body: stream,
		});

		expect(res?.status).toBe(401);
		expect(inner).toHaveBeenCalledOnce();
		expect(bridge.tryRefreshAccessToken).not.toHaveBeenCalled();
	});
});
