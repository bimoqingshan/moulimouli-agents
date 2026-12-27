import type { MediaGenerationMode } from "@astravia-org/capability-sdk";

export type RemoteModelCategory = "text" | "image" | "video" | "audio" | "embedding";

export const REMOTE_MODEL_CATEGORY_ORDER: readonly RemoteModelCategory[] = [
	"text",
	"image",
	"video",
	"audio",
	"embedding",
];

export interface ModelFamilyInfo {
	readonly id: string;
	readonly label: string;
	readonly order: number;
}

export interface ClassifiableModelLike {
	readonly id: string;
	readonly modelId?: string;
	readonly name?: string;
	readonly category?: string;
	readonly vendor?: string;
	readonly tags?: readonly string[];
	readonly supportedEndpoints?: readonly string[];
	readonly mediaModes?: readonly string[];
	readonly api?: string;
	readonly input?: readonly string[];
	readonly reasoning?: boolean;
}

export interface RemoteProviderLike {
	readonly displayName?: string;
	readonly name?: string;
	readonly api?: string;
	readonly baseUrl?: string;
	readonly icon?: string;
	readonly models?: readonly ClassifiableModelLike[];
}

export interface CloudMediaModelSpec {
	readonly id: string;
	readonly name: string;
	readonly kind: "image" | "video";
	readonly modes: readonly MediaGenerationMode[];
	readonly supportedEndpoints?: readonly string[];
	readonly aspectRatios?: readonly string[];
	readonly resolutions?: readonly string[];
	readonly defaultResolution?: string;
	readonly durationsSeconds?: readonly number[];
}

export interface CloudMediaCatalog {
	readonly providerKey: string;
	readonly displayName: string;
	readonly baseUrl: string;
	readonly imageModels: readonly CloudMediaModelSpec[];
	readonly videoModels: readonly CloudMediaModelSpec[];
	readonly counts: Record<RemoteModelCategory, number>;
}

const VALID_CATEGORIES = new Set<RemoteModelCategory>(REMOTE_MODEL_CATEGORY_ORDER);
const PREFERRED_CLOUD_PROVIDER_KEYS = ["moulimouli-cloud", "moulimouli-go", "astravia-go"] as const;

const VIDEO_NAME_PATTERNS = [
	"seedance",
	"happywan",
	"wan-video",
	"kling",
	"sora",
	"veo-",
	"veo2",
	"veo3",
	"hailuo",
	"vidu",
	"jimeng",
	"runway",
	"luma",
	"pika",
	"cogvideo",
	"pixverse",
	"minimax-video",
	"-video",
	"_video",
	"-t2v",
	"-i2v",
	"-v2v",
	"-kf2v",
	"t2v-",
	"i2v-",
] as const;

const IMAGE_NAME_PATTERNS = [
	"dall-e",
	"gpt-image-",
	"qwen-image",
	"z-image",
	"seedream",
	"nano-banana",
	"midjourney",
	"mj_",
	"recraft",
	"ideogram",
	"kolors",
	"sdxl",
	"stable-diffusion",
	"flux-",
	"flux.1-",
	"flux-pro",
	"flux-dev",
	"flux-schnell",
	"imagen-",
	"wan2.7-image",
	"wan2.6-image",
	"wan2.6-t2i",
	"wan2.5-t2i",
	"wan2.2-t2i",
	"wanx2.",
	"-t2i",
	"-i2i",
	"t2i-",
	"i2i-",
] as const;

const AUDIO_NAME_PATTERNS = [
	"whisper",
	"tts-",
	"gpt-4o-audio",
	"gpt-4o-transcribe",
	"gpt-4o-mini-tts",
	"suno",
	"udio",
	"music-",
	"cosyvoice",
	"sensevoice",
	"paraformer",
] as const;

const EMBEDDING_NAME_PATTERNS = ["embedding", "bge-", "rerank", "bce-reranker"] as const;

const FAMILY_TABLE: readonly ModelFamilyInfo[] = [
	{ id: "anthropic", label: "Anthropic", order: 10 },
	{ id: "openai", label: "OpenAI", order: 20 },
	{ id: "google", label: "Google", order: 30 },
	{ id: "deepseek", label: "DeepSeek", order: 40 },
	{ id: "qwen", label: "Qwen", order: 50 },
	{ id: "zhipu", label: "GLM", order: 60 },
	{ id: "moonshot", label: "Kimi", order: 70 },
	{ id: "minimax", label: "MiniMax", order: 80 },
	{ id: "bytedance", label: "Doubao", order: 90 },
	{ id: "xai", label: "xAI", order: 100 },
	{ id: "meta", label: "Llama", order: 110 },
	{ id: "mistral", label: "Mistral", order: 120 },
	{ id: "kuaishou", label: "Kling", order: 130 },
	{ id: "other", label: "Other", order: 999 },
];

const FAMILY_BY_ID = new Map(FAMILY_TABLE.map((entry) => [entry.id, entry]));

const DEFAULT_IMAGE_MODES: readonly MediaGenerationMode[] = ["text-to-image", "image-to-image"];
const DEFAULT_VIDEO_MODES: readonly MediaGenerationMode[] = ["text-to-video", "image-to-video", "reference-to-video"];
const DEFAULT_IMAGE_RATIOS: readonly string[] = ["1:1", "16:9", "9:16", "4:3", "3:4", "2:3", "3:2"];
const DEFAULT_VIDEO_RATIOS: readonly string[] = ["16:9", "9:16", "1:1", "4:3", "3:4"];
const DEFAULT_VIDEO_RESOLUTIONS: readonly string[] = ["480p", "720p", "1080p"];
const DEFAULT_VIDEO_DURATIONS: readonly number[] = [4, 5, 6, 8, 10, 12];

function containsAny(value: string, patterns: readonly string[]): boolean {
	return patterns.some((pattern) => value.includes(pattern));
}

function isWanVideoName(lower: string): boolean {
	if (lower.includes("happywan") || lower.includes("wan-video")) return true;
	if (lower.includes("wan2.") || lower.includes("wanx")) {
		return containsAny(lower, ["-i2v", "-t2v", "-kf2v", "-v2v", "_i2v", "_t2v", "_kf2v", "video"]);
	}
	return false;
}

export function classifyRemoteModel(model: ClassifiableModelLike): RemoteModelCategory {
	const explicit = model.category?.trim().toLowerCase() as RemoteModelCategory | undefined;
	if (explicit && VALID_CATEGORIES.has(explicit)) return explicit;

	const endpoints = model.supportedEndpoints ?? [];
	if (endpoints.some((ep) => ep === "openai-video" || ep === "video")) return "video";
	if (endpoints.some((ep) => ep === "image-generation")) return "image";
	if (endpoints.some((ep) => ep === "embeddings" || ep === "jina-rerank")) return "embedding";
	if (endpoints.some((ep) => ep === "openai-audio" || ep === "openai-music")) return "audio";

	const modes = model.mediaModes ?? [];
	if (modes.some((mode) => mode.includes("video"))) return "video";
	if (modes.some((mode) => mode.includes("image"))) return "image";

	const lower = (model.modelId || model.id).trim().toLowerCase();
	const tags = (model.tags ?? []).join(",").toLowerCase();

	if (
		containsAny(lower, VIDEO_NAME_PATTERNS) ||
		isWanVideoName(lower) ||
		containsAny(tags, ["视频生成", "video-gen", "text-to-video", "image-to-video"])
	) {
		return "video";
	}
	if (
		containsAny(lower, IMAGE_NAME_PATTERNS) ||
		(lower.includes("gemini") && lower.includes("-image")) ||
		(lower.endsWith("-image") && !lower.includes("vision")) ||
		containsAny(tags, ["图片生成", "图像生成", "image-gen", "text-to-image", "image-to-image"])
	) {
		return "image";
	}
	if (containsAny(lower, AUDIO_NAME_PATTERNS)) return "audio";
	if (containsAny(lower, EMBEDDING_NAME_PATTERNS)) return "embedding";
	return "text";
}

export function isTextChatModel(model: ClassifiableModelLike): boolean {
	return classifyRemoteModel(model) === "text";
}

function familyFromLabel(raw: string): ModelFamilyInfo | undefined {
	const lower = raw.trim().toLowerCase();
	if (!lower) return undefined;
	if (containsAny(lower, ["anthropic", "claude"])) return FAMILY_BY_ID.get("anthropic");
	if (containsAny(lower, ["openai", "gpt", "sora", "dall-e", "whisper"])) return FAMILY_BY_ID.get("openai");
	if (containsAny(lower, ["google", "gemini", "veo", "imagen", "gemma"])) return FAMILY_BY_ID.get("google");
	if (lower.includes("deepseek")) return FAMILY_BY_ID.get("deepseek");
	if (containsAny(lower, ["qwen", "alibaba", "dashscope", "tongyi", "qwq", "wan"])) return FAMILY_BY_ID.get("qwen");
	if (containsAny(lower, ["zhipu", "glm", "chatglm", "cogvideo", "bigmodel"])) return FAMILY_BY_ID.get("zhipu");
	if (containsAny(lower, ["moonshot", "kimi"])) return FAMILY_BY_ID.get("moonshot");
	if (containsAny(lower, ["minimax", "hailuo", "abab"])) return FAMILY_BY_ID.get("minimax");
	if (containsAny(lower, ["bytedance", "doubao", "seedance", "seedream", "volcengine", "ark", "jimeng"])) {
		return FAMILY_BY_ID.get("bytedance");
	}
	if (containsAny(lower, ["xai", "x.ai", "grok"])) return FAMILY_BY_ID.get("xai");
	if (containsAny(lower, ["meta", "llama"])) return FAMILY_BY_ID.get("meta");
	if (containsAny(lower, ["mistral", "codestral", "pixtral"])) return FAMILY_BY_ID.get("mistral");
	if (containsAny(lower, ["kuaishou", "kling", "kwaivgi", "kolors"])) return FAMILY_BY_ID.get("kuaishou");
	return undefined;
}

export function resolveModelFamily(model: Pick<ClassifiableModelLike, "id" | "modelId" | "vendor">): ModelFamilyInfo {
	if (model.vendor) {
		const fromVendor = familyFromLabel(model.vendor);
		if (fromVendor) return fromVendor;
	}
	const raw = (model.modelId || model.id).trim().toLowerCase();
	const slash = raw.lastIndexOf("/");
	if (slash > 0) {
		const fromPrefix = familyFromLabel(raw.slice(0, slash));
		if (fromPrefix) return fromPrefix;
	}
	const name = slash >= 0 ? raw.slice(slash + 1) : raw;
	if (name.startsWith("claude")) return FAMILY_BY_ID.get("anthropic")!;
	if (
		name.startsWith("gpt-") ||
		name.startsWith("chatgpt-") ||
		name.startsWith("o1") ||
		name.startsWith("o3") ||
		name.startsWith("o4") ||
		name.startsWith("sora") ||
		name.startsWith("dall-e") ||
		name.startsWith("whisper") ||
		name.startsWith("tts-") ||
		name.startsWith("text-embedding")
	) {
		return FAMILY_BY_ID.get("openai")!;
	}
	if (
		name.startsWith("gemini") ||
		name.startsWith("veo") ||
		name.startsWith("imagen") ||
		name.startsWith("gemma") ||
		name.includes("nano-banana")
	) {
		return FAMILY_BY_ID.get("google")!;
	}
	if (name.startsWith("deepseek")) return FAMILY_BY_ID.get("deepseek")!;
	if (name.startsWith("qwen") || name.startsWith("qwq") || name.startsWith("wan") || name.startsWith("happywan")) {
		return FAMILY_BY_ID.get("qwen")!;
	}
	if (
		name.startsWith("glm") ||
		name.startsWith("chatglm") ||
		name.startsWith("cogvideo") ||
		name.startsWith("z-image")
	) {
		return FAMILY_BY_ID.get("zhipu")!;
	}
	if (name.startsWith("kimi") || name.startsWith("moonshot")) return FAMILY_BY_ID.get("moonshot")!;
	if (name.startsWith("minimax") || name.startsWith("hailuo") || name.startsWith("abab")) {
		return FAMILY_BY_ID.get("minimax")!;
	}
	if (
		name.startsWith("seedance") ||
		name.startsWith("seedream") ||
		name.startsWith("doubao") ||
		name.startsWith("jimeng")
	) {
		return FAMILY_BY_ID.get("bytedance")!;
	}
	if (name.startsWith("grok")) return FAMILY_BY_ID.get("xai")!;
	if (name.startsWith("llama")) return FAMILY_BY_ID.get("meta")!;
	if (name.startsWith("mistral") || name.startsWith("codestral") || name.startsWith("pixtral")) {
		return FAMILY_BY_ID.get("mistral")!;
	}
	if (name.startsWith("kling") || name.startsWith("kolors")) return FAMILY_BY_ID.get("kuaishou")!;
	return FAMILY_BY_ID.get("other")!;
}

export function countModelsByCategory(models: readonly ClassifiableModelLike[]): Record<RemoteModelCategory, number> {
	const counts: Record<RemoteModelCategory, number> = {
		text: 0,
		image: 0,
		video: 0,
		audio: 0,
		embedding: 0,
	};
	for (const model of models) {
		counts[classifyRemoteModel(model)] += 1;
	}
	return counts;
}

export function selectPrimaryCloudProviderEntry(
	remoteProviders: Record<string, RemoteProviderLike>,
): [string, RemoteProviderLike] | undefined {
	const entries = Object.entries(remoteProviders);
	if (entries.length === 0) return undefined;
	const hasModels = (provider: RemoteProviderLike | undefined): boolean =>
		Array.isArray(provider?.models) && provider.models.length > 0;

	for (const key of PREFERRED_CLOUD_PROVIDER_KEYS) {
		const candidate = remoteProviders[key];
		if (candidate && hasModels(candidate)) return [key, candidate];
	}
	const withModels = entries.find(([, provider]) => hasModels(provider));
	if (withModels) return withModels;
	for (const key of PREFERRED_CLOUD_PROVIDER_KEYS) {
		const candidate = remoteProviders[key];
		if (candidate) return [key, candidate];
	}
	return entries[0];
}

function resolveMediaModes(model: ClassifiableModelLike, kind: "image" | "video"): readonly MediaGenerationMode[] {
	const allowed = kind === "image" ? DEFAULT_IMAGE_MODES : DEFAULT_VIDEO_MODES;
	const declared = (model.mediaModes ?? []).filter((mode): mode is MediaGenerationMode =>
		(allowed as readonly string[]).includes(mode),
	);
	if (declared.length > 0) return [...new Set(declared)];
	const lower = (model.modelId || model.id).trim().toLowerCase();
	if (kind === "image") {
		if (containsAny(lower, ["-t2i", "t2i-"]) && !containsAny(lower, ["-i2i", "i2i-", "edit"])) {
			return ["text-to-image"];
		}
		if (containsAny(lower, ["-i2i", "i2i-"]) && !containsAny(lower, ["-t2i", "t2i-"])) {
			return ["image-to-image"];
		}
		return DEFAULT_IMAGE_MODES;
	}
	if (containsAny(lower, ["-t2v", "t2v-"]) && !containsAny(lower, ["-i2v", "i2v-", "omni"])) {
		return ["text-to-video"];
	}
	if (containsAny(lower, ["-i2v", "i2v-"]) && !containsAny(lower, ["-t2v", "t2v-", "omni"])) {
		return ["image-to-video"];
	}
	return DEFAULT_VIDEO_MODES;
}

export function extractCloudMediaCatalog(remoteProviders: Record<string, unknown>): CloudMediaCatalog | null {
	const primary = selectPrimaryCloudProviderEntry(remoteProviders as Record<string, RemoteProviderLike>);
	if (!primary) return null;
	const [providerKey, provider] = primary;
	const baseUrl = (provider.baseUrl ?? "").trim().replace(/\/+$/, "");
	if (!baseUrl) return null;
	const models = Array.isArray(provider.models) ? provider.models : [];
	const counts = countModelsByCategory(models);
	const imageModels: CloudMediaModelSpec[] = [];
	const videoModels: CloudMediaModelSpec[] = [];
	for (const model of models) {
		if (!model?.id) continue;
		const category = classifyRemoteModel(model);
		if (category === "image") {
			imageModels.push({
				id: model.id,
				name: model.name || model.id,
				kind: "image",
				modes: resolveMediaModes(model, "image"),
				...(model.supportedEndpoints?.length ? { supportedEndpoints: [...model.supportedEndpoints] } : {}),
				aspectRatios: DEFAULT_IMAGE_RATIOS,
			});
		} else if (category === "video") {
			videoModels.push({
				id: model.id,
				name: model.name || model.id,
				kind: "video",
				modes: resolveMediaModes(model, "video"),
				...(model.supportedEndpoints?.length ? { supportedEndpoints: [...model.supportedEndpoints] } : {}),
				aspectRatios: DEFAULT_VIDEO_RATIOS,
				resolutions: DEFAULT_VIDEO_RESOLUTIONS,
				defaultResolution: "720p",
				durationsSeconds: DEFAULT_VIDEO_DURATIONS,
			});
		}
	}
	const displayName =
		provider.displayName?.trim() ||
		provider.name?.trim() ||
		(providerKey === "moulimouli-cloud"
			? "MouliMouli Cloud"
			: providerKey === "moulimouli-go" || providerKey === "astravia-go"
				? "MouliMouli Go"
				: providerKey);
	return { providerKey, displayName, baseUrl, imageModels, videoModels, counts };
}
