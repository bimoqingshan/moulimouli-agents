import SwiftUI
import UIKit
import AstraviaKit

struct CloudChatView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(Router.self) private var router
	@State private var input = ""
	@State private var modelSheetOpen = false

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
					ScrollView {
						LazyVStack(alignment: .leading, spacing: 16) {
							ForEach(cloud.messages) { msg in
								CloudMessageRow(message: msg)
									.id(msg.id)
							}
						}
						.padding(.horizontal, 16)
						.padding(.vertical, 12)
					}
					.scrollDismissesKeyboard(.interactively)
					.onChange(of: cloud.messages.last?.content) { _, _ in
						if let lastId = cloud.messages.last?.id {
							withAnimation(.easeOut(duration: 0.15)) {
								proxy.scrollTo(lastId, anchor: .bottom)
							}
						}
					}
				}
			}

			if let err = cloud.error, !err.isEmpty {
				Text(err)
					.font(.footnote)
					.foregroundStyle(Theme.red)
					.frame(maxWidth: .infinity, alignment: .leading)
					.padding(.horizontal, 16)
					.padding(.vertical, 4)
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
					cloud.setMode(.computer)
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
		HStack(alignment: .bottom, spacing: 8) {
			TextField(L10n.Cloud.placeholder, text: $input, axis: .vertical)
				.lineLimit(1...5)
				.padding(.horizontal, 14)
				.padding(.vertical, 10)
				.accessibilityIdentifier("cloud.composer")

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
				let canSend = !input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
				Button {
					let text = input
					input = ""
					cloud.error = nil
					cloud.sendMessage(text)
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
}

private struct CloudMessageRow: View {
	var message: CloudMessage
	@State private var showReasoning = false

	var body: some View {
		if message.role == "user" {
			HStack {
				Spacer(minLength: 48)
				Text(message.content)
					.font(.body)
					.foregroundStyle(Theme.pillInk)
					.padding(.horizontal, 16)
					.padding(.vertical, 10)
					.background(Theme.pill, in: .rect(cornerRadius: 20))
					.textSelection(.enabled)
			}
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
				}

				if !message.content.isEmpty {
					MarkdownView(text: message.content)
				} else if message.streaming {
					HStack(spacing: 8) {
						ProgressView().controlSize(.small)
						Text(L10n.Cloud.streaming)
							.font(.footnote)
							.foregroundStyle(.secondary)
					}
				}

				if let err = message.error, !err.isEmpty {
					Text(err)
						.font(.footnote)
						.foregroundStyle(Theme.red)
				}

				if !message.streaming && !message.content.isEmpty {
					Button {
						UIPasteboard.general.string = message.content
					} label: {
						Image(systemName: "doc.on.doc")
							.font(.caption)
							.foregroundStyle(.secondary)
					}
					.buttonStyle(.plain)
					.accessibilityLabel(L10n.Cloud.copy)
				}
			}
			.frame(maxWidth: .infinity, alignment: .leading)
		}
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
									if !item.vendor.isEmpty {
										Text(item.vendor).font(.caption).foregroundStyle(.secondary)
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
