import SwiftUI
import AstraviaKit

struct CloudDrawerView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@Environment(\.homeBeside) private var homeBeside
	@State private var deleting: CloudConversationSummary?
	@State private var renaming: CloudConversationSummary?
	@State private var renameDraft = ""
	@State private var searchQuery = ""
	@State private var confirmSignOut = false

	private var filteredConversations: [CloudConversationSummary] {
		let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		guard !q.isEmpty else { return cloud.conversations }
		return cloud.conversations.filter {
			$0.title.lowercased().contains(q) || $0.lastMessagePreview.lowercased().contains(q)
		}
	}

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
					cloud.setMode(next, persist: next == .cloud || model.paired)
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
					TextField(L10n.Cloud.searchHint, text: $searchQuery)
						.textFieldStyle(.plain)
					if filteredConversations.isEmpty {
						Text(searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? L10n.Cloud.emptyHistory : L10n.Cloud.noSearchResults)
							.font(.subheadline)
							.foregroundStyle(.secondary)
					} else {
						ForEach(filteredConversations) { conv in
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
								Button(L10n.Cloud.rename) {
									renaming = conv
									renameDraft = conv.title
								}
								.tint(.orange)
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
					HStack {
						Text(L10n.Cloud.drawerComputers)
						Spacer()
						Button {
							cloud.refreshOnlineDesktops()
						} label: {
							Image(systemName: "arrow.clockwise")
								.font(.caption)
						}
						.accessibilityLabel(L10n.Cloud.drawerRefresh)
					}
				}
			}
			.listStyle(.insetGrouped)
			.scrollContentBackground(.hidden)
			.refreshable { cloud.refreshWorkspace() }

			Divider()
			HStack(spacing: 12) {
				Button {
					router.closeDrawer()
					router.showSettings = true
				} label: {
					VStack(alignment: .leading, spacing: 2) {
						Text(cloud.user?.displayName ?? "")
							.font(.subheadline.weight(.semibold))
							.foregroundStyle(Theme.ink)
							.lineLimit(1)
						if let sub = cloud.subscription {
							let quota: String = {
								if let win = sub.windows.first, win.limit > 0 {
									return "\(sub.tierName) · \(L10n.Cloud.drawerQuotaRemaining(sub.currency.formatQuota(win.remaining)))"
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
					.frame(maxWidth: .infinity, alignment: .leading)
				}
				.buttonStyle(.plain)
				Button {
					router.closeDrawer()
					router.showSettings = true
				} label: {
					Image(systemName: "gearshape")
						.foregroundStyle(Theme.ink)
				}
				.accessibilityLabel(L10n.Cloud.drawerSettings)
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
		.alert(L10n.Cloud.renameTitle, isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
			TextField(L10n.Cloud.titleLabel, text: $renameDraft)
			Button(L10n.Common.cancel, role: .cancel) { renaming = nil }
			Button(L10n.Cloud.save) {
				if let id = renaming?.id {
					cloud.renameConversation(id, title: renameDraft)
				}
				renaming = nil
			}
		}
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
