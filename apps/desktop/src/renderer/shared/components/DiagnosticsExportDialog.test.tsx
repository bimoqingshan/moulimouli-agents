// @vitest-environment jsdom

import { diagnosticsExportDialogOpenAtom } from "@shared/store/diagnostics-export-atoms";
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createStore, Provider } from "jotai";
import { afterEach, expect, it, vi } from "vitest";
import { DiagnosticsExportDialog } from "./DiagnosticsExportDialog";

vi.mock("react-i18next", () => ({
	useTranslation: () => ({ t: (key: string) => key }),
}));

afterEach(() => {
	cleanup();
	vi.unstubAllGlobals();
});

it("exports and reveals the saved diagnostics package without showing a GitHub action", async () => {
	const zipPath = "/tmp/moulimouli-diagnostics.zip";
	const showItemInFolder = vi.fn();
	vi.stubGlobal("astravia", {
		diagnostics: {
			exportDiagnosticsPackage: vi.fn(async () => ({ canceled: false, zipPath })),
		},
		shell: { showItemInFolder },
	});
	const store = createStore();
	store.set(diagnosticsExportDialogOpenAtom, true);
	render(
		<Provider store={store}>
			<DiagnosticsExportDialog />
		</Provider>,
	);

	const user = userEvent.setup();
	expect(screen.queryByRole("button", { name: "diagnosticsExport.openIssue" })).toBeNull();
	await user.click(screen.getByRole("button", { name: "diagnosticsExport.export" }));
	await user.click(await screen.findByRole("button", { name: /diagnosticsExport\.showIn/ }));
	expect(showItemInFolder).toHaveBeenCalledWith(zipPath);
	expect(screen.queryByRole("button", { name: "diagnosticsExport.openIssue" })).toBeNull();
});
