import SwiftUI
import AstraviaKit

struct CloudAgentSettingsView: View {
	@Environment(CloudChatModel.self) private var cloud
	@State private var systemPrompt = ""
	@State private var serverInput = ""
	@State private var serverChange: CloudChatModel.ServerChange?
	@State private var savedBanner = false
	@State private var pickingCategory: String? = nil

	var body: some View {
		Form {
			if cloud.schedulePush.visible {
				Section { SchedulePushSetting() }
			}
			if savedBanner {
				Section {
					Text(L10n.Cloud.agentSaved)
						.font(.footnote)
						.foregroundStyle(Theme.green)
				}
			}

			Section(L10n.Cloud.agentReasoningHeader) {
				Picker(L10n.Cloud.agentReasoningHeader, selection: Binding(
					get: { cloud.reasoningEffort },
					set: { cloud.setReasoningEffort($0) }
				)) {
					Text(L10n.Cloud.agentEffortAuto).tag(CloudReasoningEffort.auto)
					Text(L10n.Cloud.agentEffortLow).tag(CloudReasoningEffort.low)
					Text(L10n.Cloud.agentEffortMedium).tag(CloudReasoningEffort.medium)
					Text(L10n.Cloud.agentEffortHigh).tag(CloudReasoningEffort.high)
				}
				.pickerStyle(.segmented)

				Toggle(L10n.Cloud.agentAutoExpandThinking, isOn: Binding(
					get: { cloud.autoExpandThinking },
					set: { cloud.setAutoExpandThinking($0) }
				))
				.tint(Theme.switchOn)
			}

			Section {
				ScrollView(.horizontal, showsIndicators: false) {
					HStack(spacing: 8) {
						ForEach(presets, id: \.0) { label, prompt in
							Button(label) {
								systemPrompt = prompt
								cloud.setDefaultSystemPrompt(prompt)
								savedBanner = true
							}
							.buttonStyle(.bordered)
							.controlSize(.small)
						}
					}
					.padding(.vertical, 2)
				}
				TextEditor(text: $systemPrompt)
					.frame(minHeight: 96)
				if !cloud.marketSkills.isEmpty {
					ScrollView(.horizontal, showsIndicators: false) {
						HStack(spacing: 8) {
							ForEach(cloud.marketSkills) { skill in
								Button(skill.name) {
									let next = skill.prompt.isEmpty ? skill.description : skill.prompt
									systemPrompt = next
									cloud.setDefaultSystemPrompt(next)
									savedBanner = true
								}
								.buttonStyle(.bordered)
								.controlSize(.small)
							}
						}
					}
				}
				Button(L10n.Cloud.save) {
					cloud.setDefaultSystemPrompt(systemPrompt.trimmingCharacters(in: .whitespacesAndNewlines))
					savedBanner = true
				}
				.frame(maxWidth: .infinity)
			} header: {
				Text(L10n.Cloud.agentSystemPromptHeader)
			} footer: {
				Text(L10n.Cloud.agentSystemPromptHint)
			}

			Section {
				if cloud.models.isEmpty {
					Text(L10n.Cloud.noModels)
						.foregroundStyle(.secondary)
				} else {
					defaultModelRow(
						category: "text",
						label: L10n.Cloud.agentDefaultChatModel,
						value: cloud.activeDefaultTextModel?.displayName
					)
					defaultModelRow(
						category: "image",
						label: L10n.Cloud.agentDefaultImageModel,
						value: cloud.activeDefaultImageModel?.displayName
					)
					defaultModelRow(
						category: "video",
						label: L10n.Cloud.agentDefaultVideoModel,
						value: cloud.activeDefaultVideoModel?.displayName
					)
				}
			} header: {
				Text(L10n.Cloud.agentDefaultModelsHeader)
			} footer: {
				Text(L10n.Cloud.agentDefaultModelsHint)
			}

			Section(L10n.Cloud.agentServerHeader) {
				TextField(L10n.Cloud.authServer, text: $serverInput)
					.keyboardType(.URL)
					.autocorrectionDisabled()
					.textInputAutocapitalization(.never)
				HStack {
					Button(L10n.Cloud.agentServerReset) {
						saveServer(defaultCloudServerUrl)
					}
					Spacer()
					Button(L10n.Cloud.save) {
						saveServer(serverInput)
					}
					.disabled(!serverInput.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("http"))
				}
				.buttonStyle(.borderless)
			}
		}
		.navigationTitle(L10n.Cloud.settingsAgentTitle)
		.navigationBarTitleDisplayMode(.inline)
		.onAppear {
			systemPrompt = cloud.defaultSystemPrompt
			serverInput = cloud.serverUrl
		}
		.alert(L10n.Cloud.agentServerChange, isPresented: Binding(
			get: { serverChange != nil },
			set: { if !$0 { serverChange = nil } }
		), presenting: serverChange) { change in
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Cloud.agentServerApply, role: .destructive) {
				savedBanner = cloud.confirmServerChange(change)
				serverInput = cloud.serverUrl
			}
		} message: { change in
			Text(verbatim: L10n.Cloud.agentServerWarning + "\n\n" + change.destination)
		}
		.sheet(isPresented: Binding(
			get: { pickingCategory != nil },
			set: { if !$0 { pickingCategory = nil } }
		)) {
			let cat = pickingCategory ?? "text"
			let title: String = {
				switch cat {
				case "image": L10n.Cloud.agentDefaultImageModel
				case "video": L10n.Cloud.agentDefaultVideoModel
				default: L10n.Cloud.agentDefaultChatModel
				}
			}()
			CloudModelPickerSheet(
				models: cloud.models,
				selectedTextModelId: cloud.activeModel?.modelId ?? "",
				defaultTextModelId: cloud.activeDefaultTextModel?.modelId ?? "",
				defaultImageModelId: cloud.activeDefaultImageModel?.modelId ?? "",
				defaultVideoModelId: cloud.activeDefaultVideoModel?.modelId ?? "",
				lockedCategory: cat,
				title: title
			) { category, modelId in
				switch category {
				case "image":
					cloud.setDefaultImageModel(modelId)
				case "video":
					cloud.setDefaultVideoModel(modelId)
				default:
					cloud.setDefaultTextModel(modelId)
				}
				savedBanner = true
				pickingCategory = nil
			}
		}
	}

	private func saveServer(_ url: String) {
		serverChange = cloud.updateServerUrl(url)
		savedBanner = serverChange == nil
		if savedBanner { serverInput = cloud.serverUrl }
	}

	private func defaultModelRow(category: String, label: String, value: String?) -> some View {
		Button {
			pickingCategory = category
		} label: {
			HStack {
				Text(label).foregroundStyle(Theme.ink)
				Spacer()
				Text(value ?? L10n.Cloud.modelAutoSelected)
					.font(.subheadline)
					.foregroundStyle(.secondary)
					.lineLimit(1)
				Image(systemName: "chevron.right")
					.font(.caption.weight(.semibold))
					.foregroundStyle(.tertiary)
			}
		}
	}

	private var presets: [(String, String)] {
		[
			(L10n.Cloud.agentPresetGeneral, L10n.Cloud.agentPresetGeneralPrompt),
			(L10n.Cloud.agentPresetCoding, L10n.Cloud.agentPresetCodingPrompt),
			(L10n.Cloud.agentPresetWriting, L10n.Cloud.agentPresetWritingPrompt),
			(L10n.Cloud.agentPresetTranslate, L10n.Cloud.agentPresetTranslatePrompt),
		]
	}
}
