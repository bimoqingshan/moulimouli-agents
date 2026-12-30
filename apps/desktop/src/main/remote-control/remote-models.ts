import { type Api, getModelReasoningPreset, type Model } from "@astravia/ai";
import type { RemoteModelOption } from "@astravia/remote-control";

export function remoteModelOptions(models: readonly Model<Api>[]): RemoteModelOption[] {
	return models.map((model) => {
		const preset = getModelReasoningPreset(model);
		// Same menu as the desktop: "off" (or the model's own "none") comes first.
		const levels = preset
			? preset.levels.includes("none")
				? ["none", ...preset.levels.filter((level) => level !== "none" && level !== "off")]
				: ["off", ...preset.levels.filter((level) => level !== "off")]
			: [];
		return {
			key: `${model.provider}/${model.id}`,
			name: model.name || model.id,
			provider: model.provider,
			thinkingLevels: levels,
			defaultThinkingLevel: preset?.default,
			supportsImage: model.input.includes("image"),
		};
	});
}
