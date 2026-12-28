import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers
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
										isImageModel: cloud.activeModel?.category == "image",
										onPreviewImage: { previewImage = $0 },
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
				   let jpeg = uiImage.jpegData(compressionQuality: 0.72)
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
				BotAvatar(size: 52, asleep: false)
				Text(L10n.Cloud.greeting)
					.font(.title2.weight(.semibold))
					.foregroundStyle(Theme.ink)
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

	private func effortLabel(_ effort: CloudReasoningEffort) -> String {
		switch effort {
		case .auto: L10n.Cloud.agentEffortAuto
		case .low: L10n.Cloud.agentEffortLow
		case .medium: L10n.Cloud.agentEffortMedium
		case .high: L10n.Cloud.agentEffortHigh
		}
	}
}

private func decodeDataURLImage(_ dataUrl: String) -> UIImage? {
	guard dataUrl.hasPrefix("data:image/"), let comma = dataUrl.firstIndex(of: ",") else { return nil }
	let b64 = String(dataUrl[dataUrl.index(after: comma)...])
	guard let data = Data(base64Encoded: b64) else { return nil }
	return UIImage(data: data)
}

private struct CloudMessageRow: View {
	var message: CloudMessage
	var autoExpandThinking: Bool
	var isImageModel: Bool
	var onPreviewImage: (UIImage) -> Void
	var onEdit: () -> Void
	var onRegenerate: () -> Void
	@State private var showReasoning = false
	@State private var didInitReasoning = false

	var body: some View {
		if message.role == "user" {
			VStack(alignment: .trailing, spacing: 6) {
				if !message.attachments.isEmpty {
					HStack(spacing: 6) {
						ForEach(message.attachments) { att in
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
						.font(.body)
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

				if !message.attachments.isEmpty {
					ForEach(message.attachments) { att in
						if let img = decodeDataURLImage(att.dataUrl) {
							Image(uiImage: img)
								.resizable()
								.scaledToFit()
								.frame(maxWidth: 260, maxHeight: 260)
								.clipShape(.rect(cornerRadius: 16))
								.onTapGesture { onPreviewImage(img) }
						}
					}
				}

				if !message.content.isEmpty {
					MarkdownView(text: message.content)
				} else if message.streaming {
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

	var body: some View {
		NavigationStack {
			List {
				if models.isEmpty {
					Text(L10n.Cloud.noModels)
						.foregroundStyle(.secondary)
				} else {
					ForEach(models) { item in
						Button {
							onSelect(item.modelId)
						} label: {
							HStack {
								VStack(alignment: .leading, spacing: 2) {
									Text(item.displayName).foregroundStyle(Theme.ink)
									let meta = [
										item.vendor.isEmpty ? nil : item.vendor,
										item.category == "image" ? L10n.Cloud.imageTag : nil,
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
