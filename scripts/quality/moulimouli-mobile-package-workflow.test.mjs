import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

const workflowPath = join(import.meta.dirname, "../../.github/workflows/moulimouli-mobile-package.yml");
const workflowSource = readFileSync(workflowPath, "utf8");
const require = createRequire(join(import.meta.dirname, "../../apps/desktop/package.json"));
const { parse } = require("yaml");
const workflow = parse(workflowSource);

describe("MouliMouli mobile package workflow contracts", () => {
	it("triggers only via workflow_dispatch with expected inputs and defaults", () => {
		expect(Object.keys(workflow.on)).toEqual(["workflow_dispatch"]);
		const inputs = workflow.on.workflow_dispatch.inputs;
		expect(inputs.targets.options).toEqual(["all", "android", "ios"]);
		expect(inputs.targets.default).toBe("all");
		expect(inputs.publish_github_release.default).toBe(true);
		expect(inputs.ios_runner.options).toEqual(["macos-26-intel", "macos-26"]);
		expect(inputs.ios_runner.default).toBe("macos-26-intel");
	});

	it("signs, verifies, and cleans up the Android APK build", () => {
		const steps = workflow.jobs.android.steps;
		const prepare = steps.find((step) => step.name === "Prepare Android release signing");
		expect(prepare).toBeDefined();
		for (const secretName of [
			"ASTRAVIA_ANDROID_KEYSTORE_BASE64",
			"ASTRAVIA_ANDROID_KEYSTORE_PASSWORD",
			"ASTRAVIA_ANDROID_KEY_ALIAS",
			"ASTRAVIA_ANDROID_KEY_PASSWORD",
		]) {
			expect(prepare.env[secretName]).toBe(`${"$"}{{ secrets.${secretName} }}`);
		}
		expect(steps.find((step) => step.name === "Require Android signing credentials")).toBeDefined();
		expect(steps.find((step) => step.name === "Test Android host logic").run).toContain(
			":shared:testAndroidHostTest",
		);
		expect(steps.find((step) => step.name === "Build signed Android release APK").run).toContain(
			"-PastraviaSplitApks=true :androidApp:assembleRelease",
		);
		expect(steps.find((step) => step.name === "Verify and stage Android APK").run).toContain("apksigner");
		expect(steps.find((step) => step.name === "Clean Android signing key").if).toBe("always()");
		expect(workflowSource).not.toContain("run: bun install --frozen-lockfile");
	});

	it("tests AstraviaKit, generates Xcode project, and builds unsigned iOS IPA", () => {
		const ios = workflow.jobs.ios;
		expect(ios["runs-on"]).toBe("$" + "{{ inputs.ios_runner }}");
		const steps = ios.steps;
		expect(steps.find((step) => step.name === "Test AstraviaKit localization and core logic")).toBeDefined();
		expect(steps.find((step) => step.name === "Generate Xcode project").run).toContain("xcodegen generate");
		expect(steps.find((step) => step.name === "Build unsigned iOS IPA").run).toBe("scripts/build-ios-ipa.sh");
	});

	it("publishes mobile assets to GitHub Release with contents write permission", () => {
		const publish = workflow.jobs["publish-release"];
		expect(publish.needs).toEqual(["plan", "android", "ios"]);
		expect(publish.if).toContain("inputs.publish_github_release == true");
		expect(publish.permissions).toEqual({ contents: "write" });
	});
});
