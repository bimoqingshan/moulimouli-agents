import { SidebarTopBar as ThemeSidebarTopBar } from "@astravia-org/theme-ui/sidebar/SidebarTopBar";
import { useTranslation } from "react-i18next";
import { APP_ICON_DEFAULT_PREVIEW } from "@domains/settings/app-icon-previews";
import { SquircleIcon } from "@domains/settings/components/SquircleIcon";
import { SidebarCommandMenuTrigger } from "./SidebarCommandMenuTrigger";
import { SidebarUpdateButton } from "./update/SidebarUpdateButton";

interface SidebarTopBarProps {
	className?: string;
	classNames?: {
		actions?: string;
		brand?: string;
		collapseButton?: string;
	};
	floating: boolean;
	onCollapse?: () => void;
}

/** Desktop adapter：注入 i18n 文案，品牌位放应用图标（只在 Windows / Linux 显示，macOS 那里是红绿灯）。 */
export function SidebarTopBar({ className, classNames, floating, onCollapse }: SidebarTopBarProps): JSX.Element {
	const { t } = useTranslation("project");
	const appName = t("appName", { ns: "common" });

	return (
		<ThemeSidebarTopBar
			className={className}
			classNames={classNames}
			actions={<SidebarUpdateButton />}
			groupedActions={<SidebarCommandMenuTrigger />}
			brandIcon={
				<span role="img" aria-label={appName} title={appName} className="flex shrink-0">
					<SquircleIcon src={APP_ICON_DEFAULT_PREVIEW} className="size-[18px]" />
				</span>
			}
			floating={floating}
			labels={{
				hide: t("sidebar.hide"),
			}}
			onCollapse={onCollapse}
		/>
	);
}
