import SwiftUI
import AstraviaKit

/// Settings as a sheet on wide iPad windows, matching `TaskBoardSheet`.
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

struct SettingsView: View {
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(Router.self) private var router
	@State private var confirmUnpair = false

	var body: some View {
		List {
			accountSection
			Section(L10n.Cloud.settingsAgentTitle) {
				NavigationLink {
					CloudAgentSettingsView()
				} label: {
					Label {
						VStack(alignment: .leading, spacing: 2) {
							Text(L10n.Cloud.settingsAgentTitle)
							Text(L10n.Cloud.settingsAgentSubtitle)
								.font(.caption)
								.foregroundStyle(.secondary)
						}
					} icon: {
						Image(systemName: "sparkles")
					}
				}
				.accessibilityIdentifier("settings.cloudAgent")
			}
			computerSection
			if !model.paired && cloud.authenticated && !cloud.onlineDesktops.isEmpty {
				Section(L10n.Cloud.settingsComputersHeader) {
					ForEach(cloud.onlineDesktops) { desktop in
						HStack {
							Label {
								VStack(alignment: .leading, spacing: 2) {
									Text(desktop.deviceName)
									if !desktop.osLabel.isEmpty {
										Text(desktop.osLabel).font(.caption).foregroundStyle(.secondary)
									}
								}
							} icon: {
								Image(systemName: "laptopcomputer")
							}
							Spacer()
							if cloud.pairingDesktopId == desktop.deviceId {
								ProgressView().controlSize(.small)
							} else {
								Button(L10n.Cloud.drawerConnect) {
									Task {
										if let uri = await cloud.pairWithOnlineDesktop(desktop.deviceId) {
											cloud.setMode(.computer, persist: true)
											_ = await model.pairWithCode(uri)
										}
									}
								}
								.buttonStyle(.bordered)
								.controlSize(.small)
							}
						}
					}
				}
			}

			Section(L10n.Cloud.settingsGeneralHeader) {
				Toggle(L10n.Settings.liveThinking, isOn: Binding(
					get: { model.preferences.liveThinking },
					set: { value in model.setPreferences { $0.liveThinking = value } }
				))
				Toggle(L10n.Settings.haptics, isOn: Binding(
					get: { model.preferences.haptics },
					set: { value in model.setPreferences { $0.haptics = value } }
				))
			}
			.tint(Theme.switchOn)

			if model.paired {
				Section {
					Button(L10n.Settings.unpair, role: .destructive) { confirmUnpair = true }
						.frame(maxWidth: .infinity)
						.accessibilityIdentifier("settings.unpair")
				} footer: {
					Text(L10n.Settings.unpairHint)
				}
			}
		}
		.navigationTitle(L10n.Settings.title)
		.navigationBarTitleDisplayMode(.large)
		.alert(L10n.Settings.unpair, isPresented: $confirmUnpair) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Settings.unpair, role: .destructive) { model.unpair() }
		} message: {
			Text(L10n.Settings.unpairConfirm)
		}
	}

	@ViewBuilder
	private var accountSection: some View {
		Section(L10n.Cloud.accountSection) {
			if cloud.authenticated, let user = cloud.user {
				NavigationLink {
					AccountSettingsView()
				} label: {
					Label {
						VStack(alignment: .leading, spacing: 2) {
							Text("\(user.displayName) · \(L10n.Cloud.settingsAccountTitle)")
							Text(cloud.subscription?.tierName.isEmpty == false ? (cloud.subscription?.tierName ?? "") : L10n.Cloud.settingsAccountSubtitle)
								.font(.caption)
								.foregroundStyle(.secondary)
						}
					} icon: {
						Image(systemName: "person.crop.circle")
					}
				}
				.accessibilityIdentifier("settings.account")
			} else {
				Button {
					router.showCloudAuth = true
				} label: {
					Label(L10n.Cloud.accountSignInCta, systemImage: "person.crop.circle")
				}
				.foregroundStyle(Theme.ink)
				.accessibilityIdentifier("settings.cloudSignIn")
			}
		}
	}

	@ViewBuilder
	private var computerSection: some View {
		Section {
			if let desktop = model.desktop {
				HStack(spacing: 14) {
					Image(systemName: "laptopcomputer")
						.font(.system(size: 26, weight: .medium))
						.foregroundStyle(Theme.pillInk)
						.frame(width: 56, height: 56)
						.background(Theme.pill.gradient, in: .rect(cornerRadius: 14))
					VStack(alignment: .leading, spacing: 2) {
						Text(desktop.desktopName)
							.font(.title3.weight(.semibold))
							.lineLimit(1)
						Text(linkLine)
							.font(.subheadline)
							.foregroundStyle(.secondary)
					}
				}
				.padding(.vertical, 4)
				.accessibilityElement(children: .combine)
				.accessibilityIdentifier("settings.computer")
				if model.online {
					LabeledContent(L10n.Settings.latency, value: latency)
					LabeledContent(L10n.Settings.load, value: load)
				}
				Button { router.openRemote() } label: {
					Label(L10n.Remote.title, systemImage: "display")
				}
				.foregroundStyle(Theme.ink)
				.accessibilityIdentifier("settings.remote")
				Button(L10n.Settings.rescan) { router.openPairing() }
					.foregroundStyle(Theme.ink)
					.accessibilityIdentifier("settings.rescan")
			} else {
				Button { router.openPairing() } label: {
					Label(L10n.Settings.scanToConnect, systemImage: "qrcode.viewfinder")
				}
				.foregroundStyle(Theme.ink)
				.accessibilityIdentifier("settings.scan")
			}
		}
	}

	private var linkLine: String {
		switch LinkIndicator(model.link) {
		case .online:
			guard let channel = model.link.channel else { return L10n.Common.online }
			return "\(L10n.Common.online) · \(channel.label)"
		case .connecting: return L10n.Link.connecting
		case let .reconnecting(attempt): return L10n.Link.reconnecting(attempt)
		case .offline: return L10n.Common.offline
		}
	}

	private var latency: String {
		guard let rtt = model.link.rttMs, rtt > 0 else { return "—" }
		return L10n.Link.latency(Int(rtt.rounded()))
	}

	private var load: String {
		let running = Int(model.link.desktop?.runningSessionCount ?? 0)
		return running > 0 ? L10n.Settings.loadValue(running) : L10n.Settings.loadIdle
	}
}
