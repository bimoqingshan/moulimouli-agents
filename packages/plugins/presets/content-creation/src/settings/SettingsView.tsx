import { useTranslation } from "@astravia-org/plugin-sdk";
import { SettingSection } from "@astravia-org/theme-ui/plugin-ui";
import { Button, cn, INPUT_FILL_CLASS, Input } from "@astravia-org/ui";
import { Fragment, type JSX, useEffect, useState } from "react";
import type { ContentModelDescriptor } from "../generation/types";
import {
	CONTENT_SECRET_KEYS,
	type ContentPlainKey,
	type ContentSecretKey,
	type ContentSettingsStore,
} from "./content-settings";

export interface ContentSettingsHostModelsPort {
	readonly generation: {
		listModels(outputKind?: "image" | "video"): readonly ContentModelDescriptor[];
	};
	subscribeModels(listener: () => void): () => void;
	refreshMediaProviders(): Promise<void>;
}

/** 一组「服务商」：一个卡片里放它自己的密钥与模型字段，而不是把 8 个字段平铺成一张长表。 */
interface ProviderGroup {
	readonly id: string;
	readonly secrets: readonly ContentSecretKey[];
	readonly plains: readonly ContentPlainKey[];
}

const PROVIDER_GROUPS: readonly ProviderGroup[] = [
	{ id: "openai", secrets: ["openaiApiKey"], plains: ["openaiModel", "openaiAudioModel"] },
	{ id: "replicate", secrets: ["replicateApiToken"], plains: [] },
	{ id: "google", secrets: ["googleApiKey"], plains: [] },
	{ id: "custom", secrets: ["customApiKey"], plains: ["customBaseUrl", "customModel", "customVideoModel", "customAudioModel"] },
	{
		id: "local-h3",
		secrets: [],
		plains: ["h3Bin", "h3ModelDir", "h3Loras", "h3Steps", "h3RamBudgetMib", "h3VramBudgetMib", "h3Gpu"],
	},
];

/** 卡片内的行分隔：与宿主设置行一样两端让出 px-4，1px 实线而不是描边。 */
function RowDivider(): JSX.Element {
	return <div className="mx-4 h-px bg-border/60 dark:bg-border" aria-hidden="true" />;
}

function useSettingsRevision(store: ContentSettingsStore): number {
	const [revision, setRevision] = useState(0);
	useEffect(() => store.subscribe(() => setRevision((value) => value + 1)), [store]);
	return revision;
}

function useHostModels(runtime: ContentSettingsHostModelsPort | undefined): readonly ContentModelDescriptor[] {
	const [revision, setRevision] = useState(0);
	useEffect(() => {
		if (!runtime) return undefined;
		return runtime.subscribeModels(() => setRevision((value) => value + 1));
	}, [runtime]);
	void revision;
	if (!runtime) return [];
	try {
		return runtime.generation.listModels().filter((model) => model.providerId === "host-media");
	} catch {
		return [];
	}
}

function CloudModelGroup({
	label,
	description,
	models,
	selectedValue,
	autoLabel,
	emptyLabel,
	modeLabel,
	onChange,
}: {
	label: string;
	description: string;
	models: readonly ContentModelDescriptor[];
	selectedValue: string;
	autoLabel: string;
	emptyLabel: string;
	modeLabel: (modeId: string) => string;
	onChange: (next: string) => void;
}): JSX.Element {
	return (
		<div className="px-4 py-3">
			<div className="flex flex-wrap items-center justify-between gap-2">
				<div className="min-w-0 flex-1">
					<div className="text-[13px] font-medium text-foreground">{label}</div>
					<div className="mt-0.5 text-[12px] leading-relaxed text-muted-foreground">{description}</div>
				</div>
				<select
					aria-label={label}
					value={selectedValue}
					disabled={models.length === 0}
					onChange={(event) => onChange(event.target.value)}
					className={cn(
						INPUT_FILL_CLASS,
						"h-8 max-w-[260px] rounded-md border border-border px-2.5 text-[12px] text-foreground outline-none disabled:opacity-50",
					)}
				>
					<option value="">{models.length > 0 ? autoLabel : emptyLabel}</option>
					{models.map((model) => (
						<option key={model.modelId} value={model.modelId}>
							{model.displayName}
						</option>
					))}
				</select>
			</div>
			{models.length > 0 ? (
				<div className="mt-2.5 flex flex-wrap gap-1.5">
					{models.map((model) => (
						<span
							key={model.modelId}
							className="inline-flex items-center gap-1.5 rounded-full bg-muted/60 px-2.5 py-0.5 text-[11px] text-foreground"
						>
							<span className="max-w-[200px] truncate font-medium">{model.displayName}</span>
							<span className="text-[10px] text-muted-foreground">
								{model.modes.map((mode) => modeLabel(mode.id)).join(" / ")}
							</span>
						</span>
					))}
				</div>
			) : null}
		</div>
	);
}

function CloudModelsSection({
	store,
	runtime,
}: {
	store: ContentSettingsStore;
	runtime: ContentSettingsHostModelsPort;
}): JSX.Element {
	const { t } = useTranslation();
	const [refreshing, setRefreshing] = useState(false);
	const plain = store.plainValues();
	const hostModels = useHostModels(runtime);
	const imageModels = hostModels.filter((model) => model.outputKind === "image");
	const videoModels = hostModels.filter((model) => model.outputKind === "video");
	const hasSynced = imageModels.length > 0 || videoModels.length > 0;

	const handleRefresh = async (): Promise<void> => {
		setRefreshing(true);
		try {
			await runtime.refreshMediaProviders();
		} finally {
			setRefreshing(false);
		}
	};

	const modeLabel = (modeId: string): string => t(`settings.cloud.mode.${modeId}`);

	return (
		<SettingSection section={{ id: "content-provider-cloud", title: t("settings.group.cloud.title") }}>
			<div className="flex flex-wrap items-center gap-2 px-4 py-3">
				<span
					className={cn("size-2 shrink-0 rounded-full", hasSynced ? "bg-emerald-500" : "bg-muted-foreground")}
					aria-hidden="true"
				/>
				<span className="min-w-0 flex-1 text-[12px] leading-relaxed text-muted-foreground">
					{hasSynced
						? t("settings.cloud.syncedSummary", { images: imageModels.length, videos: videoModels.length })
						: t("settings.cloud.emptySummary")}
				</span>
				<Button type="button" size="xs" variant="outline" disabled={refreshing} onClick={() => void handleRefresh()}>
					{refreshing ? t("settings.cloud.refreshing") : t("settings.cloud.refresh")}
				</Button>
			</div>
			<RowDivider />
			<CloudModelGroup
				label={t("settings.cloud.defaultImageModel.title")}
				description={t("settings.cloud.defaultImageModel.description")}
				models={imageModels}
				selectedValue={plain.defaultImageModel}
				autoLabel={t("settings.cloud.autoFirst")}
				emptyLabel={t("settings.cloud.noneAvailable")}
				modeLabel={modeLabel}
				onChange={(next) => void store.updatePlain({ defaultImageModel: next })}
			/>
			<RowDivider />
			<CloudModelGroup
				label={t("settings.cloud.defaultVideoModel.title")}
				description={t("settings.cloud.defaultVideoModel.description")}
				models={videoModels}
				selectedValue={plain.defaultVideoModel}
				autoLabel={t("settings.cloud.autoFirst")}
				emptyLabel={t("settings.cloud.noneAvailable")}
				modeLabel={modeLabel}
				onChange={(next) => void store.updatePlain({ defaultVideoModel: next })}
			/>
		</SettingSection>
	);
}

function PlainField({
	label,
	description,
	value,
	onCommit,
}: {
	label: string;
	description?: string;
	value: string;
	onCommit: (next: string) => void;
}): JSX.Element {
	const [draft, setDraft] = useState(value);
	useEffect(() => setDraft(value), [value]);
	return (
		<div className="px-4 py-3">
			<div className="text-[13px] font-medium text-foreground">{label}</div>
			{description ? (
				<div className="mt-0.5 text-[12px] leading-relaxed text-muted-foreground">{description}</div>
			) : null}
			<Input
				className={cn(INPUT_FILL_CLASS, "mt-2")}
				aria-label={label}
				value={draft}
				spellCheck={false}
				autoComplete="off"
				onChange={(event) => setDraft(event.target.value)}
				onBlur={() => {
					if (draft !== value) onCommit(draft);
				}}
				onKeyDown={(event) => {
					if (event.key === "Enter") event.currentTarget.blur();
				}}
			/>
		</div>
	);
}

/**
 * 密钥字段永远不回显已保存的值——存在与否用一个状态点表达，输入框只用于写入新值。
 * 这样即便有人截屏配置页，也不会把 API Key 一起带走。
 */
function SecretField({
	label,
	description,
	saved,
	emptyText,
	clearText,
	saveText,
	savedText,
	onSave,
}: {
	label: string;
	description?: string;
	saved: boolean;
	savedText: string;
	emptyText: string;
	clearText: string;
	saveText: string;
	onSave: (value: string) => void;
}): JSX.Element {
	const [draft, setDraft] = useState("");
	return (
		<div className="px-4 py-3">
			<div className="flex flex-wrap items-center gap-x-2 gap-y-1">
				<span className="text-[13px] font-medium text-foreground">{label}</span>
				<span
					className={cn("size-2 shrink-0 rounded-full", saved ? "bg-emerald-500" : "bg-muted-foreground")}
					aria-hidden="true"
				/>
				<span className="text-[12px] text-muted-foreground">{saved ? savedText : emptyText}</span>
				{saved ? (
					<Button type="button" size="xs" variant="ghost" className="ms-auto" onClick={() => onSave("")}>
						{clearText}
					</Button>
				) : null}
			</div>
			{description ? (
				<div className="mt-0.5 text-[12px] leading-relaxed text-muted-foreground">{description}</div>
			) : null}
			<div className="mt-2 flex items-center gap-2">
				<Input
					className={INPUT_FILL_CLASS}
					aria-label={label}
					type="password"
					value={draft}
					autoComplete="off"
					spellCheck={false}
					onChange={(event) => setDraft(event.target.value)}
					onKeyDown={(event) => {
						if (event.key !== "Enter" || !draft.trim()) return;
						onSave(draft);
						setDraft("");
					}}
				/>
				<Button
					type="button"
					size="sm"
					disabled={!draft.trim()}
					onClick={() => {
						onSave(draft);
						setDraft("");
					}}
				>
					{saveText}
				</Button>
			</div>
		</div>
	);
}

/** 工作区配置页：按服务商分组的密钥与模型设置。分组卡片、输入框与按钮都来自宿主。 */
export function ContentSettingsView({
	store,
	runtime,
}: {
	store: ContentSettingsStore;
	runtime?: ContentSettingsHostModelsPort;
}): JSX.Element {
	const { t } = useTranslation();
	useSettingsRevision(store);
	useEffect(() => {
		void store.load();
	}, [store]);
	const plain = store.plainValues();
	const navGroupIds = runtime
		? ["cloud", ...PROVIDER_GROUPS.map((group) => group.id)]
		: PROVIDER_GROUPS.map((group) => group.id);
	const navGroupKey = navGroupIds.join(",");
	const [activeGroup, setActiveGroup] = useState<string>(navGroupIds[0] ?? "");

	useEffect(() => {
		if (typeof IntersectionObserver === "undefined") return;
		const ids = navGroupKey ? navGroupKey.split(",") : [];
		const sections = ids
			.map((id) => document.getElementById(`content-provider-${id}`))
			.filter((element): element is HTMLElement => Boolean(element));
		if (sections.length === 0) return;
		const observer = new IntersectionObserver(
			(entries) => {
				const visible = entries
					.filter((entry) => entry.isIntersecting)
					.sort((left, right) => right.intersectionRatio - left.intersectionRatio)[0];
				const sectionId = visible?.target.getAttribute("data-setting-section-id") ?? visible?.target.id ?? "";
				const groupId = sectionId.replace(/^content-provider-/, "");
				if (groupId) setActiveGroup(groupId);
			},
			{ rootMargin: "-20% 0px -60% 0px", threshold: [0, 0.25, 0.5, 1] },
		);
		for (const section of sections) observer.observe(section);
		return () => observer.disconnect();
	}, [navGroupKey]);

	const jumpToGroup = (groupId: string) => {
		setActiveGroup(groupId);
		document.getElementById(`content-provider-${groupId}`)?.scrollIntoView?.({
			behavior: "smooth",
			block: "start",
		});
	};

	return (
		// 宿主把插件页铺满且不替它滚动（外层 overflow-hidden、插件根是 display: contents），滚动容器得自己给。
		<div className="min-h-0 flex-1 overflow-y-auto" data-testid="content-settings">
			<div className="mx-auto flex w-full max-w-2xl flex-col gap-2 px-6 pt-10 pb-5">
				<div className="otv-settings-header mb-4">
					<h1 className="otv-settings-title">{t("settings.page.title")}</h1>
					<p className="otv-settings-subtitle">{t("settings.page.tagline")}</p>
				</div>

				<nav className="otv-settings-nav" aria-label={t("settings.nav.label")}>
					{navGroupIds.map((groupId) => (
						<button
							key={groupId}
							type="button"
							className="otv-settings-nav-item"
							aria-current={activeGroup === groupId ? "true" : undefined}
							data-testid={`settings-nav-${groupId}`}
							onClick={() => jumpToGroup(groupId)}
						>
							{t(`settings.group.${groupId}.title`)}
						</button>
					))}
				</nav>

				{runtime ? <CloudModelsSection store={store} runtime={runtime} /> : null}

				{PROVIDER_GROUPS.map((group) => {
					const rows: readonly (
						| { kind: "secret"; key: ContentSecretKey }
						| { kind: "plain"; key: ContentPlainKey }
					)[] = [
						...group.secrets.map((key) => ({ kind: "secret" as const, key })),
						...group.plains.map((key) => ({ kind: "plain" as const, key })),
					];
					return (
						<SettingSection
							key={group.id}
							section={{ id: `content-provider-${group.id}`, title: t(`settings.group.${group.id}.title`) }}
						>
							<p className="otv-settings-section-hint px-4 pt-2">
								{t(`settings.group.${group.id}.description`)}
							</p>
							{rows.map((row, index) => (
								<Fragment key={row.key}>
									{index > 0 ? <RowDivider /> : null}
									{row.kind === "secret" ? (
										<SecretField
											label={t(`settings.${row.key}.title`)}
											description={t(`settings.${row.key}.description`)}
											saved={store.hasSecret(row.key)}
											savedText={t("settings.secret.saved")}
											emptyText={t("settings.secret.empty")}
											clearText={t("settings.secret.clear")}
											saveText={t("settings.secret.save")}
											onSave={(value) => void store.setSecret(row.key, value)}
										/>
									) : (
										<PlainField
											label={t(`settings.${row.key}.title`)}
											description={t(`settings.${row.key}.description`)}
											value={plain[row.key]}
											onCommit={(next) => void store.updatePlain({ [row.key]: next })}
										/>
									)}
								</Fragment>
							))}
						</SettingSection>
					);
				})}

				<p className="otv-settings-section-hint px-4">
					{t("settings.page.footer", { count: CONTENT_SECRET_KEYS.length })}
				</p>
			</div>
		</div>
	);
}
