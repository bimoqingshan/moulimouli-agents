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
	@State private var input = ""
	@State private var attachments: [CloudAttachment] = []
	@State private var selectedPhoto: PhotosPickerItem?
	@State private var showPhotoPicker = false
	@State private var showFileImporter = false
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
		cloud.conversations.first { $0.id == cloud.activeConversationId }
	}

	var body: some View {
		VStack(spacing: 0) {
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
										}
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

			if let err = cloud.error, !err.isEmpty {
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
						ForEach(Array(attachments.enumerated()), id: \.offset) { idx, att in
							HStack(spacing: 6) {
								if let img = decodeDataURLImage(att.dataUrl) {
									Image(uiImage: img)
										.resizable()
										.scaledToFill()
										.frame(width: 40, height: 40)
										.clipShape(.rect(cornerRadius: 8))
										.onTapGesture { previewImage = img }
								} else {
									Image(systemName: att.kind == "image" ? "photo" : "doc.text")
										.font(.caption)
								}
								Text(att.name)
									.font(.caption)
									.lineLimit(1)
									.frame(maxWidth: 110)
								Button {
									attachments.remove(at: idx)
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

			quickActionStrip

			composer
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
				selectedModelId: cloud.activeModel?.modelId ?? ""
			) { modelId in
				cloud.selectModel(modelId)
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
		.photosPicker(isPresented: $showPhotoPicker, selection: $selectedPhoto, matching: .images)
		.onChange(of: selectedPhoto) { _, item in
			guard let item else { return }
			Task {
				if let data = try? await item.loadTransferable(type: Data.self),
				   let uiImage = UIImage(data: data),
				   let jpeg = downscaleImageForUpload(uiImage).jpegData(compressionQuality: 0.72)
				{
					let att = CloudAttachment(
						kind: "image",
						name: "photo_\(Int(Date().timeIntervalSince1970)).jpg",
						mimeType: "image/jpeg",
						dataUrl: "data:image/jpeg;base64,\(jpeg.base64EncodedString())"
					)
					attachments = Array((attachments + [att]).prefix(4))
				}
				selectedPhoto = nil
			}
		}
		.fileImporter(isPresented: $showFileImporter, allowedContentTypes: [.plainText, .sourceCode, .json, .data], allowsMultipleSelection: false) { result in
			guard case let .success(urls) = result, let url = urls.first else { return }
			let scoped = url.startAccessingSecurityScopedResource()
			defer { if scoped { url.stopAccessingSecurityScopedResource() } }
			if let data = try? Data(contentsOf: url) {
				let slice = data.prefix(48_000)
				let text = String(decoding: slice, as: UTF8.self)
				let att = CloudAttachment(
					kind: "file",
					name: url.lastPathComponent,
					mimeType: "text/plain",
					textContent: text
				)
				attachments = Array((attachments + [att]).prefix(4))
			}
		}
		.onAppear {
			if input.isEmpty && !cloud.draftText.isEmpty {
				input = cloud.draftText
			}
		}
		.onChange(of: input) { _, next in
			cloud.setDraftText(next)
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
							cloud.error = nil
							cloud.sendMessage(prompt)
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
			.accessibilityLabel(L10n.Cloud.attach)

			TextField(
				L10n.Cloud.placeholder,
				text: Binding(
					get: { dictation.listening && !dictation.transcript.isEmpty ? dictation.transcript : input },
					set: { if !dictation.listening { input = $0 } }
				),
				axis: .vertical
			)
			.lineLimit(1...5)
			.padding(.vertical, 10)
			.accessibilityIdentifier("cloud.composer")

			Button {
				Task {
					if dictation.listening {
						let heard = await dictation.stop().trimmingCharacters(in: .whitespacesAndNewlines)
						if !heard.isEmpty {
							input = input.isEmpty ? heard : "\(input) \(heard)"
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
				let canSend = !input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !attachments.isEmpty
				Button {
					let text = input
					let sent = attachments
					input = ""
					cloud.setDraftText("")
					attachments = []
					cloud.error = nil
					cloud.sendMessage(text, attachments: sent)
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

	private var quickActionStrip: some View {
		VStack(spacing: 6) {
			ScrollView(.horizontal, showsIndicators: false) {
				HStack(spacing: 8) {
					quickModePill(mode: .image, icon: "photo.badge.plus", title: L10n.Cloud.modeQuickImage)
					quickModePill(mode: .video, icon: "film", title: L10n.Cloud.modeQuickVideo)
					quickModePill(mode: .slides, icon: "rectangle.stack", title: L10n.Cloud.modeQuickSlides)
					Button {
						cloud.setWebSearchEnabled(!cloud.webSearchEnabled)
					} label: {
						HStack(spacing: 4) {
							Image(systemName: "globe")
								.font(.caption.weight(.semibold))
							Text(L10n.Cloud.modeWebSearch)
								.font(.caption.weight(.medium))
						}
						.foregroundStyle(cloud.webSearchEnabled ? Theme.pillInk : Theme.ink)
						.padding(.horizontal, 10)
						.padding(.vertical, 6)
						.background(cloud.webSearchEnabled ? Theme.pill : Theme.card2, in: .capsule)
					}
					.buttonStyle(.plain)
				}
				.padding(.horizontal, 14)
			}

			if cloud.agentMode == .image || cloud.agentMode == .video {
				ScrollView(.horizontal, showsIndicators: false) {
					HStack(spacing: 8) {
						let ratios = cloud.agentMode == .video ? ["16:9", "9:16", "1:1"] : ["1:1", "16:9", "9:16", "4:3", "3:4"]
						Menu {
							ForEach(ratios, id: \.self) { ratio in
								Button(ratio) {
									var opts = cloud.mediaOptions
									opts.aspectRatio = ratio
									cloud.setMediaOptions(opts)
								}
							}
						} label: {
							Label("\(L10n.Cloud.mediaAspectRatio): \(cloud.mediaOptions.aspectRatio)", systemImage: "aspectratio")
								.font(.caption2.weight(.medium))
								.foregroundStyle(Theme.ink)
								.padding(.horizontal, 9)
								.padding(.vertical, 5)
								.background(Theme.card2, in: .capsule)
						}

						if cloud.agentMode == .video {
							Menu {
								ForEach([5, 10], id: \.self) { sec in
									Button("\(sec)s") {
										var opts = cloud.mediaOptions
										opts.durationSeconds = sec
										cloud.setMediaOptions(opts)
									}
								}
							} label: {
								Label("\(L10n.Cloud.mediaDuration): \(cloud.mediaOptions.durationSeconds)s", systemImage: "clock")
									.font(.caption2.weight(.medium))
									.foregroundStyle(Theme.ink)
									.padding(.horizontal, 9)
									.padding(.vertical, 5)
									.background(Theme.card2, in: .capsule)
							}
						}

						let pool = cloud.agentMode == .video ? cloud.videoModels : cloud.imageModels
						if !pool.isEmpty {
							let current = cloud.agentMode == .video ? cloud.mediaOptions.videoModel : cloud.mediaOptions.imageModel
							let label = pool.first(where: { $0.modelId == current })?.displayName ?? pool[0].displayName
							Menu {
								ForEach(pool) { m in
									Button(m.displayName) {
										var opts = cloud.mediaOptions
										if cloud.agentMode == .video { opts.videoModel = m.modelId } else { opts.imageModel = m.modelId }
										cloud.setMediaOptions(opts)
									}
								}
							} label: {
								Label(label, systemImage: "sparkles")
									.font(.caption2.weight(.medium))
									.foregroundStyle(Theme.ink)
									.lineLimit(1)
									.padding(.horizontal, 9)
									.padding(.vertical, 5)
									.background(Theme.card2, in: .capsule)
							}
						}

						if attachments.contains(where: { $0.kind == "image" }) {
							Text(L10n.Cloud.mediaRefHint)
								.font(.caption2)
								.foregroundStyle(Theme.dim)
						}
					}
					.padding(.horizontal, 14)
				}
			}
		}
		.padding(.top, 2)
	}

	private func quickModePill(mode: CloudAgentMode, icon: String, title: String) -> some View {
		let active = cloud.agentMode == mode
		return Button {
			cloud.setAgentMode(active ? .agent : mode)
		} label: {
			HStack(spacing: 4) {
				Image(systemName: icon)
					.font(.caption.weight(.semibold))
				Text(title)
					.font(.caption.weight(.medium))
			}
			.foregroundStyle(active ? Theme.pillInk : Theme.ink)
			.padding(.horizontal, 10)
			.padding(.vertical, 6)
			.background(active ? Theme.pill : Theme.card2, in: .capsule)
		}
		.buttonStyle(.plain)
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
	@State private var showReasoning = false
	@State private var didInitReasoning = false

	var body: some View {
		if message.role == "user" {
			VStack(alignment: .trailing, spacing: 6) {
				if !message.attachments.isEmpty {
					HStack(spacing: 6) {
						ForEach(Array(message.attachments.enumerated()), id: \.offset) { _, att in
							if let img = decodeDataURLImage(att.dataUrl) {
								Image(uiImage: img)
									.resizable()
									.scaledToFill()
									.frame(width: 150, height: 150)
									.clipShape(.rect(cornerRadius: 14))
									.onTapGesture { onPreviewImage(img) }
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
								ReadAloud.shared.toggle(turnId: message.id, markdown: message.content)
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

private struct CloudModelPickerSheet: View {
	@Environment(\.dismiss) private var dismiss
	var models: [CloudModelOption]
	var selectedModelId: String
	var onSelect: (String) -> Void

	private var groupedModels: [(title: String, items: [CloudModelOption])] {
		let text = models.filter { $0.category == "text" }
		let image = models.filter { $0.category == "image" }
		let video = models.filter { $0.category == "video" }
		return [
			(L10n.Cloud.modelGroupText, text),
			(L10n.Cloud.modelGroupImage, image),
			(L10n.Cloud.modelGroupVideo, video),
		].filter { !$0.items.isEmpty }
	}

	var body: some View {
		NavigationStack {
			List {
				if models.isEmpty {
					Text(L10n.Cloud.noModels)
						.foregroundStyle(.secondary)
				} else {
					ForEach(groupedModels, id: \.title) { group in
						Section(group.title) {
							ForEach(group.items) { item in
								Button {
									onSelect(item.modelId)
								} label: {
									HStack {
										VStack(alignment: .leading, spacing: 2) {
											Text(item.displayName).foregroundStyle(Theme.ink)
											let meta = [
												item.vendor.isEmpty ? nil : item.vendor,
												item.category == "image" ? L10n.Cloud.imageTag : (item.category == "video" ? L10n.Cloud.videoTag : nil),
												item.reasoning ? L10n.Cloud.agentReasoningHeader : nil,
												item.contextWindow > 0 ? "\(item.contextWindow / 1000)K" : nil,
											].compactMap { $0 }.joined(separator: " · ")
											if !meta.isEmpty {
												Text(meta).font(.caption).foregroundStyle(.secondary)
											}
										}
										Spacer()
										if item.modelId == selectedModelId {
											Image(systemName: "checkmark").foregroundStyle(Theme.green)
										}
									}
								}
							}
						}
					}
				}
			}
			.navigationTitle(L10n.Cloud.selectModel)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarTrailing) {
					Button(L10n.Common.close) { dismiss() }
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
