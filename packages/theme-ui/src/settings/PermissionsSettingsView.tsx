import type { JSX } from "react";
import { Button, cn } from "@astravia-org/ui";
import { SettingRow, SettingSection, type SettingSectionMeta } from "./SettingChrome";

export type PermissionStatusView = "granted" | "denied" | "unknown";

export interface PermissionItemView {
	readonly description?: string;
	readonly hideStatus?: boolean;
	readonly id: string;
	readonly status: PermissionStatusView;
	readonly title: string;
}

export interface PermissionsHelperRecoveryView {
	readonly description: string;
	readonly notice: string | null;
	readonly openGuideLabel: string;
	readonly resetLabel: string;
	readonly resetting: boolean;
	readonly resettingLabel: string;
	readonly title: string;
	readonly onOpenGuide: () => void;
	readonly onReset: () => void;
}

export interface PermissionsSettingsViewLabels {
	readonly checkInSystemSettings: string;
	readonly goToAuthorize: string;
	readonly sectionSystem: string;
	readonly status: Record<PermissionStatusView, string>;
	readonly subtitle: string;
	readonly title: string;
}

export interface PermissionsSettingsViewProps {
	readonly error: string | null;
	readonly helperRecovery?: PermissionsHelperRecoveryView;
	readonly items: readonly PermissionItemView[];
	readonly labels: PermissionsSettingsViewLabels;
	readonly onOpen: (id: string) => void;
	readonly section: SettingSectionMeta;
}

const STATUS_DOT: Record<PermissionStatusView, string> = {
	granted: "bg-emerald-500",
	denied: "bg-amber-500",
	unknown: "bg-muted-foreground/50",
};

const STATUS_TEXT_CLASS: Record<PermissionStatusView, string> = {
	granted: "text-emerald-500",
	denied: "text-amber-500",
	unknown: "text-muted-foreground",
};

function StatusBadge({
	labels,
	status,
}: {
	labels: PermissionsSettingsViewLabels["status"];
	status: PermissionStatusView;
}): JSX.Element {
	return (
		<span className={cn("inline-flex items-center gap-1.5 text-[12px]", STATUS_TEXT_CLASS[status])}>
			<span className={cn("h-1.5 w-1.5 rounded-full", STATUS_DOT[status])} />
			{labels[status]}
		</span>
	);
}

export function PermissionsSettingsView({
	error,
	helperRecovery,
	items,
	labels,
	onOpen,
	section,
}: PermissionsSettingsViewProps): JSX.Element {
	return (
		<div className="mx-auto w-full max-w-[680px] px-8 pt-2 pb-4">
			<h1 className="mb-1.5 text-[20px] font-bold text-foreground">{labels.title}</h1>
			<p className="mb-6 text-[13px] text-muted-foreground">{labels.subtitle}</p>

			{error && (
				<div className="mb-4 rounded-lg border border-destructive/40 bg-destructive/10 px-4 py-2.5 text-[12px] text-destructive">
					{error}
				</div>
			)}

			<SettingSection title={labels.sectionSystem} section={section}>
				{items.map((item, idx) => {
					const isGranted = item.status === "granted";
					const buttonLabel =
						item.hideStatus || isGranted ? labels.checkInSystemSettings : labels.goToAuthorize;
					return (
						<SettingRow
							key={item.id}
							title={item.title}
							description={item.description}
							border={idx < items.length - 1}
						>
							<div className="flex items-center gap-3">
								{!item.hideStatus && <StatusBadge status={item.status} labels={labels.status} />}
								<Button variant="field" size="sm" onClick={() => onOpen(item.id)}>
									<span className="icon-[solar--square-top-down-linear] h-3.5 w-3.5 text-muted-foreground" />
									{buttonLabel}
								</Button>
							</div>
						</SettingRow>
					);
				})}
			</SettingSection>

			{helperRecovery && (
				<div className="rounded-xl border border-border/50 bg-card/40 p-4">
					<div className="flex items-start gap-2.5">
						<span className="icon-[solar--info-circle-linear] mt-0.5 h-4 w-4 shrink-0 text-amber-400" />
						<div className="min-w-0 flex-1">
							<div className="text-[13px] font-medium text-foreground">{helperRecovery.title}</div>
							<p className="mt-1 text-[12px] leading-relaxed text-muted-foreground">
								{helperRecovery.description}
							</p>
							{helperRecovery.notice && (
								<div className="mt-3 rounded-lg bg-emerald-500/15 px-3 py-2 text-[12px] text-emerald-400">
									{helperRecovery.notice}
								</div>
							)}
							<div className="mt-3 flex flex-wrap items-center gap-2">
								<Button variant="primary" size="sm" onClick={helperRecovery.onOpenGuide}>
									<span className="icon-[solar--shield-keyhole-linear] h-3.5 w-3.5" />
									{helperRecovery.openGuideLabel}
								</Button>
								<Button
									variant="field"
									size="sm"
									disabled={helperRecovery.resetting}
									onClick={helperRecovery.onReset}
								>
									<span
										className={cn(
											helperRecovery.resetting
												? "icon-[solar--refresh-linear] animate-spin"
												: "icon-[solar--restart-linear]",
											"h-3.5 w-3.5",
										)}
									/>
									{helperRecovery.resetting
										? helperRecovery.resettingLabel
										: helperRecovery.resetLabel}
								</Button>
							</div>
						</div>
					</div>
				</div>
			)}
		</div>
	);
}
