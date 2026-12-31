import SwiftUI
import AstraviaKit

/// Settings as a sheet on wide iPad windows or modal overlay from the unified drawer.
struct SettingsSheet: View {
	@Environment(Router.self) private var router

	var body: some View {
		NavigationStack {
			SettingsView()
				.toolbar {
					ToolbarItem(placement: .topBarTrailing) {
						Button(L10n.Common.close, systemImage: "xmark") { router.showSettings = false }
							.accessibilityIdentifier("settings.close")
					}
				}
		}
		.presentationDragIndicator(.visible)
		.presentationSizing(.page)
	}
}

/// Grouped white-card settings center with colorful rounded-square icon badges.
struct SettingsView: View {
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(Router.self) private var router
	@Environment(\.openURL) private var openURL
	@State private var feedbackOpen = false
	@State private var feedbackDraft = ""
	@State private var feedbackBusy = false
	@State private var feedbackNotice: String?

	private var quotaSummary: String? {
		guard let sub = cloud.subscription, let win = sub.windows.first, win.limit > 0 else { return nil }
		return sub.currency.formatQuota(win.remaining)
	}

	private var fontLabel: String {
		switch cloud.textScale {
		case .small: L10n.MouliUI.appearanceFontSmall
		case .standard: L10n.MouliUI.appearanceFontStandard
		case .large: L10n.MouliUI.appearanceFontLarge
		case .extraLarge: L10n.MouliUI.appearanceFontXLarge
		}
	}

	var body: some View {
		List {
			// Card 1: Profile
			Section {
				if cloud.authenticated, let user = cloud.user {
					NavigationLink {
						AccountSettingsView()
					} label: {
						HStack(spacing: 14) {
							UserAvatarCircle(name: user.displayName, size: 46)
							Text(user.displayName)
								.font(.system(size: 17, weight: .medium))
								.foregroundStyle(Theme.ink)
							Spacer()
							Text(L10n.MouliUI.settingsManage)
								.font(.subheadline)
								.foregroundStyle(Theme.dim)
						}
						.padding(.vertical, 4)
					}
					.accessibilityIdentifier("settings.account")
				} else {
					Button {
						router.openCloudAuth()
					} label: {
						HStack(spacing: 14) {
							UserAvatarCircle(name: "", size: 46)
							Text(L10n.MouliUI.drawerSignIn)
								.font(.system(size: 17, weight: .medium))
								.foregroundStyle(Theme.ink)
							Spacer()
							Text(L10n.MouliUI.settingsManage)
								.font(.subheadline)
								.foregroundStyle(Theme.dim)
							Image(systemName: "chevron.right")
								.font(.caption.weight(.semibold))
								.foregroundStyle(Theme.faint)
						}
						.padding(.vertical, 4)
					}
					.accessibilityIdentifier("settings.cloudSignIn")
				}
			}

			// Card 2: Subscription & Quota
			Section {
				Button {
					if cloud.authenticated {
						Task {
							if let url = try? await cloud.createWebHandoffUrl(next: "/subscriptions") {
								openURL(url)
							}
						}
					} else {
						router.openCloudAuth()
					}
				} label: {
					HStack(spacing: 14) {
						SettingsIconBadge(systemName: "sparkles", color: MouliBadgeColors.slate)
						Text(L10n.MouliUI.settingsSubscribeCta)
							.foregroundStyle(Theme.ink)
						Spacer()
						Text(L10n.MouliUI.settingsSubscribeHint)
							.font(.subheadline)
							.foregroundStyle(Theme.dim)
						Image(systemName: "chevron.right")
							.font(.caption.weight(.semibold))
							.foregroundStyle(Theme.faint)
					}
				}

				if cloud.authenticated {
					NavigationLink {
						AccountSettingsView()
					} label: {
						settingsRow(
							systemName: "gauge.with.dots.needle.33percent",
							color: MouliBadgeColors.blue,
							title: L10n.MouliUI.settingsQuotaManage,
							value: quotaSummary
						)
					}
				} else {
					Button {
						router.openCloudAuth()
					} label: {
						HStack(spacing: 14) {
							SettingsIconBadge(systemName: "gauge.with.dots.needle.33percent", color: MouliBadgeColors.blue)
							Text(L10n.MouliUI.settingsQuotaManage)
								.foregroundStyle(Theme.ink)
							Spacer()
							Image(systemName: "chevron.right")
								.font(.caption.weight(.semibold))
								.foregroundStyle(Theme.faint)
						}
					}
				}
			}

			// Card 3: Persona, Voice, Appearance, Memory
			Section {
				NavigationLink {
					CloudAgentSettingsView()
				} label: {
					HStack(spacing: 14) {
						MouliBrandAvatar(size: 30, showBackdrop: true)
						Text(L10n.MouliUI.settingsPersonaModels)
							.foregroundStyle(Theme.ink)
						Spacer()
						if let modelName = cloud.activeModel?.displayName, !modelName.isEmpty {
							Text(modelName)
								.font(.subheadline)
								.foregroundStyle(Theme.dim)
								.lineLimit(1)
						}
					}
				}
				.accessibilityIdentifier("settings.cloudAgent")

				NavigationLink {
					VoiceSettingsView()
				} label: {
					settingsRow(
						systemName: "speaker.wave.2.fill",
						color: MouliBadgeColors.violet,
						title: L10n.MouliUI.settingsVoice,
						value: String(format: "%.1fx", cloud.voiceRate)
					)
				}

				NavigationLink {
					AppearanceSettingsView()
				} label: {
					settingsRow(
						systemName: "textformat.size",
						color: MouliBadgeColors.slate,
						title: L10n.MouliUI.settingsAppearanceFont,
						value: fontLabel
					)
				}

				NavigationLink {
					MemoryView()
				} label: {
					HStack(spacing: 14) {
						SettingsIconBadge(systemName: "brain", color: MouliBadgeColors.blue)
						Text(L10n.MouliUI.settingsMemory)
							.foregroundStyle(Theme.ink)
						Spacer()
						Text(cloud.cloudMemoryEnabled ? L10n.MouliUI.settingsMemoryOn : L10n.MouliUI.settingsMemoryOff)
							.font(.subheadline)
							.foregroundStyle(Theme.dim)
						if cloud.cloudMemoryEnabled {
							Circle().fill(Theme.red).frame(width: 7, height: 7)
						}
					}
				}
			}

			// Card 4: Computer Sync & Tools
			Section {
				NavigationLink {
					ComputerSettingsView()
				} label: {
					HStack(spacing: 14) {
						SettingsIconBadge(systemName: "desktopcomputer", color: MouliBadgeColors.blue)
						Text(L10n.MouliUI.settingsComputerRemote)
							.foregroundStyle(Theme.ink)
						Spacer()
						if model.paired, let name = model.desktop?.desktopName {
							Text(name)
								.font(.subheadline)
								.foregroundStyle(Theme.dim)
								.lineLimit(1)
							if model.online {
								Circle().fill(Theme.green).frame(width: 7, height: 7)
							}
						}
					}
				}
				.accessibilityIdentifier("settings.computer")

				if model.link.desktop?.desktopIntegrations == true {
					NavigationLink {
						DesktopIntegrationsView()
					} label: {
						settingsRow(
							systemName: "puzzlepiece.extension", color: MouliBadgeColors.violet,
							title: L10n.Integrations.title, value: nil
						)
					}
					.disabled(!model.online)
					.accessibilityIdentifier("settings.integrations")
				}

				if model.link.desktop?.allowsSSH == true {
					NavigationLink {
						DesktopSSHView()
					} label: {
						settingsRow(
							systemName: "network", color: MouliBadgeColors.teal,
							title: L10n.SSH.title, value: nil
						)
					}
					.disabled(!model.online)
					.accessibilityIdentifier("settings.ssh")
				}

				DesktopPushSetting()

				NavigationLink {
					AutomationsView()
				} label: {
					settingsRow(
						systemName: "clock.fill",
						color: MouliBadgeColors.teal,
						title: L10n.MouliUI.drawerAutomations,
						value: model.automations.isEmpty ? nil : "\(model.automations.count)"
					)
				}

				NavigationLink {
					GlobalSearchView()
				} label: {
					settingsRow(
						systemName: "magnifyingglass",
						color: MouliBadgeColors.sky,
						title: L10n.MouliUI.settingsSearchChat,
						value: nil
					)
				}
			}

			// Card 5: Quick behavior toggles
			Section {
				Toggle(isOn: Binding(
					get: { cloud.openNewChatOnLaunch },
					set: { cloud.setOpenNewChatOnLaunch($0) }
				)) {
					HStack(spacing: 14) {
						SettingsIconBadge(systemName: "square.and.pencil", color: MouliBadgeColors.blue)
						Text(L10n.MouliUI.settingsOpenNewChatLaunch)
					}
				}

				Picker(selection: Binding(
					get: { cloud.defaultLaunchMode },
					set: { cloud.setDefaultLaunchMode($0) }
				)) {
					Text(L10n.Cloud.modeCloud).tag(AppMode.cloud)
					Text(L10n.Cloud.modeComputer).tag(AppMode.computer)
				} label: {
					HStack(spacing: 14) {
						SettingsIconBadge(systemName: "sparkles.rectangle.stack", color: MouliBadgeColors.blue)
						Text(L10n.MouliUI.settingsDefaultLaunchMode)
					}
				}

				Toggle(isOn: Binding(
					get: { model.preferences.liveThinking },
					set: { value in model.setPreferences { $0.liveThinking = value } }
				)) {
					HStack(spacing: 14) {
						SettingsIconBadge(systemName: "lightbulb", color: MouliBadgeColors.slate)
						Text(L10n.Settings.liveThinking)
					}
				}

				Toggle(isOn: Binding(
					get: { model.preferences.haptics },
					set: { value in model.setPreferences { $0.haptics = value } }
				)) {
					HStack(spacing: 14) {
						SettingsIconBadge(systemName: "hand.tap", color: MouliBadgeColors.slate)
						Text(L10n.Settings.haptics)
					}
				}
			}
			.tint(Theme.switchOn)

			// Card 6: Legal & Support
			Section(L10n.MouliUI.legalSectionTitle) {
				Button {
					let base = CloudOAuthPKCE.normalizeServerURL(cloud.serverUrl)
					if let url = URL(string: "\(base)/user-agreement") { openURL(url) }
				} label: {
					settingsRow(systemName: "doc.text", color: MouliBadgeColors.slate, title: L10n.MouliUI.legalUserAgreement, value: nil)
				}
				Button {
					let base = CloudOAuthPKCE.normalizeServerURL(cloud.serverUrl)
					if let url = URL(string: "\(base)/privacy-policy") { openURL(url) }
				} label: {
					settingsRow(systemName: "hand.raised", color: MouliBadgeColors.blue, title: L10n.MouliUI.legalPrivacyPolicy, value: nil)
				}
				Button {
					feedbackDraft = ""
					feedbackNotice = nil
					feedbackOpen = true
				} label: {
					settingsRow(systemName: "bubble.left.and.exclamationmark.bubble.right", color: MouliBadgeColors.orange, title: L10n.MouliUI.legalFeedback, value: nil)
				}
			}
		}
		.listStyle(.insetGrouped)
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.Settings.title)
		.navigationBarTitleDisplayMode(.inline)
		.sheet(isPresented: $feedbackOpen) {
			NavigationStack {
				Form {
					Section {
						TextEditor(text: $feedbackDraft)
							.frame(minHeight: 140)
							.overlay(alignment: .topLeading) {
								if feedbackDraft.isEmpty {
									Text(L10n.MouliUI.feedbackPlaceholder)
										.foregroundStyle(.secondary)
										.padding(.top, 8)
										.padding(.leading, 4)
										.allowsHitTesting(false)
								}
							}
					}
					if let feedbackNotice, !feedbackNotice.isEmpty {
						Section {
							Text(feedbackNotice).font(.footnote).foregroundStyle(Theme.green)
						}
					}
				}
				.navigationTitle(L10n.MouliUI.feedbackTitle)
				.navigationBarTitleDisplayMode(.inline)
				.toolbar {
					ToolbarItem(placement: .topBarLeading) {
						Button(L10n.Common.cancel) { feedbackOpen = false }
					}
					ToolbarItem(placement: .topBarTrailing) {
						Button(L10n.MouliUI.feedbackSubmit) {
							let text = feedbackDraft.trimmingCharacters(in: .whitespacesAndNewlines)
							guard !text.isEmpty, !feedbackBusy else { return }
							feedbackBusy = true
							Task {
								defer { feedbackBusy = false }
								do {
									try await cloud.submitReport(category: "feedback", reason: "feedback", detail: text)
									feedbackNotice = L10n.MouliUI.feedbackSent
									feedbackDraft = ""
								} catch {
									feedbackNotice = error.localizedDescription
								}
							}
						}
						.disabled(feedbackBusy || feedbackDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
					}
				}
			}
			.presentationDetents([.medium])
		}
	}

	private func settingsRow(systemName: String, color: Color, title: String, value: String?) -> some View {
		HStack(spacing: 14) {
			SettingsIconBadge(systemName: systemName, color: color)
			Text(title)
				.foregroundStyle(Theme.ink)
			Spacer()
			if let value, !value.isEmpty {
				Text(value)
					.font(.subheadline)
					.foregroundStyle(Theme.dim)
					.lineLimit(1)
			}
		}
	}
}
