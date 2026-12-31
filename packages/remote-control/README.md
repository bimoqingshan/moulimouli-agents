# @astravia/remote-control

Platform-neutral remote control protocol, connection lifecycle, diagnostics contract, and deterministic fake transport.

## Owns

- Versioned remote frames and runtime validation (protocol v2)
- End-to-end encryption: X25519 identity + ephemeral keys, HKDF, XChaCha20-Poly1305 sealed envelopes
- The handshake in both directions (initiator for relay clients and the phone, acceptor for the desktop LAN server), including manual-pairing approval with a six-digit verification code
- Request/response correlation, event sequencing and the outbound event journal that survives a channel switch
- The `astravia://pair` invite link carried by the QR code
- Connection diagnostics without sensitive payload logging
- Fake transport and fake relay for deterministic failure and reconnection tests

## Wire model

Only `hello`, `hello_ack`, `pairing_pending` and `peer_status` travel in clear; a relay reads `hello` to check the role and copies both public keys into the peer's `hello_ack`. Every request, response, event, ack and resume is carried inside a `sealed` frame that neither the relay nor a LAN sniffer can open. An endpoint that receives a plaintext session frame after the handshake closes the link.

When the relay reports `peer_status: false`, an established connection returns to `connecting`,
rejects pending requests and discards its session keys while keeping the relay transport open.
Only a new validated handshake restores `online`; a presence notice alone cannot do so.
Desktop aggregates live channels per device and retains its five-second offline grace period.

The local `peer-authenticated` connection event is emitted once per handshake after successfully
opening the first sealed session frame. A plaintext handshake alone does not prove possession of
the claimed identity. Hosts can then call `adoptEventJournal` to join an authorized device's journal;
unclaimed invitation connections must use isolated journals. This does not change the v2 wire format.

See [ADR-0222](../../docs/adr/0222-mobile-session-pages-and-chunked-uploads.md) for the v2 session cursor, pending plan reviews, and negotiated chunked transfers. Older peers can still exchange single-frame attachments.

[ADR-0223](../../docs/adr/0223-mobile-session-search-and-queue.md) covers session search, follow-ups, queue snapshots and queue actions. Only peers advertising the corresponding optional capability receive these requests.

[ADR-0224](../../docs/adr/0224-mobile-text-editing-and-git-review.md) defines session-scoped `file.edit`, `file.save` and `project.git.diff`. Wait for `device.status` and require `fileWrite: true` for editing or `gitDiff: true` for read-only review. An absent editing flag indicates an older desktop. An explicit false means the paired phone needs permission.

[ADR-0225](../../docs/adr/0225-mobile-approvals.md) covers the device-specific approval inbox and one-time responses. [ADR-0226](../../docs/adr/0226-mobile-desktop-alerts.md) describes opt-in alert delivery. Only send `push.configure` after receiving a route for the current phone.

[ADR-0228](../../docs/adr/0228-mobile-task-management.md) describes automation edits and history (`automationManagement`), creating idle batches (`batchCreate`) and editing user-managed team members (`teamMembers`). Check `device.status` before sending a new method. Older peers can continue listing and running tasks.

[ADR-0229](../../docs/adr/0229-mobile-queue-editing.md) adds queue reordering and draft retrieval under `queueEditing`. The phone restores a complete text draft before removing the original item.

[ADR-0230](../../docs/adr/0230-mobile-message-versions.md) adds `session.versions` and `session.versions.change` under `messageVersions`. A stable version guards paging, edits, branch selection and forks. The desktop sends a session-scoped `historyChanged` flag after a branch change.

[ADR-0231](../../docs/adr/0231-mobile-project-management.md) describes `project.catalog`, `project.manage`, `project.git.branches` and `project.git.change`. Require `device.status.projectManagement === true` for this phone. Use the latest catalog or repository version and opaque IDs. `pending` means a desktop job is in progress. Refresh the catalog or PR workspace to see its result. The session Git review flag remains separate.

[ADR-0232](../../docs/adr/0232-mobile-project-references.md) adds `file.references` and the optional `session.prompt.references` array under `fileReferences`. File selection stays scoped to one local project or open session and remains separate from upload IDs.

[ADR-0235](../../docs/adr/0235-mobile-command-logs.md) defines `session.task.output` for `taskOutput` peers. Open a command by ID, then echo the snapshot ID and the next UTF-16 offset until the full length is reached. Refresh starts a new snapshot.

[ADR-0236](../../docs/adr/0236-mobile-queue-materials.md) allows `queueAttachments` peers to request display metadata in `session.queue.draft`, echo a device- and session-scoped `draftId` on removal and submit once through `session.prompt.recalled`. A missing or expired reference never authorizes a text-only resend.

[ADR-0237](../../docs/adr/0237-mobile-knowledge-batch.md) adds optional revisions to `knowledge.dir`. With `knowledgeBatch`, submit up to 50 direct children of that directory to `knowledge.batch`. `deleteWiki` retains the sources. `deleteEntries` permanently deletes the selected sources. Review both `applied` and `failed` before retrying.

[ADR-0238](../../docs/adr/0238-mobile-automation-abort.md) adds `automation.abort` under `automations` and `automationAbort`. Confirm the running task and send its `id` and current `runId`. A true `accepted` means cancellation was requested. Refresh the task and inspect its execution history for the outcome. Never resend against a newer run.

[ADR-0239](../../docs/adr/0239-mobile-knowledge-records.md) adds read-only `knowledge.records` under `knowledge` and `knowledgeRecords`. Omit `id` for the newest visible processing session across all libraries, then follow `olderId` or `newerId`. An empty collection yields `record: null`. An unavailable record requested by ID returns an error.

[ADR-0240](../../docs/adr/0240-mobile-message-deletion.md) adds `delete` to `session.versions.change`. Require both `messageVersions` and `messageDeletion`. Confirm a complete editable user message and send only `action`, `version` and `entryId` for that session. A conflict requires a fresh review. Deletion keeps later messages and files.

[ADR-0241](../../docs/adr/0241-mobile-session-timeline.md) adds `session.timeline` under `sessionTimeline`. Send a literal `query` of up to 200 UTF-16 units. An empty query lists recent messages. Page back with the last hit ID as `before`. Each result points to a `session.history` entry in the active branch.

[ADR-0263](../../docs/adr/0263-mobile-development-tools.md) adds three optional flags in `device.status` for paired phones. Missing flags mean unsupported.

- `sessionTerminal` enables `session.terminal` for a readable, resumable session when desktop control is allowed. The phone creates a fresh `terminalId` before `open`. The computer confirms the session directory and owns one dedicated terminal per phone. A versioned `read` can omit unchanged text. Respect `resize`, `exited` and `truncated`. Send `close` even for a pending open. Losing the last live channel or going 45 seconds without requests ends an open terminal.
- `sessionDiagnostics` enables `session.diagnostics` with an empty object and a readable session. The response contains counts and up to 100 recent entries per category. Treat `workflowsAvailable: false` separately from an empty list. No raw model requests, tool arguments or tool results are included.
- `desktopSsh` enables `desktop.ssh` with project management permission. Start with `list`. Every other operation requires the returned revision and desktop confirmation. Reload on conflict. New and retried forwards bind to loopback on the computer. The phone cannot edit plugin forwards or supply authentication material.

[ADR-0262](../../docs/adr/0262-mobile-desktop-settings.md) adds four optional device capabilities for paired phones. Treat absence as unsupported. With `sessionExportHtml`, send `format: "html"` on **every** `session.export` page. The snapshot contains a standalone HTML document or an empty string. It is bound to the phone, session and format. The 4 MiB total includes markup and inline user images. Omit the format for Markdown.

- `desktopIntegrations` enables `desktop.integrations`. List plugin, global MCP and custom provider metadata and action flags. Mutations and tests require the current catalogue revision and a local decision. Use `configure` to open computer settings. Existing endpoints, credential references, commands and headers are omitted.
- `knowledgeSettings` enables `knowledge.settings` for global processing options. Save against the returned revision and a current model choice. A probe checks service reachability only.
- `automationNotifications` enables `automation.notifications` on an existing task. The editor uses the task's `updatedAt`, endpoint IDs and a template. Set `notification` to null to clear Webhooks independently of `notifyClaw`. Reading an existing template requires desktop confirmation. Ordinary task edits keep their original field restrictions.

[ADR-0242](../../docs/adr/0242-mobile-session-export.md) adds `session.export` under `sessionExport`. Send an empty object, then echo the `snapshot` and next UTF-16 `offset` until `total`. The complete text is a JSON array of `{kind, text}` for user and assistant messages, limited to 4 MiB in UTF-8. The phone validates it and previews localized Markdown before sharing.

[ADR-0243](../../docs/adr/0243-mobile-automation-binding.md) adds `automation.bind` for peers advertising `automations` and `automationBinding`. Select a `canBindAutomation` session in the chosen project. Send its opaque `sessionId` in the request envelope and an explicit `projectCwd` with the creation fields. Check `targetMode`, `projectCwd` and `boundSessionId` in the result. Never fall back to `automation.create` for this operation.

[ADR-0244](../../docs/adr/0244-mobile-session-agents.md) adds `session.agents` and `session.agent.create` for `sessionAgents` peers. Select an ID from the shared library, send `agentProfileId` alongside the usual project or space, and verify the binding in the response before sending the first prompt. An ordinary `session.create` has no expert binding.

[ADR-0245](../../docs/adr/0245-mobile-automation-models.md) adds `automation.models` for `automationModels` peers without opening a chat. Create and bind accept `model: {key, reasoning?}`. An update omits `model` to preserve it or sends `null` to follow the desktop default. Check the saved choice in the response.

[ADR-0246](../../docs/adr/0246-mobile-automation-calendar.md) adds `automationCalendar`. Create, bind and edit support `hourly` with a minute, or `monthly` with hour, minute, distinct `monthDays` (1–31) and an explicit `lastDay` boolean. Select at least one date or the last day. Read-only `automation.preview` takes just the hourly, daily, weekly or monthly timing fields and returns `nextRunAt` in Unix milliseconds and the computer’s `timeZone`. Omit unchanged timing on edit.

[ADR-0247](../../docs/adr/0247-mobile-automation-agents.md) adds `automationAgents`. Reuse `session.agents` to select a library expert for tasks that create chats. Create accepts `agentProfileId`. On update, omit the field to keep it or use `null` to clear it. Bound chats keep their own expert. An ID without `agentName` means the directory could not supply a current name.

[ADR-0248](../../docs/adr/0248-mobile-dedicated-automation.md) adds `automation.dedicate` for paired peers advertising `automationDedicated`. Use the `automation.create` body without a session ID or path. The receipt has `targetMode: "same-session"` and no `boundSessionId` until a run saves the first chat. Refresh the task before editing it after binding.

[ADR-0249](../../docs/adr/0249-mobile-automation-run-details.md) adds optional `durationMs`, `missedUntil` and `notificationFailed` to `automation.history`. Duration includes zero. The first and last missed instants use Unix milliseconds. Delivery errors leave the execution status intact. Raw notification errors stay on the computer.

[ADR-0250](../../docs/adr/0250-mobile-automation-latest-session.md) adds `automation.latest` for paired phones when `automationLatest` is true. Send the task `id`. The result contains the latest available `session` summary or `null`. A fixed chat never falls back to an unrelated run. Opening an older chat does not change the list cursor.

[ADR-0251](../../docs/adr/0251-mobile-automation-retarget.md) adds `automation.retarget` under `automationRetarget`. Send the update body with an explicit `projectCwd` and `target` of `fresh`, `dedicated` or `existing`. Only `existing` takes an envelope `sessionId` and forbids expert changes. All target and content changes use the same revision check. A regular edit keeps the original target.

[ADR-0252](../../docs/adr/0252-mobile-automation-events.md) adds optional `watch` to `automation.list` on desktops advertising `automationEvents`. A paired phone sets `watch: true` to receive coalesced `automation.changed` events with no payload. Read the list or visible history again on a change. Omit `watch` for an ordinary read or send `false` to stop. The desktop forgets subscriptions on disconnect.

[ADR-0253](../../docs/adr/0253-mobile-automation-policy.md) adds an optional read-only `policy` to automation tasks. Missing means unknown. A present summary always includes `notifyClaw` and can include the effective `precheckTimeoutSeconds` and `webhooks` (`count` and `when`). No command, webhook IDs, URLs, or templates are included. Create and update requests cannot set these fields.

[ADR-0254](../../docs/adr/0254-mobile-automation-project-history.md) adds `automation.project.history` for paired phones when `automationProjectHistory` is advertised. Send one exact `projectCwd` from `project.list` and optionally the opaque last row `id` as `before`. The desktop returns at most 20 of the latest 80 runs of tasks currently assigned to that project, newest first. Each row carries `taskName` and a project history cursor that cannot be used as a stop handle. Use `readAutomationHistory(payload, "project")`. Existing single-task reads are unchanged.

[ADR-0255](../../docs/adr/0255-mobile-automation-run-and-cron.md) extends `automation.run` with the optional `updatedAt` from the reviewed task. A supporting desktop rejects a stale revision before starting. Older phones may send just `id` and older desktops may ignore the revision. Only `accepted: true` confirms acceptance. Check history before retrying a request without a receipt.

Peers advertising both `automationCalendar` and `automationCron` accept `{scheduleKind: "custom", cron: "0 9 * * 1-5"}` in the same positions as other calendar plans, including `automation.preview`. Use five whitespace-separated fields without preset timing fields. Preview and write both require a future occurrence in the computer’s time zone. Phones preview new or changed expressions before saving and check the returned timing. Omit unchanged timing on edits, including when the peer lacks this capability.

[ADR-0256](../../docs/adr/0256-mobile-automation-creation-time.md) adds the optional read-only `createdAt` (Unix milliseconds) to task summaries and receipts. For full task lists, sort newest first, keeping response order for ties and for tasks without a valid creation time at the end. The project highlights retain their own priority order. Only `updatedAt` is a revision.

[ADR-0257](../../docs/adr/0257-mobile-batch-configuration.md) adds optional `batchConfiguration`. The desktop validates revisions for edits, appended sources, resuming with instructions and recovery of selected failed tasks.

[ADR-0258](../../docs/adr/0258-mobile-team-management.md) adds `teamManagement` for revision-checked agent and team changes. With `teamAttachments`, the same paired device can use an upload once in its target team session.

[ADR-0259](../../docs/adr/0259-mobile-session-tags-search.md) adds `sessionTags` and `advancedSearch`. Clients may combine tag, source, project and activity date filters and continue from the last matching session.

[ADR-0260](../../docs/adr/0260-mobile-message-materials.md) adds `editWithMaterials` to `session.versions.change`. A present `materials` array permits editing attachments, including the first attachment when the array is empty. Older clients still rely on `canEdit` for text-only edits. User entries in `session.history` and `session.message` use the same display metadata. An empty array clears previous attachments. Only a missing field permits recovery from the old local echo.

## Does not own

- Android or Electron UI
- WebSocket, Cloudflare, process, filesystem, or credential implementations
- Coding Agent execution semantics
- WebRTC screen or input transport; applications may adapt an opaque reliable DataChannel to `RemoteTransport`

The language-neutral v2 contract is published in `schemas/remote-frame.schema.json`. The desktop, the Expo app and the Cloudflare relay all import this package directly; the schema remains as a drift check for any non-TypeScript implementation.

[ADR-0233](../../docs/adr/0233-mobile-session-goals.md) adds `session.goal` under `goalMode`. Acknowledgement means that the desktop accepted the goal. The optional `session.state.goal` snapshot reports changes, including explicit `null` when cleared. An omitted field preserves the previous snapshot.

[ADR-0234](../../docs/adr/0234-mobile-file-management.md) adds `file.manage` with a separate per-device `fileManagement` grant, disabled by default. Folder selection and revision checks are scoped to a local session. File creation is exclusive, copying uses staging, and removal requires confirmation and system trash support.

## Development

```bash
bun run build
bun run test
```
