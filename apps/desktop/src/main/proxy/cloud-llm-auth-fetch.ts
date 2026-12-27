import type { Api, FetchFunction, Model } from "@astravia/ai";
import type { CloudBridge } from "../cloud-bridge.js";

export interface CloudLlmFetchWrapperOptions {
	readonly serverUrl: string;
	readonly getBridge: () => CloudBridge | null;
	readonly defaultFetch?: FetchFunction;
}

/**
 * 判断模型请求是否指向本宿主的 MouliMouli Cloud `/llm/v1` 网关。
 * 只有同源 `/llm/v1` 才携带短效云端 JWT，第三方 BYOK 供应商原样透传。
 */
export function isCloudLlmModel(model: Pick<Model<Api>, "baseUrl">, serverUrl: string): boolean {
	if (!model.baseUrl || !serverUrl) return false;
	try {
		const serverOrigin = new URL(serverUrl).origin;
		const parsed = new URL(model.baseUrl);
		if (parsed.origin !== serverOrigin) return false;
		const path = parsed.pathname.replace(/\/+$/, "");
		return path === "/llm/v1" || path.startsWith("/llm/v1/");
	} catch {
		return false;
	}
}

function isReplayableBody(input: Parameters<FetchFunction>[0], init: Parameters<FetchFunction>[1]): boolean {
	if (init?.body instanceof ReadableStream) return false;
	if (typeof Request !== "undefined" && input instanceof Request && input.body !== null) return false;
	return true;
}

function buildRefreshedHeaders(
	input: Parameters<FetchFunction>[0],
	init: Parameters<FetchFunction>[1],
	accessToken: string,
): Headers {
	const headers = new Headers(
		init?.headers ?? (typeof Request !== "undefined" && input instanceof Request ? input.headers : undefined),
	);
	const hasApiKey = headers.has("x-api-key");
	const hasAuthorization = headers.has("authorization");
	if (hasApiKey) {
		headers.set("x-api-key", accessToken);
	}
	if (hasAuthorization || !hasApiKey) {
		headers.set("Authorization", `Bearer ${accessToken}`);
	}
	return headers;
}

/**
 * 为指向 MouliMouli Cloud `/llm/v1` 的模型请求添加 401 自动续期与单次重试。
 * 仅在 refresh 明确返回 unauthorized 时广播登出；重试一次后仍返回 401 视为上游渠道鉴权错误，
 * 不循环重试也不误踢用户登录态。
 */
export function createCloudLlmFetchWrapper(
	options: CloudLlmFetchWrapperOptions,
): (model: Model<Api>, baseFetch: FetchFunction | undefined) => FetchFunction | undefined {
	const fallbackFetch: FetchFunction = options.defaultFetch ?? ((input, init) => globalThis.fetch(input, init));

	return (model, baseFetch) => {
		if (!isCloudLlmModel(model, options.serverUrl)) return baseFetch;
		const inner = baseFetch ?? fallbackFetch;

		return async (input, init) => {
			const response = await inner(input, init);
			if (response.status !== 401 || init?.signal?.aborted || !isReplayableBody(input, init)) {
				return response;
			}
			const bridge = options.getBridge();
			if (!bridge) return response;

			const outcome = await bridge.tryRefreshAccessToken();
			if (outcome.status === "unauthorized") {
				bridge.notifyUnauthorized?.("LLM 请求返回 401 且 refresh 失败");
				return response;
			}
			if (outcome.status !== "ok") {
				return response;
			}

			void response.body?.cancel?.();
			const headers = buildRefreshedHeaders(input, init, outcome.accessToken);
			return inner(input, { ...init, headers });
		};
	};
}
