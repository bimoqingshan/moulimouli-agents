import SwiftUI
import AstraviaKit

private enum DrawerRecentFilter: CaseIterable {
	case all, cloud, computer
}

private enum DrawerRecentItem: Identifiable {
	case cloud(CloudConversationSummary)
	case desktop(RemoteSessionSummary)

	var id: String {
		switch self {
		case let .cloud(conv): "c:\(conv.id)"
		case let .desktop(session): "d:\(session.id)"
		}
	}

	var title: String {
		switch self {
		case let .cloud(conv): conv.title
		case let .desktop(session): session.title.isEmpty ? (session.preview ?? "") : session.title
		}
	}

	var pinned: Bool {
		switch self {
		case let .cloud(conv): conv.pinned
		case let .desktop(session): session.pinned
		}
	}

	var updatedAt: Double {
		switch self {
		case let .cloud(conv): Double(conv.updatedAt)
		case let .desktop(session): session.updatedAt
		}
	}
}

/// Clean unified layered drawer fusing cloud conversations and paired computer navigation.
struct CloudDrawerView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var deleting: CloudConversationSummary?
	@State private var renaming: CloudConversationSummary?
	@State private var renameDraft = ""
	@State private var moreExpanded = false
	@State private var filter: DrawerRecentFilter = .all

	private var unreadAnnouncements: Int {
		cloud.announcements.filter { !$0.read }.count
	}

	private var recentItems: [DrawerRecentItem] {
		var items: [DrawerRecentItem] = []
		if filter != .computer {
			items += cloud.conversations.map(DrawerRecentItem.cloud)
		}
		if filter != .cloud {
			items += model.sessions.map(DrawerRecentItem.desktop)
		}
		return items.sorted { a, b in
			if a.pinned != b.pinned { return a.pinned && !b.pinned }
			return a.updatedAt > b.updatedAt
		}
	}

	var body: some View {
		VStack(spacing: 0) {
			// Minimal top header: Mascot mark + Brand + online dot + search icon
			HStack(spacing: 8) {
				MouliMascotMark(size: 24)
				Text(L10n.appName)
					.font(.system(size: 21, weight: .heavy))
					.tracking(-0.4)
					.foregroundStyle(Theme.ink)
				if model.paired && model.online {
					Circle()
						.fill(Theme.green)
						.frame(width: 8, height: 8)
				}
				Spacer()
				Button {
					router.closeDrawer()
					router.openFeature(.globalSearch)
				} label: {
					Image(systemName: "magnifyingglass")
						.font(.system(size: 19, weight: .medium))
						.foregroundStyle(Theme.ink)
				}
				.accessibilityLabel(L10n.MouliUI.searchTitle)
			}
			.padding(.horizontal, 20)
			.padding(.top, 12)
			.padding(.bottom, 10)

			ScrollView {
				LazyVStack(alignment: .leading, spacing: 2) {
					navRow(
						selected: cloud.mode == .cloud,
						label: L10n.MouliUI.drawerMainChat
					) {
						MouliBrandAvatar(size: 24, showBackdrop: true)
					} action: {
						cloud.setMode(.cloud, persist: true)
						router.closeDrawer()
					}

					navRow(selected: false, label: L10n.MouliUI.drawerNewChat) {
						Image(systemName: "bubble.left")
							.font(.system(size: 18, weight: .medium))
					} action: {
						cloud.setMode(.cloud, persist: true)
						cloud.newConversation()
						router.closeDrawer()
					}

					navRow(
						selected: cloud.mode == .computer,
						label: L10n.MouliUI.drawerComputerWorkspace,
						trailing: model.paired ? model.desktop?.desktopName : nil,
						trailingColor: model.online ? Theme.green : Theme.dim
					) {
						Image(systemName: "square.and.pencil")
							.font(.system(size: 18, weight: .medium))
					} action: {
						cloud.setMode(.computer, persist: model.paired)
						if model.paired { router.startNewSession() }
						router.closeDrawer()
					}

					navRow(selected: false, label: L10n.MouliUI.drawerAutomations) {
						Image(systemName: "clock")
							.font(.system(size: 18, weight: .medium))
					} action: {
						router.closeDrawer()
						router.openFeature(.automations)
					}

					navRow(selected: false, label: L10n.MouliUI.drawerAbilities) {
						Image(systemName: "square.stack.3d.up")
							.font(.system(size: 18, weight: .medium))
					} action: {
						router.closeDrawer()
						router.openFeature(.abilities)
					}

					navRow(selected: false, label: L10n.MouliUI.drawerMemory) {
						Image(systemName: "brain")
							.font(.system(size: 18, weight: .medium))
					} action: {
						router.closeDrawer()
						router.openFeature(.memory)
					}

					navRow(selected: false, label: moreExpanded ? L10n.MouliUI.drawerLess : L10n.MouliUI.drawerMore) {
						Image(systemName: moreExpanded ? "chevron.up" : "ellipsis")
							.font(.system(size: 18, weight: .medium))
					} action: {
						withAnimation(.snappy) { moreExpanded.toggle() }
					}

					if moreExpanded {
						VStack(alignment: .leading, spacing: 2) {
							if model.paired {
								subRow(symbol: "rectangle.grid.2x2", label: L10n.MouliUI.drawerTaskBoard) {
									router.closeDrawer()
									router.openBoard()
								}
								subRow(symbol: "display", label: L10n.MouliUI.drawerRemoteDesktop) {
									router.closeDrawer()
									router.openRemote()
								}
							}
							if !cloud.onlineDesktops.isEmpty {
								Text(L10n.Cloud.drawerComputers)
									.font(.caption)
									.foregroundStyle(Theme.dim)
									.padding(.horizontal, 12)
									.padding(.top, 6)
								ForEach(cloud.onlineDesktops) { desktop in
									HStack(spacing: 8) {
										Image(systemName: "laptopcomputer")
											.font(.caption)
											.foregroundStyle(Theme.dim)
										Text(desktop.deviceName)
											.font(.subheadline)
											.lineLimit(1)
										Spacer()
										if cloud.pairingDesktopId == desktop.deviceId {
											ProgressView().controlSize(.mini)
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
											.font(.caption.weight(.medium))
											.foregroundStyle(Theme.blue)
										}
									}
									.padding(.horizontal, 12)
									.padding(.vertical, 6)
								}
							}
						}
						.padding(.leading, 14)
						.padding(.bottom, 4)
					}

					Divider()
						.padding(.horizontal, 8)
						.padding(.vertical, 10)

					// Recent section header
					HStack {
						Text(L10n.MouliUI.drawerRecent)
							.font(.caption)
							.foregroundStyle(Theme.dim)
						Spacer()
						Menu {
							Button(L10n.MouliUI.drawerFilterAll) { filter = .all }
							Button(L10n.MouliUI.drawerFilterCloud) { filter = .cloud }
							Button(L10n.MouliUI.drawerFilterComputer) { filter = .computer }
						} label: {
							Image(systemName: "ellipsis")
								.font(.subheadline)
								.foregroundStyle(Theme.dim)
								.padding(.horizontal, 6)
								.padding(.vertical, 4)
						}
					}
					.padding(.horizontal, 12)
					.padding(.bottom, 4)

					if recentItems.isEmpty {
						Text(L10n.Cloud.emptyHistory)
							.font(.subheadline)
							.foregroundStyle(Theme.dim)
							.padding(.horizontal, 12)
							.padding(.vertical, 10)
					} else {
						ForEach(recentItems) { item in
							let isSelected: Bool = {
								if case let .cloud(conv) = item {
									return cloud.mode == .cloud && conv.id == cloud.activeConversationId
								}
								return false
							}()
							Button {
								switch item {
								case let .cloud(conv):
									cloud.setMode(.cloud, persist: true)
									cloud.selectConversation(conv.id)
									router.closeDrawer()
								case let .desktop(session):
									cloud.setMode(.computer, persist: true)
									router.show(session.id)
								}
							} label: {
								HStack(spacing: 8) {
									if item.pinned {
										Image(systemName: "pin.fill")
											.font(.system(size: 11))
											.foregroundStyle(Theme.blue)
									} else if case .desktop = item {
										Image(systemName: "laptopcomputer")
											.font(.system(size: 12))
											.foregroundStyle(Theme.dim)
									}
									Text(item.title.isEmpty ? L10n.Cloud.untitled : item.title)
										.font(.system(size: 15.5, weight: isSelected ? .semibold : .regular))
										.foregroundStyle(Theme.ink)
										.lineLimit(1)
									Spacer(minLength: 0)
								}
								.padding(.horizontal, 12)
								.padding(.vertical, 11)
								.background(isSelected ? Theme.card2 : Color.clear, in: .rect(cornerRadius: 12))
							}
							.buttonStyle(.plain)
							.contextMenu {
								if case let .cloud(conv) = item {
									Button(L10n.Cloud.rename, systemImage: "pencil") {
										renaming = conv
										renameDraft = conv.title
									}
									Button(conv.pinned ? L10n.Cloud.unpin : L10n.Cloud.pin, systemImage: "pin") {
										cloud.pinConversation(conv.id, pinned: !conv.pinned)
									}
									Button(L10n.Cloud.delete, systemImage: "trash", role: .destructive) {
										deleting = conv
									}
								}
							}
						}
					}
				}
				.padding(.horizontal, 12)
				.padding(.bottom, 16)
			}
			.refreshable { cloud.refreshWorkspace() }

			Divider()
			// Fixed bottom bar: Avatar + Username > | Scan  Bell(dot)  Settings
			HStack(spacing: 4) {
				Button {
					router.closeDrawer()
					if cloud.authenticated {
						router.openFeature(.account)
					} else {
						router.showCloudAuth = true
					}
				} label: {
					HStack(spacing: 10) {
						let name = cloud.authenticated ? (cloud.user?.displayName ?? "") : ""
						UserAvatarCircle(name: name, size: 34)
						Text(name.isEmpty ? L10n.MouliUI.drawerSignIn : name)
							.font(.subheadline.weight(.medium))
							.foregroundStyle(Theme.ink)
							.lineLimit(1)
						Image(systemName: "chevron.right")
							.font(.caption.weight(.semibold))
							.foregroundStyle(Theme.dim)
					}
					.frame(maxWidth: .infinity, alignment: .leading)
				}
				.buttonStyle(.plain)

				Button {
					router.closeDrawer()
					router.openPairing()
				} label: {
					Image(systemName: "qrcode.viewfinder")
						.font(.system(size: 19))
						.foregroundStyle(Theme.ink)
						.frame(width: 38, height: 38)
				}

				Button {
					router.closeDrawer()
					if cloud.authenticated {
						router.openFeature(.account)
					} else {
						router.showCloudAuth = true
					}
				} label: {
					ZStack(alignment: .topTrailing) {
						Image(systemName: "bell")
							.font(.system(size: 19))
							.foregroundStyle(Theme.ink)
							.frame(width: 38, height: 38)
						if unreadAnnouncements > 0 {
							Circle()
								.fill(Theme.red)
								.frame(width: 8, height: 8)
								.offset(x: -7, y: 7)
						}
					}
				}

				Button {
					router.closeDrawer()
					router.openSettings()
				} label: {
					Image(systemName: "gearshape")
						.font(.system(size: 19))
						.foregroundStyle(Theme.ink)
						.frame(width: 38, height: 38)
				}
			}
			.padding(.horizontal, 16)
			.padding(.vertical, 10)
		}
		.background(Theme.sidebar.ignoresSafeArea())
		.alert(L10n.Cloud.renameTitle, isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
			TextField(L10n.Cloud.titleLabel, text: $renameDraft)
			Button(L10n.Common.cancel, role: .cancel) { renaming = nil }
			Button(L10n.Cloud.save) {
				if let id = renaming?.id { cloud.renameConversation(id, title: renameDraft) }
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
	}

	private func navRow<Leading: View>(
		selected: Bool,
		label: String,
		trailing: String? = nil,
		trailingColor: Color = Theme.dim,
		@ViewBuilder leading: () -> Leading,
		action: @escaping () -> Void
	) -> some View {
		Button(action: action) {
			HStack(spacing: 12) {
				leading()
					.frame(width: 26, height: 26)
					.foregroundStyle(Theme.ink)
				Text(label)
					.font(.system(size: 16, weight: selected ? .semibold : .medium))
					.foregroundStyle(Theme.ink)
					.lineLimit(1)
				Spacer()
				if let trailing, !trailing.isEmpty {
					Text(trailing)
						.font(.caption)
						.foregroundStyle(trailingColor)
						.lineLimit(1)
				}
			}
			.padding(.horizontal, 12)
			.padding(.vertical, 11)
			.background(selected ? Theme.card2 : Color.clear, in: .rect(cornerRadius: 14))
		}
		.buttonStyle(.plain)
	}

	private func subRow(symbol: String, label: String, action: @escaping () -> Void) -> some View {
		Button(action: action) {
			HStack(spacing: 10) {
				Image(systemName: symbol)
					.font(.subheadline)
					.foregroundStyle(Theme.dim)
					.frame(width: 22)
				Text(label)
					.font(.subheadline)
					.foregroundStyle(Theme.ink)
				Spacer()
			}
			.padding(.horizontal, 12)
			.padding(.vertical, 8)
		}
		.buttonStyle(.plain)
	}
}
