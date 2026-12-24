import { describe, expect, it } from "vitest";
import { appIconFileSuffix, isAppIconId, normalizeAppIconId } from "./app-icon";

describe("appIconFileSuffix", () => {
	it("picks the framing that matches each platform's icon grid", () => {
		// Dock、任务栏与窗口图标都不加遮罩：macOS 用贴 Apple 网格的 -mac，其余平台用自带圆角的 -round。
		expect(appIconFileSuffix("coding", "win32")).toBe("-round");
		expect(appIconFileSuffix("coding", "darwin")).toBe("-mac");
		expect(appIconFileSuffix("coding", "linux")).toBe("-round");
		expect(appIconFileSuffix("coding", "freebsd")).toBe("-round");
	});

	it("uses the same pair for classic icons", () => {
		expect(appIconFileSuffix("dark", "darwin")).toBe("-mac");
		expect(appIconFileSuffix("dark", "win32")).toBe("-round");
		expect(appIconFileSuffix("binary", "linux")).toBe("-round");
		// 历史素材继续使用原文件名。
		expect(appIconFileSuffix("monogram-m", "darwin")).toBe("-mac");
		expect(appIconFileSuffix("monogram-m", "win32")).toBe("-round");
	});
});

describe("normalizeAppIconId", () => {
	it("only accepts the brand icon for the desktop", () => {
		expect(isAppIconId("moulimouli")).toBe(true);
		expect(isAppIconId("coding")).toBe(false);
	});

	it.each([undefined, "default", "monogram-m", "coding", "moulimouli"])(
		"resolves saved icon %s to the MouliMouli brand icon",
		(value) => expect(normalizeAppIconId(value)).toBe("moulimouli"),
	);
});
