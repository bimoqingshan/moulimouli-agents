import SwiftUI
import AstraviaKit

struct CloudAgentSettingsView: View {
	@Environment(CloudChatModel.self) private var cloud
	@State private var systemPrompt = ""
	@State private var serverInput = ""
	@State private var savedBanner = false

	var body: some View {
		Form {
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

			Section(L10n.Cloud.agentDefaultModel) {
				if cloud.models.isEmpty {
					Text(L10n.Cloud.noModels)
						.foregroundStyle(.secondary)
				} else {
					ForEach(cloud.models) { item in
						Button {
							cloud.selectModel(item.modelId)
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
								if item.modelId == cloud.activeModel?.modelId {
									Image(systemName: "checkmark").foregroundStyle(Theme.green)
								}
							}
						}
					}
				}
			}

			Section(L10n.Cloud.agentServerHeader) {
				TextField(L10n.Cloud.authServer, text: $serverInput)
					.keyboardType(.URL)
					.autocorrectionDisabled()
					.textInputAutocapitalization(.never)
				HStack {
					Button(L10n.Cloud.agentServerReset) {
						serverInput = defaultCloudServerUrl
						cloud.updateServerUrl(defaultCloudServerUrl)
						savedBanner = true
					}
					Spacer()
					Button(L10n.Cloud.save) {
						cloud.updateServerUrl(serverInput)
						savedBanner = true
					}
					.disabled(!serverInput.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("http"))
				}
			}
		}
		.navigationTitle(L10n.Cloud.settingsAgentTitle)
		.navigationBarTitleDisplayMode(.inline)
		.onAppear {
			systemPrompt = cloud.defaultSystemPrompt
			serverInput = cloud.serverUrl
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
