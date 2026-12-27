import { useTranslation } from "react-i18next";
import { Button } from "@astravia-org/ui";
import { SettingSection, SettingsPageShellView } from "@astravia-org/theme-ui/settings";
import { remoteProvidersAtom } from "@shared/store/atoms";
import { modelCatalog } from "@shared/store/model-catalog";
import { useAtomValue } from "jotai";
import { useState } from "react";
import {
	countModelsByCategory,
	REMOTE_MODEL_CATEGORY_ORDER,
	selectPrimaryCloudProviderEntry,
	type RemoteProviderLike,
} from "../../../../shared/model-classification";
import { SettingsAiAssist } from "../ai-assist";
import { useSettingsPageHeader } from "./useSettingsPageHeader";
import { ModelTransportSettingsSection } from "./ModelTransportSettingsSection";
import { ModelsDefaultModelSection } from "./ModelsDefaultModelSection";
import { ModelsProvidersSection } from "./ModelsProvidersSection";
import { PresetProvidersSection } from "./PresetProvidersSection";
import type { ModelTransportSettingsModel } from "./useModelTransportSettingsModel";
import type { ModelsSettingsModel } from "./useModelsSettingsModel";

function CloudModelsSummarySection(): JSX.Element | null {
	const { t } = useTranslation("settings");
	const remoteProviders = useAtomValue(remoteProvidersAtom);
	const [refreshing, setRefreshing] = useState(false);

	const primary = selectPrimaryCloudProviderEntry(remoteProviders as Record<string, RemoteProviderLike>);
	const models = primary?.[1]?.models ?? [];
	if (models.length === 0) return null;

	const counts = countModelsByCategory(models);
	const handleRefresh = async (): Promise<void> => {
		setRefreshing(true);
		try {
			await modelCatalog.revalidate({ force: true, sources: ["remote"] });
		} finally {
			setRefreshing(false);
		}
	};

	return (
		<SettingSection
			section={{
				id: "models-cloud",
				title: t("cloudModelsSection.title"),
				titleKey: "cloudModelsSection.title",
			}}
			title={t("cloudModelsSection.title")}
			description={t("cloudModelsSection.description")}
		>
			<div className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
				<div className="flex flex-wrap items-center gap-1.5">
					{REMOTE_MODEL_CATEGORY_ORDER.map((category) =>
						counts[category] > 0 ? (
							<span
								key={category}
								className="inline-flex items-center gap-1 rounded-full bg-primary/10 px-2.5 py-0.5 text-[11px] font-medium text-primary"
							>
								<span>{t(`modelCategory.${category}`)}</span>
								<span className="tabular-nums opacity-80">{counts[category]}</span>
							</span>
						) : null,
					)}
				</div>
				<Button
					variant="outline"
					size="sm"
					disabled={refreshing}
					onClick={() => void handleRefresh()}
				>
					{refreshing ? t("cloudModelsSection.refreshing") : t("cloudModelsSection.refresh")}
				</Button>
			</div>
		</SettingSection>
	);
}

export function ModelsSettingsView({
	model,
	transport,
}: {
	model: ModelsSettingsModel;
	transport: ModelTransportSettingsModel;
}): JSX.Element {
	const { t } = useTranslation("settings");
	const title = model.config ? t("modelSettings.title") : t("modelsTitle");
	useSettingsPageHeader({
		title,
		action: model.config ? <SettingsAiAssist tabId="models" /> : undefined,
	});

	const customProviderSet = new Set(model.providerNames ?? []);
	const otherProviderErrors = Object.entries(model.providerErrors ?? {}).filter(
		([providerId]) => !customProviderSet.has(providerId),
	);

	return (
		<SettingsPageShellView
			loading={!model.config}
			loadingLabel={t("loading")}
			footer={
				model.config ? (
					<div className="mt-6 text-center text-[11px] text-muted-foreground/60">
						{t("configFilePath")}: ~/.astravia/agent/models.json
					</div>
				) : undefined
			}
		>
			{model.config && (
				<>
					{model.fileConfigError && (
						<div
							role="alert"
							className="mb-4 flex items-start gap-2.5 rounded-xl border border-destructive/30 bg-destructive/10 px-4 py-3 text-[12px] text-destructive"
						>
							<span className="icon-[solar--danger-triangle-linear] mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
							<div className="min-w-0 flex-1 space-y-1">
								<div className="font-medium">{t("modelsConfigFileInvalidTitle")}</div>
								<div className="break-words font-mono text-[11px]">{model.fileConfigError}</div>
							</div>
						</div>
					)}
					{otherProviderErrors.length > 0 && (
						<div
							role="alert"
							className="mb-4 flex items-start gap-2.5 rounded-xl border border-destructive/30 bg-destructive/10 px-4 py-3 text-[12px] text-destructive"
						>
							<span className="icon-[solar--danger-triangle-linear] mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
							<div className="min-w-0 flex-1 space-y-1">
								<div className="font-medium">{t("modelsConfigOtherInvalidTitle")}</div>
								<ul className="space-y-0.5 font-mono text-[11px]">
									{otherProviderErrors.map(([providerId, reason]) => (
										<li key={providerId} className="break-words">
											{providerId}: {reason}
										</li>
									))}
								</ul>
							</div>
						</div>
					)}
					<ModelsDefaultModelSection model={model} />
					<CloudModelsSummarySection />
					<PresetProvidersSection config={model.config} saveConfig={model.saveConfig} />
					<ModelsProvidersSection model={model} />
					<ModelTransportSettingsSection model={transport} />
				</>
			)}
		</SettingsPageShellView>
	);
}
