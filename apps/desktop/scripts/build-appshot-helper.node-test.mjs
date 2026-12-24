import assert from "node:assert/strict";
import { mkdtempSync, rmSync, utimesSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, it } from "node:test";
import { isExistingHelperUpToDate, resolveAppshotSwiftArch } from "./build-appshot-helper.js";

const tempDirs = [];

function createTempFiles({ execMtimeSeconds, sourceMtimeSeconds, createExecutable = true }) {
	const dir = mkdtempSync(join(tmpdir(), "astravia-appshot-test-"));
	tempDirs.push(dir);
	const sourcePath = join(dir, "main.swift");
	const executablePath = join(dir, "MouliMouli Computer Use");
	writeFileSync(sourcePath, "// source\n");
	utimesSync(sourcePath, sourceMtimeSeconds, sourceMtimeSeconds);
	if (createExecutable) {
		writeFileSync(executablePath, "binary");
		utimesSync(executablePath, execMtimeSeconds, execMtimeSeconds);
	}
	return { sourcePath, executablePath };
}

afterEach(() => {
	while (tempDirs.length > 0) {
		rmSync(tempDirs.pop(), { recursive: true, force: true });
	}
});

describe("resolveAppshotSwiftArch", () => {
	it("maps explicit ASTRAVIA_VENDOR_PLATFORM values to Swift architectures", () => {
		assert.equal(resolveAppshotSwiftArch({ env: { ASTRAVIA_VENDOR_PLATFORM: "darwin-x64" }, hostArch: "arm64" }), "x86_64");
		assert.equal(resolveAppshotSwiftArch({ env: { ASTRAVIA_VENDOR_PLATFORM: "darwin-arm64" }, hostArch: "x64" }), "arm64");
	});

	it("falls back to hostArch when ASTRAVIA_VENDOR_PLATFORM is unset or not macOS", () => {
		assert.equal(resolveAppshotSwiftArch({ env: {}, hostArch: "x64" }), "x86_64");
		assert.equal(resolveAppshotSwiftArch({ env: {}, hostArch: "arm64" }), "arm64");
		assert.equal(resolveAppshotSwiftArch({ env: { ASTRAVIA_VENDOR_PLATFORM: "  " }, hostArch: "x64" }), "x86_64");
	});
});

describe("isExistingHelperUpToDate", () => {
	it("returns false when the executable does not exist", () => {
		const { sourcePath, executablePath } = createTempFiles({
			sourceMtimeSeconds: 100,
			execMtimeSeconds: 200,
			createExecutable: false,
		});
		assert.equal(
			isExistingHelperUpToDate({
				executablePath,
				sourcePath,
				targetArch: "arm64",
				readBinaryArchs: () => ["arm64"],
			}),
			false,
		);
	});

	it("returns false when the executable is older than or equal to the source", () => {
		const { sourcePath, executablePath } = createTempFiles({
			sourceMtimeSeconds: 200,
			execMtimeSeconds: 100,
		});
		assert.equal(
			isExistingHelperUpToDate({
				executablePath,
				sourcePath,
				targetArch: "arm64",
				readBinaryArchs: () => ["arm64"],
			}),
			false,
		);
	});

	it("returns false when the executable is newer but built for a different architecture", () => {
		const { sourcePath, executablePath } = createTempFiles({
			sourceMtimeSeconds: 100,
			execMtimeSeconds: 200,
		});
		assert.equal(
			isExistingHelperUpToDate({
				executablePath,
				sourcePath,
				targetArch: "x86_64",
				readBinaryArchs: () => ["arm64"],
			}),
			false,
		);
	});

	it("returns true when the executable is newer and matches the target architecture", () => {
		const { sourcePath, executablePath } = createTempFiles({
			sourceMtimeSeconds: 100,
			execMtimeSeconds: 200,
		});
		assert.equal(
			isExistingHelperUpToDate({
				executablePath,
				sourcePath,
				targetArch: "x86_64",
				readBinaryArchs: () => ["x86_64"],
			}),
			true,
		);
	});

	it("returns false when reading binary architectures throws", () => {
		const { sourcePath, executablePath } = createTempFiles({
			sourceMtimeSeconds: 100,
			execMtimeSeconds: 200,
		});
		assert.equal(
			isExistingHelperUpToDate({
				executablePath,
				sourcePath,
				targetArch: "arm64",
				readBinaryArchs: () => {
					throw new Error("lipo failed");
				},
			}),
			false,
		);
	});
});
