import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

const workflowPath = join(import.meta.dirname, "../../.github/workflows/moulimouli-desktop-package.yml");
const workflowSource = readFileSync(workflowPath, "utf8");
const require = createRequire(join(import.meta.dirname, "../../apps/desktop/package.json"));
const { parse } = require("yaml");
const workflow = parse(workflowSource);

describe("MouliMouli desktop package workflow contracts", () => {
	it("triggers only via workflow_dispatch with expected defaults and options", () => {
		expect(Object.keys(workflow.on)).toEqual(["workflow_dispatch"]);
		const inputs = workflow.on.workflow_dispatch.inputs;
		expect(inputs.targets.type).toBe("choice");
		expect(inputs.targets.default).toBe("missing");
		expect(inputs.targets.options).toEqual([
			"missing",
			"all",
			"macos-arm64",
			"macos-x64",
			"windows-x64",
			"linux-x64",
		]);
		expect(inputs.server_url.default).toBe("https://api.moulimouli.com/api/v1");
		expect(inputs.site_url.default).toBe("https://api.moulimouli.com");
		expect(inputs.speech_input.default).toBe("false");
		expect(inputs.full_formats.default).toBe(false);
		expect(inputs.publish_github_release.default).toBe(false);
		expect(inputs.source_run_id.default).toBe("");
		expect(workflow.jobs.plan.outputs.should_build).toBe("$" + "{{ steps.resolve.outputs.should_build }}");
		expect(workflow.jobs.package.if).toBe("needs.plan.outputs.should_build == 'true'");
	});

	it("uses shared CI dependency installation and Windows sandbox action in order", () => {
		expect(workflowSource).not.toContain("run: bun install --frozen-lockfile");
		const steps = workflow.jobs.package.steps;
		const sandboxIndex = steps.findIndex((step) => step.uses === "./.github/actions/prepare-windows-sandbox");
		const bunIndex = steps.findIndex((step) => step.name === "Set up Bun");
		const installIndex = steps.findIndex((step) => step.name === "Install dependencies");
		expect(sandboxIndex).toBeGreaterThanOrEqual(0);
		expect(steps[sandboxIndex].if).toBe("runner.os == 'Windows'");
		expect(sandboxIndex).toBeLessThan(bunIndex);
		expect(installIndex).toBeGreaterThanOrEqual(0);
		expect(steps[installIndex].uses).toBe("./.github/actions/install-bun-dependencies");
	});

	it("configures Linux build dependencies and commercial production build env", () => {
		const steps = workflow.jobs.package.steps;
		const linuxDeps = steps.find((step) => step.name === "Install Linux packaging dependencies");
		expect(linuxDeps).toBeDefined();
		expect(linuxDeps.if).toBe("runner.os == 'Linux'");
		expect(linuxDeps.run).toContain("build-essential libcap-dev meson ninja-build pkg-config xz-utils rpm xvfb");

		const buildStep = steps.find((step) => step.name === "Build desktop installers");
		expect(buildStep).toBeDefined();
		expect(buildStep.working_directory ?? buildStep["working-directory"]).toBe("apps/desktop");
		expect(buildStep.env.ASTRAVIA_BUILD_ENV).toBe("production");
		expect(buildStep.env.ASTRAVIA_CLOUD_ENABLED).toBe("true");
		expect(buildStep.env.ASTRAVIA_UPDATE_PROVIDER).toBe("generic");
		expect(buildStep.env.ELECTRON_DISABLE_SANDBOX).toBe("1");
		expect(buildStep.run).toContain("xvfb-run --auto-servernum");
	});

	it("publishes GitHub Release from either this run or a specified source run", () => {
		const publishJob = workflow.jobs["publish-release"];
		expect(publishJob).toBeDefined();
		expect(publishJob.needs).toEqual(["plan", "package"]);
		expect(publishJob.if).toContain("inputs.publish_github_release == true");
		expect(publishJob.if).toContain("inputs.source_run_id != ''");
		expect(publishJob.permissions).toEqual({ contents: "write", actions: "read" });

		const thisRunDownload = publishJob.steps.find((step) => step.name === "Download packaged installers (this run)");
		const sourceRunDownload = publishJob.steps.find(
			(step) => step.name === "Download packaged installers (source run)",
		);
		expect(thisRunDownload.if).toBe("inputs.source_run_id == ''");
		expect(thisRunDownload.with["run-id"]).toBeUndefined();
		expect(sourceRunDownload.if).toBe("inputs.source_run_id != ''");
		expect(sourceRunDownload.with["run-id"]).toBe("$" + "{{ inputs.source_run_id }}");
	});
});
