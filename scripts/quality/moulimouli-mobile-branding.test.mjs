import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

const repoRoot = join(import.meta.dirname, "../..");

const androidStringFiles = [
	"apps/mobile/client-android/androidApp/src/main/res/values/strings.xml",
	"apps/mobile/client-android/androidApp/src/main/res/values-zh-rCN/strings.xml",
	"apps/mobile/client-android/shared/src/commonMain/composeResources/values/strings.xml",
	"apps/mobile/client-android/shared/src/commonMain/composeResources/values-zh-rCN/strings.xml",
];

function collectXmlStrings(source) {
	const entries = [];
	for (const match of source.matchAll(/<string\s+name="([^"]+)">([\s\S]*?)<\/string>/g)) {
		entries.push({ key: match[1], value: match[2] });
	}
	return entries;
}

function collectXcstringsValues(json) {
	const values = [];
	function walk(node, path) {
		if (!node || typeof node !== "object") return;
		if (Array.isArray(node)) {
			for (const item of node) walk(item, path);
			return;
		}
		if (node.stringUnit && typeof node.stringUnit.value === "string") {
			values.push({ path, value: node.stringUnit.value });
		}
		for (const [k, v] of Object.entries(node)) {
			walk(v, `${path}.${k}`);
		}
	}
	for (const [key, entry] of Object.entries(json.strings ?? {})) {
		if (entry && typeof entry === "object" && entry.localizations) {
			walk(entry.localizations, key);
		}
	}
	return values;
}

describe("MouliMouli mobile branding contracts", () => {
	it("rebrands Android app_name and all string values while preserving XML keys", () => {
		for (const rel of androidStringFiles) {
			const source = readFileSync(join(repoRoot, rel), "utf8");
			const entries = collectXmlStrings(source);
			expect(entries.length, rel).toBeGreaterThan(0);
			const appName = entries.find((entry) => entry.key === "app_name");
			expect(appName?.value, rel).toBe("MouliMouli");
			for (const entry of entries) {
				expect(entry.value, `${rel}:${entry.key}`).not.toMatch(/astravia/i);
			}
		}
	});

	it("rebrands iOS display names, permission strings, and xcstrings values while keeping technical identifiers", () => {
		const projectYml = readFileSync(join(repoRoot, "apps/mobile/client-apple/project.yml"), "utf8");
		expect(projectYml).toContain("PRODUCT_BUNDLE_IDENTIFIER: com.astravia.mobile");
		expect(projectYml).toContain("- astravia");
		expect(projectYml).toContain("CFBundleDisplayName: MouliMouli");
		expect(projectYml).not.toContain("CFBundleDisplayName: Astravia");
		for (const key of [
			"NSCameraUsageDescription",
			"NSPhotoLibraryUsageDescription",
			"NSMicrophoneUsageDescription",
			"NSSpeechRecognitionUsageDescription",
			"NSLocalNetworkUsageDescription",
		]) {
			const line = projectYml.split(/\r?\n/).find((l) => l.trim().startsWith(`${key}:`));
			expect(line, key).toBeDefined();
			expect(line, key).toContain("MouliMouli");
			expect(line, key).not.toMatch(/\bAstravia\b/);
		}

		for (const plistRel of [
			"apps/mobile/client-apple/Astravia/Resources/Info.plist",
			"apps/mobile/client-apple/AstraviaWidgets/Info.plist",
		]) {
			const plist = readFileSync(join(repoRoot, plistRel), "utf8");
			expect(plist, plistRel).toMatch(/<key>CFBundleDisplayName<\/key>\s*<string>MouliMouli<\/string>/);
			const descriptions = [...plist.matchAll(/<key>NS\w+UsageDescription<\/key>\s*<string>([\s\S]*?)<\/string>/g)];
			for (const match of descriptions) {
				expect(match[1], plistRel).not.toMatch(/astravia/i);
			}
		}

		const stringsSwift = readFileSync(
			join(repoRoot, "apps/mobile/client-apple/AstraviaKit/Sources/AstraviaKit/App/Strings.swift"),
			"utf8",
		);
		expect(stringsSwift).toContain('public static let appName = "MouliMouli"');

		for (const xcstringsRel of [
			"apps/mobile/client-apple/Astravia/Resources/InfoPlist.xcstrings",
			"apps/mobile/client-apple/AstraviaKit/Sources/AstraviaKit/Resources/Localizable.xcstrings",
		]) {
			const json = JSON.parse(readFileSync(join(repoRoot, xcstringsRel), "utf8"));
			const values = collectXcstringsValues(json);
			expect(values.length, xcstringsRel).toBeGreaterThan(0);
			for (const item of values) {
				expect(item.value, `${xcstringsRel}:${item.path}`).not.toMatch(/astravia/i);
			}
		}
	});
});
