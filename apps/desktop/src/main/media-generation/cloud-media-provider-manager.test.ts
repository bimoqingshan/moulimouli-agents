import { describe, expect, it, vi } from "vitest";
import { JobManager } from "../jobs/job-manager.js";
import { ASTRAVIA_IMAGE_PROVIDER_ID } from "./astravia-image-provider.js";
import { CloudMediaProviderManager } from "./cloud-media-provider-manager.js";
import { MediaArtifactStore } from "./media-artifact-store.js";
import { MediaProviderRegistry } from "./media-provider-registry.js";

describe("CloudMediaProviderManager", () => {
	it("自动注册线上拉取的图片与视频模型，并在登出清理后移除", () => {
		const registry = new MediaProviderRegistry(new JobManager());
		const notifyChanged = vi.fn();
		const manager = new CloudMediaProviderManager(registry, new MediaArtifactStore(), {
			getCloudBridge: () => ({
				fetchRemoteProviders: async () => ({ providers: {} }),
				requestGateway: async () => ({ ok: false, status: 500, code: -1, message: "" }),
				tryRefreshAccessToken: async () => ({ status: "unauthorized" }),
				isSignedIn: () => true,
			}),
			notifyChanged,
		});

		manager.syncFromRemoteProviders({
			"moulimouli-cloud": {
				displayName: "MouliMouli Cloud",
				baseUrl: "https://api.example.com/llm/v1",
				models: [
					{ id: "gpt-6.1-sol", category: "text" },
					{
						id: "gpt-image-2",
						name: "GPT Image 2",
						category: "image",
						mediaModes: ["text-to-image", "image-to-image"],
					},
					{ id: "seedance-2.5-flash-w", name: "Seedance 2.5", category: "video" },
				],
			},
		});

		const providers = registry.listProviders();
		expect(providers).toHaveLength(1);
		expect(providers[0]?.id).toBe(ASTRAVIA_IMAGE_PROVIDER_ID);
		expect(providers[0]?.displayName).toBe("MouliMouli Cloud");
		expect(providers[0]?.capabilities).toHaveLength(2);
		expect(providers[0]?.capabilities[0]).toMatchObject({
			kind: "image",
			defaultModelId: "gpt-image-2",
		});
		expect(providers[0]?.capabilities[1]).toMatchObject({
			kind: "video",
			defaultModelId: "seedance-2.5-flash-w",
		});
		expect(notifyChanged).toHaveBeenCalledTimes(1);

		// 相同签名重复同步不会重复通知
		manager.syncFromRemoteProviders({
			"moulimouli-cloud": {
				displayName: "MouliMouli Cloud",
				baseUrl: "https://api.example.com/llm/v1",
				models: [
					{
						id: "gpt-image-2",
						name: "GPT Image 2",
						category: "image",
						mediaModes: ["text-to-image", "image-to-image"],
					},
					{ id: "seedance-2.5-flash-w", name: "Seedance 2.5", category: "video" },
				],
			},
		});
		expect(notifyChanged).toHaveBeenCalledTimes(1);

		manager.clear();
		expect(registry.listProviders()).toHaveLength(0);
		expect(notifyChanged).toHaveBeenCalledTimes(2);
	});

	it("支持文生图执行与视频 OpenAI Videos -> NewAPI 协议回退及轮询下载", async () => {
		const calls: Array<{ url: string; method: string }> = [];
		const pngBase64 =
			"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
		const videoBytes = Buffer.from("fake-mp4-data");

		const fetchCloudLlm = vi.fn(async (url: string, init?: RequestInit) => {
			const method = init?.method ?? "GET";
			calls.push({ url, method });
			if (url.endsWith("/images/generations")) {
				return new Response(JSON.stringify({ data: [{ b64_json: pngBase64 }] }), { status: 200 });
			}
			if (url.endsWith("/videos") && method === "POST") {
				return new Response(JSON.stringify({ error: { message: "not found" } }), { status: 404 });
			}
			if (url.endsWith("/video/generations") && method === "POST") {
				return new Response(JSON.stringify({ task_id: "vid-task-1" }), { status: 200 });
			}
			if (url.endsWith("/video/generations/vid-task-1") && method === "GET") {
				return new Response(JSON.stringify({ status: "succeeded", video_url: "https://cdn.example.com/out.mp4" }), {
					status: 200,
				});
			}
			if (url === "https://cdn.example.com/out.mp4") {
				return new Response(videoBytes, { status: 200, headers: { "Content-Type": "video/mp4" } });
			}
			return new Response("unexpected", { status: 500 });
		});

		const jobs = new JobManager();
		const registry = new MediaProviderRegistry(jobs);
		const manager = new CloudMediaProviderManager(registry, new MediaArtifactStore(), {
			getCloudBridge: () => ({
				fetchRemoteProviders: async () => ({ providers: {} }),
				requestGateway: async () => ({ ok: false, status: 500, code: -1, message: "" }),
				fetchCloudLlm,
				tryRefreshAccessToken: async () => ({ status: "unauthorized" }),
				isSignedIn: () => true,
			}),
			notifyChanged: vi.fn(),
		});

		manager.syncFromRemoteProviders({
			"moulimouli-cloud": {
				displayName: "MouliMouli Cloud",
				baseUrl: "https://api.example.com/llm/v1",
				models: [
					{ id: "gpt-image-2", category: "image" },
					{ id: "seedance-2.5-flash-w", category: "video" },
				],
			},
		});

		const imageJob = await registry.submit(
			{
				ownerId: "owner-1",
				providerId: ASTRAVIA_IMAGE_PROVIDER_ID,
				operation: "generate",
				kind: "image",
				mode: "text-to-image",
				modelId: "gpt-image-2",
				prompt: "a cute cat",
				inputs: [],
			},
			new AbortController().signal,
		);
		expect(imageJob.status).toBe("succeeded");
		expect(imageJob.artifacts).toHaveLength(1);

		const videoJob = await registry.submit(
			{
				ownerId: "owner-1",
				providerId: ASTRAVIA_IMAGE_PROVIDER_ID,
				operation: "generate",
				kind: "video",
				mode: "text-to-video",
				modelId: "seedance-2.5-flash-w",
				prompt: "a flying bird",
				inputs: [],
			},
			new AbortController().signal,
		);
		expect(videoJob.status).toBe("running");

		const refreshed = await jobs.get("owner-1", videoJob.id, new AbortController().signal);
		expect(refreshed?.error).toBeUndefined();
		expect(refreshed).toMatchObject({ status: "succeeded" });
		expect(refreshed?.artifacts).toHaveLength(1);
		expect(calls.map((c) => `${c.method} ${c.url}`)).toContain("POST https://api.example.com/llm/v1/videos");
		expect(calls.map((c) => `${c.method} ${c.url}`)).toContain(
			"POST https://api.example.com/llm/v1/video/generations",
		);

		manager.dispose();
	});
});
