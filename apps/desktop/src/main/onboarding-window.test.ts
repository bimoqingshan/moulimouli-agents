import { beforeEach, describe, expect, it, vi } from "vitest";

type EventListener = (...args: unknown[]) => void;

const windowMocks = vi.hoisted(() => {
	const webContentsListeners = new Map<string, EventListener[]>();
	const windowListeners = new Map<string, EventListener[]>();
	const close = vi.fn();
	const isDestroyed = vi.fn(() => false);
	const mockWindow = {
		isDestroyed,
		setAlwaysOnTop: vi.fn(),
		setVisibleOnAllWorkspaces: vi.fn(),
		setBounds: vi.fn(),
		getBounds: vi.fn(() => ({ x: 0, y: 0, width: 440, height: 540 })),
		show: vi.fn(),
		focus: vi.fn(),
		close,
		loadURL: vi.fn(async () => {}),
		on: vi.fn((event: string, listener: EventListener) => {
			const list = windowListeners.get(event) ?? [];
			list.push(listener);
			windowListeners.set(event, list);
		}),
		webContents: {
			setWindowOpenHandler: vi.fn(),
			on: vi.fn((event: string, listener: EventListener) => {
				const list = webContentsListeners.get(event) ?? [];
				list.push(listener);
				webContentsListeners.set(event, list);
			}),
		},
	};
	const renderLogger = {
		info: vi.fn(),
		warn: vi.fn(),
		error: vi.fn(),
		debug: vi.fn(),
	};
	const mainLogger = {
		info: vi.fn(),
		warn: vi.fn(),
		error: vi.fn(),
		debug: vi.fn(),
	};
	return {
		webContentsListeners,
		windowListeners,
		close,
		isDestroyed,
		mockWindow,
		renderLogger,
		mainLogger,
		BrowserWindow: vi.fn(() => mockWindow),
	};
});

vi.mock("electron", () => ({
	app: {
		isPackaged: false,
		getAppPath: () => "/app",
	},
	BrowserWindow: windowMocks.BrowserWindow,
	screen: {
		getCursorScreenPoint: () => ({ x: 100, y: 100 }),
		getDisplayNearestPoint: () => ({ workArea: { x: 0, y: 0, width: 1280, height: 800 } }),
	},
}));

vi.mock("./app-icon/app-icon-service.js", () => ({
	getWindowIconOverride: () => undefined,
}));

vi.mock("./logger.js", () => ({
	getAppLogger: (_scope: string, type?: string) =>
		type === "render" ? windowMocks.renderLogger : windowMocks.mainLogger,
}));

vi.mock("./window-manager.js", () => ({
	iconPath: { darwin: "/icon.icns", win32: "/icon.ico", linux: "/icon.png" },
}));

describe("onboarding-window", () => {
	beforeEach(() => {
		windowMocks.webContentsListeners.clear();
		windowMocks.windowListeners.clear();
		vi.clearAllMocks();
		windowMocks.isDestroyed.mockReturnValue(false);
		vi.resetModules();
	});

	it("closes the onboarding window on Escape keyDown and ignores other keys or keyUp", async () => {
		const { createOnboardingWindow } = await import("./onboarding-window.js");
		createOnboardingWindow();

		const listeners = windowMocks.webContentsListeners.get("before-input-event") ?? [];
		expect(listeners).toHaveLength(1);
		const onBeforeInput = listeners[0]!;

		const otherEvent = { preventDefault: vi.fn() };
		onBeforeInput(otherEvent, { type: "keyDown", key: "Enter" });
		expect(otherEvent.preventDefault).not.toHaveBeenCalled();
		expect(windowMocks.close).not.toHaveBeenCalled();

		const keyUpEvent = { preventDefault: vi.fn() };
		onBeforeInput(keyUpEvent, { type: "keyUp", key: "Escape" });
		expect(keyUpEvent.preventDefault).not.toHaveBeenCalled();
		expect(windowMocks.close).not.toHaveBeenCalled();

		const escEvent = { preventDefault: vi.fn() };
		onBeforeInput(escEvent, { type: "keyDown", key: "Escape" });
		expect(escEvent.preventDefault).toHaveBeenCalledTimes(1);
		expect(windowMocks.close).toHaveBeenCalledTimes(1);
	});

	it("forwards warn and error console messages to the render logger and skips lower levels", async () => {
		const { createOnboardingWindow } = await import("./onboarding-window.js");
		createOnboardingWindow();

		const listeners = windowMocks.webContentsListeners.get("console-message") ?? [];
		expect(listeners).toHaveLength(1);
		const onConsoleMessage = listeners[0]!;

		onConsoleMessage({}, 0, "debug log", 1, "file:///onboarding.html");
		onConsoleMessage({}, 1, "info log", 2, "file:///onboarding.html");
		expect(windowMocks.renderLogger.warn).not.toHaveBeenCalled();
		expect(windowMocks.renderLogger.error).not.toHaveBeenCalled();

		onConsoleMessage({}, 2, "warn log", 10, "file:///styles.js");
		expect(windowMocks.renderLogger.warn).toHaveBeenCalledWith("[file:///styles.js:10] warn log");

		onConsoleMessage({}, 3, "uncaught crash", 42, "file:///styles.js");
		expect(windowMocks.renderLogger.error).toHaveBeenCalledWith("[file:///styles.js:42] uncaught crash");
	});
});
