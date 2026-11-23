import { readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join, relative } from "node:path";

const ROOT = process.cwd();
const DOCS_ROOT = join(ROOT, "apps", "docs-site", "content", "docs");
const SKIP = new Set([".git", "node_modules", "dist", "build", "out", "vendor"]);
const protectedPatterns = [
	/`+[^`]*`+/g,
	/https?:\/\/[^\s)>\]]+/g,
	/\bOpenAstravia\b/g,
	/\bAstravia Serv\b/g,
	/\bAstravia Computer Use\b/g,
	/\bAstravia UI Design\b/g,
	/\bupstream Astravia\b/g,
	/上游 Astravia/g,
	/\bAstravia official source\b/g,
	/Astravia 官方来源/g,
];

function walk(dir, files = []) {
	for (const entry of readdirSync(dir, { withFileTypes: true })) {
		if (entry.name.startsWith(".")) continue;
		const file = join(dir, entry.name);
		if (entry.isDirectory()) {
			if (!SKIP.has(entry.name)) walk(file, files);
		} else if (/\.mdx?$/.test(entry.name)) files.push(file);
	}
	return files;
}

function rewrite(source) {
	const protectedValues = [];
	let text = source;
	for (const pattern of protectedPatterns) {
		text = text.replace(pattern, (value) => {
			const token = `__BRAND_PROTECTED_${protectedValues.length}__`;
			protectedValues.push(value);
			return token;
		});
	}
	text = text
		.replace(/\bOpen Astravia\b/g, "MouliMouli")
		.replace(/\bAstravia's\b/g, "MouliMouli's")
		.replace(/\bAstravia\b/g, "MouliMouli");
	return text.replace(/__BRAND_PROTECTED_(\d+)__/g, (_, index) => protectedValues[Number(index)]);
}

const files = walk(DOCS_ROOT);
let changed = 0;
let replacements = 0;
for (const file of files) {
	const before = readFileSync(file, "utf8");
	const after = rewrite(before);
	if (after !== before) {
		writeFileSync(file, after);
		changed += 1;
		replacements += (before.match(/\bAstravia\b/g) ?? []).length - (after.match(/\bAstravia\b/g) ?? []).length;
	}
}
console.log(`rewrote ${changed} public docs files; replaced approximately ${replacements} product references`);
console.log(files.filter((file) => rewrite(readFileSync(file, "utf8")) !== readFileSync(file, "utf8")).map((file) => relative(ROOT, file)).join("\n"));
