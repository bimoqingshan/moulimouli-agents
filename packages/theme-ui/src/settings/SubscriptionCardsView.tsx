import { cn } from "@astravia-org/ui";
import { useId, useState, type JSX, type ReactNode } from "react";

export const DEFAULT_VISIBLE_MODELS = 5;

export type ModelCost = { cacheRead: number; cacheWrite: number; input: number; output: number };
export type RemoteModel = {
	api?: string;
	category?: string;
	contextWindow?: number;
	id: string;
	input?: string[];
	maxTokens?: number;
	multiplier?: ModelCost;
	name?: string;
	reasoning?: boolean;
	tags?: string[];
	vendor?: string;
};
export type RemoteProvider = { api?: string; baseUrl?: string; icon?: string; models?: RemoteModel[] };

export interface SubscriptionModelCategoryGroup {
	id: string;
	label: string;
	count: number;
	models: readonly RemoteModel[];
}

export interface SubscriptionWindowViewModel {
	consumed: number;
	kind: string;
	label: string;
	limit: number;
	/** 已本地化的重置倒计时文案，空串则不展示。格式化在调用方完成（文案要走 i18n）。 */
	resetLabel: string;
}

export interface SubscriptionCardsViewModel {
	actions: {
		refresh: () => Promise<void>;
		/** 打开官网定价页外链（desktop 不做站内支付，仅外链引流）。缺省不渲染按钮。 */
		upgrade?: () => void;
	};
	expiry: string | null;
	goProvider: RemoteProvider | undefined;
	labels: {
		allModelsCategory?: string;
		availableModels: string;
		categoryLabels?: Record<string, string>;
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
	modelCategories?: readonly SubscriptionModelCategoryGroup[];
	refreshing: boolean;
	showGoCard: boolean;
	windows: SubscriptionWindowViewModel[];
}

function formatMultiplier(n: number): string {
	return Number.isInteger(n) ? String(n) : String(Number(n.toFixed(2)));
}

function QuotaWindows({
	model,
	unlimited,
}: {
	model: SubscriptionCardsViewModel;
	unlimited: boolean;
}): JSX.Element | null {
	if (unlimited) {
		return (
			<div className="flex items-center gap-2 rounded-lg border border-border/50 bg-muted/30 px-3 py-2.5 text-[13px] font-medium text-foreground">
				<span className="icon-[solar--infinity-linear] h-4 w-4 shrink-0 text-primary" />
				{model.labels.unlimitedQuota}
			</div>
		);
	}
	if (model.windows.length === 0) return null;

	return (
		<div className="grid grid-cols-[repeat(auto-fit,minmax(min(100%,148px),1fr))] gap-x-5 gap-y-3">
			{model.windows.map((windowInfo) => {
				const pct =
					windowInfo.limit > 0
						? Math.min(100, Math.round((windowInfo.consumed / windowInfo.limit) * 100))
						: 0;
				return (
					<div key={windowInfo.kind} className="min-w-0">
						<div className="flex items-center justify-between gap-2 text-[12px]">
							<span className="truncate font-medium text-foreground">{windowInfo.label}</span>
							<span className="shrink-0 tabular-nums text-muted-foreground">{pct}%</span>
						</div>
						<div className="mt-1.5 h-1.5 w-full overflow-hidden rounded-full bg-border">
							<div
								className="h-full rounded-full bg-primary transition-[width] duration-300"
								style={{ width: `${pct}%` }}
							/>
						</div>
						{windowInfo.resetLabel && (
							<div className="mt-1 text-[10px] text-muted-foreground">
								{windowInfo.resetLabel}
							</div>
						)}
					</div>
				);
			})}
		</div>
	);
}

function ModelRow({
	categoryBadge,
	labels,
	model,
}: {
	categoryBadge?: string;
	labels: SubscriptionCardsViewModel["labels"];
	model: RemoteModel;
}): JSX.Element {
	const mul = model.multiplier;
	const showMultiplier = !!mul && (mul.input > 0 || mul.output > 0);
	const isFree = !!mul && mul.input === 0 && mul.output === 0;
	return (
		<div className="flex items-center gap-3 py-2">
			<span className="min-w-0 flex-1 truncate text-[12px] font-medium text-foreground">
				{model.name || model.id}
			</span>
			<div className="flex shrink-0 items-center gap-1 text-[10px]">
				{categoryBadge && (
					<span className="rounded bg-muted px-1.5 py-0.5 text-muted-foreground">{categoryBadge}</span>
				)}
				{showMultiplier && mul && (
					<span className="flex items-center gap-1 text-muted-foreground">
						<span className="icon-[solar--layers-minimalistic-linear] h-3 w-3 shrink-0 opacity-70" />
						<span className="tabular-nums">{labels.modelMultiplier(formatMultiplier(mul.input))}</span>
					</span>
				)}
				{isFree && <span className="rounded bg-accent px-1 py-0.5 text-muted-foreground">{labels.freeModel}</span>}
				{model.tags?.map((tag) => (
					<span key={tag} className="rounded bg-accent px-1 py-0.5 text-muted-foreground">
						{tag.trim()}
					</span>
				))}
				{model.input?.includes("image") && (
					<span className="rounded bg-primary/10 px-1 py-0.5 text-primary">{labels.vision}</span>
				)}
				{model.reasoning && (
					<span className="rounded bg-primary/10 px-1 py-0.5 text-primary">{labels.thinking}</span>
				)}
			</div>
		</div>
	);
}

const ALL_CATEGORY_ID = "__all__";

function ModelsList({ model }: { model: SubscriptionCardsViewModel }): JSX.Element | null {
	const [expanded, setExpanded] = useState(false);
	const [activeCategory, setActiveCategory] = useState<string>(ALL_CATEGORY_ID);
	const headingId = useId();
	const listId = useId();
	const allModels = model.goProvider?.models ?? [];
	const categories = model.modelCategories ?? [];
	const hasCategories = categories.length > 1;
	const resolvedCategory =
		activeCategory !== ALL_CATEGORY_ID && categories.some((category) => category.id === activeCategory)
			? activeCategory
			: ALL_CATEGORY_ID;

	if (allModels.length === 0) return null;

	const selectedGroup =
		resolvedCategory === ALL_CATEGORY_ID
			? undefined
			: categories.find((category) => category.id === resolvedCategory);
	const models = selectedGroup ? selectedGroup.models : allModels;
	const categoryLabels = model.labels.categoryLabels;

	const collapsible = models.length > DEFAULT_VISIBLE_MODELS;
	const isExpanded = collapsible && expanded;
	const visibleModels = isExpanded ? models : models.slice(0, DEFAULT_VISIBLE_MODELS);
	const hiddenCount = models.length - visibleModels.length;

	const handleSelectCategory = (id: string): void => {
		setActiveCategory(id);
		setExpanded(false);
	};

	const renderGroupedExpanded = resolvedCategory === ALL_CATEGORY_ID && hasCategories && isExpanded && categories.length > 1;

	return (
		<section
			aria-labelledby={headingId}
			className="overflow-hidden rounded-xl border border-border/50 bg-card/40"
		>
			<div className="flex flex-col gap-2 border-b border-border/40 px-4 py-2.5">
				<div className="flex items-center justify-between gap-2">
					<div className="flex min-w-0 items-center gap-2">
						<h3 id={headingId} className="truncate text-[13px] font-semibold text-foreground">
							{model.labels.availableModels}
						</h3>
						<span className="shrink-0 rounded-full bg-muted px-2 py-0.5 text-[11px] font-medium tabular-nums text-muted-foreground">
							{allModels.length}
						</span>
					</div>
				</div>
				{hasCategories && (
					<div role="tablist" aria-label={model.labels.availableModels} className="flex flex-wrap gap-1.5">
						<button
							type="button"
							role="tab"
							aria-selected={resolvedCategory === ALL_CATEGORY_ID}
							onClick={() => handleSelectCategory(ALL_CATEGORY_ID)}
							className={cn(
								"inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[11px] font-medium transition-colors",
								resolvedCategory === ALL_CATEGORY_ID
									? "bg-primary/10 text-primary ring-1 ring-inset ring-primary/30"
									: "bg-muted/50 text-muted-foreground hover:bg-accent/50 hover:text-foreground",
							)}
						>
							<span>{model.labels.allModelsCategory ?? "All"}</span>
							<span className="tabular-nums opacity-75">{allModels.length}</span>
						</button>
						{categories.map((category) => {
							const active = resolvedCategory === category.id;
							return (
								<button
									key={category.id}
									type="button"
									role="tab"
									aria-selected={active}
									onClick={() => handleSelectCategory(category.id)}
									className={cn(
										"inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[11px] font-medium transition-colors",
										active
											? "bg-primary/10 text-primary ring-1 ring-inset ring-primary/30"
											: "bg-muted/50 text-muted-foreground hover:bg-accent/50 hover:text-foreground",
									)}
								>
									<span>{category.label}</span>
									<span className="tabular-nums opacity-75">{category.count}</span>
								</button>
							);
						})}
					</div>
				)}
			</div>
			<div
				id={listId}
				className={cn(
					"divide-y divide-border/40 px-4",
					isExpanded && "max-h-[min(24rem,50vh)] overflow-y-auto overscroll-contain",
				)}
			>
				{renderGroupedExpanded
					? categories.map((category) => (
							<div key={category.id} className="divide-y divide-border/40 py-1.5">
								<div className="flex items-center justify-between py-1 text-[11px] font-medium text-muted-foreground">
									<span>{category.label}</span>
									<span className="tabular-nums">{category.count}</span>
								</div>
								{category.models.map((remoteModel) => (
									<ModelRow key={remoteModel.id} model={remoteModel} labels={model.labels} />
								))}
							</div>
						))
					: visibleModels.map((remoteModel) => (
							<ModelRow
								key={remoteModel.id}
								model={remoteModel}
								labels={model.labels}
								categoryBadge={
									resolvedCategory === ALL_CATEGORY_ID && hasCategories && remoteModel.category
										? categoryLabels?.[remoteModel.category]
										: undefined
								}
							/>
						))}
			</div>
			{collapsible && (
				<button
					type="button"
					aria-expanded={isExpanded}
					aria-controls={listId}
					onClick={() => setExpanded((prev) => !prev)}
					className="flex w-full items-center justify-center gap-1.5 border-t border-border/40 px-4 py-2 text-[12px] font-medium text-muted-foreground transition-colors hover:bg-accent/50 hover:text-foreground"
				>
					<span>
						{isExpanded ? model.labels.collapseModels : model.labels.expandModels(hiddenCount)}
					</span>
					<span
						aria-hidden="true"
						className={cn(
							"icon-[solar--alt-arrow-down-linear] h-3.5 w-3.5 shrink-0 transition-transform duration-200",
							isExpanded && "rotate-180",
						)}
					/>
				</button>
			)}
		</section>
	);
}

function AstraviaGoCard({
	model,
	beforeWindows,
	children,
}: {
	model: SubscriptionCardsViewModel;
	beforeWindows?: ReactNode;
	children?: ReactNode;
}): JSX.Element {
	const unlimited = model.windows.length > 0 && model.windows.every((windowInfo) => windowInfo.limit <= 0);

	return (
		<div className="flex flex-col gap-4">
			{model.expiry && (
				<div className="flex items-center gap-1.5 text-[11px] text-muted-foreground">
					<span className="icon-[solar--calendar-linear] h-3.5 w-3.5 shrink-0" />
					{model.labels.expiryDate(model.expiry)}
				</div>
			)}

			{beforeWindows}

			<QuotaWindows model={model} unlimited={unlimited} />

			{children ? <div>{children}</div> : null}

			<ModelsList model={model} />
		</div>
	);
}

export function SubscriptionCardsView({
	model,
	beforeWindows,
	children,
}: {
	model: SubscriptionCardsViewModel;
	/** Rendered above the quota windows (e.g. usage stat tiles). */
	beforeWindows?: ReactNode;
	/** Rendered between quota windows and models (e.g. embedded token usage chart). */
	children?: ReactNode;
}): JSX.Element | null {
	if (!model.showGoCard) {
		// No Go plan card to nest into: still surface whatever was passed in.
		return beforeWindows || children ? (
			<div className="flex flex-col gap-4">
				{beforeWindows}
				{children}
			</div>
		) : null;
	}
	return (
		<AstraviaGoCard model={model} beforeWindows={beforeWindows}>
			{children}
		</AstraviaGoCard>
	);
}
