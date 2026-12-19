import { appendFileSync, existsSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join, relative } from "node:path";

const ROOT = process.cwd();
const DONE = join(ROOT, "rebrand-visible-copy.done.list");
const BATCH = join(ROOT, "rebrand-visible-copy.batch.list");
const SKIP_DIRS = new Set([
	".git",
	"node_modules",
	"dist",
	"build",
	"out",
	"coverage",
	".next",
	"vendor",
]);
const EXTENSIONS = [".md", ".mdx"];
const HIT = /\b(?:Open Astravia|OpenAstravia|Astravia)\b/;
const CODE_SPAN = /(`+)([\s\S]*?)\1/g;
const FENCED_CODE = /^\s*(```+|~~~+)[\s\S]*?^\s*\1[^\n]*(?:\n|$)/gm;
const URL = /https?:\/\/[^\s)>\]]+/g;

function walk(directory, files = []) {
	for (const entry of readdirSync(directory, { withFileTypes: true })) {
		if (entry.name.startsWith(".")) continue;
		const path = join(directory, entry.name);
		if (entry.isDirectory()) {
			if (!SKIP_DIRS.has(entry.name)) walk(path, files);
		} else if (entry.isFile() && EXTENSIONS.some((extension) => entry.name.endsWith(extension))) {
			files.push(path);
		}
	}
	return files;
}

function splitMarkdown(source) {
	const segments = [];
	let cursor = 0;
	for (const match of source.matchAll(FENCED_CODE)) {
		const start = match.index ?? 0;
		if (start > cursor) segments.push({ text: source.slice(cursor, start), code: false });
		segments.push({ text: match[0], code: true });
		cursor = start + match[0].length;
	}
	if (cursor < source.length) segments.push({ text: source.slice(cursor), code: false });
	return segments;
}

function replaceProse(prose) {
	return prose.replace(CODE_SPAN, (match) => match).replace(URL, (url) => url).replace(/\bOpen Astravia\b/g, "MouliMouli").replace(/\bOpenAstravia\b/g, "MouliMouli").replace(/\bAstravia\b/g, "MouliMouli");
}

function rewrite(source) {
	return splitMarkdown(source)
		.map(({ text, code }) => (code ? text : replaceProse(text)))
		.join("");
}

const toPosix = (path) => path.split("\\").join("/");
const args = process.argv.slice(2);
const write = args.includes("--write");
const limitIndex = args.indexOf("--limit");
const limit = limitIndex < 0 ? 25 : Math.max(1, Number(args[limitIndex + 1]) || 25);
const done = new Set(existsSync(DONE) ? readFileSync(DONE, "utf8").split(/\r?\n/).filter(Boolean) : []);
const candidates = walk(ROOT)
	.map((absolute) => ({ absolute, relative: toPosix(relative(ROOT, absolute)) }))
	.filter(({ absolute, relative }) => !done.has(relative) && HIT.test(rewrite(readFileSync(absolute, "utf8"))))
	.sort((left, right) => left.relative.localeCompare(right.relative));

if (!write) {
	console.log(`${candidates.length} file(s) contain visible Astravia copy.`);
	for (const { relative } of candidates) console.log(relative);
	process.exit(0);
}

const batch = candidates.slice(0, limit);
for (const { absolute, relative } of batch) {
	const before = readFileSync(absolute, "utf8");
	const after = rewrite(before);
	if (after !== before) writeFileSync(absolute, after);
	appendFileSync(DONE, `${relative}\n`);
}
writeFileSync(BATCH, batch.map(({ relative }) => `${relative}\n`).join(""));
console.log(`rewrote ${batch.length} file(s); ${candidates.length - batch.length} left.`);
