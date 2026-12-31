import { type OAuthProviderInterface, streamSimple } from "@astravia/ai";
import { assert, describe, expect, test, vi } from "vitest";
import { createCodingAgentModelRuntime, type ModelCredential, type ModelCredentialStore } from "../src/models/index.js";

class EmptyCredentialStore implements ModelCredentialStore {
	setFallbackResolver(): void {}

	get(): ModelCredential | undefined {
		return undefined;
	}

	hasAuth(): boolean {
		return false;
	}

	getApiKey(): Promise<string | undefined> {
		return Promise.resolve(undefined);
	}

	getRuntimeApiKey(): string | undefined {
		return undefined;
	}

	getOAuthProviders(): readonly OAuthProviderInterface[] {
		return [];
	}
}

describe("remote model runtime", () => {
	test("does not request the remote catalog without both URL and token", async () => {
		const fetch = vi.fn<typeof globalThis.fetch>();
		const runtime = createRuntime(fetch);

		runtime.setServerUrl("https://models.example.com/");
		await runtime.loadRemoteModels();

		expect(fetch).not.toHaveBeenCalled();
	});

	test("deduplicates concurrent catalog loads and exposes remote credentials live", async () => {
		const fetch = vi.fn<typeof globalThis.fetch>().mockResolvedValue(
			jsonResponse({
				code: 0,
				data: {
					providers: {
						gateway: {
							api: "openai-completions",
							baseUrl: "https://gateway.example.com/v1",
							headers: { "X-Route": "stable" },
							models: [
								{
									id: "visible-model",
									modelId: "upstream-model",
									upstreamBaseUrl: "https://upstream.example.com/v1",
								},
							],
						},
					},
				},
			}),
		);
		let token = "first-token";
		const runtime = createRuntime(fetch);
		runtime.setServerUrl("https://models.example.com/");
		runtime.setServerTokenGetter(() => token);

		await Promise.all([runtime.loadRemoteModels(), runtime.loadRemoteModels()]);

		expect(fetch).toHaveBeenCalledTimes(1);
		expect(fetch).toHaveBeenCalledWith(
			"https://models.example.com/providers/models.json",
			expect.objectContaining({ headers: { Accept: "application/json", Authorization: "Bearer first-token" } }),
		);
		const model = runtime.find("gateway", "visible-model");
		expect(model).toMatchObject({
			modelId: "upstream-model",
			baseUrl: "https://upstream.example.com/v1",
			gatewayUrl: "https://gateway.example.com/v1",
			input: ["text"],
			headers: { "X-Route": "stable" },
		});
		expect(model?.maxTokens).toBeUndefined();
		expect(model && runtime.isRemote(model)).toBe(true);
		expect(model && (await runtime.getApiKey(model))).toBe("first-token");
		token = "second-token";
		expect(model && (await runtime.getApiKey(model))).toBe("second-token");
	});

	test.each([
		{ id: "deepseek-v4-flash", baseUrl: "https://models.example.com/llm/v1", upstreamBaseUrl: undefined },
		{
			id: "deepseek-v4.1-flash-1214",
			baseUrl: "https://models.example.com/llm/v1/",
			upstreamBaseUrl: "https://upstream.example.com",
		},
	])(
		"streams a reply from $id through the shared cloud Messages endpoint",
		async ({ id, baseUrl, upstreamBaseUrl }) => {
			const provider = {
				api: "openai-completions",
				baseUrl,
				models: [{ id, api: "anthropic-messages", upstreamBaseUrl }, { id: "chat" }],
			};
			const runtime = configuredRuntime(
				vi
					.fn<typeof globalThis.fetch>()
					.mockResolvedValue(jsonResponse({ code: 0, data: { providers: { "moulimouli-cloud": provider } } })),
				"desktop-jwt",
			);
			await runtime.loadRemoteModels();
			const model = runtime.find("moulimouli-cloud", id);
			assert.isDefined(model);
			expect(model.baseUrl).toBe(upstreamBaseUrl ?? baseUrl);
			const chat = runtime.find("moulimouli-cloud", "chat");
			expect(chat?.gatewayUrl ?? chat?.baseUrl).toBe(baseUrl);

			const requests: Request[] = [];
			const reply = await streamSimple(
				model,
				{ messages: [{ role: "user", content: "Hello", timestamp: 1 }] },
				{
					apiKey: await runtime.getApiKey(model),
					fetch: async (input, init) => {
						requests.push(new Request(input, init));
						return messagesReply();
					},
				},
			).result();

			expect(requests.map((request) => request.url)).toEqual(["https://models.example.com/llm/v1/messages"]);
			expect(requests[0].method).toBe("POST");
			expect(requests[0].headers.get("x-api-key")).toBe("desktop-jwt");
			expect(await requests[0].json()).toMatchObject({ model: id, stream: true });
			expect(reply.stopReason).toBe("stop");
			expect(reply.content).toEqual([{ type: "text", text: "Hi" }]);
		},
	);

	test("keeps a custom Messages gateway separate from the upstream model URL", async () => {
		const provider = {
			api: "anthropic-messages",
			baseUrl: "https://gateway.example.com/proxy/v1",
			models: [{ id: "custom", upstreamBaseUrl: "https://upstream.example.com" }],
		};
		const runtime = configuredRuntime(
			vi
				.fn<typeof globalThis.fetch>()
				.mockResolvedValue(jsonResponse({ code: 0, data: { providers: { provider } } })),
			"desktop-jwt",
		);
		await runtime.loadRemoteModels();
		expect(runtime.find("provider", "custom")).toMatchObject({
			baseUrl: "https://upstream.example.com",
			gatewayUrl: provider.baseUrl,
		});
	});

	test("reports unauthorized responses without mutating the catalog", async () => {
		const fetch = vi.fn<typeof globalThis.fetch>().mockResolvedValue(new Response(null, { status: 401 }));
		const runtime = configuredRuntime(fetch, "token");

		await expect(runtime.loadRemoteModels()).resolves.toBe("unauthorized");
		expect(runtime.getAll()).toEqual([]);
	});

	test("keeps the catalog unchanged for HTTP and schema failures", async () => {
		const fetch = vi
			.fn<typeof globalThis.fetch>()
			.mockResolvedValueOnce(new Response(null, { status: 503 }))
			.mockResolvedValueOnce(jsonResponse({ code: 0, data: { providers: [] } }));
		const runtime = configuredRuntime(fetch, "first-token");

		await expect(runtime.loadRemoteModels()).resolves.toBeUndefined();
		runtime.setServerToken("second-token");
		await expect(runtime.loadRemoteModels()).resolves.toBeUndefined();
		expect(fetch).toHaveBeenCalledTimes(2);
		expect(runtime.getAll()).toEqual([]);
	});

	test("accepts the moulimouli-api /api/v1/providers/models.json payload including curated fields", async () => {
		const fetch = vi.fn<typeof globalThis.fetch>().mockResolvedValue(
			jsonResponse({
				code: 0,
				message: "ok",
				data: {
					providers: {
						"moulimouli-cloud": {
							displayName: "MouliMouli Pro Cloud",
							icon: "https://portal.example.com/icon.png",
							api: "openai-completions",
							baseUrl: "https://portal.example.com/llm/v1",
							headers: {},
							models: [
								{
									id: "gpt-4o-mini",
									modelId: "gpt-4o-mini",
									name: "GPT-4o Mini Curated",
									api: "openai-completions",
									reasoning: false,
									input: ["text", "image"],
									cost: { input: 0.15, output: 0.6, cacheRead: 0, cacheWrite: 0 },
									contextWindow: 128000,
									maxTokens: 16384,
								},
								{
									id: "secret-reasoning",
									modelId: "secret-reasoning",
									name: "Secret Reasoning",
									api: "openai-responses",
									reasoning: true,
									reasoningLevels: ["low", "high"],
									defaultReasoningLevel: "high",
									input: ["text"],
									cost: { input: 3, output: 15, cacheRead: 0, cacheWrite: 0 },
									contextWindow: 200000,
								},
							],
						},
					},
				},
			}),
		);
		const runtime = configuredRuntime(fetch, "desktop-jwt");

		await runtime.loadRemoteModels();

		const mini = runtime.find("moulimouli-cloud", "gpt-4o-mini");
		expect(mini).toMatchObject({
			modelId: "gpt-4o-mini",
			name: "GPT-4o Mini Curated",
			api: "openai-completions",
			baseUrl: "https://portal.example.com/llm/v1",
			input: ["text", "image"],
			contextWindow: 128000,
			maxTokens: 16384,
		});
		const reasoning = runtime.find("moulimouli-cloud", "secret-reasoning");
		expect(reasoning).toMatchObject({
			api: "openai-responses",
			reasoning: true,
			reasoningLevels: ["low", "high"],
			defaultReasoningLevel: "high",
			contextWindow: 200000,
		});
	});
});

function createRuntime(fetch: typeof globalThis.fetch) {
	return createCodingAgentModelRuntime(new EmptyCredentialStore(), {
		modelsJsonPath: "missing-model-runtime-test.json",
		builtInModels: [],
		remoteSource: { fetch, timeoutMs: 100 },
	});
}

function configuredRuntime(fetch: typeof globalThis.fetch, token: string) {
	const runtime = createRuntime(fetch);
	runtime.setServerUrl("https://models.example.com");
	runtime.setServerToken(token);
	return runtime;
}

function jsonResponse(body: unknown): Response {
	return new Response(JSON.stringify(body), {
		status: 200,
		headers: { "Content-Type": "application/json" },
	});
}

function messagesReply(): Response {
	const events = [
		{
			type: "message_start",
			message: { role: "assistant", content: [], usage: { input_tokens: 1, output_tokens: 0 } },
		},
		{ type: "content_block_start", index: 0, content_block: { type: "text", text: "" } },
		{ type: "content_block_delta", index: 0, delta: { type: "text_delta", text: "Hi" } },
		{ type: "content_block_stop", index: 0 },
		{ type: "message_delta", delta: { stop_reason: "end_turn" }, usage: { output_tokens: 1 } },
		{ type: "message_stop" },
	];
	return new Response(events.map((event) => `event: ${event.type}\ndata: ${JSON.stringify(event)}\n\n`).join(""), {
		headers: { "Content-Type": "text/event-stream" },
	});
}
