import { randomUUID } from "node:crypto";
import type {
	Disposable,
	MediaDimensions,
	MediaFailure,
	MediaProviderCapability,
	MediaProviderJob,
} from "@astravia-org/capability-sdk";
import { MEDIA_PROTOCOL_VERSION } from "@astravia-org/capability-sdk";
import {
	type CloudMediaCatalog,
	type CloudMediaModelSpec,
	extractCloudMediaCatalog,
} from "../../shared/model-classification.js";
import type { CloudBridge } from "../cloud-bridge.js";
import { ASTRAVIA_IMAGE_PROVIDER_ID } from "./astravia-image-provider.js";
import type { MediaArtifactStore } from "./media-artifact-store.js";
import { notifyMediaProvidersChanged } from "./media-provider-events.js";
import type { MediaHostProviderSubmitInput, MediaProviderRegistry } from "./media-provider-registry.js";
import { classifyMediaHttpFailure } from "./media-service-support.js";

const DEFAULT_SIZE = "1024x1024";
const SYNC_TTL_MS = 30_000;
const REQUEST_TIMEOUT_MS = 300_000;
const DOWNLOAD_TIMEOUT_MS = 180_000;
const ERROR_MESSAGE_MAX_LENGTH = 300;

type CloudFetch = (url: string, init?: RequestInit) => Promise<Response>;
type VideoTaskProtocol = "openai-videos" | "newapi-video";
type GenerateInput = Extract<MediaHostProviderSubmitInput, { readonly operation: "generate" }>;

export interface CloudMediaProviderManagerOptions {
	readonly getCloudBridge: () => CloudBridge | null;
	readonly notifyChanged?: () => void;
	readonly now?: () => number;
	readonly syncTtlMs?: number;
}

function failedJob(error: MediaFailure): MediaProviderJob {
	return { id: randomUUID(), status: "failed", error };
}

function dimensionsToSize(dimensions: MediaDimensions | undefined): string {
	return dimensions ? `${dimensions.width}x${dimensions.height}` : DEFAULT_SIZE;
}

function sniffImageMime(base64: string): string {
	const prefix = base64.slice(0, 24);
	if (prefix.startsWith("iVBORw0KGgo")) return "image/png";
	if (prefix.startsWith("/9j/")) return "image/jpeg";
	if (prefix.startsWith("UklGR")) return "image/webp";
	if (prefix.startsWith("R0lGOD")) return "image/gif";
	return "image/png";
}

function extensionForImageMime(mimeType: string): string {
	if (mimeType === "image/jpeg") return "jpg";
	if (mimeType === "image/webp") return "webp";
	if (mimeType === "image/gif") return "gif";
	return "png";
}

function record(value: unknown): Record<string, unknown> {
	return typeof value === "object" && value !== null ? (value as Record<string, unknown>) : {};
}

function stringAt(value: unknown, ...keys: string[]): string | undefined {
	let current = value;
	for (const key of keys) {
		const next = record(current)[key];
		if (next === undefined || next === null) return undefined;
		current = next;
	}
	return typeof current === "string" && current.trim().length > 0 ? current.trim() : undefined;
}

async function readJsonPayload(response: Response): Promise<unknown> {
	const text = await response.text();
	if (!text) return {};
	try {
		return JSON.parse(text);
	} catch {
		return { message: text.slice(0, ERROR_MESSAGE_MAX_LENGTH) };
	}
}

function extractErrorMessage(payload: unknown, fallback: string): string {
	return (
		stringAt(payload, "error", "message") ??
		(typeof record(payload).error === "string" ? (record(payload).error as string) : undefined) ??
		stringAt(payload, "message") ??
		stringAt(payload, "output", "message") ??
		stringAt(payload, "data", "task_status_msg") ??
		fallback
	).slice(0, ERROR_MESSAGE_MAX_LENGTH);
}

function httpFailure(status: number, payload: unknown): MediaFailure {
	const message = extractErrorMessage(payload, `HTTP ${status}`);
	const classified = classifyMediaHttpFailure(status, message);
	if (classified) return classified;
	if (status === 400 && /content|policy|safety|moderation/i.test(message)) {
		return { code: "content-rejected", message, retryable: false };
	}
	if (status === 400 || status === 404 || status === 422) {
		return { code: "invalid-request", message, retryable: false };
	}
	return { code: "provider-failed", message, retryable: status === 408 || status === 429 || status >= 500 };
}

function catalogSignature(catalog: CloudMediaCatalog | null): string {
	if (!catalog) return "";
	if (catalog.imageModels.length === 0 && catalog.videoModels.length === 0) return "";
	return JSON.stringify({
		providerKey: catalog.providerKey,
		displayName: catalog.displayName,
		baseUrl: catalog.baseUrl,
		imageModels: catalog.imageModels.map((m) => ({ id: m.id, name: m.name, modes: m.modes })),
		videoModels: catalog.videoModels.map((m) => ({ id: m.id, name: m.name, modes: m.modes })),
	});
}

function buildCapability(
	kind: "image" | "video",
	models: readonly CloudMediaModelSpec[],
	displayName: string,
): MediaProviderCapability {
	const modeSet = new Set(models.flatMap((m) => m.modes));
	return {
		operation: "generate",
		kind,
		modes: [...modeSet],
		models: models.map((m) => ({
			id: m.id,
			displayName: m.name,
			sourceDisplayName: displayName,
			modes: [...m.modes],
			...(m.aspectRatios ? { aspectRatios: [...m.aspectRatios] } : {}),
			...(m.resolutions ? { resolutions: [...m.resolutions] } : {}),
			...(m.defaultResolution ? { defaultResolution: m.defaultResolution } : {}),
		})),
		defaultModelId: models[0]!.id,
		...(kind === "image"
			? { aspectRatios: ["1:1", "16:9", "9:16", "4:3", "3:4", "2:3", "3:2"] }
			: {
					aspectRatios: ["16:9", "9:16", "1:1", "4:3", "3:4"],
					resolutions: ["480p", "720p", "1080p"],
					defaultResolution: "720p",
					durationsSeconds: [4, 5, 6, 8, 10, 12],
				}),
	};
}

function prefersNewApiVideoProtocol(model: CloudMediaModelSpec | undefined): boolean {
	const endpoints = model?.supportedEndpoints ?? [];
	if (endpoints.length === 0) return false;
	const hasNewApi = endpoints.some((ep) => ep.includes("video/generations"));
	const hasOpenAi = endpoints.some((ep) => ep === "openai-video" || ep.endsWith("/videos"));
	return hasNewApi && !hasOpenAi;
}

function findVideoUrl(payload: unknown): string | undefined {
	return (
		stringAt(payload, "video_url") ??
		stringAt(payload, "url") ??
		stringAt(payload, "output", "video_url") ??
		stringAt(payload, "output", "url") ??
		stringAt(payload, "data", "video_url") ??
		stringAt(payload, "data", "url") ??
		stringAt(payload, "content", "video_url")
	);
}

function taskStatus(payload: unknown): string {
	return (
		stringAt(payload, "status") ??
		stringAt(payload, "data", "status") ??
		stringAt(payload, "task_status") ??
		stringAt(payload, "data", "task_status") ??
		stringAt(payload, "output", "task_status") ??
		""
	).toLowerCase();
}

function isFailedStatus(status: string): boolean {
	return (
		status === "failed" ||
		status === "failure" ||
		status === "fail" ||
		status === "error" ||
		status === "cancelled" ||
		status === "canceled"
	);
}

function isSucceededStatus(status: string): boolean {
	return status === "completed" || status === "succeeded" || status === "succeed" || status === "success";
}

/**
 * 动态把线上拉取的 MouliMouli Cloud 图片与视频模型注册到宿主 `MediaProviderRegistry`。
 * 所有请求统一通过 `CloudBridge.fetchCloudLlm`（同源注入 JWT + 401 单飞刷新，外链 CDN 不带鉴权头）。
 */
export class CloudMediaProviderManager {
	private registration: Disposable | undefined;
	private currentSignature = "";
	private lastSyncedAt = 0;
	private syncInFlight: Promise<void> | null = null;
	private readonly taskProtocols = new Map<string, VideoTaskProtocol>();
	private readonly now: () => number;
	private readonly syncTtlMs: number;
	private readonly notifyChanged: () => void;

	constructor(
		private readonly registry: MediaProviderRegistry,
		private readonly artifacts: MediaArtifactStore,
		private readonly options: CloudMediaProviderManagerOptions,
	) {
		this.now = options.now ?? (() => Date.now());
		this.syncTtlMs = options.syncTtlMs ?? SYNC_TTL_MS;
		this.notifyChanged = options.notifyChanged ?? notifyMediaProvidersChanged;
	}

	syncFromRemoteProviders(remoteProviders: Record<string, unknown>): void {
		const catalog = extractCloudMediaCatalog(remoteProviders);
		const nextSignature = catalogSignature(catalog);
		if (nextSignature === this.currentSignature) return;
		this.currentSignature = nextSignature;
		this.registration?.dispose();
		this.registration = undefined;

		if (!catalog || (catalog.imageModels.length === 0 && catalog.videoModels.length === 0)) {
			this.notifyChanged();
			return;
		}

		const capabilities: MediaProviderCapability[] = [];
		if (catalog.imageModels.length > 0) {
			capabilities.push(buildCapability("image", catalog.imageModels, catalog.displayName));
		}
		if (catalog.videoModels.length > 0) {
			capabilities.push(buildCapability("video", catalog.videoModels, catalog.displayName));
		}
		const videoModelMap = new Map(catalog.videoModels.map((m) => [m.id, m]));
		const baseUrl = catalog.baseUrl;

		this.registration = this.registry.registerProvider({
			descriptor: {
				id: ASTRAVIA_IMAGE_PROVIDER_ID,
				ownerId: "desktop-app",
				displayName: catalog.displayName,
				protocolVersion: MEDIA_PROTOCOL_VERSION,
				capabilities,
			},
			submit: (input, context) => {
				if (input.operation !== "generate") {
					return Promise.resolve(
						failedJob({
							code: "operation-unsupported",
							message: `${catalog.displayName} does not support ${input.operation}`,
							retryable: false,
						}),
					);
				}
				const cloudFetch = this.options.getCloudBridge()?.fetchCloudLlm;
				if (!cloudFetch) {
					return Promise.resolve(
						failedJob({
							code: "provider-unavailable",
							message: `${catalog.displayName} is not signed in or unavailable`,
							retryable: false,
						}),
					);
				}
				if (input.kind === "image") {
					return this.submitImage(cloudFetch, baseUrl, catalog, input, context.ownerId, context.signal);
				}
				return this.submitVideo(
					cloudFetch,
					baseUrl,
					input,
					videoModelMap.get(input.modelId ?? catalog.videoModels[0]?.id ?? ""),
					context.signal,
				);
			},
			getJob: (jobId, context) => {
				const cloudFetch = this.options.getCloudBridge()?.fetchCloudLlm;
				if (!cloudFetch) {
					return Promise.resolve(
						failedJob({
							code: "provider-unavailable",
							message: `${catalog.displayName} is not signed in or unavailable`,
							retryable: false,
						}),
					);
				}
				return this.pollVideoJob(cloudFetch, baseUrl, jobId, context.ownerId, context.signal);
			},
		});
		this.notifyChanged();
	}

	async ensureSynced(options: { readonly force?: boolean } = {}): Promise<void> {
		const bridge = this.options.getCloudBridge();
		if (!bridge?.isSignedIn()) {
			if (this.currentSignature) this.clear();
			return;
		}
		const stale = this.now() - this.lastSyncedAt >= this.syncTtlMs;
		if (!options.force && this.lastSyncedAt > 0 && !stale) return;
		if (this.syncInFlight) return this.syncInFlight;
		this.syncInFlight = (async () => {
			try {
				const result = await bridge.fetchRemoteProviders();
				if (!result.error || Object.keys(result.providers).length > 0) {
					this.lastSyncedAt = this.now();
					this.syncFromRemoteProviders(result.providers);
				}
			} catch {
				// 拉取失败保留上次注册状态
			}
		})();
		try {
			await this.syncInFlight;
		} finally {
			this.syncInFlight = null;
		}
	}

	clear(): void {
		const hadRegistration = Boolean(this.registration) || this.currentSignature !== "";
		this.registration?.dispose();
		this.registration = undefined;
		this.currentSignature = "";
		this.lastSyncedAt = 0;
		this.taskProtocols.clear();
		if (hadRegistration) this.notifyChanged();
	}

	dispose(): void {
		this.registration?.dispose();
		this.registration = undefined;
		this.currentSignature = "";
		this.taskProtocols.clear();
	}

	private async submitImage(
		cloudFetch: CloudFetch,
		baseUrl: string,
		catalog: CloudMediaCatalog,
		input: GenerateInput,
		ownerId: string,
		signal: AbortSignal,
	): Promise<MediaProviderJob> {
		const modelId = input.modelId ?? catalog.imageModels[0]?.id;
		if (!modelId) {
			return failedJob({
				code: "provider-unavailable",
				message: "No cloud image model is available",
				retryable: false,
			});
		}
		const size = dimensionsToSize(input.dimensions);
		const requestSignal = AbortSignal.any([signal, AbortSignal.timeout(REQUEST_TIMEOUT_MS)]);
		let response: Response;
		try {
			if (input.mode === "image-to-image") {
				const source = input.inputs[0];
				if (input.inputs.length !== 1 || source?.kind !== "image") {
					return failedJob({
						code: "invalid-request",
						message: "Image editing requires exactly one image",
						retryable: false,
					});
				}
				const resolved = await this.artifacts.resolveInput(source);
				const form = new FormData();
				form.set("model", modelId);
				form.set("prompt", input.prompt);
				form.set("n", "1");
				form.set("size", size);
				form.set(
					"image",
					new Blob([new Uint8Array(resolved.data)], { type: resolved.mimeType }),
					`image.${extensionForImageMime(resolved.mimeType)}`,
				);
				response = await cloudFetch(`${baseUrl}/images/edits`, {
					method: "POST",
					body: form,
					signal: requestSignal,
				});
			} else {
				response = await cloudFetch(`${baseUrl}/images/generations`, {
					method: "POST",
					headers: { "Content-Type": "application/json" },
					body: JSON.stringify({ model: modelId, prompt: input.prompt, n: 1, size }),
					signal: requestSignal,
				});
			}
		} catch (error) {
			if (signal.aborted) throw error;
			const timedOut = error instanceof Error && error.name === "TimeoutError";
			return failedJob({
				code: timedOut ? "provider-timeout" : "provider-failed",
				message: timedOut
					? "Image request timed out"
					: error instanceof Error
						? error.message
						: "Image request failed",
				retryable: true,
			});
		}
		const payload = await readJsonPayload(response);
		if (!response.ok) return failedJob(httpFailure(response.status, payload));
		const data = record(payload).data;
		const first = Array.isArray(data) ? record(data[0]) : undefined;
		let base64 = typeof first?.b64_json === "string" && first.b64_json ? first.b64_json : undefined;
		let mimeType = base64 ? sniffImageMime(base64) : undefined;
		if (!base64 && typeof first?.url === "string" && first.url) {
			const downloaded = await this.downloadMedia(cloudFetch, first.url, "image", signal);
			if ("code" in downloaded) return failedJob(downloaded);
			base64 = downloaded.base64;
			mimeType = downloaded.mimeType;
		}
		if (!base64 || !mimeType) {
			return failedJob({
				code: "provider-failed",
				message: "Cloud image response did not include image data",
				retryable: false,
			});
		}
		const match = /^(\d+)x(\d+)$/.exec(size);
		const artifact = await this.artifacts.putBase64(ownerId, base64, {
			kind: "image",
			mimeType,
			...(match && input.dimensions ? { width: Number(match[1]), height: Number(match[2]) } : {}),
		});
		return { id: randomUUID(), status: "succeeded", progress: 1, artifacts: [artifact] };
	}

	private async submitVideo(
		cloudFetch: CloudFetch,
		baseUrl: string,
		input: GenerateInput,
		modelSpec: CloudMediaModelSpec | undefined,
		signal: AbortSignal,
	): Promise<MediaProviderJob> {
		const modelId = input.modelId ?? modelSpec?.id;
		if (!modelId) {
			return failedJob({
				code: "provider-unavailable",
				message: "No cloud video model is available",
				retryable: false,
			});
		}
		const resolvedInputs: Array<{
			kind: "image" | "video" | "audio";
			bytes: Buffer;
			mimeType: string;
			dataUrl: string;
		}> = [];
		for (const item of input.inputs) {
			if (item.kind !== "image" && item.kind !== "video" && item.kind !== "audio") continue;
			const resolved = await this.artifacts.resolveInput(item);
			resolvedInputs.push({
				kind: item.kind,
				bytes: resolved.data,
				mimeType: resolved.mimeType,
				dataUrl: `data:${resolved.mimeType};base64,${resolved.data.toString("base64")}`,
			});
		}

		const submitViaOpenAi = async (): Promise<{ status: number; job: MediaProviderJob }> => {
			const form = new FormData();
			form.set("model", modelId);
			form.set("prompt", input.prompt);
			if (input.durationSeconds !== undefined) form.set("seconds", String(input.durationSeconds));
			if (input.aspectRatio) form.set("size", input.aspectRatio);
			if (input.resolution) form.set("resolution_name", input.resolution);
			const images = resolvedInputs.filter((item) => item.kind === "image");
			for (const [idx, image] of images.entries()) {
				form.append(
					idx === 0 ? "input_reference" : "input_reference[]",
					new Blob([new Uint8Array(image.bytes)], { type: image.mimeType }),
					`input-reference.${extensionForImageMime(image.mimeType)}`,
				);
			}
			const response = await cloudFetch(`${baseUrl}/videos`, {
				method: "POST",
				body: form,
				signal: AbortSignal.any([signal, AbortSignal.timeout(REQUEST_TIMEOUT_MS)]),
			});
			const payload = await readJsonPayload(response);
			if (!response.ok) return { status: response.status, job: failedJob(httpFailure(response.status, payload)) };
			const taskId = stringAt(payload, "id") ?? stringAt(payload, "task_id") ?? stringAt(payload, "data", "id");
			if (!taskId) {
				return {
					status: response.status,
					job: failedJob({
						code: "provider-failed",
						message: extractErrorMessage(payload, "Cloud video task was not created"),
						retryable: false,
					}),
				};
			}
			this.taskProtocols.set(taskId, "openai-videos");
			return { status: response.status, job: { id: taskId, status: "running" } };
		};

		const submitViaNewApi = async (): Promise<MediaProviderJob> => {
			const body: Record<string, unknown> = {
				model: modelId,
				prompt: input.prompt,
				...(input.durationSeconds !== undefined ? { seconds: String(input.durationSeconds) } : {}),
				aspect_ratio: input.aspectRatio ?? "16:9",
				...(input.resolution ? { resolution: input.resolution } : {}),
			};
			const imageUrls = resolvedInputs.filter((i) => i.kind === "image").map((i) => i.dataUrl);
			const videoUrls = resolvedInputs.filter((i) => i.kind === "video").map((i) => i.dataUrl);
			const audioUrls = resolvedInputs.filter((i) => i.kind === "audio").map((i) => i.dataUrl);
			if (imageUrls.length > 0) body.image_urls = imageUrls;
			if (videoUrls.length > 0) body.video_urls = videoUrls;
			if (audioUrls.length > 0) body.audio_urls = audioUrls;
			const response = await cloudFetch(`${baseUrl}/video/generations`, {
				method: "POST",
				headers: { "Content-Type": "application/json" },
				body: JSON.stringify(body),
				signal: AbortSignal.any([signal, AbortSignal.timeout(REQUEST_TIMEOUT_MS)]),
			});
			const payload = await readJsonPayload(response);
			if (!response.ok) return failedJob(httpFailure(response.status, payload));
			const taskId = stringAt(payload, "task_id") ?? stringAt(payload, "id") ?? stringAt(payload, "data", "task_id");
			if (!taskId) {
				return failedJob({
					code: "provider-failed",
					message: extractErrorMessage(payload, "Cloud video task was not created"),
					retryable: false,
				});
			}
			this.taskProtocols.set(taskId, "newapi-video");
			return { id: taskId, status: "running" };
		};

		try {
			if (prefersNewApiVideoProtocol(modelSpec)) {
				return await submitViaNewApi();
			}
			const openAiResult = await submitViaOpenAi();
			if (openAiResult.status === 404 || openAiResult.status === 405) {
				return await submitViaNewApi();
			}
			return openAiResult.job;
		} catch (error) {
			if (signal.aborted) throw error;
			const timedOut = error instanceof Error && error.name === "TimeoutError";
			return failedJob({
				code: timedOut ? "provider-timeout" : "provider-failed",
				message: timedOut
					? "Video request timed out"
					: error instanceof Error
						? error.message
						: "Video request failed",
				retryable: true,
			});
		}
	}

	private async pollVideoJob(
		cloudFetch: CloudFetch,
		baseUrl: string,
		jobId: string,
		ownerId: string,
		signal: AbortSignal,
	): Promise<MediaProviderJob> {
		const protocol = this.taskProtocols.get(jobId) ?? "openai-videos";
		const path =
			protocol === "newapi-video"
				? `${baseUrl}/video/generations/${encodeURIComponent(jobId)}`
				: `${baseUrl}/videos/${encodeURIComponent(jobId)}`;
		let response: Response;
		try {
			response = await cloudFetch(path, {
				method: "GET",
				signal: AbortSignal.any([signal, AbortSignal.timeout(30_000)]),
			});
		} catch (error) {
			if (signal.aborted) throw error;
			return failedJob({
				code: "provider-failed",
				message: error instanceof Error ? error.message : "Video status request failed",
				retryable: true,
			});
		}
		const payload = await readJsonPayload(response);
		if (!response.ok) return failedJob(httpFailure(response.status, payload));
		const status = taskStatus(payload);
		if (isFailedStatus(status)) {
			this.taskProtocols.delete(jobId);
			return failedJob({
				code: "provider-failed",
				message: extractErrorMessage(payload, "Cloud video generation failed"),
				retryable: false,
			});
		}
		if (!isSucceededStatus(status)) return { id: jobId, status: "running" };
		const videoUrl =
			findVideoUrl(payload) ??
			(protocol === "openai-videos" ? `${baseUrl}/videos/${encodeURIComponent(jobId)}/content` : undefined);
		if (!videoUrl) {
			this.taskProtocols.delete(jobId);
			return failedJob({
				code: "provider-failed",
				message: "Cloud video service returned no video URL",
				retryable: false,
			});
		}
		const downloaded = await this.downloadMedia(cloudFetch, videoUrl, "video", signal);
		this.taskProtocols.delete(jobId);
		if ("code" in downloaded) return failedJob(downloaded);
		const artifact = await this.artifacts.putBase64(ownerId, downloaded.base64, {
			kind: "video",
			mimeType: downloaded.mimeType,
		});
		return { id: jobId, status: "succeeded", progress: 1, artifacts: [artifact] };
	}

	private async downloadMedia(
		cloudFetch: CloudFetch,
		url: string,
		kind: "image" | "video",
		signal: AbortSignal,
	): Promise<{ base64: string; mimeType: string } | MediaFailure> {
		try {
			const response = await cloudFetch(url, {
				method: "GET",
				signal: AbortSignal.any([signal, AbortSignal.timeout(DOWNLOAD_TIMEOUT_MS)]),
			});
			if (!response.ok) {
				return {
					code: "provider-failed",
					message: `Media download returned HTTP ${response.status}`,
					retryable: response.status >= 500,
				};
			}
			const bytes = Buffer.from(await response.arrayBuffer());
			const base64 = bytes.toString("base64");
			const header = response.headers.get("content-type")?.split(";")[0]?.trim();
			const mimeType =
				kind === "image"
					? header?.startsWith("image/")
						? header
						: sniffImageMime(base64)
					: header?.startsWith("video/")
						? header
						: "video/mp4";
			return { base64, mimeType };
		} catch (error) {
			if (signal.aborted) throw error;
			return {
				code: "provider-failed",
				message: error instanceof Error ? error.message : "Media download failed",
				retryable: true,
			};
		}
	}
}
