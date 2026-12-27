import type { PermissionKind, PermissionStatus, PermissionsSnapshot } from "@preload/api";
import { useCallback, useEffect, useMemo, useState } from "react";
import { useTranslation } from "react-i18next";
import { SETTINGS_SECTION } from "../registry";

// 系统设置悬浮在应用上方时勾选权限不会触发 window focus，叠加可见期轮询及时同步状态。
const PERMISSION_POLL_MS = 1500;

export interface PermissionItemModel {
	description: string;
	field: keyof PermissionsSnapshot;
	hideStatus?: boolean;
	icon: string;
	kind: PermissionKind;
	title: string;
}

export interface PermissionsHelperRecoveryModel {
	description: string;
	notice: string | null;
	openGuideLabel: string;
	resetLabel: string;
	resetting: boolean;
	resettingLabel: string;
	title: string;
	onOpenGuide: () => void;
	onReset: () => void;
}

export interface PermissionsSettingsModel {
	actions: {
		open: (kind: PermissionKind) => Promise<void>;
		openGuide: () => Promise<void>;
		resetHelper: () => Promise<void>;
	};
	error: string | null;
	helperRecovery?: PermissionsHelperRecoveryModel;
	items: PermissionItemModel[];
	labels: {
		checkInSystemSettings: string;
		goToAuthorize: string;
		sectionSystem: string;
		status: Record<PermissionStatus, string>;
		subtitle: string;
		title: string;
	};
	snapshot: PermissionsSnapshot | null;
}

const ITEM_DEFS = [
	{
		kind: "full-disk-access",
		field: "fullDiskAccess",
		titleKey: "permFullDiskAccess",
		descKey: "permFullDiskAccessDesc",
		icon: "icon-[mdi--harddisk]",
	},
	{
		kind: "accessibility",
		field: "accessibility",
		titleKey: "permAccessibility",
		descKey: "permAccessibilityDesc",
		icon: "icon-[mdi--gesture-tap]",
	},
	{
		kind: "screen-recording",
		field: "screenRecording",
		titleKey: "permScreenRecording",
		descKey: "permScreenRecordingDesc",
		icon: "icon-[mdi--monitor-screenshot]",
	},
	{
		kind: "notifications",
		field: "notifications",
		titleKey: "permNotifications",
		descKey: "permNotificationsDesc",
		icon: "icon-[mdi--bell-outline]",
		hideStatus: true,
	},
] as const satisfies ReadonlyArray<{
	descKey: "permAccessibilityDesc" | "permFullDiskAccessDesc" | "permNotificationsDesc" | "permScreenRecordingDesc";
	field: keyof PermissionsSnapshot;
	hideStatus?: boolean;
	icon: string;
	kind: PermissionKind;
	titleKey: string;
}>;

export function usePermissionsSettingsModel(): PermissionsSettingsModel {
	const { t } = useTranslation("settings");
	const [snapshot, setSnapshot] = useState<PermissionsSnapshot | null>(null);
	const [error, setError] = useState<string | null>(null);
	const [resetting, setResetting] = useState(false);
	const [resetNotice, setResetNotice] = useState<string | null>(null);

	const applySnapshot = useCallback((next: PermissionsSnapshot) => {
		setSnapshot(next);
		setError(null);
		if (next.accessibility === "granted" && next.screenRecording === "granted") {
			setResetNotice(null);
		}
	}, []);

	const refresh = useCallback(async () => {
		try {
			applySnapshot(await window.astravia.permissions.checkAll());
		} catch (err) {
			setError(err instanceof Error ? err.message : String(err));
		}
	}, [applySnapshot]);

	useEffect(() => {
		void refresh();
		const handler = () => {
			void refresh();
		};
		window.addEventListener("focus", handler);
		const timer = window.setInterval(() => {
			if (document.visibilityState === "visible") void refresh();
		}, PERMISSION_POLL_MS);
		return () => {
			window.removeEventListener("focus", handler);
			window.clearInterval(timer);
		};
	}, [refresh]);

	const handleOpen = useCallback(async (kind: PermissionKind) => {
		try {
			await window.astravia.permissions.openPane(kind);
		} catch (err) {
			setError(err instanceof Error ? err.message : String(err));
		}
	}, []);

	const handleOpenGuide = useCallback(async () => {
		try {
			await window.astravia.appshot.openOnboarding();
		} catch (err) {
			setError(err instanceof Error ? err.message : String(err));
		}
	}, []);

	const handleResetHelper = useCallback(async () => {
		if (resetting) return;
		setResetting(true);
		setError(null);
		try {
			const next = await window.astravia.permissions.resetHelper();
			applySnapshot(next);
			setResetNotice(t("permHelperResetDone"));
		} catch (err) {
			setError(err instanceof Error ? err.message : String(err));
		} finally {
			setResetting(false);
		}
	}, [applySnapshot, resetting, t]);

	const items = useMemo<PermissionItemModel[]>(
		() =>
			ITEM_DEFS.map((item) => ({
				kind: item.kind,
				field: item.field,
				title: t(item.titleKey),
				description: t(item.descKey),
				icon: item.icon,
				hideStatus: "hideStatus" in item ? item.hideStatus : undefined,
			})),
		[t],
	);

	const labels = useMemo(
		() => ({
			checkInSystemSettings: t("checkInSystemSettings"),
			goToAuthorize: t("goToAuthorize"),
			sectionSystem: t(SETTINGS_SECTION["permissions-system"].titleKey),
			status: {
				granted: t("granted"),
				denied: t("denied"),
				unknown: t("unknown"),
			},
			subtitle: t("permissionsDescription"),
			title: t("permissions"),
		}),
		[t],
	);

	const showHelperRecovery =
		snapshot?.accessibility === "denied" || snapshot?.screenRecording === "denied" || resetNotice !== null;

	const helperRecovery = useMemo<PermissionsHelperRecoveryModel | undefined>(() => {
		if (!showHelperRecovery) return undefined;
		return {
			title: t("permHelperRecoveryTitle"),
			description: t("permHelperRecoveryDesc"),
			notice: resetNotice,
			openGuideLabel: t("appshotSetupPermissions"),
			resetLabel: t("permHelperReset"),
			resetting,
			resettingLabel: t("permHelperResetting"),
			onOpenGuide: () => void handleOpenGuide(),
			onReset: () => void handleResetHelper(),
		};
	}, [handleOpenGuide, handleResetHelper, resetNotice, resetting, showHelperRecovery, t]);

	return {
		actions: {
			open: handleOpen,
			openGuide: handleOpenGuide,
			resetHelper: handleResetHelper,
		},
		error,
		helperRecovery,
		items,
		labels,
		snapshot,
	};
}
