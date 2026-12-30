import type { RemoteSkillOption } from "@astravia/remote-control";
import {
	getSkillDisplayDescription,
	getSkillDisplayName,
	isSkillVisibleOnSurface,
	SKILL_PRESENTATION_SURFACES,
} from "@astravia-org/capability-sdk";
import { type SkillUsageMap, sortSkillsForPanel } from "../../shared/skill-ranking.js";
import type { InstalledSkill, ListedSkill } from "../skills/skill-service.js";

const MAX_SKILLS = 500;
const MAX_DESCRIPTION_LENGTH = 400;

/**
 * The phone's skill picker shows what the desktop composer's picker shows:
 * the same visibility rules and the same usage-first order. When `manifest`
 * is provided, disabled market/custom skills are also surfaced with
 * `enabled: false` so the mobile Abilities screen can toggle them back on.
 */
export function toRemoteSkillOptions(
	skills: readonly ListedSkill[],
	usage: SkillUsageMap,
	manifest?: Readonly<Record<string, InstalledSkill>>,
): RemoteSkillOption[] {
	const visible = skills
		.filter((skill) => isSkillVisibleOnSurface(skill, SKILL_PRESENTATION_SURFACES.SKILL_PICKER))
		.map((skill) => ({ ...skill, alias: getSkillDisplayName(skill) }));
	const options: RemoteSkillOption[] = sortSkillsForPanel(visible, usage)
		.slice(0, MAX_SKILLS)
		.map((skill) => {
			const description = getSkillDisplayDescription(skill).trim();
			const entry = manifest?.[skill.name];
			return {
				name: skill.name,
				...(skill.alias && skill.alias !== skill.name ? { alias: skill.alias } : {}),
				description:
					description.length > MAX_DESCRIPTION_LENGTH
						? `${description.slice(0, MAX_DESCRIPTION_LENGTH - 1)}…`
						: description,
				type: skill.type,
				source: skill.source,
				enabled: entry ? entry.enabled !== false : true,
			};
		});
	if (manifest && options.length < MAX_SKILLS) {
		const seen = new Set(options.map((opt) => opt.name));
		for (const [name, entry] of Object.entries(manifest)) {
			if (options.length >= MAX_SKILLS) break;
			if (seen.has(name) || entry.enabled !== false) continue;
			const rawDescription = entry.source === "market" ? (entry.marketDescription ?? "") : entry.description;
			const description = rawDescription.trim();
			options.push({
				name,
				...(entry.alias && entry.alias !== name ? { alias: entry.alias } : {}),
				description:
					description.length > MAX_DESCRIPTION_LENGTH
						? `${description.slice(0, MAX_DESCRIPTION_LENGTH - 1)}…`
						: description,
				type: "skill",
				source: entry.source,
				enabled: false,
			});
		}
	}
	return options;
}
