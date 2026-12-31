import type { RemoteSshRequest } from "@astravia/remote-control";
import { z } from "zod";
import { RemoteOperationError } from "./remote-error-mapping.js";

const text = z
	.string()
	.trim()
	.min(1)
	.regex(/^[^\p{Cc}\p{Cf}\p{Zl}\p{Zp}]+$/u);
const label = text.max(128);
const hostId = z
	.string()
	.min(1)
	.max(128)
	.regex(/^[A-Za-z0-9._-]+$/);
const target = z
	.string()
	.trim()
	.max(255)
	.regex(/^[A-Za-z0-9._][A-Za-z0-9._-]*(?:@[A-Za-z0-9._][A-Za-z0-9._-]*)?$/);
const port = z.number().int().min(1).max(65535);
const revision = z.string().min(1).max(128);
const remotePath = text
	.max(2048)
	.refine((path) => path.startsWith("/") && !path.split("/").some((part) => part === "." || part === ".."));
const requestSchema = z.union([
	z.object({ action: z.literal("list") }).strict(),
	z
		.object({
			action: z.literal("saveHost"),
			revision,
			hostId: hostId.optional(),
			label,
			target,
			port: port.optional(),
		})
		.strict(),
	z.object({ action: z.enum(["removeHost", "testHost"]), revision, hostId }).strict(),
	z.object({ action: z.literal("addProject"), revision, hostId, remotePath, name: label.optional() }).strict(),
	z
		.object({
			action: z.literal("openForward"),
			revision,
			hostId,
			remotePort: port,
			localPort: port.optional(),
			label: label.optional(),
		})
		.strict(),
	z.object({ action: z.enum(["closeForward", "retryForward"]), revision, hostId, remotePort: port }).strict(),
]);

export function readRemoteSshRequest(payload: unknown): RemoteSshRequest {
	const parsed = requestSchema.safeParse(payload);
	if (!parsed.success) throw new RemoteOperationError("invalid_frame", "Invalid SSH request");
	return parsed.data;
}
