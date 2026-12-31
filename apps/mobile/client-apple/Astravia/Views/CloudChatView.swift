import AVKit
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import WebKit
import AstraviaKit

struct CloudChatView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	private var input: String { cloud.draftText }
	private var attachments: [CloudDraftAttachment] { cloud.draftAttachments }
	@State private var selectedPhotos: [PhotosPickerItem] = []
	@State private var showPhotoPicker = false
	@State private var showCameraPicker = false
	@State private var showFileImporter = false
	@State private var reportingMessage: CloudMessage?
	@State private var reportReason = "inappropriate"
	@State private var reportDetail = ""
	@State private var reportBusy = false
	@State private var reportNotice: String?
	@State private var readingFiles = false
	@State private var uploadError: String?
	@State private var modelSheetOpen = false
	@State private var settingsSheetOpen = false
	@State private var editingMessage: CloudMessage?
	@State private var editDraft = ""
	@State private var previewImage: UIImage?
	@State private var previewImageURL: URL?
	@State private var previewVideoURL: URL?
	@State private var previewArtifact: CloudAttachment?
	@State private var followBottom = true
	@State private var dictation = SpeechDictation()

	private var activeConversation: CloudConversationSummary? {
		cloud.activeConversation
	}

	var body: some View {
		VStack(spacing: 0) {
			CloudChatWorkspaceHeader()
			if cloud.loadingMessages {
				Spacer()
				ProgressView()
				Spacer()
			} else if cloud.messages.isEmpty {
				emptyWelcome
			} else {
				ScrollViewReader { proxy in
					ZStack(alignment: .bottomTrailing) {
						ScrollView {
							LazyVStack(alignment: .leading, spacing: 16) {
								ForEach(cloud.messages) { msg in
									CloudMessageRow(
										message: msg,
										autoExpandThinking: cloud.autoExpandThinking,
										isImageModel: cloud.activeModel?.category == "image" || cloud.agentMode == .image,
										onPreviewImage: { previewImage = $0 },
										onPreviewImageURL: { previewImageURL = $0 },
										onPreviewVideo: { previewVideoURL = $0 },
										onPreviewArtifact: { previewArtifact = $0 },
										onEdit: {
											editingMessage = msg
											editDraft = msg.content
										},
										onRegenerate: {
											cloud.regenerateFrom(msg.id)
										},
										onReport: {
											reportReason = "inappropriate"
											reportDetail = ""
											reportingMessage = msg
										},
										voiceRate: cloud.voiceRate
									)
									.id(msg.id)
								}
							}
							.padding(.horizontal, 16)
							.padding(.vertical, 12)
						}
						.scrollDismissesKeyboard(.interactively)
						.onChange(of: cloud.messages.count) { _, _ in
							followBottom = true
							if let lastId = cloud.messages.last?.id {
								withAnimation(.easeOut(duration: 0.15)) {
									proxy.scrollTo(lastId, anchor: .bottom)
								}
							}
						}
						.onChange(of: cloud.messages.last?.content) { _, _ in
							if followBottom, let lastId = cloud.messages.last?.id {
								proxy.scrollTo(lastId, anchor: .bottom)
							}
						}
						.simultaneousGesture(
							DragGesture().onChanged { value in
								if value.translation.height > 20 {
									followBottom = false
								}
							}
						)

						if !followBottom, let lastId = cloud.messages.last?.id {
							Button {
								followBottom = true
								withAnimation(.easeOut(duration: 0.2)) {
									proxy.scrollTo(lastId, anchor: .bottom)
								}
							} label: {
								Image(systemName: "arrow.down")
									.font(.system(size: 14, weight: .semibold))
									.foregroundStyle(Theme.ink)
									.frame(width: 36, height: 36)
									.background(Theme.card2, in: .circle)
									.shadow(radius: 3)
							}
							.padding(14)
							.accessibilityLabel(L10n.Cloud.scrollBottom)
						}
					}
				}
			}

			if let reportNotice, !reportNotice.isEmpty {
				Text(reportNotice)
					.font(.footnote)
					.foregroundStyle(Theme.green)
					.frame(maxWidth: .infinity, alignment: .leading)
					.padding(.horizontal, 16)
					.padding(.bottom, 2)
			}

			if let uploadError, !uploadError.isEmpty {
				Text(uploadError)
					.font(.footnote)
					.foregroundStyle(Theme.red)
					.frame(maxWidth: .infinity, alignment: .leading)
					.padding(.horizontal, 16)
					.padding(.bottom, 2)
			}

			if attachments.contains(where: \.requiresUpload) {
				Text(L10n.MouliUI.cloudUploadOriginal)
					.font(.caption)
					.foregroundStyle(Theme.dim)
					.frame(maxWidth: .infinity, alignment: .leading)
					.padding(.horizontal, 16)
			}

			if readingFiles || cloud.preparingDraft {
				HStack(spacing: 6) {
					ProgressView().controlSize(.mini)
					Text(L10n.MouliUI.cloudPreparing)
						.font(.caption)
						.foregroundStyle(Theme.dim)
				}
				.frame(maxWidth: .infinity, alignment: .leading)
				.padding(.horizontal, 16)
				.padding(.bottom, 2)
			}

			if let err = cloud.error, !err.isEmpty, (cloud.lastErrorIsQuota || cloud.messages.last?.error != err) {
				HStack(spacing: 8) {
					Text(err)
						.font(.footnote)
						.foregroundStyle(Theme.red)
						.frame(maxWidth: .infinity, alignment: .leading)
					if cloud.lastErrorIsQuota {
						Button(L10n.Cloud.quotaCta) {
							router.showSettings = true
						}
						.font(.caption.weight(.semibold))
						.foregroundStyle(Theme.pillInk)
						.padding(.horizontal, 10)
						.padding(.vertical, 5)
						.background(Theme.pill, in: .capsule)
					}
				}
				.padding(.horizontal, 16)
				.padding(.vertical, 4)
			}

			if cloud.activeModel?.reasoning == true {
				HStack {
					Menu {
						ForEach(CloudReasoningEffort.allCases) { effort in
							Button {
								cloud.setReasoningEffort(effort)
							} label: {
								if effort == cloud.reasoningEffort {
									Label(effortLabel(effort), systemImage: "checkmark")
								} else {
									Text(effortLabel(effort))
								}
							}
						}
					} label: {
						Text("\(L10n.Cloud.agentReasoningHeader): \(effortLabel(cloud.reasoningEffort))")
							.font(.caption.weight(.medium))
							.foregroundStyle(Theme.ink)
							.padding(.horizontal, 10)
							.padding(.vertical, 5)
							.background(Theme.card2, in: .capsule)
					}
					Spacer()
				}
				.padding(.horizontal, 14)
				.padding(.bottom, 2)
			}

			if !attachments.isEmpty {
				ScrollView(.horizontal, showsIndicators: false) {
					HStack(spacing: 8) {
						ForEach(attachments) { att in
							HStack(spacing: 6) {
								if att.mimeType.hasPrefix("image/"), att.data.count <= 1_048_576, let img = UIImage(data: att.data) {
									Image(uiImage: img)
										.resizable()
										.scaledToFill()
										.frame(width: 40, height: 40)
										.clipShape(.rect(cornerRadius: 8))
										.onTapGesture { previewImage = img }
								} else {
									Image(systemName: att.mimeType.hasPrefix("image/") ? "photo" : "doc.text")
										.font(.caption)
								}
								Text(att.name)
									.font(.caption)
									.lineLimit(1)
									.frame(maxWidth: 110)
								Button {
									cloud.removeDraftAttachment(att.id)
								} label: {
									Image(systemName: "xmark.circle.fill")
										.font(.caption)
										.foregroundStyle(.secondary)
								}
							}
							.padding(.horizontal, 8)
							.padding(.vertical, 4)
							.background(Theme.card2, in: .rect(cornerRadius: 12))
						}
					}
					.padding(.horizontal, 14)
					.padding(.vertical, 4)
				}
			}

			composer
				.disabled(cloud.loadingMessages || cloud.workspaceBusy)
		}
		.background(Theme.page.ignoresSafeArea())
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			ToolbarItem(placement: .topBarLeading) {
				DrawerButton()
			}
			ToolbarItem(placement: .principal) {
				Button {
					modelSheetOpen = true
				} label: {
					HStack(spacing: 4) {
						Text(cloud.activeModel?.displayName ?? L10n.Cloud.selectModel)
							.font(.subheadline.weight(.semibold))
							.lineLimit(1)
						Image(systemName: "chevron.up.chevron.down")
							.font(.caption2.weight(.semibold))
					}
					.foregroundStyle(Theme.ink)
				}
				.accessibilityIdentifier("cloud.modelPicker")
			}
			ToolbarItemGroup(placement: .topBarTrailing) {
				Button {
					settingsSheetOpen = true
				} label: {
					Image(systemName: "slider.horizontal.3")
				}
				.accessibilityLabel(L10n.Cloud.settingsTitle)
				.accessibilityIdentifier("cloud.chatSettings")

				Button {
					cloud.setMode(.computer, persist: model.paired)
				} label: {
					Image(systemName: "laptopcomputer")
				}
				.accessibilityLabel(L10n.Cloud.switchComputer)
				.accessibilityIdentifier("cloud.switchComputer")

				Button {
					cloud.newConversation()
				} label: {
					Image(systemName: "square.and.pencil")
				}
				.accessibilityLabel(L10n.Cloud.newChat)
				.accessibilityIdentifier("cloud.newChat")
			}
		}
		.sheet(isPresented: $modelSheetOpen) {
			CloudModelPickerSheet(
				models: cloud.models,
				selectedTextModelId: cloud.activeModel?.modelId ?? "",
				defaultTextModelId: cloud.activeDefaultTextModel?.modelId ?? "",
				defaultImageModelId: cloud.activeDefaultImageModel?.modelId ?? "",
				defaultVideoModelId: cloud.activeDefaultVideoModel?.modelId ?? ""
			) { category, modelId in
				switch category {
				case "image":
					cloud.setDefaultImageModel(modelId)
				case "video":
					cloud.setDefaultVideoModel(modelId)
				default:
					cloud.selectModel(modelId)
				}
				modelSheetOpen = false
			}
		}
		.sheet(isPresented: $settingsSheetOpen) {
			CloudConversationSettingsSheet(
				conversation: activeConversation,
				defaultSystemPrompt: cloud.defaultSystemPrompt,
				reasoningEffort: cloud.reasoningEffort,
				marketSkills: cloud.marketSkills,
				markdownExport: cloud.messages.isEmpty ? "" : cloud.exportConversationMarkdown(),
				onReasoningEffort: cloud.setReasoningEffort,
				onSave: { nextTitle, nextPrompt in
					if let id = activeConversation?.id {
						if !nextTitle.isEmpty && nextTitle != activeConversation?.title {
							cloud.renameConversation(id, title: nextTitle)
						}
						cloud.updateConversationSystemPrompt(id, systemPrompt: nextPrompt)
					}
					settingsSheetOpen = false
				}
			)
		}
		.photosPicker(
			isPresented: $showPhotoPicker,
			selection: $selectedPhotos,
			maxSelectionCount: max(1, CloudDraftAttachment.maxCount - attachments.count),
			matching: .images
		)
		.onChange(of: selectedPhotos) { _, items in
			guard !items.isEmpty else { return }
			selectedPhotos = []
			let target = cloud.draftTarget
			readingFiles = true
			uploadError = nil
			Task {
				defer { readingFiles = false }
				for (index, item) in items.enumerated() {
					guard let data = try? await item.loadTransferable(type: Data.self),
					      let image = UIImage(data: data),
					      let jpeg = downscaleImageForUpload(image).jpegData(compressionQuality: 0.72) else {
						uploadError = L10n.MouliUI.cloudFileInvalid
						continue
					}
					guard cloud.draftTarget == target else { return }
					cloud.addDraftAttachment(name: "photo_\(Int(Date().timeIntervalSince1970))_\(index).jpg", mimeType: "image/jpeg", data: jpeg)
				}
			}
		}
		.fullScreenCover(isPresented: $showCameraPicker) {
			CameraPicker { image in
				showCameraPicker = false
				guard let image, let jpeg = downscaleImageForUpload(image).jpegData(compressionQuality: 0.72) else { return }
				uploadError = nil
				cloud.addDraftAttachment(name: "camera_\(Int(Date().timeIntervalSince1970)).jpg", mimeType: "image/jpeg", data: jpeg)
			}
			.ignoresSafeArea()
		}
		.fileImporter(isPresented: $showFileImporter, allowedContentTypes: [.item], allowsMultipleSelection: false) { result in
			guard case let .success(urls) = result, let url = urls.first else {
				uploadError = L10n.MouliUI.cloudFileInvalid
				return
			}
			let mime = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
			let maxBytes = CloudDraftAttachment.maxBytes
			let target = cloud.draftTarget
			readingFiles = true
			uploadError = nil
			Task {
				defer { readingFiles = false }
				let data = await Task.detached(priority: .userInitiated) {
					try? AttachmentFile.read(url, maxBytes: maxBytes)
				}.value
				guard let data else {
					uploadError = L10n.MouliUI.cloudFileInvalid
					return
				}
				guard cloud.draftTarget == target else { return }
				cloud.addDraftAttachment(name: url.lastPathComponent, mimeType: mime, data: data)
			}
		}
		.onChange(of: cloud.streaming) { wasStreaming, isStreaming in
			if wasStreaming && !isStreaming && cloud.voiceAutoRead,
			   let last = cloud.messages.last,
			   last.role == "assistant",
			   !last.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
			{
				ReadAloud.shared.toggle(turnId: last.id, markdown: last.content, rate: cloud.voiceRate)
			}
		}
		.onChange(of: cloud.draftTarget) { _, _ in
			dictation.cancel()
			uploadError = nil
		}
		.sheet(item: $reportingMessage) { targetMsg in
			NavigationStack {
				Form {
					Section {
						Picker(L10n.MouliUI.reportTitle, selection: $reportReason) {
							Text(L10n.MouliUI.reportReasonInappropriate).tag("inappropriate")
							Text(L10n.MouliUI.reportReasonIllegal).tag("illegal")
							Text(L10n.MouliUI.reportReasonMisinformation).tag("misinformation")
							Text(L10n.MouliUI.reportReasonCopyright).tag("copyright")
							Text(L10n.MouliUI.reportReasonOther).tag("other")
						}
					}
					Section {
						TextField(L10n.MouliUI.reportDetailHint, text: $reportDetail, axis: .vertical)
							.lineLimit(3...6)
					}
				}
				.navigationTitle(L10n.MouliUI.reportTitle)
				.navigationBarTitleDisplayMode(.inline)
				.toolbar {
					ToolbarItem(placement: .topBarLeading) {
						Button(L10n.Common.cancel) { reportingMessage = nil }
					}
					ToolbarItem(placement: .topBarTrailing) {
						Button(L10n.MouliUI.feedbackSubmit) {
							guard !reportBusy else { return }
							reportBusy = true
							let convId = cloud.activeConversationId
							let reason = reportReason
							let detail = reportDetail.trimmingCharacters(in: .whitespacesAndNewlines)
							Task {
								defer { reportBusy = false }
								do {
									try await cloud.submitReport(
										category: "ai_content",
										conversationId: convId,
										messageId: targetMsg.id,
										reason: reason,
										detail: detail
									)
									reportNotice = L10n.MouliUI.reportSubmitted
								} catch {
									reportNotice = error.localizedDescription
								}
								reportingMessage = nil
							}
						}
						.disabled(reportBusy)
					}
				}
			}
			.presentationDetents([.medium])
		}
		.sheet(isPresented: Binding(get: { previewImage != nil }, set: { if !$0 { previewImage = nil } })) {
			if let img = previewImage {
				NavigationStack {
					ZStack {
						Color.black.ignoresSafeArea()
						Image(uiImage: img)
							.resizable()
							.scaledToFit()
							.padding()
					}
					.toolbar {
						ToolbarItem(placement: .topBarTrailing) {
							Button(L10n.Common.close) { previewImage = nil }
								.foregroundStyle(.white)
						}
					}
				}
			}
		}
		.sheet(isPresented: Binding(get: { previewImageURL != nil }, set: { if !$0 { previewImageURL = nil } })) {
			if let url = previewImageURL {
				NavigationStack {
					ZStack {
						Color.black.ignoresSafeArea()
						AsyncImage(url: url) { phase in
							if let image = phase.image {
								image.resizable().scaledToFit().padding()
							} else {
								ProgressView().tint(.white)
							}
						}
					}
					.toolbar {
						ToolbarItem(placement: .topBarLeading) {
							ShareLink(item: url) {
								Image(systemName: "square.and.arrow.up").foregroundStyle(.white)
							}
						}
						ToolbarItem(placement: .topBarTrailing) {
							Button(L10n.Common.close) { previewImageURL = nil }
								.foregroundStyle(.white)
						}
					}
				}
			}
		}
		.sheet(isPresented: Binding(get: { previewVideoURL != nil }, set: { if !$0 { previewVideoURL = nil } })) {
			if let url = previewVideoURL {
				NavigationStack {
					ZStack {
						Color.black.ignoresSafeArea()
						VideoPlayer(player: AVPlayer(url: url))
							.ignoresSafeArea(edges: .bottom)
					}
					.toolbar {
						ToolbarItem(placement: .topBarLeading) {
							ShareLink(item: url) {
								Image(systemName: "square.and.arrow.up").foregroundStyle(.white)
							}
						}
						ToolbarItem(placement: .topBarTrailing) {
							Button(L10n.Common.close) { previewVideoURL = nil }
								.foregroundStyle(.white)
						}
					}
				}
			}
		}
		.sheet(item: $previewArtifact) { artifact in
			CloudArtifactPreviewSheet(artifact: artifact) {
				previewArtifact = nil
			}
		}
		.alert(L10n.Cloud.editTitle, isPresented: Binding(get: { editingMessage != nil }, set: { if !$0 { editingMessage = nil } })) {
			TextField(L10n.Cloud.placeholder, text: $editDraft)
			Button(L10n.Common.cancel, role: .cancel) { editingMessage = nil }
			Button(L10n.Cloud.send) {
				if let id = editingMessage?.id {
					let text = editDraft.trimmingCharacters(in: .whitespacesAndNewlines)
					if !text.isEmpty {
						cloud.editAndResend(messageId: id, newText: text)
					}
				}
				editingMessage = nil
			}
		}
	}

	private var emptyWelcome: some View {
		ScrollView {
			VStack(spacing: 18) {
				Spacer(minLength: 40)
				MouliDynamicLogo(iconHeight: 54, wordmarkSize: 32)
				Text(L10n.Cloud.greeting)
					.font(.title3.weight(.medium))
					.foregroundStyle(Theme.ink.opacity(0.82))
				Text(L10n.Cloud.subtitle)
					.font(.subheadline)
					.foregroundStyle(Theme.dim)
					.multilineTextAlignment(.center)
					.padding(.horizontal, 12)

				VStack(spacing: 10) {
					ForEach([L10n.Cloud.prompt1, L10n.Cloud.prompt2, L10n.Cloud.prompt3], id: \.self) { prompt in
						Button {
							guard !cloud.preparingDraft, !readingFiles else { return }
							cloud.error = nil
							_ = cloud.sendMessage(prompt)
						} label: {
							Text(prompt)
								.font(.subheadline)
								.foregroundStyle(Theme.ink)
								.frame(maxWidth: .infinity, alignment: .leading)
								.padding(.horizontal, 16)
								.padding(.vertical, 12)
								.background(Theme.card2, in: .rect(cornerRadius: 16))
						}
						.buttonStyle(.plain)
					}
				}
				.padding(.top, 8)
				Spacer(minLength: 24)
			}
			.padding(.horizontal, 24)
		}
	}

	private var composer: some View {
		HStack(alignment: .bottom, spacing: 6) {
			Menu {
				if UIImagePickerController.isSourceTypeAvailable(.camera) {
					Button { showCameraPicker = true } label: {
						Label(L10n.MouliUI.cloudAttachCamera, systemImage: "camera")
					}
				}
				Button { showPhotoPicker = true } label: {
					Label(L10n.Cloud.attachPhotos, systemImage: "photo")
				}
				Button { showFileImporter = true } label: {
					Label(L10n.Cloud.attachFiles, systemImage: "doc")
				}
			} label: {
				Image(systemName: "plus")
					.font(.system(size: 17, weight: .medium))
					.foregroundStyle(Theme.ink)
					.frame(width: 32, height: 32)
			}
			.padding(.leading, 6)
			.padding(.bottom, 6)
			.disabled(readingFiles || cloud.preparingDraft || attachments.count >= CloudDraftAttachment.maxCount)
			.accessibilityLabel(L10n.Cloud.attach)

			TextField(
				L10n.Cloud.placeholder,
				text: Binding(
					get: { dictation.listening && !dictation.transcript.isEmpty ? dictation.transcript : input },
					set: { if !dictation.listening { cloud.setDraftText($0) } }
				),
				axis: .vertical
			)
			.lineLimit(1...5)
			.padding(.vertical, 10)
			.accessibilityIdentifier("cloud.composer")

			Button {
				let target = cloud.draftTarget
				Task {
					if dictation.listening {
						let heard = await dictation.stop().trimmingCharacters(in: .whitespacesAndNewlines)
						if cloud.draftTarget == target, !heard.isEmpty {
							cloud.setDraftText(input.isEmpty ? heard : "\(input) \(heard)")
						}
					} else {
						await dictation.start()
					}
				}
			} label: {
				Image(systemName: dictation.listening ? "stop.circle.fill" : "mic")
					.font(.system(size: 18, weight: .medium))
					.foregroundStyle(dictation.listening ? Theme.red : Theme.dim)
					.frame(width: 32, height: 32)
			}
			.padding(.bottom, 6)
			.accessibilityLabel(dictation.listening ? L10n.Cloud.voiceStop : L10n.Cloud.voice)

			if cloud.streaming {
				Button {
					cloud.stopStreaming()
				} label: {
					Image(systemName: "stop.fill")
						.font(.system(size: 14, weight: .semibold))
						.foregroundStyle(Theme.pillInk)
						.frame(width: 34, height: 34)
						.background(Theme.pill, in: .circle)
				}
				.padding(5)
				.accessibilityLabel(L10n.Cloud.stop)
				.accessibilityIdentifier("cloud.stop")
			} else {
				let canSend = !readingFiles && !cloud.preparingDraft && !cloud.loadingMessages &&
					(!input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !attachments.isEmpty)
				Button {
					uploadError = nil
					Task { await cloud.sendDraft() }
				} label: {
					Image(systemName: "arrow.up")
						.font(.system(size: 15, weight: .semibold))
						.foregroundStyle(canSend ? Theme.pillInk : Theme.dim)
						.frame(width: 34, height: 34)
						.background(canSend ? Theme.pill : Theme.card, in: .circle)
				}
				.disabled(!canSend)
				.padding(5)
				.accessibilityLabel(L10n.Cloud.send)
				.accessibilityIdentifier("cloud.send")
			}
		}
		.background(Theme.card2, in: .rect(cornerRadius: 24))
		.padding(.horizontal, 12)
		.padding(.vertical, 8)
	}

	private func effortLabel(_ effort: CloudReasoningEffort) -> String {
		switch effort {
		case .auto: L10n.Cloud.agentEffortAuto
		case .low: L10n.Cloud.agentEffortLow
		case .medium: L10n.Cloud.agentEffortMedium
		case .high: L10n.Cloud.agentEffortHigh
		}
	}
}

private enum DataURLImageCache {
	static let shared: NSCache<NSString, UIImage> = {
		let cache = NSCache<NSString, UIImage>()
		cache.countLimit = 48
		cache.totalCostLimit = 64 * 1024 * 1024
		return cache
	}()
}

private func decodeDataURLImage(_ dataUrl: String) -> UIImage? {
	guard dataUrl.hasPrefix("data:image/"), let comma = dataUrl.firstIndex(of: ",") else { return nil }
	let cacheKey = dataUrl as NSString
	if let cached = DataURLImageCache.shared.object(forKey: cacheKey) {
		return cached
	}
	let b64 = String(dataUrl[dataUrl.index(after: comma)...])
	guard let data = Data(base64Encoded: b64), let image = UIImage(data: data) else { return nil }
	let pixelCost = Int(image.size.width * image.scale * image.size.height * image.scale * 4)
	DataURLImageCache.shared.setObject(image, forKey: cacheKey, cost: max(1, pixelCost))
	return image
}

private func downscaleImageForUpload(_ image: UIImage, maxDimension: CGFloat = 1600) -> UIImage {
	let longest = max(image.size.width, image.size.height)
	guard longest > maxDimension, longest > 0 else { return image }
	let scale = maxDimension / longest
	let targetSize = CGSize(width: max(1, floor(image.size.width * scale)), height: max(1, floor(image.size.height * scale)))
	let format = UIGraphicsImageRendererFormat.default()
	format.scale = 1
	return UIGraphicsImageRenderer(size: targetSize, format: format).image { _ in
		image.draw(in: CGRect(origin: .zero, size: targetSize))
	}
}

private struct CloudMessageRow: View {
	@Environment(\.chatFontScale) private var chatFontScale
	var message: CloudMessage
	var autoExpandThinking: Bool
	var isImageModel: Bool
	var onPreviewImage: (UIImage) -> Void
	var onPreviewImageURL: (URL) -> Void
	var onPreviewVideo: (URL) -> Void
	var onPreviewArtifact: (CloudAttachment) -> Void
	var onEdit: () -> Void
	var onRegenerate: () -> Void
	var onReport: () -> Void
	var voiceRate: Float = 1.0
	@State private var showReasoning = false
	@State private var didInitReasoning = false

	var body: some View {
		if message.role == "user" {
			VStack(alignment: .trailing, spacing: 6) {
				if !message.attachments.isEmpty {
					VStack(alignment: .trailing, spacing: 6) {
						ForEach(Array(message.attachments.enumerated()), id: \.offset) { _, att in
							if let img = decodeDataURLImage(att.dataUrl) {
								Image(uiImage: img)
									.resizable()
									.scaledToFill()
									.frame(width: 150, height: 150)
									.clipShape(.rect(cornerRadius: 14))
									.onTapGesture { onPreviewImage(img) }
							} else if let summary = att.documentSummary {
								CloudDocumentChip(attachment: att, summary: summary)
							} else {
								Label(att.name, systemImage: att.kind == "image" ? "photo" : "doc.text")
									.font(.caption2)
									.padding(.horizontal, 8)
									.padding(.vertical, 4)
									.background(Theme.card2, in: .capsule)
							}
						}
					}
				}
				if !message.content.isEmpty {
					Text(message.content)
						.font(.system(size: 16 * chatFontScale))
						.foregroundStyle(Theme.pillInk)
						.padding(.horizontal, 16)
						.padding(.vertical, 10)
						.background(Theme.pill, in: .rect(cornerRadius: 20))
						.textSelection(.enabled)
				}
				HStack(spacing: 12) {
					Button {
						UIPasteboard.general.string = message.content
					} label: {
						Image(systemName: "doc.on.doc")
							.font(.caption)
							.foregroundStyle(.secondary)
					}
					.buttonStyle(.plain)
					.accessibilityLabel(L10n.Cloud.copy)

					Button(action: onEdit) {
						Image(systemName: "pencil")
							.font(.caption)
							.foregroundStyle(.secondary)
					}
					.buttonStyle(.plain)
					.accessibilityLabel(L10n.Cloud.editResend)
				}
			}
			.frame(maxWidth: .infinity, alignment: .trailing)
		} else {
			VStack(alignment: .leading, spacing: 8) {
				if !message.reasoning.isEmpty {
					DisclosureGroup(L10n.Cloud.thinking, isExpanded: $showReasoning) {
						Text(message.reasoning)
							.font(.footnote)
							.foregroundStyle(.secondary)
							.frame(maxWidth: .infinity, alignment: .leading)
							.padding(.top, 4)
					}
					.font(.caption.weight(.medium))
					.padding(.horizontal, 12)
					.padding(.vertical, 8)
					.background(Theme.card2, in: .rect(cornerRadius: 14))
					.onAppear {
						if !didInitReasoning {
							didInitReasoning = true
							showReasoning = autoExpandThinking
						}
					}
				}

				if !message.toolCalls.isEmpty {
					VStack(alignment: .leading, spacing: 6) {
						ForEach(message.toolCalls) { tc in
							HStack(spacing: 8) {
								if tc.status == "running" {
									ProgressView().controlSize(.mini)
								} else {
									Image(systemName: tc.status == "failed" ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
										.font(.caption)
										.foregroundStyle(tc.status == "failed" ? Theme.red : Theme.green)
								}
								Text(toolCallLabel(tc.name))
									.font(.caption.weight(.medium))
									.foregroundStyle(Theme.ink)
								if tc.status == "running" && tc.progress > 0 {
									Text("\(Int((tc.progress * 100).rounded()))%")
										.font(.caption2.monospacedDigit())
										.foregroundStyle(.secondary)
								} else if !tc.summary.isEmpty {
									Text(tc.summary)
										.font(.caption2)
										.foregroundStyle(.secondary)
										.lineLimit(1)
								} else if tc.status == "failed" {
									Text(tc.error.isEmpty ? L10n.Cloud.toolFailed : tc.error)
										.font(.caption2)
										.foregroundStyle(Theme.red)
										.lineLimit(1)
								}
							}
							.padding(.horizontal, 10)
							.padding(.vertical, 6)
							.background(Theme.card2, in: .capsule)
						}
					}
				}

				if !message.attachments.isEmpty {
					ForEach(Array(message.attachments.enumerated()), id: \.offset) { _, att in
						if att.kind == "image" {
							if let img = decodeDataURLImage(att.dataUrl) {
								Image(uiImage: img)
									.resizable()
									.scaledToFit()
									.frame(maxWidth: 260, maxHeight: 260)
									.clipShape(.rect(cornerRadius: 16))
									.onTapGesture { onPreviewImage(img) }
							} else if let url = URL(string: att.assetUrl), !att.assetUrl.isEmpty {
								AsyncImage(url: url) { phase in
									if let image = phase.image {
										image
											.resizable()
											.scaledToFit()
											.frame(maxWidth: 260, maxHeight: 260)
											.clipShape(.rect(cornerRadius: 16))
											.onTapGesture { onPreviewImageURL(url) }
									} else if phase.error != nil {
										Label(att.name, systemImage: "photo")
											.font(.caption)
											.padding(10)
											.background(Theme.card2, in: .rect(cornerRadius: 12))
									} else {
										ProgressView()
											.frame(width: 180, height: 120)
											.background(Theme.card2, in: .rect(cornerRadius: 16))
									}
								}
							}
						} else if att.kind == "video" {
							CloudVideoCard(attachment: att, onPlay: {
								if let url = URL(string: att.assetUrl), !att.assetUrl.isEmpty {
									onPreviewVideo(url)
								}
							})
						} else if att.kind == "pptx" || att.kind == "docx" || att.kind == "xlsx" || att.kind == "pdf" {
							CloudDocumentCard(attachment: att, onOpen: { onPreviewArtifact(att) })
						} else if att.kind == "slides" || att.kind == "html" || att.kind == "svg" || att.kind == "chart" {
							CloudArtifactCard(attachment: att, onOpen: { onPreviewArtifact(att) })
						}
					}
				}

				if !message.content.isEmpty {
					MarkdownView(text: message.content)
				} else if message.streaming && message.toolCalls.isEmpty && message.attachments.isEmpty {
					HStack(spacing: 8) {
						ProgressView().controlSize(.small)
						Text(isImageModel ? L10n.Cloud.generatingImage : L10n.Cloud.streaming)
							.font(.footnote)
							.foregroundStyle(.secondary)
					}
				}

				if let err = message.error, !err.isEmpty {
					Text(err)
						.font(.footnote)
						.foregroundStyle(Theme.red)
				}

				if !message.streaming {
					HStack(spacing: 14) {
						if !message.content.isEmpty {
							Button {
								UIPasteboard.general.string = message.content
							} label: {
								Image(systemName: "doc.on.doc")
									.font(.caption)
									.foregroundStyle(.secondary)
							}
							.buttonStyle(.plain)
							.accessibilityLabel(L10n.Cloud.copy)

							Button {
								ReadAloud.shared.toggle(turnId: message.id, markdown: message.content, rate: voiceRate)
							} label: {
								Image(systemName: ReadAloud.shared.turnId == message.id ? "speaker.wave.2.fill" : "speaker.wave.2")
									.font(.caption)
									.foregroundStyle(.secondary)
							}
							.buttonStyle(.plain)
							.accessibilityLabel(L10n.Cloud.readAloud)

							ShareLink(item: message.content) {
								Image(systemName: "square.and.arrow.up")
									.font(.caption)
									.foregroundStyle(.secondary)
							}
						}

						Button(action: onRegenerate) {
							Image(systemName: "arrow.clockwise")
								.font(.caption)
								.foregroundStyle(.secondary)
						}
						.buttonStyle(.plain)
						.accessibilityLabel(L10n.Cloud.regenerate)

						Button(action: onReport) {
							Image(systemName: "flag")
								.font(.caption)
								.foregroundStyle(.secondary)
						}
						.buttonStyle(.plain)
						.accessibilityLabel(L10n.MouliUI.reportAction)
					}
				}
			}
			.frame(maxWidth: .infinity, alignment: .leading)
		}
	}
}

private struct CloudConversationSettingsSheet: View {
	@Environment(\.dismiss) private var dismiss
	var conversation: CloudConversationSummary?
	var defaultSystemPrompt: String
	var reasoningEffort: CloudReasoningEffort
	var marketSkills: [CloudMarketSkill]
	var markdownExport: String
	var onReasoningEffort: (CloudReasoningEffort) -> Void
	var onSave: (String, String) -> Void

	@State private var titleDraft = ""
	@State private var promptDraft = ""

	var body: some View {
		NavigationStack {
			Form {
				if conversation != nil {
					Section(L10n.Cloud.titleLabel) {
						TextField(L10n.Cloud.untitled, text: $titleDraft)
					}
				}
				Section(L10n.Cloud.agentReasoningHeader) {
					Picker(L10n.Cloud.agentReasoningHeader, selection: Binding(
						get: { reasoningEffort },
						set: { onReasoningEffort($0) }
					)) {
						Text(L10n.Cloud.agentEffortAuto).tag(CloudReasoningEffort.auto)
						Text(L10n.Cloud.agentEffortLow).tag(CloudReasoningEffort.low)
						Text(L10n.Cloud.agentEffortMedium).tag(CloudReasoningEffort.medium)
						Text(L10n.Cloud.agentEffortHigh).tag(CloudReasoningEffort.high)
					}
					.pickerStyle(.segmented)
				}
				Section(L10n.Cloud.systemPromptLabel) {
					if !marketSkills.isEmpty {
						ScrollView(.horizontal, showsIndicators: false) {
							HStack(spacing: 8) {
								ForEach(marketSkills) { skill in
									Button(skill.name) {
										promptDraft = skill.prompt.isEmpty ? skill.description : skill.prompt
									}
									.buttonStyle(.bordered)
									.controlSize(.small)
								}
							}
						}
					}
					TextEditor(text: $promptDraft)
						.frame(minHeight: 100)
				}
				if !markdownExport.isEmpty {
					Section {
						ShareLink(item: markdownExport) {
							Label(L10n.Cloud.exportMarkdown, systemImage: "square.and.arrow.up")
						}
					}
				}
			}
			.navigationTitle(L10n.Cloud.settingsTitle)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }
				}
				if conversation != nil {
					ToolbarItem(placement: .topBarTrailing) {
						Button(L10n.Cloud.save) {
							onSave(titleDraft.trimmingCharacters(in: .whitespacesAndNewlines), promptDraft.trimmingCharacters(in: .whitespacesAndNewlines))
						}
					}
				}
			}
			.onAppear {
				titleDraft = conversation?.title ?? ""
				promptDraft = (conversation?.systemPrompt.isEmpty == false ? conversation?.systemPrompt : nil) ?? defaultSystemPrompt
			}
		}
		.presentationDetents([.medium, .large])
	}
}

struct CloudModelPickerSheet: View {
	@Environment(\.dismiss) private var dismiss
	var models: [CloudModelOption]
	var selectedTextModelId: String
	var defaultTextModelId: String
	var defaultImageModelId: String
	var defaultVideoModelId: String
	var lockedCategory: String? = nil
	var title: String? = nil
	var onSelect: (_ category: String, _ modelId: String) -> Void

	@State private var activeCategory: String = "text"
	@State private var query: String = ""
	@State private var expandedVendors: [String: Bool] = [:]

	private var availableCategories: [String] {
		if let lockedCategory { return [lockedCategory] }
		let cats = ["text", "image", "video"].filter { cat in models.contains { $0.category == cat } }
		return cats.isEmpty ? ["text"] : cats
	}

	private var currentCheckedId: String {
		switch activeCategory {
		case "image": defaultImageModelId
		case "video": defaultVideoModelId
		default: lockedCategory != nil ? defaultTextModelId : selectedTextModelId
		}
	}

	private var currentDefaultId: String {
		switch activeCategory {
		case "image": defaultImageModelId
		case "video": defaultVideoModelId
		default: defaultTextModelId
		}
	}

	private var vendorGroups: [CloudModelVendorGroup] {
		let catModels = models.filter { $0.category == activeCategory }
		return CloudModelCatalogGrouper.groupByVendor(
			catModels,
			query: query,
			otherVendorLabel: L10n.Cloud.modelVendorOther
		)
	}

	private func categoryTitle(_ cat: String) -> String {
		switch cat {
		case "image": L10n.Cloud.modelGroupImage
		case "video": L10n.Cloud.modelGroupVideo
		default: L10n.Cloud.modelGroupText
		}
	}

	var body: some View {
		NavigationStack {
			List {
				if lockedCategory == nil && availableCategories.count > 1 {
					Section {
						Picker("", selection: $activeCategory) {
							ForEach(availableCategories, id: \.self) { cat in
								Text(categoryTitle(cat)).tag(cat)
							}
						}
						.pickerStyle(.segmented)
						.listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
						.listRowBackground(Color.clear)
					}
				}

				if models.isEmpty || vendorGroups.isEmpty {
					Text(L10n.Cloud.noModels)
						.foregroundStyle(.secondary)
				} else {
					let groups = vendorGroups
					ForEach(groups) { group in
						let containsActive = group.models.contains {
							$0.modelId == currentCheckedId || $0.modelId == currentDefaultId
						}
						let defaultExpanded = !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
							|| groups.count <= 2
							|| containsActive
						let binding = Binding<Bool>(
							get: { expandedVendors[group.vendor] ?? defaultExpanded },
							set: { expandedVendors[group.vendor] = $0 }
						)
						Section {
							DisclosureGroup(isExpanded: binding) {
								ForEach(group.models) { item in
									let isSelected = item.modelId == currentCheckedId
									let isDefault = !currentDefaultId.isEmpty && item.modelId == currentDefaultId
									Button {
										onSelect(activeCategory, item.modelId)
									} label: {
										HStack {
											VStack(alignment: .leading, spacing: 2) {
												HStack(spacing: 6) {
													Text(item.displayName)
														.fontWeight(isSelected ? .semibold : .regular)
														.foregroundStyle(Theme.ink)
													if isDefault {
														Text(L10n.Cloud.modelDefaultBadge)
															.font(.caption2.weight(.semibold))
															.foregroundStyle(Theme.green)
															.padding(.horizontal, 6)
															.padding(.vertical, 2)
															.background(Theme.green.opacity(0.14), in: .rect(cornerRadius: 5))
													}
												}
												let meta = [
													item.modelId == item.displayName ? nil : item.modelId,
													item.category == "image" ? L10n.Cloud.imageTag : (item.category == "video" ? L10n.Cloud.videoTag : nil),
													item.reasoning ? L10n.Cloud.agentReasoningHeader : nil,
													item.contextWindow > 0 ? "\(item.contextWindow / 1000)K" : nil,
												].compactMap { $0 }.joined(separator: " · ")
												if !meta.isEmpty {
													Text(meta).font(.caption).foregroundStyle(.secondary)
												}
											}
											Spacer()
											if isSelected {
												Image(systemName: "checkmark").foregroundStyle(Theme.green)
											}
										}
									}
								}
							} label: {
								HStack(spacing: 8) {
									Image(systemName: "folder.fill")
										.font(.caption)
										.foregroundStyle(.secondary)
									Text(group.vendor)
										.font(.subheadline.weight(.semibold))
										.foregroundStyle(Theme.ink)
									Spacer()
									Text("\(group.models.count)")
										.font(.caption)
										.foregroundStyle(.secondary)
								}
							}
						}
					}
				}
			}
			.searchable(text: $query, prompt: L10n.Cloud.modelSearchHint)
			.navigationTitle(title ?? L10n.Cloud.selectModel)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarTrailing) {
					Button(L10n.Common.close) { dismiss() }
				}
			}
			.onAppear {
				if let lockedCategory {
					activeCategory = lockedCategory
				} else if let first = availableCategories.first {
					activeCategory = first
				}
			}
		}
		.presentationDetents([.medium, .large])
	}
}

private func toolCallLabel(_ name: String) -> String {
	switch name {
	case "web_search": L10n.Cloud.toolWebSearch
	case "web_fetch": L10n.Cloud.toolWebFetch
	case "generate_image": L10n.Cloud.toolImageGen
	case "edit_image": L10n.Cloud.toolImageEdit
	case "generate_video": L10n.Cloud.toolVideoGen
	case "render_artifact": L10n.Cloud.toolRenderArtifact
	case "create_pptx": L10n.Cloud.toolCreatePptx
	case "create_docx": L10n.Cloud.toolCreateDocx
	case "create_xlsx": L10n.Cloud.toolCreateXlsx
	case "create_pdf": L10n.Cloud.toolCreatePdf
	default: name
	}
}

private struct CloudVideoCard: View {
	let attachment: CloudAttachment
	let onPlay: () -> Void

	var body: some View {
		Button(action: onPlay) {
			HStack(spacing: 12) {
				ZStack {
					RoundedRectangle(cornerRadius: 12)
						.fill(Theme.card)
						.frame(width: 56, height: 56)
					if attachment.status == "running" {
						ProgressView()
					} else if attachment.status == "failed" {
						Image(systemName: "exclamationmark.triangle.fill")
							.foregroundStyle(Theme.red)
					} else {
						Image(systemName: "play.fill")
							.font(.title3)
							.foregroundStyle(Theme.ink)
					}
				}
				VStack(alignment: .leading, spacing: 4) {
					Text(attachment.title.isEmpty ? attachment.name : attachment.title)
						.font(.subheadline.weight(.medium))
						.foregroundStyle(Theme.ink)
						.lineLimit(2)
					let subtitle: String = {
						if attachment.status == "running" { return L10n.Cloud.videoGenerating }
						if attachment.status == "failed" { return L10n.Cloud.videoFailed }
						if attachment.durationSeconds > 0 { return "\(L10n.Cloud.videoReady) · \(attachment.durationSeconds)s" }
						return L10n.Cloud.videoReady
					}()
					Text(subtitle)
						.font(.caption)
						.foregroundStyle(attachment.status == "failed" ? Theme.red : Theme.dim)
				}
				Spacer()
				if attachment.status != "running" && !attachment.assetUrl.isEmpty {
					Text(L10n.Cloud.videoPlay)
						.font(.caption.weight(.semibold))
						.foregroundStyle(Theme.pillInk)
						.padding(.horizontal, 10)
						.padding(.vertical, 6)
						.background(Theme.pill, in: .capsule)
				}
			}
			.padding(12)
			.background(Theme.card2, in: .rect(cornerRadius: 16))
		}
		.buttonStyle(.plain)
		.disabled(attachment.status == "running" || attachment.assetUrl.isEmpty)
	}
}

private struct CloudDocumentCard: View {
	let attachment: CloudAttachment
	let onOpen: () -> Void

	private var badgeText: String { attachment.kind.uppercased() }

	private var typeLabel: String {
		switch attachment.kind {
		case "pptx": L10n.Cloud.docPptx
		case "docx": L10n.Cloud.docDocx
		case "xlsx": L10n.Cloud.docXlsx
		case "pdf": L10n.Cloud.docPdf
		default: attachment.kind.uppercased()
		}
	}

	private var badgeColor: Color {
		switch attachment.kind {
		case "pptx": .orange
		case "docx": .blue
		case "xlsx": .green
		case "pdf": .red
		default: Theme.dim
		}
	}

	private var metaLine: String {
		var parts: [String] = [typeLabel]
		if attachment.pageCount > 0 { parts.append(L10n.Cloud.docPages(attachment.pageCount)) }
		if attachment.sizeBytes > 0 {
			let kb = max(1, attachment.sizeBytes / 1024)
			parts.append(kb >= 1024 ? String(format: "%.1f MB", Double(kb) / 1024.0) : "\(kb) KB")
		}
		return parts.joined(separator: " · ")
	}

	var body: some View {
		Button(action: onOpen) {
			HStack(spacing: 12) {
				Text(badgeText)
					.font(.system(size: 11, weight: .bold))
					.foregroundStyle(.white)
					.frame(width: 48, height: 48)
					.background(badgeColor, in: .rect(cornerRadius: 12))
				VStack(alignment: .leading, spacing: 3) {
					Text(attachment.title.isEmpty ? attachment.name : attachment.title)
						.font(.subheadline.weight(.semibold))
						.foregroundStyle(Theme.ink)
						.lineLimit(2)
					Text(metaLine)
						.font(.caption)
						.foregroundStyle(Theme.dim)
				}
				Spacer()
				Text(L10n.Cloud.docPreview)
					.font(.caption.weight(.semibold))
					.foregroundStyle(Theme.pillInk)
					.padding(.horizontal, 12)
					.padding(.vertical, 6)
					.background(Theme.pill, in: .capsule)
			}
			.padding(12)
			.background(Theme.card2, in: .rect(cornerRadius: 16))
		}
		.buttonStyle(.plain)
	}
}

private struct CloudArtifactPreviewSheet: View {
	let artifact: CloudAttachment
	let onClose: () -> Void
	@State private var downloadedURL: URL?
	@State private var downloading = false

	private var previewUrlString: String {
		if !artifact.previewUrl.isEmpty { return artifact.previewUrl }
		return artifact.assetUrl
	}

	private var isOfficeOrPdf: Bool {
		["pptx", "docx", "xlsx", "pdf"].contains(artifact.kind)
	}

	var body: some View {
		NavigationStack {
			CloudArtifactWebView(html: artifact.textContent, urlString: previewUrlString)
				.navigationTitle(artifact.title.isEmpty ? artifact.name : artifact.title)
				.navigationBarTitleDisplayMode(.inline)
				.toolbar {
					ToolbarItem(placement: .topBarLeading) {
						if let downloadedURL {
							ShareLink(item: downloadedURL) {
								Label(L10n.Cloud.docDownloadShare, systemImage: "square.and.arrow.up")
							}
						} else if isOfficeOrPdf, let rawURL = URL(string: artifact.assetUrl), !artifact.assetUrl.isEmpty {
							Button {
								Task { await downloadOriginal(from: rawURL) }
							} label: {
								if downloading {
									ProgressView().controlSize(.small)
								} else {
									Image(systemName: "arrow.down.circle")
								}
							}
							.disabled(downloading)
							.accessibilityLabel(L10n.Cloud.docDownloadShare)
						} else if !artifact.textContent.isEmpty {
							ShareLink(item: artifact.textContent) {
								Image(systemName: "square.and.arrow.up")
							}
							.accessibilityLabel(L10n.Cloud.artifactExport)
						} else if let url = URL(string: artifact.assetUrl) {
							ShareLink(item: url) {
								Image(systemName: "square.and.arrow.up")
							}
						}
					}
					ToolbarItem(placement: .topBarTrailing) {
						Button(L10n.Common.close, action: onClose)
					}
				}
		}
	}

	private func downloadOriginal(from url: URL) async {
		downloading = true
		defer { downloading = false }
		guard let (data, _) = try? await URLSession.shared.data(from: url) else { return }
		let dest = FileManager.default.temporaryDirectory.appendingPathComponent(artifact.name.isEmpty ? "document.\(artifact.kind)" : artifact.name)
		try? data.write(to: dest, options: .atomic)
		downloadedURL = dest
	}
}

private struct CloudArtifactCard: View {
	let attachment: CloudAttachment
	let onOpen: () -> Void

	private var kindLabel: String {
		switch attachment.kind {
		case "slides": L10n.Cloud.artifactSlides
		case "chart": L10n.Cloud.artifactChart
		case "svg": L10n.Cloud.artifactSvg
		default: L10n.Cloud.artifactHtml
		}
	}

	private var kindIcon: String {
		switch attachment.kind {
		case "slides": "rectangle.stack.fill"
		case "chart": "chart.bar.fill"
		case "svg": "scribble.variable"
		default: "globe"
		}
	}

	var body: some View {
		Button(action: onOpen) {
			HStack(spacing: 12) {
				Image(systemName: kindIcon)
					.font(.title3)
					.foregroundStyle(Theme.ink)
					.frame(width: 44, height: 44)
					.background(Theme.card, in: .rect(cornerRadius: 12))
				VStack(alignment: .leading, spacing: 3) {
					Text(kindLabel)
						.font(.caption2.weight(.semibold))
						.foregroundStyle(Theme.dim)
					Text(attachment.title.isEmpty ? attachment.name : attachment.title)
						.font(.subheadline.weight(.medium))
						.foregroundStyle(Theme.ink)
						.lineLimit(2)
				}
				Spacer()
				Text(L10n.Cloud.artifactPreview)
					.font(.caption.weight(.semibold))
					.foregroundStyle(Theme.pillInk)
					.padding(.horizontal, 10)
					.padding(.vertical, 6)
					.background(Theme.pill, in: .capsule)
			}
			.padding(12)
			.background(Theme.card2, in: .rect(cornerRadius: 16))
		}
		.buttonStyle(.plain)
	}
}

private struct CloudArtifactWebView: UIViewRepresentable {
	let html: String
	let urlString: String

	func makeCoordinator() -> Coordinator { Coordinator() }

	func makeUIView(context: Context) -> WKWebView {
		let cfg = WKWebViewConfiguration()
		cfg.websiteDataStore = .nonPersistent()
		let web = WKWebView(frame: .zero, configuration: cfg)
		web.navigationDelegate = context.coordinator
		return web
	}

	func updateUIView(_ web: WKWebView, context: Context) {
		let key = html.isEmpty ? urlString : html
		guard context.coordinator.loadedKey != key else { return }
		context.coordinator.loadedKey = key
		if !html.isEmpty {
			web.loadHTMLString(html, baseURL: nil)
		} else if let url = URL(string: urlString) {
			web.load(URLRequest(url: url))
		}
	}

	final class Coordinator: NSObject, WKNavigationDelegate {
		var loadedKey: String?

		func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
			guard action.navigationType == .linkActivated else { return .allow }
			if let url = action.request.url, let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https" {
				await UIApplication.shared.open(url)
			}
			return .cancel
		}
	}
}

private struct CloudDocumentChip: View {
	let attachment: CloudAttachment
	let summary: String
	@State private var preview = false

	var body: some View {
		VStack(alignment: .leading, spacing: 5) {
			Label(attachment.name, systemImage: "doc.text")
				.lineLimit(2).truncationMode(.middle)
			Text(summary)
				.foregroundStyle(Theme.dim)
			if !attachment.textContent.isEmpty {
				Button(L10n.CloudDocument.preview) { preview = true }
					.buttonStyle(.borderless)
			}
		}
		.font(.caption)
		.padding(10)
		.background(Theme.card2, in: .rect(cornerRadius: 12))
		.sheet(isPresented: $preview) {
			NavigationStack {
				ScrollView {
					VStack(alignment: .leading, spacing: 12) {
						Text(summary).font(.caption).foregroundStyle(.secondary)
						Text(verbatim: attachment.textContent).textSelection(.enabled)
					}
					.frame(maxWidth: .infinity, alignment: .leading)
					.padding()
				}
				.navigationTitle(attachment.name)
				.navigationBarTitleDisplayMode(.inline)
				.toolbar {
					ToolbarItem(placement: .confirmationAction) {
						Button(L10n.Common.close) { preview = false }
					}
				}
			}
		}
	}
}
