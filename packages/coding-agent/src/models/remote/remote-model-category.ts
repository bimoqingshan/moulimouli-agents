export type RemoteModelCategory = "text" | "image" | "video" | "audio" | "embedding";

export interface ClassifiableRemoteModel {
	readonly id: string;
	readonly modelId?: string;
	readonly category?: string;
	readonly tags?: readonly string[];
	readonly supportedEndpoints?: readonly string[];
	readonly mediaModes?: readonly string[];
}

const VALID_CATEGORIES = new Set<RemoteModelCategory>(["text", "image", "video", "audio", "embedding"]);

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

export function classifyRemoteModelCategory(model: ClassifiableRemoteModel): RemoteModelCategory {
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

export function isRemoteTextChatModel(model: ClassifiableRemoteModel): boolean {
	return classifyRemoteModelCategory(model) === "text";
}
