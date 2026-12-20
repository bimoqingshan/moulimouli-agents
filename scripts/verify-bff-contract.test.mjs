import { describe, expect, it } from "vitest";
import {
	decodeJwtPayload,
	parseCliArgs,
	runBffContractSuite,
	validateMarketAbilities,
	validateRemoteModelsResponse,
	validateSubscriptionStatus,
	validateUsageSeries,
} from "./verify-bff-contract.mjs";

function makeJwt(payload) {
	const header = Buffer.from(JSON.stringify({ alg: "HS256", typ: "JWT" })).toString("base64url");
	const body = Buffer.from(JSON.stringify(payload)).toString("base64url");
	return `${header}.${body}.sig`;
}

function jsonResponse(body, status = 200) {
	return new Response(JSON.stringify(body), {
		status,
		headers: { "content-type": "application/json" },
	});
}

function sseResponse(frames) {
	const encoder = new TextEncoder();
	const stream = new ReadableStream({
		start(controller) {
			for (const frame of frames) {
				controller.enqueue(encoder.encode(frame));
			}
			controller.close();
		},
	});
	return new Response(stream, {
		status: 200,
		headers: { "content-type": "text/event-stream; charset=utf-8" },
	});
}

const VALID_MODELS_BODY = {
	code: 0,
	message: "",
	data: {
		providers: {
			"moulimouli-cloud": {
				displayName: "MouliMouli Cloud",
				api: "openai-completions",
				baseUrl: "https://api.example.com/llm/v1",
				models: [
					{
						id: "gpt-5",
						modelId: "gpt-5",
						name: "GPT-5",
						api: "openai-responses",
						contextWindow: 400000,
						maxTokens: 32768,
					},
					{
						id: "claude-sonnet-4-6",
						api: "anthropic-messages",
						cost: { input: 3, output: 15, cacheRead: 0.3, cacheWrite: 3.75 },
					},
					{
						id: "deepseek-chat",
					},
				],
			},
		},
	},
};

function createHappyMockFetch() {
	const exp = Math.floor(Date.now() / 1000) + 3600;
	const token1 = makeJwt({ sub: "1", exp });
	const token2 = makeJwt({ sub: "1", exp: exp + 600, rotated: true });
	const seenAuth = [];
	const llmCalls = [];

	const fetchMock = async (url, init = {}) => {
		const target = new URL(String(url));
		const auth = init.headers?.Authorization ?? init.headers?.authorization;
		if (target.pathname.startsWith("/llm/v1/")) {
			llmCalls.push({
				url: target.toString(),
				method: init.method,
				headers: init.headers,
				body: init.body ? JSON.parse(init.body) : undefined,
			});
			return jsonResponse({ id: "probe-ok" });
		}

		if (target.pathname === "/api/v1/info") {
			return jsonResponse({ code: 0, message: "", data: { deploy_mode: "personal" } });
		}
		if (target.pathname === "/api/v1/auth/status") {
			return jsonResponse({
				code: 0,
				message: "",
				data: { needs_setup: false, self_registration: true },
			});
		}
		if (target.pathname === "/api/v1/auth/login") {
			return jsonResponse({
				code: 0,
				message: "",
				data: { access_token: token1, refresh_token: "rt-1" },
			});
		}
		if (target.pathname === "/api/v1/auth/refresh") {
			const payload = JSON.parse(init.body);
			expect(payload.refresh_token).toBe("rt-1");
			return jsonResponse({
				code: 0,
				message: "",
				data: { access_token: token2, refresh_token: "rt-2" },
			});
		}
		if (target.pathname === "/api/v1/abilities/market") {
			seenAuth.push({ path: target.pathname, auth });
			return jsonResponse({
				code: 0,
				message: "",
				data: [{ slug: "demo-skill", type: "skill", name: "Demo", version: "1.0.0" }],
			});
		}
		if (target.pathname === "/api/v1/users/me") {
			seenAuth.push({ path: target.pathname, auth });
			return jsonResponse({
				code: 0,
				message: "",
				data: {
					id: 1001,
					username: "alice",
					nickname: "Alice",
					is_active: true,
					created_at: "2026-01-01T00:00:00Z",
				},
			});
		}
		if (target.pathname === "/api/v1/subscription/me") {
			seenAuth.push({ path: target.pathname, auth });
			return jsonResponse({
				code: 0,
				message: "",
				data: {
					active: true,
					go_enabled: true,
					windows: [
						{
							kind: "5h",
							limit: 500000,
							consumed: 1000,
							reset_at: "2026-12-20T05:00:00Z",
						},
					],
				},
			});
		}
		if (target.pathname === "/api/v1/usage/me/series") {
			return jsonResponse({
				code: 0,
				message: "",
				data: {
					points: [{ date: "2026-12-19", credits: 1.5, tokens: 1200, requests: 3 }],
					start_time: "2026-11-20T00:00:00Z",
					end_time: "2026-12-20T00:00:00Z",
				},
			});
		}
		if (target.pathname === "/api/v1/providers/models.json") {
			seenAuth.push({ path: target.pathname, auth });
			return jsonResponse(VALID_MODELS_BODY);
		}
		if (target.pathname === "/api/v1/events/stream") {
			expect(target.searchParams.get("token")).toBe(token2);
			return sseResponse(['event: connected\ndata: {"ok":true}\n\n']);
		}
		if (target.pathname === "/api/v1/notifications/unread-count") {
			return jsonResponse({ code: 0, message: "", data: { unread: 0 } });
		}
		if (target.pathname === "/api/v1/announcements") {
			return jsonResponse({ code: 0, message: "", data: { list: [], unread: 0, total: 0 } });
		}
		if (target.pathname === "/api/v1/redeem") {
			return jsonResponse({
				code: 0,
				message: "",
				data: {
					redeemed: true,
					granted: { quotaTokens: 100000, budgetCost: 1 },
					orgGrants: { tokens: 100000, cost: 1 },
				},
			});
		}
		return jsonResponse({ code: 404, message: "not found" }, 404);
	};

	return { fetchMock, token2, seenAuth, llmCalls };
}

describe("verify-bff-contract 参数与校验函数", () => {
	it("正确解析 CLI 参数并拒绝非法组合", () => {
		const parsed = parseCliArgs([
			"--server",
			"https://api.example.com/api/v1/",
			"--username",
			"alice",
			"--password",
			"secret",
			"--probe-llm",
			"moulimouli-cloud/gpt-5",
			"--timeout-ms",
			"5000",
			"--json",
		]);
		expect(parsed).toMatchObject({
			server: "https://api.example.com/api/v1",
			username: "alice",
			password: "secret",
			probeLlm: "moulimouli-cloud/gpt-5",
			timeoutMs: 5000,
			json: true,
		});
		expect(() => parseCliArgs([])).toThrow(/--server/);
		expect(() => parseCliArgs(["--server", "https://api.example.com/api/v1", "--username", "alice"])).toThrow(
			/同时提供/,
		);
		expect(() => parseCliArgs(["--server", "https://api.example.com/api/v1", "--probe-llm", "bad"])).toThrow(
			/provider/,
		);
	});

	it("校验 JWT 格式与 exp", () => {
		const good = makeJwt({ sub: "u1", exp: 2000000000 });
		expect(decodeJwtPayload(good).ok).toBe(true);
		expect(decodeJwtPayload("not-a-jwt").ok).toBe(false);
		expect(decodeJwtPayload(makeJwt({ sub: "u1" })).ok).toBe(false);
	});

	it("严格校验远程模型目录、订阅窗口、用量序列与能力市场", () => {
		expect(validateRemoteModelsResponse(VALID_MODELS_BODY).ok).toBe(true);
		expect(
			validateRemoteModelsResponse({
				code: 0,
				data: { providers: { p: { models: [{ id: "m1" }] } } },
			}).ok,
		).toBe(false);
		expect(
			validateRemoteModelsResponse({
				code: 0,
				data: { providers: { p: { api: "openai-completions", models: "bad" } } },
			}).ok,
		).toBe(false);

		expect(
			validateSubscriptionStatus({
				active: true,
				go_enabled: true,
				windows: [{ kind: "day", limit: 100, consumed: 0, reset_at: "2026-12-20T00:00:00Z" }],
			}).ok,
		).toBe(false);

		expect(
			validateUsageSeries({
				points: [{ date: "2026-12-19", credits: 1, tokens: 10, requests: 1 }],
				start_time: "2026-12-01T00:00:00Z",
				end_time: "2026-12-20T00:00:00Z",
			}).ok,
		).toBe(true);

		expect(validateMarketAbilities([{ slug: "a", type: "invalid", name: "A", version: "1.0.0" }]).ok).toBe(false);
	});
});

describe("runBffContractSuite 集成验收流程", () => {
	it("完整合规 BFF 全流程通过，并在 refresh 轮转后使用新 token 请求后续接口", async () => {
		const { fetchMock, token2, seenAuth } = createHappyMockFetch();
		const report = await runBffContractSuite(
			{
				server: "https://api.example.com/api/v1",
				username: "alice",
				password: "secret",
				redeemCode: "MOULI-TEST",
			},
			{ fetch: fetchMock },
		);

		expect(report.ok).toBe(true);
		expect(report.summary.failed).toBe(0);
		expect(report.summary.warned).toBe(0);
		expect(seenAuth.every((item) => item.auth === `Bearer ${token2}`)).toBe(true);
	});

	it("refresh 返回 401 时报告业务错误码（如 40107）并标记失败", async () => {
		const { fetchMock: base } = createHappyMockFetch();
		const fetchMock = async (url, init) => {
			if (String(url).endsWith("/auth/refresh")) {
				return jsonResponse({ code: 40107, message: "refresh token revoked" }, 401);
			}
			return base(url, init);
		};
		const report = await runBffContractSuite(
			{ server: "https://api.example.com/api/v1", username: "alice", password: "secret" },
			{ fetch: fetchMock },
		);
		const refreshCheck = report.checks.find((c) => c.id === "auth-refresh");
		expect(report.ok).toBe(false);
		expect(refreshCheck?.status).toBe("fail");
		expect(refreshCheck?.detail).toContain("40107");
	});

	it("支持对 openai-completions / openai-responses / anthropic-messages 发起正确探活请求", async () => {
		const { fetchMock, token2, llmCalls } = createHappyMockFetch();

		const cases = [
			{
				ref: "moulimouli-cloud/deepseek-chat",
				expectedUrl: "https://api.example.com/llm/v1/chat/completions",
				check: (call) => {
					expect(call.headers.Authorization).toBe(`Bearer ${token2}`);
					expect(call.body.max_tokens).toBe(16);
				},
			},
			{
				ref: "moulimouli-cloud/gpt-5",
				expectedUrl: "https://api.example.com/llm/v1/responses",
				check: (call) => {
					expect(call.headers.Authorization).toBe(`Bearer ${token2}`);
					expect(call.body.max_output_tokens).toBe(16);
				},
			},
			{
				ref: "moulimouli-cloud/claude-sonnet-4-6",
				expectedUrl: "https://api.example.com/llm/v1/messages",
				check: (call) => {
					expect(call.headers["x-api-key"]).toBe(token2);
					expect(call.headers.Authorization).toBe(`Bearer ${token2}`);
					expect(call.headers["anthropic-version"]).toBe("2023-06-01");
					expect(call.body.max_tokens).toBe(16);
				},
			},
		];

		for (const item of cases) {
			llmCalls.length = 0;
			const report = await runBffContractSuite(
				{
					server: "https://api.example.com/api/v1",
					username: "alice",
					password: "secret",
					probeLlm: item.ref,
				},
				{ fetch: fetchMock },
			);
			const probeCheck = report.checks.find((c) => c.id === "llm-probe");
			expect(probeCheck?.status).toBe("pass");
			expect(llmCalls).toHaveLength(1);
			expect(llmCalls[0].url).toBe(item.expectedUrl);
			item.check(llmCalls[0]);
		}
	});
});
