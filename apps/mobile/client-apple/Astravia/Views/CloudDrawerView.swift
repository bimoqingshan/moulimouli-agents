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

	var waiting: Bool {
		if case let .desktop(session) = self { return session.status == .waitingInput }
		return false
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
	@State private var moving: CloudConversationSummary?
	@State private var renameDraft = ""
	@State private var renamingDesktop: RemoteSessionSummary?
	@State private var desktopRenameDraft = ""
	@State private var deletingDesktop: RemoteSessionSummary?
	@State private var scheduling: RemoteSessionSummary?
	@State private var creatingSpace = false
	@State private var newSpaceName = ""
	@State private var renamingSpace: RemoteSpace?
	@State private var renameSpaceDraft = ""
	@State private var deletingSpace: RemoteSpace?
	@State private var moreExpanded = false
	@State private var filter: DrawerRecentFilter = .all
	@State private var selectedSpaceId: String?

	private var unreadAnnouncements: Int {
		cloud.announcements.filter { !$0.read }.count
	}

	private var recentItems: [DrawerRecentItem] {
		var items: [DrawerRecentItem] = []
		if filter != .computer {
			items += cloud.conversations.map(DrawerRecentItem.cloud)
		}
		if filter != .cloud {
			let desktopSessions = selectedSpaceId.map { spaceId in
				model.sessions.filter { $0.spaceId == spaceId }
			} ?? model.sessions
			items += desktopSessions.map(DrawerRecentItem.desktop)
		}
		return items.sorted { a, b in
			if a.waiting != b.waiting { return a.waiting }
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
				.accessibilityIdentifier("drawer.search")
			}
			.padding(.horizontal, 20)
			.padding(.top, 12)
			.padding(.bottom, 10)

			ScrollView {
				LazyVStack(alignment: .leading, spacing: 2) {
					let unreadRuns = cloud.scheduleUnread.values.reduce(0, +)
					navRow(
						selected: cloud.mode == .cloud,
						label: L10n.MouliUI.drawerMainChat,
						trailing: unreadRuns > 0 ? "\(L10n.CloudSchedules.unread) \(unreadRuns)" : nil,
						trailingColor: Theme.blue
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

					CloudWorkspaceSelector {
						cloud.setMode(.cloud)
						filter = .cloud
					}
					.id(cloud.accountSession)

					navRow(
						selected: cloud.mode == .computer,
						label: L10n.MouliUI.drawerComputerWorkspace,
						trailing: model.paired ? model.desktop?.desktopName : nil,
						trailingColor: model.online ? Theme.green : Theme.dim
					) {
						Image(systemName: "square.and.pencil")
							.font(.system(size: 18, weight: .medium))
					} action: {
						if model.paired { router.openComputerWorkspace() } else { cloud.setMode(.computer, persist: false) }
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

					navRow(selected: false, label: L10n.MouliUI.drawerResources) {
						Image(systemName: "tray.full")
							.font(.system(size: 18, weight: .medium))
					} action: {
						router.closeDrawer()
						router.openFeature(.resources)
					}

					navRow(selected: false, label: L10n.MouliUI.drawerKnowledge) {
						Image(systemName: "books.vertical")
							.font(.system(size: 18, weight: .medium))
					} action: {
						router.closeDrawer()
						router.openFeature(.knowledge)
					}

					navRow(selected: false, label: L10n.MouliUI.drawerTeams) {
						Image(systemName: "person.3")
							.font(.system(size: 18, weight: .medium))
					} action: {
						router.closeDrawer()
						router.openFeature(.teams)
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
								if model.link.desktop?.approvals != nil {
									subRow(symbol: "checkmark.shield", label: L10n.Approvals.title) {
										router.closeDrawer()
										router.openApprovals()
									}
								}
								subRow(symbol: "display", label: L10n.MouliUI.drawerRemoteDesktop) {
									router.closeDrawer()
									router.openRemote()
								}
								if model.link.desktop?.projectManagement != nil {
									subRow(symbol: "folder", label: L10n.ProjectTools.title) {
										router.closeDrawer()
										router.openFeature(.projectManagement)
									}
									.accessibilityIdentifier("projects.open")
								}
								subRow(symbol: "checklist", label: L10n.MouliUI.drawerBatchTasks) {
									router.closeDrawer()
									router.openFeature(.batchTasks)
								}
								subRow(symbol: "archivebox", label: L10n.MouliUI.drawerArchived) {
									router.closeDrawer()
									router.openFeature(.archivedSessions)
								}
								if model.link.desktop?.workspaceAdmin == true {
									HStack {
										Text(L10n.MouliUI.spaceManage)
											.font(.caption)
											.foregroundStyle(Theme.dim)
										Spacer()
										Button {
											newSpaceName = ""
											creatingSpace = true
										} label: {
											Image(systemName: "plus.circle")
												.font(.subheadline)
												.foregroundStyle(Theme.blue)
										}
									}
									.padding(.horizontal, 12)
									.padding(.top, 6)
									ForEach(model.spaces) { space in
										let isSelectedSpace = selectedSpaceId == space.id
										subRow(symbol: isSelectedSpace ? "folder.fill" : "folder", label: space.name) {
											selectedSpaceId = isSelectedSpace ? nil : space.id
											filter = .computer
										}
										.background(isSelectedSpace ? Theme.card2 : Color.clear, in: .rect(cornerRadius: 10))
										.contextMenu {
											Button(L10n.MouliUI.spaceRename, systemImage: "pencil") {
												renamingSpace = space
												renameSpaceDraft = space.name
											}
											Button(L10n.MouliUI.spaceDelete, systemImage: "trash", role: .destructive) {
												deletingSpace = space
											}
										}
									}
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
														if await model.pairWithCode(uri) { router.startNewSession() }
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

					if let activeSpaceId = selectedSpaceId,
					   let activeSpace = model.spaces.first(where: { $0.id == activeSpaceId })
					{
						Button {
							selectedSpaceId = nil
						} label: {
							HStack(spacing: 6) {
								Image(systemName: "folder.fill").font(.caption2)
								Text(activeSpace.name).font(.caption.weight(.medium))
								Image(systemName: "xmark.circle.fill").font(.caption2)
							}
							.foregroundStyle(Theme.blue)
							.padding(.horizontal, 10)
							.padding(.vertical, 4)
							.background(Theme.card2, in: .capsule)
						}
						.buttonStyle(.plain)
						.padding(.horizontal, 12)
						.padding(.bottom, 4)
					}
					recentRows
				}
				.padding(.horizontal, 12)
				.padding(.bottom, 16)
			}
			.accessibilityIdentifier("drawer.scroll")
			.refreshable {
				cloud.refreshWorkspace()
				if model.online { await model.refreshSessions(reloadOlder: true) }
			}
			.sheet(item: $moving) { chat in CloudMoveSheet(chat: chat) }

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
				.accessibilityLabel(L10n.Settings.title)
				.accessibilityIdentifier("drawer.settings")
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
		.sessionAutomationEditor($scheduling, model: model)
		.alert(L10n.Session.renameTitle, isPresented: Binding(get: { renamingDesktop != nil }, set: { if !$0 { renamingDesktop = nil } })) {
			TextField(L10n.Session.renameTitle, text: $desktopRenameDraft)
			Button(L10n.Common.cancel, role: .cancel) { renamingDesktop = nil }
			Button(L10n.Common.save) {
				if let id = renamingDesktop?.id {
					let next = desktopRenameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
					if !next.isEmpty { Task { await model.rename(id, to: next) } }
				}
				renamingDesktop = nil
			}
		}
		.alert(L10n.Cloud.delete, isPresented: Binding(get: { deletingDesktop != nil }, set: { if !$0 { deletingDesktop = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingDesktop = nil }
			Button(L10n.Cloud.delete, role: .destructive) {
				if let id = deletingDesktop?.id { Task { await model.deleteSession(id) } }
				deletingDesktop = nil
			}
		} message: {
			Text(L10n.Cloud.deleteConfirm)
		}
		.alert(L10n.MouliUI.spaceCreate, isPresented: $creatingSpace) {
			TextField(L10n.MouliUI.spaceNameLabel, text: $newSpaceName)
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Common.save) {
				let name = newSpaceName.trimmingCharacters(in: .whitespacesAndNewlines)
				if !name.isEmpty { Task { _ = await model.createSpace(name: name) } }
			}
		}
		.alert(L10n.MouliUI.spaceRename, isPresented: Binding(get: { renamingSpace != nil }, set: { if !$0 { renamingSpace = nil } })) {
			TextField(L10n.MouliUI.spaceNameLabel, text: $renameSpaceDraft)
			Button(L10n.Common.cancel, role: .cancel) { renamingSpace = nil }
			Button(L10n.Common.save) {
				if let id = renamingSpace?.id {
					let name = renameSpaceDraft.trimmingCharacters(in: .whitespacesAndNewlines)
					if !name.isEmpty { Task { _ = await model.renameSpace(id: id, name: name) } }
				}
				renamingSpace = nil
			}
		}
		.alert(deletingSpace?.name ?? "", isPresented: Binding(get: { deletingSpace != nil }, set: { if !$0 { deletingSpace = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deletingSpace = nil }
			Button(L10n.MouliUI.spaceDelete, role: .destructive) {
				if let id = deletingSpace?.id { Task { _ = await model.deleteSpace(id: id) } }
				deletingSpace = nil
			}
		} message: {
			Text(L10n.MouliUI.spaceDeleteConfirm)
		}
	}

	@ViewBuilder
	private var recentRows: some View {
		let items = recentItems
		if items.isEmpty && (filter == .computer || (!cloud.loadingConversations && !cloud.conversationListFailed)) {
			Text(L10n.Cloud.emptyHistory)
				.font(.subheadline)
				.foregroundStyle(Theme.dim)
				.padding(.horizontal, 12)
				.padding(.vertical, 10)
		} else {
			ForEach(items) { item in
				let isSelected: Bool = {
					if case let .cloud(conv) = item {
						return cloud.mode == .cloud && conv.id == cloud.activeConversationId
					}
					if case let .desktop(session) = item, cloud.mode == .computer, case let .session(id) = router.slot {
						return session.id == model.resolve(id)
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
						VStack(alignment: .leading, spacing: 3) {
							Text(item.title.isEmpty ? L10n.Cloud.untitled : item.title)
								.font(.system(size: 15.5, weight: isSelected ? .semibold : .regular))
								.foregroundStyle(Theme.ink)
								.lineLimit(1)
							if case let .desktop(session) = item { SessionWorktreeLabel(session: session) }
							if case let .cloud(chat) = item, let name = cloud.workspace(chat.workspaceId)?.name {
								Label(name, systemImage: "folder").lineLimit(1).font(.caption).foregroundStyle(Theme.dim)
							}
						}
						Spacer(minLength: 0)
						if case let .desktop(session) = item, session.pendingPlanReview == true {
							Label(L10n.MouliUI.reviewPlan, systemImage: "list.clipboard")
								.font(.caption.weight(.semibold))
								.foregroundStyle(.orange)
						}
					}
					.padding(.horizontal, 12)
					.padding(.vertical, 11)
					.background(isSelected ? Theme.card2 : Color.clear, in: .rect(cornerRadius: 12))
				}
				.buttonStyle(.plain)
				.accessibilityIdentifier("drawer.session.\(item.id)")
				.contextMenu {
					if case let .cloud(conv) = item {
						Button(L10n.Cloud.rename, systemImage: "pencil") {
							renaming = conv
							renameDraft = conv.title
						}
						Button(conv.pinned ? L10n.Cloud.unpin : L10n.Cloud.pin, systemImage: "pin") {
							cloud.pinConversation(conv.id, pinned: !conv.pinned)
						}
						if let items = cloud.workspaces, !items.isEmpty || conv.workspaceId != nil {
							Button(L10n.CloudWorkspace.move, systemImage: "folder") { moving = conv }
								.disabled(!cloud.canMove(conv))
						}
						Button(L10n.Cloud.delete, systemImage: "trash", role: .destructive) {
							deleting = conv
						}
					} else if case let .desktop(session) = item {
						Button(L10n.Session.rename, systemImage: "pencil") {
							renamingDesktop = session
							desktopRenameDraft = session.title
						}
						.disabled(!model.online)
						Button(session.pinned ? L10n.Session.unpin : L10n.Session.pin, systemImage: session.pinned ? "pin.slash" : "pin") {
							Task { await model.setPinned(session.id, !session.pinned) }
						}
						.disabled(!model.online)
						SessionAutomationButton(chat: session, selection: $scheduling)
						if model.link.desktop?.workspaceAdmin == true {
							if !model.spaces.isEmpty {
								Menu(L10n.MouliUI.spaceMoveTo) {
									Button(L10n.MouliUI.spaceMain) {
										Task { _ = await model.moveSessionToSpace(session.id, spaceId: nil) }
									}
									ForEach(model.spaces) { space in
										Button(space.name) {
											Task { _ = await model.moveSessionToSpace(session.id, spaceId: space.id) }
										}
									}
								}
							}
							Button(L10n.MouliUI.archivedAction, systemImage: "archivebox") {
								Task { _ = await model.archiveSession(session.id, archived: true) }
							}
						}
						Button(L10n.Cloud.delete, systemImage: "trash", role: .destructive) {
							deletingDesktop = session
						}
						.disabled(!model.online)
					}
				}
			}
		}
		if filter != .computer {
			if cloud.loadingConversations { ProgressView().frame(maxWidth: .infinity).padding() }
			else if cloud.conversationListFailed {
				Text(L10n.CloudWorkspace.loadFailed).font(.footnote).foregroundStyle(Theme.red).padding(.horizontal, 12)
				Button(L10n.Common.retry) { cloud.refreshConversations() }.padding(.horizontal, 12)
			} else if cloud.hasMoreConversations {
				Button(L10n.CloudWorkspace.more) { cloud.loadMoreConversations() }
					.frame(maxWidth: .infinity, minHeight: 44)
					.accessibilityIdentifier("cloud.workspace.more")
			}
		}
		if filter != .cloud { MoreDesktopSessionsButton() }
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
