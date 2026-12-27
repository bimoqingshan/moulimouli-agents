import { describe, expect, it } from "vitest";
import {
	classifyRemoteModel,
	countModelsByCategory,
	extractCloudMediaCatalog,
	isTextChatModel,
	resolveModelFamily,
} from "./model-classification";

describe("model-classification", () => {
	it("按显式 category、supportedEndpoints 与名称规则准确分类", () => {
		expect(classifyRemoteModel({ id: "seedance-2.5-flash-w" })).toBe("video");
		expect(classifyRemoteModel({ id: "seedance2.6-stable" })).toBe("video");
		expect(classifyRemoteModel({ id: "happywan-prime" })).toBe("video");
		expect(classifyRemoteModel({ id: "gpt-6.1-sol" })).toBe("text");
		expect(classifyRemoteModel({ id: "gpt-image-2" })).toBe("image");
		expect(classifyRemoteModel({ id: "flux-pro" })).toBe("image");
		expect(classifyRemoteModel({ id: "whisper-1" })).toBe("audio");
		expect(classifyRemoteModel({ id: "text-embedding-3-large" })).toBe("embedding");
		expect(classifyRemoteModel({ id: "custom-x", category: "video" })).toBe("video");
		expect(classifyRemoteModel({ id: "custom-y", supportedEndpoints: ["image-generation", "openai"] })).toBe("image");
		expect(isTextChatModel({ id: "claude-sonnet-4-6" })).toBe(true);
		expect(isTextChatModel({ id: "seedance-2.5-flash-w" })).toBe(false);
	});

	it("归一化模型系列用于图 2 分类分组", () => {
		expect(resolveModelFamily({ id: "claude-sonnet-4-6" }).label).toBe("Anthropic");
		expect(resolveModelFamily({ id: "gpt-6.1-sol" }).label).toBe("OpenAI");
		expect(resolveModelFamily({ id: "gemini-2.5-pro" }).label).toBe("Google");
		expect(resolveModelFamily({ id: "deepseek-v3.2" }).label).toBe("DeepSeek");
		expect(resolveModelFamily({ id: "qwen3-coder-plus" }).label).toBe("Qwen");
		expect(resolveModelFamily({ id: "glm-5" }).label).toBe("GLM");
		expect(resolveModelFamily({ id: "kimi-k2.5" }).label).toBe("Kimi");
		expect(resolveModelFamily({ id: "seedance-2.5-flash-w" }).label).toBe("Doubao");
		expect(resolveModelFamily({ id: "unknown-x" }).label).toBe("Other");
	});

	it("从远程目录提取云端图片与视频模型及分类计数", () => {
		const models = [
			{ id: "claude-sonnet-4-6", category: "text" },
			{ id: "gpt-6.1-sol", category: "text" },
			{ id: "gpt-image-2", name: "GPT Image 2", category: "image", mediaModes: ["text-to-image", "image-to-image"] },
			{ id: "seedance-2.5-flash-w", name: "Seedance 2.5 Flash", category: "video" },
			{ id: "whisper-1", category: "audio" },
		];
		expect(countModelsByCategory(models)).toEqual({
			text: 2,
			image: 1,
			video: 1,
			audio: 1,
			embedding: 0,
		});
		const catalog = extractCloudMediaCatalog({
			"moulimouli-cloud": {
				displayName: "MouliMouli Cloud",
				baseUrl: "https://api.example.com/llm/v1/",
				models,
			},
		});
		expect(catalog).not.toBeNull();
		expect(catalog?.baseUrl).toBe("https://api.example.com/llm/v1");
		expect(catalog?.imageModels.map((m) => m.id)).toEqual(["gpt-image-2"]);
		expect(catalog?.videoModels.map((m) => m.id)).toEqual(["seedance-2.5-flash-w"]);
		expect(catalog?.videoModels[0]?.modes).toContain("text-to-video");
	});
});
