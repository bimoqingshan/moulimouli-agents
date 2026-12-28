import SwiftUI
import AstraviaKit

struct CloudDrawerView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@Environment(\.homeBeside) private var homeBeside
	@State private var deleting: CloudConversationSummary?
	@State private var confirmSignOut = false

	var body: some View {
		VStack(spacing: 0) {
			HStack {
				Image("AstraviaMark")
					.resizable()
					.scaledToFit()
					.frame(width: 24, height: 24)
					.accessibilityHidden(true)
				Text(L10n.appName)
					.font(.title3.bold())
					.foregroundStyle(Theme.ink)
				Spacer()
				if !homeBeside {
					GlassCircleButton(symbol: "xmark", size: 40, label: L10n.Common.close, identifier: "cloud.drawer.close") {
						router.closeDrawer()
					}
				}
			}
			.padding(.horizontal, 16)
			.padding(.vertical, 8)

			Picker("", selection: Binding(
				get: { cloud.mode },
				set: { next in
					cloud.setMode(next)
					router.closeDrawer()
				}
			)) {
				Text(L10n.Cloud.modeCloud).tag(AppMode.cloud)
				Text(L10n.Cloud.modeComputer).tag(AppMode.computer)
			}
			.pickerStyle(.segmented)
			.padding(.horizontal, 16)
			.padding(.bottom, 10)

			List {
				Section {
					Button {
						cloud.newConversation()
						router.closeDrawer()
					} label: {
						Label(L10n.Cloud.newChat, systemImage: "square.and.pencil")
							.foregroundStyle(Theme.ink)
					}
				}

				Section(L10n.Cloud.drawerHistory) {
					if cloud.conversations.isEmpty {
						Text(L10n.Cloud.emptyHistory)
							.font(.subheadline)
							.foregroundStyle(.secondary)
					} else {
						ForEach(cloud.conversations) { conv in
							Button {
								cloud.selectConversation(conv.id)
								router.closeDrawer()
							} label: {
								VStack(alignment: .leading, spacing: 2) {
									HStack(spacing: 4) {
										if conv.pinned {
											Image(systemName: "pin.fill")
												.font(.caption2)
												.foregroundStyle(Theme.blue)
										}
										Text(conv.title.isEmpty ? L10n.Cloud.untitled : conv.title)
											.foregroundStyle(Theme.ink)
											.fontWeight(conv.id == cloud.activeConversationId ? .semibold : .regular)
											.lineLimit(1)
									}
									if !conv.lastMessagePreview.isEmpty {
										Text(conv.lastMessagePreview)
											.font(.caption)
											.foregroundStyle(.secondary)
											.lineLimit(1)
									}
								}
							}
							.swipeActions(edge: .trailing) {
								Button(L10n.Cloud.delete, role: .destructive) {
									deleting = conv
								}
								Button(conv.pinned ? L10n.Cloud.unpin : L10n.Cloud.pin) {
									cloud.pinConversation(conv.id, pinned: !conv.pinned)
								}
								.tint(Theme.blue)
							}
						}
					}
				}

				Section {
					if cloud.onlineDesktops.isEmpty {
						Text(L10n.Cloud.drawerNoComputers)
							.font(.subheadline)
							.foregroundStyle(.secondary)
					} else {
						ForEach(cloud.onlineDesktops) { desktop in
							HStack(spacing: 10) {
								Image(systemName: "laptopcomputer")
									.foregroundStyle(Theme.ink)
								VStack(alignment: .leading, spacing: 2) {
									Text(desktop.deviceName).lineLimit(1)
									let details = [
										desktop.osLabel.isEmpty ? nil : desktop.osLabel,
										desktop.runningSessions > 0 ? L10n.Cloud.drawerSessionsRunning(desktop.runningSessions) : nil,
									].compactMap { $0 }.joined(separator: " · ")
									if !details.isEmpty {
										Text(details).font(.caption).foregroundStyle(.secondary)
									}
								}
								Spacer()
								if cloud.pairingDesktopId == desktop.deviceId {
									ProgressView().controlSize(.small)
								} else {
									Button(L10n.Cloud.drawerConnect) {
										Task {
											if let uri = await cloud.pairWithOnlineDesktop(desktop.deviceId) {
												cloud.setMode(.computer)
												router.closeDrawer()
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
					Button {
						router.closeDrawer()
						router.openPairing()
					} label: {
						Label(L10n.Cloud.drawerPairQR, systemImage: "qrcode.viewfinder")
							.foregroundStyle(Theme.ink)
					}
				} header: {
					Text(L10n.Cloud.drawerComputers)
				}
			}
			.listStyle(.insetGrouped)
			.scrollContentBackground(.hidden)
			.refreshable { cloud.refreshWorkspace() }

			Divider()
			HStack {
				VStack(alignment: .leading, spacing: 2) {
					Text(cloud.user?.displayName ?? "")
						.font(.subheadline.weight(.semibold))
						.lineLimit(1)
					if let sub = cloud.subscription {
						let quota: String = {
							if let win = sub.windows.first, win.limit > 0 {
								return "\(sub.tierName) · \(L10n.Cloud.drawerQuotaRemaining("\(win.remaining)"))"
							}
							return sub.tierName
						}()
						if !quota.isEmpty {
							Text(quota)
								.font(.caption)
								.foregroundStyle(.secondary)
								.lineLimit(1)
						}
					}
				}
				Spacer()
				Button {
					confirmSignOut = true
				} label: {
					Image(systemName: "rectangle.portrait.and.arrow.right")
						.foregroundStyle(Theme.ink)
				}
				.accessibilityLabel(L10n.Cloud.authSignOut)
			}
			.padding(.horizontal, 16)
			.padding(.vertical, 12)
		}
		.background((homeBeside ? Theme.sidebar : Theme.page).ignoresSafeArea())
		.alert(L10n.Cloud.delete, isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deleting = nil }
			Button(L10n.Cloud.delete, role: .destructive) {
				if let id = deleting?.id { cloud.deleteConversation(id) }
				deleting = nil
			}
		} message: {
			Text(L10n.Cloud.deleteConfirm)
		}
		.alert(L10n.Cloud.authSignOut, isPresented: $confirmSignOut) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Cloud.authSignOut, role: .destructive) {
				cloud.signOut()
				router.closeDrawer()
			}
		} message: {
			Text(L10n.Cloud.authSignOutConfirm)
		}
	}
}
