import { MagpieHandoverDialogView } from "@astravia-org/theme-ui/overlays";
import { ProviderIcon } from "@astravia-org/theme-ui/shared";
import { useTranslation } from "react-i18next";
import { APP_ICON_DEFAULT_PREVIEW } from "@domains/settings/app-icon-previews";
import { useMagpieHandoverDialogModel } from "./useMagpieHandoverDialogModel";

export function MagpieHandoverDialog(): JSX.Element {
	const { t } = useTranslation("common");
	const model = useMagpieHandoverDialogModel();
	return (
		<MagpieHandoverDialogView
			{...model}
			astraviaIcon={<img src={APP_ICON_DEFAULT_PREVIEW} alt={t("appName")} draggable={false} className="size-full object-cover select-none" />}
			magpieIcon={<ProviderIcon symbol="magpie" className="size-10" />}
		/>
	);
}
