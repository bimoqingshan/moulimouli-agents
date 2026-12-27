import type { ModelsConfigData } from "@preload/api";
import { type ClassifiableModelLike, isTextChatModel } from "../../../shared/model-classification";
import { SELECTED_MODEL_STORAGE_KEY } from "./selected-model-storage";

type RemoteProvidersRecord = Record<string, unknown>;

function remoteTextModels(remoteProviders: RemoteProvidersRecord | undefined): Array<{ provider: string; id: string }> {
	if (!remoteProviders) return [];
	const out: Array<{ provider: string; id: string }> = [];
	for (const [provider, rawProvider] of Object.entries(remoteProviders)) {
		if (!rawProvider || typeof rawProvider !== "object") continue;
		const models = (rawProvider as { models?: unknown }).models;
		if (!Array.isArray(models)) continue;
		for (const model of models) {
			if (!model || typeof model !== "object" || typeof (model as { id?: unknown }).id !== "string") continue;
			if (!isTextChatModel(model as ClassifiableModelLike)) continue;
			out.push({ provider, id: (model as { id: string }).id });
		}
	}
	return out;
}

/** The most recently used interactive model, independent of a pinned default. */
export function readRecentChatModel(fallback: string | null): string | null {
	try {
		return localStorage.getItem(SELECTED_MODEL_STORAGE_KEY) ?? fallback;
	} catch {
		return fallback;
	}
}

export function isAvailableChatModel(
	config: ModelsConfigData,
	key: string,
	remoteProviders?: RemoteProvidersRecord,
): boolean {
	const slash = key.indexOf("/");
	if (slash <= 0 || slash === key.length - 1) return false;
	const providerKey = key.slice(0, slash);
	const modelId = key.slice(slash + 1);
	const provider = config.providers[providerKey];
	if (provider && !provider.disabled) {
		const models = provider.models ?? [];
		// 与主进程的模型设置校验一致，未枚举目录的服务商仍可以使用显式模型 ID。
		if (models.length === 0) return true;
		const matched = models.find(({ id }) => id === modelId);
		if (matched && isTextChatModel(matched as ClassifiableModelLike)) return true;
	}
	if (remoteProviders) {
		return remoteTextModels(remoteProviders).some((entry) => entry.provider === providerKey && entry.id === modelId);
	}
	return false;
}

/** New chats use a fixed default when configured, otherwise they follow the session model. */
export function resolveNewChatModel(
	config: ModelsConfigData,
	currentModel: string | null,
	recentModel: string | null,
	composerModel: string | null = null,
	remoteProviders?: RemoteProvidersRecord,
): { key: string | null; unavailable: string | null } {
	const localAvailable = Object.entries(config.providers).flatMap(([provider, entry]) =>
		entry.disabled
			? []
			: (entry.models ?? [])
					.filter((model) => isTextChatModel(model as ClassifiableModelLike))
					.map(({ id }) => `${provider}/${id}`),
	);
	const localSet = new Set(localAvailable);
	const remoteAvailable = remoteTextModels(remoteProviders)
		.map(({ provider, id }) => `${provider}/${id}`)
		.filter((key) => !localSet.has(key));
	const available = [...localAvailable, ...remoteAvailable];
	const isAvailable = (key: string) => isAvailableChatModel(config, key, remoteProviders);
	if (composerModel && isAvailable(composerModel)) return { key: composerModel, unavailable: null };
	const preferred = config.defaultModel ?? currentModel ?? recentModel;
	const key = [preferred, currentModel, recentModel].find(
		(model): model is string => model !== null && isAvailable(model),
	);
	const removed = composerModel ?? preferred;
	return {
		key: key ?? available[0] ?? null,
		unavailable: removed && !isAvailable(removed) ? removed : null,
	};
}
