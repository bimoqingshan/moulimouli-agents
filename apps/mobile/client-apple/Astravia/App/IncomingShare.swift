import AstraviaKit
import SwiftUI

/// A banner leaves sign-in, pairing and any open sheets usable while a share waits.
struct IncomingShare: ViewModifier {
	let router: Router
	let inbox: SharedDraftInbox?
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.scenePhase) private var phase
	@State private var pending = SharedDraftInbox.Pending()
	@State private var choosing = false
	@State private var importing = false

	func body(content: Content) -> some View {
		content
			.onChange(of: phase == .active && model.ready && cloud.ready, initial: true) { _, ready in
				if ready, !importing { refresh() }
			}
			.safeAreaInset(edge: .top, spacing: 0) {
				if pending.removing {
					Button(L10n.IncomingShare.retryRemoval, systemImage: "arrow.clockwise", action: discard)
						.frame(minHeight: 44)
						.accessibilityIdentifier("shared-draft.cleanup")
				} else if let entry = pending.importable {
					Button { choosing = true } label: {
						HStack {
							Label(L10n.IncomingShare.title, systemImage: "square.and.arrow.down")
							Spacer()
							if importing { ProgressView() } else { Image(systemName: "chevron.down") }
						}
						.padding(.horizontal)
						.frame(minHeight: 44)
						.background(.regularMaterial)
					}
					.disabled(importing)
					.accessibilityIdentifier("shared-draft")
					.confirmationDialog(L10n.IncomingShare.title, isPresented: $choosing, titleVisibility: .visible) {
						if cloud.authenticated {
							Button(L10n.IncomingShare.cloud) { accept(entry, computer: false) }
						}
						if model.paired {
							Button(L10n.IncomingShare.computer) { accept(entry, computer: true) }
								.disabled(!model.online)
						}
						Button(L10n.IncomingShare.later) { pending.deferImport() }
						Button(L10n.IncomingShare.discard, role: .destructive, action: discard)
						Button(L10n.Common.cancel, role: .cancel) {}
					} message: {
						let preview = ([String(entry.text.prefix(150))] + entry.names).filter { !$0.isEmpty }.joined(separator: "\n")
						let hint = model.paired && !model.online ? L10n.IncomingShare.offline :
							(cloud.authenticated || model.paired ? "" : L10n.IncomingShare.connect)
						Text(verbatim: hint.isEmpty ? preview : hint + "\n" + preview)
					}
				}
			}
	}

	private func refresh() {
		guard let inbox else { return }
		do { try pending.refresh(inbox) }
		catch { model.lastError = L10n.IncomingShare.loadError }
	}

	private func accept(_ item: SharedDraftInbox.Entry, computer: Bool) {
		guard let inbox, !importing, pending.importable?.id == item.id else { return }
		let pairing = model.desktop?.pairingId
		let drafts = router.drafts
		let target = router.slot
		let conversation = cloud.activeConversationId
		let cloudTarget = cloud.draftTarget
		let account = cloud.user?.id
		let server = cloud.serverUrl
		importing = true
		Task {
			defer { importing = false }
			do {
				let draft = try await inbox.load(item)
				if computer {
					guard model.paired, model.desktop?.pairingId == pairing, router.drafts === drafts,
					      try drafts.importShare(draft, online: model.online, expected: target) else { return }
					cloud.setMode(.computer)
				} else {
					guard cloud.authenticated, cloud.user?.id == account, cloud.serverUrl == server, cloud.draftTarget == cloudTarget,
					      cloud.activeConversationId == conversation else { return }
					guard !cloud.preparingDraft, !cloud.loadingMessages, !cloud.workspaceBusy else { model.lastError = L10n.IncomingShare.busy; return }
					try cloud.mergeSharedDraft(draft)
					cloud.setMode(.cloud)
				}
				router.closeDrawer()
				discard()
			} catch PromptAttachmentError.tooMany {
				model.lastError = L10n.Chat.attachTooMany(computer ? PromptDraft.maxAttachments : CloudDraftAttachment.maxCount)
			} catch PromptAttachmentError.tooLarge(let name) {
				model.lastError = L10n.Chat.attachTooLarge(name)
			} catch {
				model.lastError = L10n.IncomingShare.loadError
			}
		}
	}

	private func discard() {
		guard let inbox else { return }
		do {
			try pending.remove(inbox)
			refresh()
		} catch {
			model.lastError = L10n.IncomingShare.removeError
		}
	}
}
