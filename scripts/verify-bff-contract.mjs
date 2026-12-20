#!/usr/bin/env node
/**
 * 独立商业化 BFF 契约一键验收脚本（纯 ESM，零第三方依赖）。
 *
 * 对照 docs/dev/cloud-bff-newapi-contract.md 与桌面端 0.6.53 源码，
 * 验证外部 BFF 服务的 /api/v1/* 协议、JWT 刷新语义、远程模型 Schema、
 * SSE 握手帧以及可选的兑换码 / LLM 网关探活。
 *
 * 敏感值（password / access_token / refresh_token / redeem_code）全程脱敏，不输出明文。
 */

import { hostname, platform } from "node:os";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";

const KNOWN_PROTOCOLS = new Set([
	"openai-completions",
	"openai-responses",
	"openai-codex-responses",
	"azure-openai-responses",
	"anthropic-messages",
	"google-generative-ai",
	"google-gemini-cli",
	"google-vertex",
	"bedrock-converse-stream",
]);

const SUBSCRIPTION_WINDOW_KINDS = new Set(["5h", "week", "month"]);
const ABILITY_TYPES = new Set(["skill", "mcp", "plugin", "bundle"]);

const USAGE_TEXT = `用法:
  bun scripts/verify-bff-contract.mjs --server <url> [选项]

必填参数:
  --server <url>             BFF API 根地址（例如 https://api.example.com/api/v1）

鉴权参数（建议提供其一）:
  --username <name>          测试账号用户名（需与 --password 成对）
  --password <pass>          测试账号密码（需与 --username 成对）
  --token <jwt>              直接复用已有 access_token JWT（跳过登录）

可选参数:
  --no-refresh               跳过 POST /auth/refresh 轮转验收
  --redeem-code <code>       显式验收 POST /redeem（注意：会消耗该兑换码）
  --probe-llm <provider/id>  从 /providers/models.json 查找模型并发送最小探活请求（默认跳过）
  --timeout-ms <ms>          单请求超时毫秒数（默认 8000）
  --json                     输出结构化 JSON 报告
  -h, --help                 显示此帮助信息
`;

function isRecord(value) {
	return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isNonEmptyString(value) {
	return typeof value === "string" && value.trim().length > 0;
}

function isFiniteNonNegative(value) {
	return typeof value === "number" && Number.isFinite(value) && value >= 0;
}

function normalizeServerUrl(raw) {
	return raw.trim().replace(/\/+$/, "");
}

function redactToken(token) {
	if (!token || typeof token !== "string") return "(empty)";
	if (token.length <= 12) return "***";
	return `${token.slice(0, 6)}...${token.slice(-4)}`;
}

/**
 * 解析命令行参数。返回 { help: true } 或规范化后的选项对象；非法参数抛错。
 */
export function parseCliArgs(argv) {
	const opts = {
		server: "",
		username: undefined,
		password: undefined,
		token: undefined,
		noRefresh: false,
		redeemCode: undefined,
		probeLlm: undefined,
		timeoutMs: 8000,
		json: false,
		help: false,
	};

	const readValue = (index, flag) => {
		const value = argv[index + 1];
		if (value === undefined || value.startsWith("--")) {
			throw new Error(`参数 ${flag} 缺少取值`);
		}
		return value;
	};

	for (let i = 0; i < argv.length; i += 1) {
		const arg = argv[i];
		switch (arg) {
			case "-h":
			case "--help":
				opts.help = true;
				return opts;
			case "--server":
				opts.server = normalizeServerUrl(readValue(i, arg));
				i += 1;
				break;
			case "--username":
				opts.username = readValue(i, arg);
				i += 1;
				break;
			case "--password":
				opts.password = readValue(i, arg);
				i += 1;
				break;
			case "--token":
				opts.token = readValue(i, arg).trim();
				i += 1;
				break;
			case "--no-refresh":
				opts.noRefresh = true;
				break;
			case "--redeem-code":
				opts.redeemCode = readValue(i, arg).trim();
				i += 1;
				break;
			case "--probe-llm":
				opts.probeLlm = readValue(i, arg).trim();
				i += 1;
				break;
			case "--timeout-ms": {
				const parsed = Number(readValue(i, arg));
				if (!Number.isFinite(parsed) || parsed <= 0) {
					throw new Error("--timeout-ms 必须是大于 0 的数字");
				}
				opts.timeoutMs = Math.floor(parsed);
				i += 1;
				break;
			}
			case "--json":
				opts.json = true;
				break;
			default:
				throw new Error(`未知参数: ${arg}`);
		}
	}

	if (!opts.server) {
		throw new Error("缺少必填参数 --server <url>");
	}
	try {
		const url = new URL(opts.server);
		if (url.protocol !== "http:" && url.protocol !== "https:") {
			throw new Error("--server 必须使用 http:// 或 https:// 协议");
		}
	} catch (err) {
		throw new Error(`非法 --server 地址: ${err instanceof Error ? err.message : String(err)}`);
	}
	if ((opts.username && !opts.password) || (!opts.username && opts.password)) {
		throw new Error("--username 与 --password 必须同时提供");
	}
	if (opts.probeLlm) {
		const slash = opts.probeLlm.indexOf("/");
		if (slash <= 0 || slash === opts.probeLlm.length - 1) {
			throw new Error("--probe-llm 格式应为 <provider>/<model>");
		}
	}
	return opts;
}

/**
 * 解析三段式 JWT payload 并校验 exp（与 apps/desktop/src/main/cloud/auth-session.ts 保持一致）。
 */
export function decodeJwtPayload(token) {
	if (typeof token !== "string") return { ok: false, reason: "token 不是字符串" };
	const parts = token.split(".");
	if (parts.length !== 3) return { ok: false, reason: "不是标准三段式 JWT" };
	try {
		const base64 = parts[1].replace(/-/g, "+").replace(/_/g, "/");
		const padded = base64 + "=".repeat((4 - (base64.length % 4)) % 4);
		const json = JSON.parse(Buffer.from(padded, "base64").toString("utf8"));
		if (!isRecord(json)) return { ok: false, reason: "JWT payload 不是 JSON 对象" };
		if (typeof json.exp !== "number" || !Number.isFinite(json.exp)) {
			return { ok: false, reason: "JWT payload 缺少数值型 exp（秒级时间戳）" };
		}
		return { ok: true, payload: json, expMs: json.exp * 1000 };
	} catch {
		return { ok: false, reason: "JWT payload 无法按 Base64URL/JSON 解析" };
	}
}

/** 校验 GET /subscription/me 的 data。 */
export function validateSubscriptionStatus(data) {
	const errors = [];
	if (!isRecord(data)) return { ok: false, errors: ["data 不是对象"] };
	if (typeof data.active !== "boolean") errors.push("data.active 必须是 boolean");
	if (typeof data.go_enabled !== "boolean") errors.push("data.go_enabled 必须是 boolean");
	if (data.windows !== undefined) {
		if (!Array.isArray(data.windows)) {
			errors.push("data.windows 必须是数组");
		} else {
			data.windows.forEach((win, index) => {
				if (!isRecord(win)) {
					errors.push(`windows[${index}] 不是对象`);
					return;
				}
				if (!SUBSCRIPTION_WINDOW_KINDS.has(win.kind)) {
					errors.push(`windows[${index}].kind 非法: ${String(win.kind)}（仅支持 5h/week/month）`);
				}
				if (!isFiniteNonNegative(win.limit)) errors.push(`windows[${index}].limit 必须是非负有限数字`);
				if (!isFiniteNonNegative(win.consumed)) errors.push(`windows[${index}].consumed 必须是非负有限数字`);
				if (!isNonEmptyString(win.reset_at) || Number.isNaN(Date.parse(win.reset_at))) {
					errors.push(`windows[${index}].reset_at 必须是有效日期字符串`);
				}
			});
		}
	}
	return { ok: errors.length === 0, errors };
}

/** 校验 GET /usage/me/series 的 data。 */
export function validateUsageSeries(data) {
	const errors = [];
	if (!isRecord(data)) return { ok: false, errors: ["data 不是对象"] };
	if (!Array.isArray(data.points)) {
		errors.push("data.points 必须是数组");
	} else {
		data.points.forEach((pt, index) => {
			if (!isRecord(pt)) {
				errors.push(`points[${index}] 不是对象`);
				return;
			}
			if (!isNonEmptyString(pt.date)) errors.push(`points[${index}].date 必须是非空字符串`);
			if (typeof pt.credits !== "number" || !Number.isFinite(pt.credits)) {
				errors.push(`points[${index}].credits 必须是有限数字`);
			}
			if (typeof pt.tokens !== "number" || !Number.isFinite(pt.tokens)) {
				errors.push(`points[${index}].tokens 必须是有限数字`);
			}
			if (typeof pt.requests !== "number" || !Number.isFinite(pt.requests)) {
				errors.push(`points[${index}].requests 必须是有限数字`);
			}
		});
	}
	if (typeof data.start_time !== "string") errors.push("data.start_time 必须是字符串");
	if (typeof data.end_time !== "string") errors.push("data.end_time 必须是字符串");
	return { ok: errors.length === 0, errors };
}

/**
 * 严格对齐 packages/coding-agent RemoteModelsResponseSchema 校验 GET /providers/models.json。
 */
export function validateRemoteModelsResponse(body) {
	const errors = [];
	const warnings = [];
	let providerCount = 0;
	let modelCount = 0;

	if (!isRecord(body)) return { ok: false, errors: ["响应体不是 JSON 对象"], warnings, providerCount, modelCount };
	if (body.code !== 0) {
		errors.push(`body.code 必须为 0，实际为 ${String(body.code)}`);
	}
	if (!isRecord(body.data) || !isRecord(body.data.providers)) {
		errors.push("data.providers 必须是对象");
		return { ok: false, errors, warnings, providerCount, modelCount };
	}

	const entries = Object.entries(body.data.providers);
	providerCount = entries.length;
	if (providerCount === 0) {
		errors.push("data.providers 为空，至少需要一个远程 provider");
		return { ok: false, errors, warnings, providerCount, modelCount };
	}

	for (const [providerId, provider] of entries) {
		if (!isRecord(provider)) {
			errors.push(`providers.${providerId} 不是对象`);
			continue;
		}
		if (provider.api !== undefined && typeof provider.api !== "string") {
			errors.push(`providers.${providerId}.api 必须是字符串`);
		}
		if (provider.baseUrl !== undefined && typeof provider.baseUrl !== "string") {
			errors.push(`providers.${providerId}.baseUrl 必须是字符串`);
		}
		if (provider.headers !== undefined) {
			if (!isRecord(provider.headers) || Object.values(provider.headers).some((v) => typeof v !== "string")) {
				errors.push(`providers.${providerId}.headers 必须是 string->string 对象`);
			}
		}
		if (!Array.isArray(provider.models)) {
			errors.push(`providers.${providerId}.models 必须是数组`);
			continue;
		}
		if (provider.models.length === 0) {
			warnings.push(`providers.${providerId}.models 为空`);
		}

		provider.models.forEach((model, idx) => {
			const loc = `providers.${providerId}.models[${idx}]`;
			if (!isRecord(model)) {
				errors.push(`${loc} 不是对象`);
				return;
			}
			modelCount += 1;
			if (!isNonEmptyString(model.id)) errors.push(`${loc}.id 必须是非空字符串`);
			const effectiveApi = isNonEmptyString(model.api) ? model.api : provider.api;
			if (!isNonEmptyString(effectiveApi)) {
				errors.push(`${loc} 缺少 api（模型级或 provider 级均未声明）`);
			} else if (!KNOWN_PROTOCOLS.has(effectiveApi)) {
				warnings.push(`${loc}.api="${effectiveApi}" 不在已知协议列表中，请确认客户端支持`);
			}
			if (model.contextWindow !== undefined && !isFiniteNonNegative(model.contextWindow)) {
				errors.push(`${loc}.contextWindow 必须是有限数字`);
			}
			if (model.maxTokens !== undefined && !isFiniteNonNegative(model.maxTokens)) {
				errors.push(`${loc}.maxTokens 必须是有限数字`);
			}
			if (model.reasoningLevels !== undefined) {
				if (
					!Array.isArray(model.reasoningLevels) ||
					model.reasoningLevels.some((level) => !isNonEmptyString(level))
				) {
					errors.push(`${loc}.reasoningLevels 必须是非空字符串数组`);
				}
			}
			if (model.cost !== undefined) {
				const cost = model.cost;
				if (
					!isRecord(cost) ||
					typeof cost.input !== "number" ||
					typeof cost.output !== "number" ||
					typeof cost.cacheRead !== "number" ||
					typeof cost.cacheWrite !== "number"
				) {
					errors.push(`${loc}.cost 必须包含数值型 input/output/cacheRead/cacheWrite`);
				}
			}
		});
	}

	return { ok: errors.length === 0, errors, warnings, providerCount, modelCount };
}

/** 校验 GET /abilities/market 的 data。 */
export function validateMarketAbilities(data) {
	const errors = [];
	if (!Array.isArray(data)) return { ok: false, errors: ["data 必须是数组"] };
	data.forEach((item, index) => {
		if (!isRecord(item)) {
			errors.push(`data[${index}] 不是对象`);
			return;
		}
		if (!isNonEmptyString(item.slug)) errors.push(`data[${index}].slug 必须是非空字符串`);
		if (!ABILITY_TYPES.has(item.type)) {
			errors.push(`data[${index}].type 非法: ${String(item.type)}（仅支持 skill/mcp/plugin/bundle）`);
		}
		if (typeof item.name !== "string") errors.push(`data[${index}].name 必须是字符串`);
		if (typeof item.version !== "string") errors.push(`data[${index}].version 必须是字符串`);
	});
	return { ok: errors.length === 0, errors };
}

function parseSseFrames(buffer) {
	const normalized = buffer.replace(/\r\n/g, "\n");
	const chunks = normalized.split("\n\n");
	const rest = chunks.pop() ?? "";
	const events = [];
	for (const chunk of chunks) {
		if (!chunk) continue;
		let event = "message";
		const dataLines = [];
		for (const line of chunk.split("\n")) {
			if (!line || line.startsWith(":")) continue;
			const colon = line.indexOf(":");
			const field = colon === -1 ? line : line.slice(0, colon);
			let value = colon === -1 ? "" : line.slice(colon + 1);
			if (value.startsWith(" ")) value = value.slice(1);
			if (field === "event") event = value || "message";
			else if (field === "data") dataLines.push(value);
		}
		if (dataLines.length > 0) events.push({ event, data: dataLines.join("\n") });
	}
	return { events, rest };
}

function buildDevicePayload() {
	return {
		device_id: "bff-contract-verifier",
		device_name: hostname(),
		platform: platform(),
		client_version: "0.6.53",
		client: "desktop",
	};
}

async function fetchWithTimeout(fetchImpl, url, init, timeoutMs) {
	const controller = new AbortController();
	const timer = setTimeout(() => controller.abort(new Error(`请求超时（>${timeoutMs}ms）`)), timeoutMs);
	try {
		return await fetchImpl(url, { ...init, signal: controller.signal });
	} finally {
		clearTimeout(timer);
	}
}

async function fetchJsonEnvelope(fetchImpl, url, init, timeoutMs) {
	const response = await fetchWithTimeout(fetchImpl, url, init, timeoutMs);
	const raw = await response.text();
	let json = null;
	try {
		json = raw ? JSON.parse(raw) : null;
	} catch {
		return { ok: false, status: response.status, json: null, error: `响应非 JSON（HTTP ${response.status}）` };
	}
	return { ok: response.ok, status: response.status, json, error: undefined };
}

function buildLlmProbeRequest(provider, model, modelRef, accessToken) {
	const base = (provider.baseUrl || "").replace(/\/+$/, "");
	const api = isNonEmptyString(model.api) ? model.api : provider.api;
	const targetModelId = isNonEmptyString(model.modelId) ? model.modelId : model.id;
	if (!base) {
		return { ok: false, error: `模型 ${modelRef} 的 provider 缺少 baseUrl` };
	}
	const extraHeaders = isRecord(provider.headers) ? { ...provider.headers } : {};
	if (api === "openai-completions") {
		return {
			ok: true,
			api,
			url: `${base}/chat/completions`,
			headers: {
				...extraHeaders,
				"Content-Type": "application/json",
				Accept: "application/json",
				Authorization: `Bearer ${accessToken}`,
			},
			body: {
				model: targetModelId,
				messages: [{ role: "user", content: "ping" }],
				max_tokens: 16,
				stream: false,
			},
		};
	}
	if (api === "openai-responses") {
		return {
			ok: true,
			api,
			url: `${base}/responses`,
			headers: {
				...extraHeaders,
				"Content-Type": "application/json",
				Accept: "application/json",
				Authorization: `Bearer ${accessToken}`,
			},
			body: {
				model: targetModelId,
				input: "ping",
				max_output_tokens: 16,
				stream: false,
			},
		};
	}
	if (api === "anthropic-messages") {
		return {
			ok: true,
			api,
			url: `${base}/messages`,
			headers: {
				...extraHeaders,
				"Content-Type": "application/json",
				Accept: "application/json",
				"anthropic-version": "2023-06-01",
				"x-api-key": accessToken,
				Authorization: `Bearer ${accessToken}`,
			},
			body: {
				model: targetModelId,
				messages: [{ role: "user", content: "ping" }],
				max_tokens: 16,
				stream: false,
			},
		};
	}
	return { ok: false, error: `暂不支持对 api="${String(api)}" 执行自动探活` };
}

/**
 * 执行完整 BFF 契约验收流程。支持注入 fetch 实现以便纯单测运行。
 */
export async function runBffContractSuite(options, deps = {}) {
	const fetchImpl = deps.fetch ?? globalThis.fetch;
	const server = normalizeServerUrl(options.server);
	const timeoutMs = options.timeoutMs ?? 8000;
	const checks = [];

	let accessToken = options.token;
	let refreshToken;
	let remoteProviders = null;

	const push = (id, name, level, status, detail) => {
		checks.push({ id, name, level, status, detail });
	};

	const safeRun = async (id, name, level, fn) => {
		try {
			await fn();
		} catch (error) {
			const message = error instanceof Error ? error.message : String(error);
			push(id, name, level, level === "optional" ? "warn" : "fail", message);
		}
	};

	const authHeaders = () => ({
		Accept: "application/json",
		...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
	});

	// 1. GET /info
	await safeRun("info", "基础信息 GET /info", "required", async () => {
		const res = await fetchJsonEnvelope(fetchImpl, `${server}/info`, { headers: { Accept: "application/json" } }, timeoutMs);
		if (res.error) return push("info", "基础信息 GET /info", "required", "fail", res.error);
		if (!res.ok || !isRecord(res.json) || res.json.code !== 0) {
			return push("info", "基础信息 GET /info", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
		}
		const mode = res.json.data?.deploy_mode;
		if (mode !== "personal" && mode !== "enterprise") {
			return push("info", "基础信息 GET /info", "required", "fail", `deploy_mode 非法: ${String(mode)}`);
		}
		push("info", "基础信息 GET /info", "required", "pass", `deploy_mode=${mode}`);
	});

	// 2. POST /auth/status
	await safeRun("auth-status", "注册状态 POST /auth/status", "required", async () => {
		const res = await fetchJsonEnvelope(
			fetchImpl,
			`${server}/auth/status`,
			{
				method: "POST",
				headers: { Accept: "application/json", "Content-Type": "application/json" },
				body: "{}",
			},
			timeoutMs,
		);
		if (res.error) return push("auth-status", "注册状态 POST /auth/status", "required", "fail", res.error);
		if (!res.ok || !isRecord(res.json) || res.json.code !== 0 || !isRecord(res.json.data)) {
			return push("auth-status", "注册状态 POST /auth/status", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
		}
		const { needs_setup: needsSetup, self_registration: selfReg } = res.json.data;
		const missing = [];
		if (typeof needsSetup !== "boolean") missing.push("needs_setup");
		if (typeof selfReg !== "boolean") missing.push("self_registration");
		if (missing.length > 0) {
			return push(
				"auth-status",
				"注册状态 POST /auth/status",
				"required",
				"fail",
				`缺少布尔字段: ${missing.join(", ")}（客户端缺字段时会默认隐藏入口）`,
			);
		}
		push("auth-status", "注册状态 POST /auth/status", "required", "pass", `needs_setup=${needsSetup}, self_registration=${selfReg}`);
	});

	// 3. POST /auth/login or validate supplied JWT
	if (options.username && options.password) {
		await safeRun("auth-login", "账密登录 POST /auth/login", "required", async () => {
			const res = await fetchJsonEnvelope(
				fetchImpl,
				`${server}/auth/login`,
				{
					method: "POST",
					headers: { Accept: "application/json", "Content-Type": "application/json" },
					body: JSON.stringify({
						username: options.username,
						password: options.password,
						...buildDevicePayload(),
					}),
				},
				timeoutMs,
			);
			if (res.error) return push("auth-login", "账密登录 POST /auth/login", "required", "fail", res.error);
			if (!res.ok || !isRecord(res.json) || res.json.code !== 0 || !isRecord(res.json.data)) {
				return push(
					"auth-login",
					"账密登录 POST /auth/login",
					"required",
					"fail",
					`HTTP ${res.status}, code=${String(res.json?.code)}, message=${String(res.json?.message ?? "")}`,
				);
			}
			const nextAccess = res.json.data.access_token;
			const nextRefresh = res.json.data.refresh_token;
			const jwt = decodeJwtPayload(nextAccess);
			if (!jwt.ok) {
				return push("auth-login", "账密登录 POST /auth/login", "required", "fail", `access_token 不合法: ${jwt.reason}`);
			}
			if (!isNonEmptyString(nextRefresh)) {
				return push("auth-login", "账密登录 POST /auth/login", "required", "fail", "refresh_token 为空");
			}
			accessToken = nextAccess;
			refreshToken = nextRefresh;
			push(
				"auth-login",
				"账密登录 POST /auth/login",
				"required",
				"pass",
				`token=${redactToken(accessToken)}, exp=${new Date(jwt.expMs).toISOString()}`,
			);
		});
	} else if (accessToken) {
		const jwt = decodeJwtPayload(accessToken);
		if (!jwt.ok) {
			push("auth-login", "校验传入 JWT", "required", "fail", `传入 --token 不合法: ${jwt.reason}`);
		} else {
			push("auth-login", "校验传入 JWT", "required", "pass", `token=${redactToken(accessToken)}, exp=${new Date(jwt.expMs).toISOString()}`);
		}
	} else {
		push("auth-login", "登录/令牌校验", "required", "skip", "未提供 --username/--password 或 --token，后续需鉴权接口将跳过");
	}

	// 4. POST /auth/refresh
	if (options.noRefresh) {
		push("auth-refresh", "令牌刷新 POST /auth/refresh", "required", "skip", "已指定 --no-refresh");
	} else if (!refreshToken) {
		push("auth-refresh", "令牌刷新 POST /auth/refresh", "required", "skip", "无 refresh_token（需账密登录获取）");
	} else {
		await safeRun("auth-refresh", "令牌刷新 POST /auth/refresh", "required", async () => {
			const res = await fetchJsonEnvelope(
				fetchImpl,
				`${server}/auth/refresh`,
				{
					method: "POST",
					headers: { Accept: "application/json", "Content-Type": "application/json" },
					body: JSON.stringify({ refresh_token: refreshToken }),
				},
				timeoutMs,
			);
			if (res.status === 401) {
				const code = res.json?.code;
				return push(
					"auth-refresh",
					"令牌刷新 POST /auth/refresh",
					"required",
					"fail",
					`HTTP 401（客户端会判定登出），业务码 code=${String(code ?? "?")}, message=${String(res.json?.message ?? "")}`,
				);
			}
			if (res.status >= 500) {
				return push(
					"auth-refresh",
					"令牌刷新 POST /auth/refresh",
					"required",
					"fail",
					`HTTP ${res.status}（客户端会按 transient 保留会话，但刷新失败）`,
				);
			}
			if (res.error) return push("auth-refresh", "令牌刷新 POST /auth/refresh", "required", "fail", res.error);
			if (!res.ok || !isRecord(res.json) || res.json.code !== 0 || !isRecord(res.json.data)) {
				return push("auth-refresh", "令牌刷新 POST /auth/refresh", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
			}
			const nextAccess = res.json.data.access_token;
			const nextRefresh = res.json.data.refresh_token;
			const jwt = decodeJwtPayload(nextAccess);
			if (!jwt.ok) {
				return push("auth-refresh", "令牌刷新 POST /auth/refresh", "required", "fail", `轮转后 access_token 不合法: ${jwt.reason}`);
			}
			if (!isNonEmptyString(nextRefresh)) {
				return push("auth-refresh", "令牌刷新 POST /auth/refresh", "required", "fail", "轮转后 refresh_token 为空");
			}
			accessToken = nextAccess;
			refreshToken = nextRefresh;
			push("auth-refresh", "令牌刷新 POST /auth/refresh", "required", "pass", `已轮转，新 token=${redactToken(accessToken)}`);
		});
	}

	// 5. GET /abilities/market（匿名亦可访问）
	await safeRun("abilities-market", "能力市场 GET /abilities/market", "required", async () => {
		const res = await fetchJsonEnvelope(fetchImpl, `${server}/abilities/market`, { headers: authHeaders() }, timeoutMs);
		if (res.error) return push("abilities-market", "能力市场 GET /abilities/market", "required", "fail", res.error);
		if (!res.ok || !isRecord(res.json) || res.json.code !== 0) {
			return push("abilities-market", "能力市场 GET /abilities/market", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
		}
		const result = validateMarketAbilities(res.json.data);
		if (!result.ok) {
			return push("abilities-market", "能力市场 GET /abilities/market", "required", "fail", result.errors.slice(0, 3).join("; "));
		}
		push("abilities-market", "能力市场 GET /abilities/market", "required", "pass", `共 ${res.json.data.length} 条能力`);
	});

	if (!accessToken) {
		for (const [id, name] of [
			["users-me", "用户信息 GET /users/me"],
			["subscription-me", "订阅状态 GET /subscription/me"],
			["usage-series", "用量序列 GET /usage/me/series"],
			["providers-models", "模型目录 GET /providers/models.json"],
			["events-stream", "SSE 事件流 GET /events/stream"],
		]) {
			push(id, name, "required", "skip", "缺少有效 access_token");
		}
		push("optional-feeds", "可选端点通知/公告", "optional", "skip", "缺少有效 access_token");
		if (options.redeemCode) push("redeem", "兑换码 POST /redeem", "required", "skip", "缺少有效 access_token");
		if (options.probeLlm) push("llm-probe", "LLM 网关探活", "required", "skip", "缺少有效 access_token");
	} else {
		// 6. GET /users/me
		await safeRun("users-me", "用户信息 GET /users/me", "required", async () => {
			const res = await fetchJsonEnvelope(fetchImpl, `${server}/users/me`, { headers: authHeaders() }, timeoutMs);
			if (res.error) return push("users-me", "用户信息 GET /users/me", "required", "fail", res.error);
			if (!res.ok || !isRecord(res.json) || res.json.code !== 0 || !isRecord(res.json.data)) {
				return push("users-me", "用户信息 GET /users/me", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
			}
			const u = res.json.data;
			const errors = [];
			if (typeof u.id !== "number") errors.push("id 必须是 number");
			if (typeof u.username !== "string") errors.push("username 必须是 string");
			if (typeof u.nickname !== "string") errors.push("nickname 必须是 string");
			if (typeof u.is_active !== "boolean") errors.push("is_active 必须是 boolean");
			if (typeof u.created_at !== "string") errors.push("created_at 必须是 string");
			if (errors.length > 0) return push("users-me", "用户信息 GET /users/me", "required", "fail", errors.join("; "));
			push("users-me", "用户信息 GET /users/me", "required", "pass", `id=${u.id}, username=${u.username}`);
		});

		// 7. GET /subscription/me
		await safeRun("subscription-me", "订阅状态 GET /subscription/me", "required", async () => {
			const res = await fetchJsonEnvelope(fetchImpl, `${server}/subscription/me`, { headers: authHeaders() }, timeoutMs);
			if (res.error) return push("subscription-me", "订阅状态 GET /subscription/me", "required", "fail", res.error);
			if (!res.ok || !isRecord(res.json) || res.json.code !== 0) {
				return push("subscription-me", "订阅状态 GET /subscription/me", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
			}
			const result = validateSubscriptionStatus(res.json.data);
			if (!result.ok) {
				return push("subscription-me", "订阅状态 GET /subscription/me", "required", "fail", result.errors.join("; "));
			}
			const winCount = Array.isArray(res.json.data.windows) ? res.json.data.windows.length : 0;
			push(
				"subscription-me",
				"订阅状态 GET /subscription/me",
				"required",
				"pass",
				`active=${res.json.data.active}, go_enabled=${res.json.data.go_enabled}, windows=${winCount}`,
			);
		});

		// 8. GET /usage/me/series
		await safeRun("usage-series", "用量序列 GET /usage/me/series", "required", async () => {
			const res = await fetchJsonEnvelope(fetchImpl, `${server}/usage/me/series?days=30`, { headers: authHeaders() }, timeoutMs);
			if (res.error) return push("usage-series", "用量序列 GET /usage/me/series", "required", "fail", res.error);
			if (!res.ok || !isRecord(res.json) || res.json.code !== 0) {
				return push("usage-series", "用量序列 GET /usage/me/series", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
			}
			const result = validateUsageSeries(res.json.data);
			if (!result.ok) {
				return push("usage-series", "用量序列 GET /usage/me/series", "required", "fail", result.errors.slice(0, 3).join("; "));
			}
			push("usage-series", "用量序列 GET /usage/me/series", "required", "pass", `points=${res.json.data.points.length}`);
		});

		// 9. GET /providers/models.json
		await safeRun("providers-models", "模型目录 GET /providers/models.json", "required", async () => {
			const res = await fetchJsonEnvelope(fetchImpl, `${server}/providers/models.json`, { headers: authHeaders() }, timeoutMs);
			if (res.error) return push("providers-models", "模型目录 GET /providers/models.json", "required", "fail", res.error);
			if (!res.ok) {
				return push("providers-models", "模型目录 GET /providers/models.json", "required", "fail", `HTTP ${res.status}`);
			}
			const result = validateRemoteModelsResponse(res.json);
			if (!result.ok) {
				return push("providers-models", "模型目录 GET /providers/models.json", "required", "fail", result.errors.slice(0, 4).join("; "));
			}
			remoteProviders = res.json.data.providers;
			const warnNote = result.warnings.length > 0 ? `；告警: ${result.warnings[0]}` : "";
			push(
				"providers-models",
				"模型目录 GET /providers/models.json",
				"required",
				"pass",
				`providers=${result.providerCount}, models=${result.modelCount}${warnNote}`,
			);
		});

		// 10. GET /events/stream?token=...
		await safeRun("events-stream", "SSE 事件流 GET /events/stream", "required", async () => {
			const controller = new AbortController();
			const timer = setTimeout(() => controller.abort(new Error(`SSE 握手超时（>${timeoutMs}ms）`)), timeoutMs);
			try {
				const url = `${server}/events/stream?token=${encodeURIComponent(accessToken)}`;
				const response = await fetchImpl(url, {
					headers: { Accept: "text/event-stream" },
					signal: controller.signal,
				});
				if (!response.ok) {
					return push("events-stream", "SSE 事件流 GET /events/stream", "required", "fail", `HTTP ${response.status}`);
				}
				const contentType = response.headers.get("content-type") ?? "";
				if (!contentType.toLowerCase().includes("text/event-stream")) {
					return push(
						"events-stream",
						"SSE 事件流 GET /events/stream",
						"required",
						"fail",
						`Content-Type 应包含 text/event-stream，实际为 "${contentType}"`,
					);
				}
				if (!response.body) {
					return push("events-stream", "SSE 事件流 GET /events/stream", "required", "fail", "响应体为空");
				}
				const reader = response.body.getReader();
				const decoder = new TextDecoder();
				let buffer = "";
				let connected = false;
				while (!connected) {
					const { value, done } = await reader.read();
					if (done) break;
					buffer += decoder.decode(value, { stream: true });
					const parsed = parseSseFrames(buffer);
					buffer = parsed.rest;
					if (parsed.events.some((ev) => ev.event === "connected")) {
						connected = true;
						break;
					}
				}
				if (!connected) {
					return push("events-stream", "SSE 事件流 GET /events/stream", "required", "fail", "流结束前未收到 event: connected 握手帧");
				}
				push("events-stream", "SSE 事件流 GET /events/stream", "required", "pass", "已收到 event: connected 握手帧");
			} finally {
				clearTimeout(timer);
				controller.abort();
			}
		});

		// 11. 可选辅助端点
		await safeRun("optional-feeds", "可选端点通知/公告", "optional", async () => {
			const [notif, ann] = await Promise.all([
				fetchJsonEnvelope(fetchImpl, `${server}/notifications/unread-count`, { headers: authHeaders() }, timeoutMs),
				fetchJsonEnvelope(fetchImpl, `${server}/announcements`, { headers: authHeaders() }, timeoutMs),
			]);
			const issues = [];
			if (!notif.ok || notif.json?.code !== 0 || typeof notif.json?.data?.unread !== "number") {
				issues.push(`notifications/unread-count 异常 (HTTP ${notif.status})`);
			}
			if (!ann.ok || ann.json?.code !== 0 || !Array.isArray(ann.json?.data?.list)) {
				issues.push(`announcements 异常 (HTTP ${ann.status})`);
			}
			if (issues.length > 0) {
				push("optional-feeds", "可选端点通知/公告", "optional", "warn", issues.join("; "));
			} else {
				push("optional-feeds", "可选端点通知/公告", "optional", "pass", `unread=${notif.json.data.unread}, announcements=${ann.json.data.list.length}`);
			}
		});

		// 12. 可选兑换码验收
		if (options.redeemCode) {
			await safeRun("redeem", "兑换码 POST /redeem", "required", async () => {
				const res = await fetchJsonEnvelope(
					fetchImpl,
					`${server}/redeem`,
					{
						method: "POST",
						headers: { ...authHeaders(), "Content-Type": "application/json" },
						body: JSON.stringify({ code: options.redeemCode }),
					},
					timeoutMs,
				);
				if (res.error) return push("redeem", "兑换码 POST /redeem", "required", "fail", res.error);
				if (!res.ok || !isRecord(res.json) || res.json.code !== 0 || !isRecord(res.json.data)) {
					return push("redeem", "兑换码 POST /redeem", "required", "fail", `HTTP ${res.status}, code=${String(res.json?.code)}`);
				}
				const d = res.json.data;
				const okShape =
					typeof d.redeemed === "boolean" &&
					isRecord(d.granted) &&
					typeof d.granted.quotaTokens === "number" &&
					typeof d.granted.budgetCost === "number" &&
					isRecord(d.orgGrants) &&
					typeof d.orgGrants.tokens === "number" &&
					typeof d.orgGrants.cost === "number";
				if (!okShape) {
					return push(
						"redeem",
						"兑换码 POST /redeem",
						"required",
						"fail",
						"响应缺少 redeemed / granted.{quotaTokens,budgetCost} / orgGrants.{tokens,cost}",
					);
				}
				push("redeem", "兑换码 POST /redeem", "required", "pass", `redeemed=${d.redeemed}, quotaTokens=${d.granted.quotaTokens}`);
			});
		}

		// 13. 可选 LLM 网关探活（默认跳过以防产生费用）
		if (options.probeLlm) {
			await safeRun("llm-probe", `LLM 网关探活 (${options.probeLlm})`, "required", async () => {
				if (!remoteProviders) {
					return push("llm-probe", `LLM 网关探活 (${options.probeLlm})`, "required", "fail", "远程模型目录未通过校验，无法定位目标模型");
				}
				const slash = options.probeLlm.indexOf("/");
				const providerId = options.probeLlm.slice(0, slash);
				const modelId = options.probeLlm.slice(slash + 1);
				const provider = remoteProviders[providerId];
				if (!isRecord(provider) || !Array.isArray(provider.models)) {
					return push("llm-probe", `LLM 网关探活 (${options.probeLlm})`, "required", "fail", `远程目录中未找到 provider: ${providerId}`);
				}
				const model = provider.models.find((entry) => isRecord(entry) && entry.id === modelId);
				if (!model) {
					return push("llm-probe", `LLM 网关探活 (${options.probeLlm})`, "required", "fail", `provider ${providerId} 下未找到模型: ${modelId}`);
				}
				const probe = buildLlmProbeRequest(provider, model, options.probeLlm, accessToken);
				if (!probe.ok) {
					return push("llm-probe", `LLM 网关探活 (${options.probeLlm})`, "required", "fail", probe.error);
				}
				const response = await fetchWithTimeout(
					fetchImpl,
					probe.url,
					{
						method: "POST",
						headers: probe.headers,
						body: JSON.stringify(probe.body),
					},
					timeoutMs,
				);
				if (!response.ok) {
					return push(
						"llm-probe",
						`LLM 网关探活 (${options.probeLlm})`,
						"required",
						"fail",
						`${probe.api} -> HTTP ${response.status}`,
					);
				}
				push("llm-probe", `LLM 网关探活 (${options.probeLlm})`, "required", "pass", `${probe.api} -> HTTP ${response.status}`);
			});
		}
	}

	const summary = {
		server,
		total: checks.length,
		passed: checks.filter((c) => c.status === "pass").length,
		failed: checks.filter((c) => c.status === "fail").length,
		warned: checks.filter((c) => c.status === "warn").length,
		skipped: checks.filter((c) => c.status === "skip").length,
		requiredFailed: checks.filter((c) => c.level === "required" && c.status === "fail").length,
	};
	return { ok: summary.requiredFailed === 0, summary, checks };
}

function formatTextReport(report) {
	const icon = { pass: "PASS", fail: "FAIL", warn: "WARN", skip: "SKIP" };
	const lines = [`BFF 契约验收目标: ${report.summary.server}`, ""];
	for (const c of report.checks) {
		lines.push(`[${icon[c.status]}] ${c.name} (${c.id}) — ${c.detail}`);
	}
	lines.push("");
	lines.push(
		`汇总: total=${report.summary.total} pass=${report.summary.passed} fail=${report.summary.failed} warn=${report.summary.warned} skip=${report.summary.skipped}`,
	);
	lines.push(report.ok ? "结果: 全部必填契约项通过" : `结果: 存在 ${report.summary.requiredFailed} 项必填契约失败`);
	return lines.join("\n");
}

async function main() {
	let opts;
	try {
		opts = parseCliArgs(process.argv.slice(2));
	} catch (error) {
		console.error(`参数错误: ${error instanceof Error ? error.message : String(error)}\n`);
		console.error(USAGE_TEXT);
		process.exit(1);
	}
	if (opts.help) {
		console.log(USAGE_TEXT);
		process.exit(0);
	}
	const report = await runBffContractSuite(opts);
	if (opts.json) {
		console.log(JSON.stringify(report, null, 2));
	} else {
		console.log(formatTextReport(report));
	}
	process.exit(report.ok ? 0 : 1);
}

const isEntrypoint = process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isEntrypoint) {
	await main();
}
