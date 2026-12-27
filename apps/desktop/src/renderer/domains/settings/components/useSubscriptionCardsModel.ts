import type { ResetCountdown } from "@shared/lib/subscription-format";
import { formatExpiry, getResetCountdown, WINDOW_LABEL_KEYS } from "@shared/lib/subscription-format";
import { remoteProvidersAtom, subscriptionStatusAtom } from "@shared/store/atoms";
import { modelCatalog } from "@shared/store/model-catalog";
import { useAtom, useAtomValue } from "jotai";
import { useCallback, useEffect, useMemo, useState } from "react";
import { useTranslation } from "react-i18next";
import {
	classifyRemoteModel,
	REMOTE_MODEL_CATEGORY_ORDER,
	type RemoteModelCategory,
	resolveModelFamily,
} from "../../../../shared/model-classification";
import { recordSettingsUsage } from "./recordSettingsUsage";
import { useUpgradePlanAction } from "./useUpgradePlanAction";

export type ModelCost = { cacheRead: number; cacheWrite: number; input: number; output: number };
export type RemoteModel = {
	api?: string;
	category?: string;
	contextWindow?: number;
	id: string;
	input?: string[];
	maxTokens?: number;
	mediaModes?: string[];
	multiplier?: ModelCost;
	name?: string;
	reasoning?: boolean;
	supportedEndpoints?: string[];
	tags?: string[];
	vendor?: string;
};
export type RemoteProvider = { api?: string; baseUrl?: string; icon?: string; models?: RemoteModel[] };

export interface SubscriptionModelCategoryGroup {
	id: RemoteModelCategory;
	label: string;
	count: number;
	models: readonly RemoteModel[];
}

export interface SubscriptionWindowViewModel {
	consumed: number;
	kind: string;
	label: string;
	limit: number;
	/** 已本地化的重置倒计时文案（超过一天按「天+小时」计，不再堆几百小时），空串则不展示 */
	resetLabel: string;
}

export interface SubscriptionCardsModel {
	actions: {
		refresh: () => Promise<void>;
		/** 用一次性交接码打开 SaaS 套餐升级页（选择真实套餐与支付渠道） */
		upgrade?: () => void;
	};
	expiry: string | null;
	goProvider: RemoteProvider | undefined;
	labels: {
		allModelsCategory: string;
		availableModels: string;
		categoryLabels: Record<RemoteModelCategory, string>;
		collapseModels: string;
		expandModels: (count: number) => string;
		expiryDate: (date: string) => string;
		freeModel: string;
		modelMultiplier: (value: string) => string;
		refresh: string;
		refreshing: string;
		thinking: string;
		unlimitedQuota: string;
		updated: string;
		upgrade?: string;
		vision: string;
	};
	modelCategories: readonly SubscriptionModelCategoryGroup[];
	refreshing: boolean;
	showGoCard: boolean;
	windows: SubscriptionWindowViewModel[];
}

export function formatMultiplier(n: number): string {
	return Number.isInteger(n) ? String(n) : String(Number(n.toFixed(2)));
}

export function formatWindowReset(resetAt: string, now: number): ResetCountdown | null {
	return getResetCountdown(resetAt, now);
}

const PREFERRED_CLOUD_PROVIDER_KEYS = ["moulimouli-cloud", "moulimouli-go", "astravia-go"] as const;

function hasModels(provider: RemoteProvider | undefined): boolean {
	return Array.isArray(provider?.models) && provider.models.length > 0;
}

/**
 * 从远程目录挑选订阅卡片主展示的服务商。
 * 优先匹配自有云端 key（其次兼容旧 astravia-go），带模型的条目优先；
 * 若服务端使用自定义 provider key（如 newapi-cloud），回落到首个含模型的远程条目。
 */
export function selectPrimaryCloudProvider(
	remoteProviders: Record<string, RemoteProvider>,
): RemoteProvider | undefined {
	const entries = Object.entries(remoteProviders);
	if (entries.length === 0) return undefined;

	for (const key of PREFERRED_CLOUD_PROVIDER_KEYS) {
		const candidate = remoteProviders[key];
		if (candidate && hasModels(candidate)) return candidate;
	}
	const withModels = entries.find(([, provider]) => hasModels(provider));
	if (withModels) return withModels[1];
	for (const key of PREFERRED_CLOUD_PROVIDER_KEYS) {
		const candidate = remoteProviders[key];
		if (candidate) return candidate;
	}
	return entries[0]?.[1];
}

export function useSubscriptionCardsModel(): SubscriptionCardsModel {
	const { t } = useTranslation("settings");
	const remoteProviders = useAtomValue(remoteProvidersAtom);
	const [subscriptionStatus, setSubscriptionStatus] = useAtom(subscriptionStatusAtom);
	const [refreshing, setRefreshing] = useState(false);
	const [now, setNow] = useState(() => Date.now());

	const handleRefreshRemote = useCallback(async () => {
		setRefreshing(true);
		try {
			const [, sub] = await Promise.all([
				modelCatalog.revalidate({ force: true, sources: ["remote"] }),
				window.astravia.subscription.getStatus(),
			]);
			if (sub.status) setSubscriptionStatus(sub.status);
			recordSettingsUsage({ tab: "subscription", action: "refreshed", target: "status" });
		} catch {
			// 刷新失败时保留现有展示。
		} finally {
			setRefreshing(false);
		}
	}, [setSubscriptionStatus]);

	useEffect(() => {
		void window.astravia.subscription
			.getStatus()
			.then((sub) => {
				if (sub.status) setSubscriptionStatus(sub.status);
			})
			.catch(() => {});
	}, [setSubscriptionStatus]);

	useEffect(() => {
		const timer = setInterval(() => setNow(Date.now()), 60000);
		return () => clearInterval(timer);
	}, []);

	const goProvider = selectPrimaryCloudProvider(remoteProviders as Record<string, RemoteProvider>);
	const showGoCard = subscriptionStatus.active && subscriptionStatus.go_enabled;

	const categoryLabels = useMemo<Record<RemoteModelCategory, string>>(
		() => ({
			text: t("modelCategory.text"),
			image: t("modelCategory.image"),
			video: t("modelCategory.video"),
			audio: t("modelCategory.audio"),
			embedding: t("modelCategory.embedding"),
		}),
		[t],
	);

	const { normalizedProvider, modelCategories } = useMemo(() => {
		const rawModels = goProvider?.models ?? [];
		if (rawModels.length === 0) {
			return { normalizedProvider: goProvider, modelCategories: [] as SubscriptionModelCategoryGroup[] };
		}
		const bucket = new Map<RemoteModelCategory, RemoteModel[]>();
		const enriched: RemoteModel[] = rawModels.map((model) => {
			const category = classifyRemoteModel(model);
			const next: RemoteModel = { ...model, category };
			const list = bucket.get(category) ?? [];
			list.push(next);
			bucket.set(category, list);
			return next;
		});
		const categories: SubscriptionModelCategoryGroup[] = [];
		const orderedModels: RemoteModel[] = [];
		for (const id of REMOTE_MODEL_CATEGORY_ORDER) {
			const list = bucket.get(id);
			if (!list || list.length === 0) continue;
			list.sort((left, right) => {
				const orderDiff = resolveModelFamily(left).order - resolveModelFamily(right).order;
				if (orderDiff !== 0) return orderDiff;
				return (left.name || left.id).localeCompare(right.name || right.id);
			});
			categories.push({ id, label: categoryLabels[id], count: list.length, models: list });
			orderedModels.push(...list);
		}
		return {
			normalizedProvider: goProvider
				? { ...goProvider, models: orderedModels.length > 0 ? orderedModels : enriched }
				: undefined,
			modelCategories: categories,
		};
	}, [goProvider, categoryLabels]);

	const labels = useMemo(
		() => ({
			allModelsCategory: t("modelCategory.all"),
			availableModels: t("availableModels"),
			categoryLabels,
			collapseModels: t("collapseMoreModels"),
			expandModels: (count: number) => t("expandMoreModels", { count }),
			expiryDate: (date: string) => t("expiryDate", { date }),
			freeModel: t("freeModel"),
			modelMultiplier: (value: string) => t("modelMultiplier", { value }),
			refresh: t("refresh"),
			refreshing: t("refreshing"),
			thinking: t("thinking"),
			unlimitedQuota: t("unlimitedQuota"),
			updated: t("updated"),
			upgrade: t("upgradePlan"),
			vision: t("vision"),
		}),
		[t, categoryLabels],
	);

	const windows = useMemo<SubscriptionWindowViewModel[]>(
		() =>
			(subscriptionStatus.windows ?? []).map((windowInfo) => {
				const countdown = getResetCountdown(windowInfo.reset_at, now);
				return {
					consumed: windowInfo.consumed,
					kind: windowInfo.kind,
					label: t(WINDOW_LABEL_KEYS[windowInfo.kind]),
					limit: windowInfo.limit,
					resetLabel: countdown ? t(countdown.key, countdown.params ?? {}) : "",
				};
			}),
		[subscriptionStatus.windows, now, t],
	);

	const handleUpgrade = useUpgradePlanAction();

	return {
		actions: {
			refresh: handleRefreshRemote,
			upgrade: handleUpgrade,
		},
		expiry: formatExpiry(subscriptionStatus.expires_at),
		goProvider: normalizedProvider,
		labels,
		modelCategories,
		refreshing,
		showGoCard,
		windows,
	};
}
