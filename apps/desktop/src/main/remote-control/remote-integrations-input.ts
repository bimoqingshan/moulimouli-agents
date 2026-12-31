import type { RemoteIntegrationRequest } from "@astravia/remote-control";
import { z } from "zod";
import { RemoteOperationError } from "./remote-error-mapping.js";

const label = z
	.string()
	.trim()
	.min(1)
	.max(128)
	.regex(/^[^\p{Cc}\p{Cf}\p{Zl}\p{Zp}]+$/u);
const id = label.refine(
	(value) => !/[\\/]/.test(value) && !Object.hasOwn(Object.prototype, value) && value !== "prototype",
);
const model = label.refine((value) => !/\s/u.test(value));
const revision = z.string().min(1).max(128);
const kind = z.enum(["plugin", "mcp", "provider"]);
const api = z.enum(["openai-completions", "openai-responses", "anthropic-messages"]);
/** Local HTTP addresses are supported, but credentials embedded in an existing URL stay desktop-managed. */
export function plainIntegrationEndpoint(value: string | undefined): boolean {
	if (!value || !/^https?:\/\/[^/@]+(?:\/|$)/i.test(value) || /[\s\\?#\p{Cc}\p{Cf}]/u.test(value)) return false;
	try {
		const parsed = new URL(value);
		return !parsed.username && !parsed.password;
	} catch {
		return false;
	}
}

const endpoint = z
	.string()
	.trim()
	.max(2048)
	.refine((value) => /^https:/i.test(value) && plainIntegrationEndpoint(value));
const action = z.union([
	z.object({ action: z.literal("list") }).strict(),
	z.object({ action: z.literal("configure"), kind, id: id.optional() }).strict(),
	z.object({ action: z.literal("installPlugin"), revision }).strict(),
	z.object({ action: z.literal("setEnabled"), revision, kind, id, enabled: z.boolean() }).strict(),
	z.object({ action: z.enum(["test", "remove"]), revision, kind, id }).strict(),
	z.object({ action: z.literal("setDefault"), revision, id, model }).strict(),
	z
		.object({
			action: z.literal("saveMcp"),
			revision,
			create: z.boolean(),
			id,
			type: z.enum(["http", "sse"]),
			url: endpoint.optional(),
			startupTimeout: z.number().int().min(1).max(300_000),
		})
		.strict()
		.refine((r) => !r.create || (r.url && /^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}$/.test(r.id))),
	z
		.object({
			action: z.literal("saveProvider"),
			revision,
			create: z.boolean(),
			id,
			name: label,
			api,
			url: endpoint.optional(),
			models: z
				.array(model)
				.min(1)
				.max(128)
				.refine((values) => new Set(values).size === values.length),
		})
		.strict()
		.refine((r) => !r.create || (r.url && /^[a-z0-9][a-z0-9_-]{0,63}$/.test(r.id))),
]);

export function readIntegrationRequest(value: unknown): RemoteIntegrationRequest {
	const result = action.safeParse(value);
	if (!result.success) throw new RemoteOperationError("invalid_frame", "Invalid integration request");
	return result.data;
}

export function validIntegrationId(value: string): boolean {
	return id.safeParse(value).data === value;
}

export function editableModelConfig(type: string | undefined, models: readonly string[]): boolean {
	return (
		api.safeParse(type).success &&
		models.length <= 128 &&
		models.every((value) => model.safeParse(value).data === value)
	);
}
