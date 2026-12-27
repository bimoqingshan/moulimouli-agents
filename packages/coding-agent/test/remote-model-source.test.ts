import { describe, expect, it } from "vitest";
import { loadRemoteModelSource } from "../src/models/remote/remote-model-source.js";

describe("loadRemoteModelSource 分类过滤", () => {
	it("接受分类字段并仅向聊天运行时暴露文本模型", async () => {
		const payload = {
			code: 0,
			message: "",
			data: {
				providers: {
					"moulimouli-cloud": {
						api: "openai-completions",
						baseUrl: "https://api.example.com/llm/v1",
						models: [
							{
								id: "claude-sonnet-4-6",
								name: "Claude Sonnet 4.6",
								api: "anthropic-messages",
								category: "text",
								vendor: "Anthropic",
								input: ["text", "image"],
								reasoning: true,
							},
							{
								id: "gpt-6.1-sol",
								name: "gpt-6.1-sol",
								tags: ["chat"],
							},
							{
								id: "seedance-2.5-flash-w",
								name: "seedance-2.5-flash-w",
								category: "video",
								vendor: "ByteDance",
								mediaModes: ["text-to-video", "image-to-video"],
							},
							{
								id: "happywan-prime",
								name: "happywan-prime",
							},
							{
								id: "gpt-image-2",
								name: "GPT Image 2",
								category: "image",
								mediaModes: ["text-to-image", "image-to-image"],
							},
							{
								id: "whisper-1",
								category: "audio",
							},
							{
								id: "text-embedding-3-large",
								category: "embedding",
							},
						],
					},
				},
			},
		};

		const result = await loadRemoteModelSource("https://api.example.com/api/v1", "jwt", {
			fetch: async () => new Response(JSON.stringify(payload), { status: 200 }),
		});

		expect(result.status).toBe("loaded");
		expect(result.models.map((m) => m.id)).toEqual(["claude-sonnet-4-6", "gpt-6.1-sol"]);
		expect([...result.modelKeys]).toEqual(["moulimouli-cloud/claude-sonnet-4-6", "moulimouli-cloud/gpt-6.1-sol"]);
	});
});
