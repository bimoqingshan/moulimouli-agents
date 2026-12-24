import { useUpdateCheckerModel } from "@shared/hooks/useUpdateCheckerModel";
import { shouldShowUpdateDetail, UpdateCheckerAction, UpdateCheckerDetail } from "@astravia-org/theme-ui/overlays";
import { type AboutSettingsLink, AboutSettingsView } from "@astravia-org/theme-ui/settings";
import { useTranslation } from "react-i18next";
import { APP_ICON_DEFAULT_PREVIEW } from "../app-icon-previews";
import { SETTINGS_SECTION } from "../registry";
import { useSettingsPageHeader } from "./useSettingsPageHeader";
import { SquircleIcon } from "./SquircleIcon";

const WEBSITE_URL = "https://api.moulimouli.com/products/desktop";

function openExternal(url: string): () => void {
	return () => void window.astravia.shell.openExternal(url);
}

export function AboutSettings(): JSX.Element {
	const { t } = useTranslation("settings");
	const updates = useUpdateCheckerModel();
	const appName = t("appName", { ns: "common" });
	useSettingsPageHeader({ title: t("tabAbout") });

	const links: AboutSettingsLink[] = [
		{
			id: "website",
			icon: <span aria-hidden className="icon-[mdi--web] size-4" />,
			title: t("aboutWebsite"),
			description: t("aboutWebsiteDescription"),
			actionLabel: t("aboutWebsiteAction"),
			onOpen: openExternal(WEBSITE_URL),
		},
	];

	return (
		<AboutSettingsView
			appIcon={
				<span role="img" aria-label={appName} className="flex shrink-0">
					<SquircleIcon src={APP_ICON_DEFAULT_PREVIEW} className="size-20" />
				</span>
			}
			appName={appName}
			versionText={updates.currentVersion ? t("aboutVersion", { version: updates.currentVersion }) : ""}
			labels={{
				version: t(SETTINGS_SECTION["about-version"].titleKey),
				community: t(SETTINGS_SECTION["about-community"].titleKey),
				currentVersion: t("appVersion"),
			}}
			sections={{
				version: SETTINGS_SECTION["about-version"],
				community: SETTINGS_SECTION["about-community"],
			}}
			updatesDescription={updates.statusText}
			updatesAction={
				<UpdateCheckerAction
					checking={updates.checking}
					labels={updates.labels}
					onCheck={updates.onCheck}
					onViewCurrent={updates.onViewCurrent}
					phase={updates.phase}
					progress={updates.progress}
				/>
			}
			/*
			 * 详情卡片是下载 / 重启**唯一**的入口——更新对话框目前没有挂载点，所以这张卡片
			 * 不能被当成「重复的残留」删掉：上一版就删过一次，结果是用户看到「有新版本」
			 * 却没有按钮可点。从通用页搬到关于页时整张卡片一起搬，不拆只留按钮。
			 */
			updatesDetail={
				/* 空闲时详情什么都不画，传节点会让版本行多出一条悬空的收尾线。 */
				shouldShowUpdateDetail(updates.phase) ? (
					<UpdateCheckerDetail
						currentVersion={updates.currentVersion}
						labels={updates.labels}
						latestVersion={updates.latestVersion}
						onPrimary={updates.onPrimary}
						phase={updates.phase}
						progress={updates.progress}
						releaseNote={updates.releaseNote}
					/>
				) : undefined
			}
			links={links}
		/>
	);
}
