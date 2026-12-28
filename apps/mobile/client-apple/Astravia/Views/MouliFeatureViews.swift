import SwiftUI
import AstraviaKit

// MARK: - Automations

struct AutomationsView: View {
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var createOpen = false
	@State private var deleting: RemoteAutomationTask?

	private var supported: Bool { model.link.desktop?.automations == true }
	private var canManage: Bool { model.paired && model.online && supported }

	var body: some View {
		Group {
			if !model.paired || !model.online {
				featureNotice(
					symbol: "qrcode.viewfinder",
					message: L10n.MouliUI.automationsNotConnected,
					actionTitle: L10n.Cloud.drawerPairQR
				) { router.openPairing() }
			} else if !supported {
				featureNotice(symbol: "clock", message: L10n.MouliUI.automationsUnsupportedDesktop)
			} else if model.loadingAutomations && model.automations.isEmpty {
				ProgressView()
			} else if model.automations.isEmpty {
				featureNotice(
					symbol: "clock",
					message: L10n.MouliUI.automationsEmpty,
					hint: L10n.MouliUI.automationsEmptyHint,
					actionTitle: L10n.MouliUI.automationsNew
				) { createOpen = true }
			} else {
				List {
					ForEach(model.automations) { task in
						VStack(alignment: .leading, spacing: 8) {
							HStack {
								VStack(alignment: .leading, spacing: 2) {
									Text(task.name).font(.headline)
									let meta = [task.scheduleSummary, task.projectName].filter { !$0.isEmpty }.joined(separator: " · ")
									if !meta.isEmpty {
										Text(meta).font(.caption).foregroundStyle(Theme.dim)
									}
								}
								Spacer()
								Toggle("", isOn: Binding(
									get: { task.enabled },
									set: { next in Task { _ = await model.toggleAutomation(task.id, enabled: next) } }
								))
								.labelsHidden()
							}
							if !task.prompt.isEmpty {
								Text(task.prompt)
									.font(.subheadline)
									.foregroundStyle(Theme.dim)
									.lineLimit(2)
							}
							HStack {
								if task.running {
									Text(L10n.MouliUI.automationsRunning).font(.caption).foregroundStyle(Theme.blue)
								} else if let status = task.lastStatus, !status.isEmpty {
									Text(status).font(.caption).foregroundStyle(Theme.dim)
								}
								Spacer()
								Button {
									Task { _ = await model.runAutomation(task.id) }
								} label: {
									Label(L10n.MouliUI.automationsRunNow, systemImage: "play.fill")
										.font(.caption.weight(.medium))
								}
								.disabled(task.running)
							}
						}
						.padding(.vertical, 4)
						.swipeActions(edge: .trailing) {
							Button(L10n.Cloud.delete, role: .destructive) { deleting = task }
						}
					}
				}
				.listStyle(.insetGrouped)
				.refreshable { await model.refreshAutomations() }
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.automationsTitle)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			if canManage {
				ToolbarItem(placement: .topBarTrailing) {
					Button { createOpen = true } label: { Image(systemName: "plus") }
						.accessibilityLabel(L10n.MouliUI.automationsNew)
				}
			}
		}
		.task(id: canManage) {
			if canManage { await model.refreshAutomations() }
		}
		.sheet(isPresented: $createOpen) {
			CreateAutomationSheet { req in
				Task {
					if await model.createAutomation(req) { createOpen = false }
				}
			}
		}
		.alert(deleting?.name ?? "", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
			Button(L10n.Common.cancel, role: .cancel) { deleting = nil }
			Button(L10n.Cloud.delete, role: .destructive) {
				if let id = deleting?.id {
					Task { _ = await model.deleteAutomation(id) }
				}
				deleting = nil
			}
		} message: {
			Text(L10n.MouliUI.automationsDeleteConfirm)
		}
	}
}

private struct CreateAutomationSheet: View {
	@Environment(\.dismiss) private var dismiss
	@State private var name = ""
	@State private var prompt = ""
	@State private var scheduleKind = "daily"
	@State private var timeText = "09:00"
	@State private var intervalText = "60"

	var onCreate: (RemoteAutomationCreateRequest) -> Void

	var body: some View {
		NavigationStack {
			Form {
				Section {
					TextField(L10n.MouliUI.automationsNameLabel, text: $name)
					TextField(L10n.MouliUI.automationsPromptLabel, text: $prompt, axis: .vertical)
						.lineLimit(3...6)
				}
				Section {
					Picker("", selection: $scheduleKind) {
						Text(L10n.MouliUI.automationsScheduleDaily).tag("daily")
						Text(L10n.MouliUI.automationsScheduleWeekly).tag("weekly")
						Text(L10n.MouliUI.automationsScheduleInterval).tag("interval")
					}
					.pickerStyle(.segmented)
					if scheduleKind == "interval" {
						TextField(L10n.MouliUI.automationsIntervalLabel, text: $intervalText)
							.keyboardType(.numberPad)
					} else {
						TextField(L10n.MouliUI.automationsTimeLabel, text: $timeText)
					}
				}
			}
			.navigationTitle(L10n.MouliUI.automationsNew)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }
				}
				ToolbarItem(placement: .topBarTrailing) {
					Button(L10n.MouliUI.automationsCreateAction) {
						let parts = timeText.split(separator: ":")
						let hour = min(max(Int(parts.first ?? "") ?? 9, 0), 23)
						let minute = min(max(Int(parts.dropFirst().first ?? "") ?? 0, 0), 59)
						let every = min(max(Int(intervalText) ?? 60, 5), 7 * 24 * 60)
						onCreate(RemoteAutomationCreateRequest(
							name: name.trimmingCharacters(in: .whitespacesAndNewlines),
							prompt: prompt.trimmingCharacters(in: .whitespacesAndNewlines),
							scheduleKind: scheduleKind,
							hour: hour,
							minute: minute,
							weekdays: [1],
							everyMinutes: every
						))
					}
					.disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || prompt.trimmingCharacters(in: .whitespaces).isEmpty)
				}
			}
		}
	}
}

// MARK: - Abilities (Plugins & Skills)

struct AbilitiesView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var tab = 0
	@State private var filter = "all"
	@State private var query = ""

	private var filteredMarket: [CloudMarketSkill] {
		let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		return cloud.marketSkills.filter { item in
			let matchType = filter == "all" || item.type.lowercased() == filter
			let matchQ = q.isEmpty || item.name.lowercased().contains(q) || item.description.lowercased().contains(q)
			return matchType && matchQ
		}
	}

	private var computerSkills: [RemoteSkillOption] {
		let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		let all = model.skillCatalog(cwd: nil).options ?? []
		guard !q.isEmpty else { return all }
		return all.filter { $0.displayName.lowercased().contains(q) || $0.description.lowercased().contains(q) }
	}

	var body: some View {
		VStack(spacing: 10) {
			Picker("", selection: $tab) {
				Text(L10n.MouliUI.abilitiesTabMarket).tag(0)
				Text(L10n.MouliUI.abilitiesTabComputer).tag(1)
			}
			.pickerStyle(.segmented)
			.padding(.horizontal, 16)

			if tab == 0 {
				ScrollView(.horizontal, showsIndicators: false) {
					HStack(spacing: 8) {
						ForEach([
							("all", L10n.MouliUI.abilitiesFilterAll),
							("skill", L10n.MouliUI.abilitiesFilterSkill),
							("plugin", L10n.MouliUI.abilitiesFilterPlugin),
							("mcp", L10n.MouliUI.abilitiesFilterMcp),
							("bundle", L10n.MouliUI.abilitiesFilterBundle),
						], id: \.0) { key, title in
							Button {
								filter = key
							} label: {
								Text(title)
									.font(.caption.weight(.medium))
									.foregroundStyle(filter == key ? Theme.pillInk : Theme.ink)
									.padding(.horizontal, 14)
									.padding(.vertical, 7)
									.background(filter == key ? Theme.pill : Theme.card, in: .capsule)
							}
						}
					}
					.padding(.horizontal, 16)
				}
			}

			if tab == 0 {
				if filteredMarket.isEmpty {
					Spacer()
					Text(L10n.MouliUI.abilitiesEmpty).foregroundStyle(Theme.dim)
					Spacer()
				} else {
					List(filteredMarket) { item in
						HStack(spacing: 12) {
							SettingsIconBadge(systemName: "square.stack.3d.up", color: badgeColor(for: item.type), size: 36)
							VStack(alignment: .leading, spacing: 2) {
								Text(item.name).font(.headline).lineLimit(1)
								if !item.description.isEmpty {
									Text(item.description).font(.caption).foregroundStyle(Theme.dim).lineLimit(2)
								}
								let meta = [item.type.uppercased(), item.version.isEmpty ? nil : "v\(item.version)", item.author.isEmpty ? nil : item.author].compactMap { $0 }.joined(separator: " · ")
								Text(meta).font(.caption2).foregroundStyle(Theme.faint)
							}
							Spacer()
							Button(L10n.MouliUI.abilitiesUseNow) {
								cloud.setMode(.cloud, persist: true)
								cloud.newConversation()
								cloud.setDraftText(item.prompt.isEmpty ? item.description : item.prompt)
								router.showSettings = false
							}
							.buttonStyle(.borderedProminent)
							.controlSize(.small)
						}
						.padding(.vertical, 2)
					}
					.listStyle(.insetGrouped)
					.scrollContentBackground(.hidden)
				}
			} else if !model.paired {
				Spacer()
				Text(L10n.MouliUI.abilitiesComputerOffline).foregroundStyle(Theme.dim)
				Spacer()
			} else if computerSkills.isEmpty {
				Spacer()
				Text(L10n.MouliUI.abilitiesEmpty).foregroundStyle(Theme.dim)
				Spacer()
			} else {
				List(computerSkills) { skill in
					HStack(spacing: 12) {
						SettingsIconBadge(systemName: "wand.and.stars", color: MouliBadgeColors.blue, size: 36)
						VStack(alignment: .leading, spacing: 2) {
							Text(skill.displayName).font(.headline).lineLimit(1)
							if !skill.description.isEmpty {
								Text(skill.description).font(.caption).foregroundStyle(Theme.dim).lineLimit(2)
							}
						}
						Spacer()
					}
				}
				.listStyle(.insetGrouped)
				.scrollContentBackground(.hidden)
			}
		}
		.searchable(text: $query, prompt: L10n.MouliUI.abilitiesSearchHint)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.abilitiesTitle)
		.navigationBarTitleDisplayMode(.inline)
		.task(id: tab) {
			if tab == 1 && model.paired && model.online {
				await model.loadSkills(cwd: nil)
			}
		}
	}

	private func badgeColor(for type: String) -> Color {
		switch type {
		case "plugin": MouliBadgeColors.violet
		case "mcp": MouliBadgeColors.teal
		case "bundle": MouliBadgeColors.orange
		default: MouliBadgeColors.blue
		}
	}
}

// MARK: - Memory

struct MemoryView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@State private var cloudDraft = ""
	@State private var desktopDraft = ""
	@State private var scope = "user"
	@State private var notice: String?

	private var defaultProjectCwd: String? {
		model.projects.first { !$0.isConversation }?.cwd
	}

	var body: some View {
		Form {
			if let notice {
				Section {
					Text(notice).font(.footnote).foregroundStyle(Theme.green)
				}
			}

			Section(L10n.MouliUI.memoryCloudSection) {
				Toggle(isOn: Binding(
					get: { cloud.cloudMemoryEnabled },
					set: { cloud.setCloudMemoryEnabled($0) }
				)) {
					Text(L10n.MouliUI.memoryCloudEnable)
				}
				Text(L10n.MouliUI.memoryCloudHint)
					.font(.caption)
					.foregroundStyle(Theme.dim)
				TextEditor(text: $cloudDraft)
					.frame(minHeight: 110)
				Button(L10n.Common.save) {
					cloud.setCloudMemoryText(cloudDraft.trimmingCharacters(in: .whitespacesAndNewlines))
					notice = L10n.MouliUI.memorySaved
				}
				.frame(maxWidth: .infinity)
			}

			Section(L10n.MouliUI.memoryDesktopSection) {
				if !model.paired || !model.online || model.link.desktop?.memory != true {
					Text(L10n.MouliUI.memoryDesktopOffline)
						.font(.subheadline)
						.foregroundStyle(Theme.dim)
				} else {
					if defaultProjectCwd != nil {
						Picker("", selection: $scope) {
							Text(L10n.MouliUI.memoryScopeUser).tag("user")
							Text(L10n.MouliUI.memoryScopeProject).tag("project")
						}
						.pickerStyle(.segmented)
					}
					TextEditor(text: $desktopDraft)
						.frame(minHeight: 130)
					Button(L10n.Common.save) {
						let cwd = scope == "project" ? defaultProjectCwd : nil
						Task {
							let ok = await model.saveMemory(scope: scope, content: desktopDraft, cwd: cwd)
							notice = ok ? L10n.MouliUI.memorySaved : L10n.MouliUI.memorySaveFailed
						}
					}
					.frame(maxWidth: .infinity)
				}
			}
		}
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.memoryTitle)
		.navigationBarTitleDisplayMode(.inline)
		.onAppear {
			cloudDraft = cloud.cloudMemoryText
		}
		.task(id: model.online) {
			if model.paired && model.online && model.link.desktop?.memory == true {
				await model.loadMemory(cwd: defaultProjectCwd)
				syncDesktopDraft()
			}
		}
		.onChange(of: scope) { _, _ in syncDesktopDraft() }
		.onChange(of: model.memory) { _, _ in syncDesktopDraft() }
	}

	private func syncDesktopDraft() {
		desktopDraft = scope == "project" ? (model.memory?.project?.content ?? "") : (model.memory?.user.content ?? "")
	}
}

// MARK: - Global Search

struct GlobalSearchView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(AppModel.self) private var model
	@Environment(Router.self) private var router
	@State private var query = ""
	@State private var tab = 0

	var body: some View {
		let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
		let cloudHits = (tab == 0 || tab == 1) && !q.isEmpty
			? cloud.conversations.filter { $0.title.lowercased().contains(q) || $0.lastMessagePreview.lowercased().contains(q) }
			: []
		let desktopHits = (tab == 0 || tab == 2) && !q.isEmpty
			? model.sessions.filter { $0.title.lowercased().contains(q) || ($0.preview ?? "").lowercased().contains(q) || $0.projectName.lowercased().contains(q) }
			: []
		let projectHits = (tab == 0 || tab == 3) && !q.isEmpty
			? model.projects.filter { !$0.isConversation && ($0.name.lowercased().contains(q) || $0.cwd.lowercased().contains(q)) }
			: []

		VStack(spacing: 10) {
			Picker("", selection: $tab) {
				Text(L10n.MouliUI.searchTabAll).tag(0)
				Text(L10n.MouliUI.searchTabCloud).tag(1)
				Text(L10n.MouliUI.searchTabComputer).tag(2)
				Text(L10n.MouliUI.searchTabProjects).tag(3)
			}
			.pickerStyle(.segmented)
			.padding(.horizontal, 16)

			if q.isEmpty {
				Spacer()
				Text(L10n.MouliUI.searchEmptyPrompt)
					.font(.subheadline)
					.foregroundStyle(Theme.dim)
					.multilineTextAlignment(.center)
					.padding(.horizontal, 32)
				Spacer()
			} else if cloudHits.isEmpty && desktopHits.isEmpty && projectHits.isEmpty {
				Spacer()
				Text(L10n.MouliUI.searchNoResults).foregroundStyle(Theme.dim)
				Spacer()
			} else {
				List {
					if !cloudHits.isEmpty {
						Section(L10n.MouliUI.searchTabCloud) {
							ForEach(cloudHits) { conv in
								Button {
									cloud.setMode(.cloud, persist: true)
									cloud.selectConversation(conv.id)
									router.showSettings = false
								} label: {
									HStack(spacing: 12) {
										SettingsIconBadge(systemName: "bubble.left", color: MouliBadgeColors.blue, size: 32)
										VStack(alignment: .leading, spacing: 2) {
											Text(conv.title.isEmpty ? L10n.Cloud.untitled : conv.title).foregroundStyle(Theme.ink).lineLimit(1)
											if !conv.lastMessagePreview.isEmpty {
												Text(conv.lastMessagePreview).font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
											}
										}
									}
								}
							}
						}
					}
					if !desktopHits.isEmpty {
						Section(L10n.MouliUI.searchTabComputer) {
							ForEach(desktopHits) { session in
								Button {
									cloud.setMode(.computer, persist: true)
									router.showSettings = false
									router.show(session.id)
								} label: {
									HStack(spacing: 12) {
										SettingsIconBadge(systemName: "desktopcomputer", color: MouliBadgeColors.teal, size: 32)
										VStack(alignment: .leading, spacing: 2) {
											Text(session.title.isEmpty ? (session.preview ?? "") : session.title).foregroundStyle(Theme.ink).lineLimit(1)
											Text(session.projectName).font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
										}
									}
								}
							}
						}
					}
					if !projectHits.isEmpty {
						Section(L10n.MouliUI.searchTabProjects) {
							ForEach(projectHits, id: \.cwd) { proj in
								NavigationLink {
									ProjectView(cwd: proj.cwd)
								} label: {
									HStack(spacing: 12) {
										SettingsIconBadge(systemName: "folder", color: MouliBadgeColors.orange, size: 32)
										VStack(alignment: .leading, spacing: 2) {
											Text(proj.name).lineLimit(1)
											Text(proj.cwd).font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
										}
									}
								}
							}
						}
					}
				}
				.listStyle(.insetGrouped)
				.scrollContentBackground(.hidden)
			}
		}
		.searchable(text: $query, prompt: L10n.MouliUI.searchPlaceholder)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.searchTitle)
		.navigationBarTitleDisplayMode(.inline)
	}
}

// MARK: - Appearance & Font Size

struct AppearanceSettingsView: View {
	@Environment(CloudChatModel.self) private var cloud

	var body: some View {
		let factor = cloud.textScale.factor
		Form {
			Section(L10n.MouliUI.appearancePreviewHeader) {
				VStack(spacing: 12) {
					HStack {
						Spacer()
						Text(L10n.MouliUI.appearancePreviewUser)
							.font(.system(size: 15 * factor))
							.foregroundStyle(.white)
							.padding(.horizontal, 14)
							.padding(.vertical, 10)
							.background(Theme.userBubble, in: .rect(cornerRadius: 18))
					}
					HStack(alignment: .top, spacing: 10) {
						MouliBrandAvatar(size: 28, showBackdrop: true)
						Text(L10n.MouliUI.appearancePreviewAssistant)
							.font(.system(size: 15 * factor))
							.foregroundStyle(Theme.ink)
							.padding(.horizontal, 14)
							.padding(.vertical, 10)
							.background(Theme.card2, in: .rect(cornerRadius: 18))
						Spacer(minLength: 0)
					}
				}
				.padding(.vertical, 6)
			}

			Section(L10n.MouliUI.appearanceFontSize) {
				Picker("", selection: Binding(
					get: { cloud.textScale },
					set: { cloud.setTextScale($0) }
				)) {
					Text(L10n.MouliUI.appearanceFontSmall).tag(ChatTextScale.small)
					Text(L10n.MouliUI.appearanceFontStandard).tag(ChatTextScale.standard)
					Text(L10n.MouliUI.appearanceFontLarge).tag(ChatTextScale.large)
					Text(L10n.MouliUI.appearanceFontXLarge).tag(ChatTextScale.extraLarge)
				}
				.pickerStyle(.segmented)
			}

			Section(L10n.MouliUI.appearanceTitle) {
				Picker("", selection: Binding(
					get: { cloud.themeMode },
					set: { cloud.setThemeMode($0) }
				)) {
					Text(L10n.MouliUI.appearanceThemeSystem).tag(AppThemeMode.system)
					Text(L10n.MouliUI.appearanceThemeLight).tag(AppThemeMode.light)
					Text(L10n.MouliUI.appearanceThemeDark).tag(AppThemeMode.dark)
				}
				.pickerStyle(.segmented)
			}
		}
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.appearanceTitle)
		.navigationBarTitleDisplayMode(.inline)
	}
}

// MARK: - Voice & Read Aloud

struct VoiceSettingsView: View {
	@Environment(CloudChatModel.self) private var cloud

	var body: some View {
		let playing = ReadAloud.shared.turnId == "voice.sample"
		Form {
			Section {
				Toggle(L10n.MouliUI.voiceAutoRead, isOn: Binding(
					get: { cloud.voiceAutoRead },
					set: { cloud.setVoiceAutoRead($0) }
				))
				Text(L10n.MouliUI.voiceAutoReadHint)
					.font(.caption)
					.foregroundStyle(Theme.dim)
			}

			Section(L10n.MouliUI.voiceRateHeader) {
				Picker("", selection: Binding(
					get: { cloud.voiceRate },
					set: { cloud.setVoiceRate($0) }
				)) {
					Text("0.8x").tag(Float(0.8))
					Text("1.0x").tag(Float(1.0))
					Text("1.2x").tag(Float(1.2))
					Text("1.4x").tag(Float(1.4))
				}
				.pickerStyle(.segmented)

				Button {
					ReadAloud.shared.toggle(turnId: "voice.sample", markdown: L10n.MouliUI.voiceSampleText)
				} label: {
					HStack {
						Spacer()
						Label(playing ? L10n.MouliUI.voiceTestStop : L10n.MouliUI.voiceTestButton, systemImage: playing ? "stop.fill" : "speaker.wave.2.fill")
						Spacer()
					}
				}
			}
		}
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.voiceTitle)
		.navigationBarTitleDisplayMode(.inline)
		.onDisappear { ReadAloud.shared.stop() }
	}
}

// MARK: - Computer & Remote Control

struct ComputerSettingsView: View {
	@Environment(AppModel.self) private var model
	@Environment(CloudChatModel.self) private var cloud
	@Environment(Router.self) private var router
	@State private var confirmUnpair = false

	var body: some View {
		List {
			Section {
				if let desktop = model.desktop, model.paired {
					VStack(spacing: 10) {
						SettingsIconBadge(systemName: "desktopcomputer", color: model.online ? MouliBadgeColors.green : MouliBadgeColors.blue, size: 54)
						Text(desktop.desktopName).font(.title3.weight(.semibold))
						Text(linkSummary)
							.font(.subheadline)
							.foregroundStyle(model.online ? Theme.green : Theme.dim)
					}
					.frame(maxWidth: .infinity)
					.padding(.vertical, 8)
					if model.online {
						LabeledContent(L10n.Settings.latency, value: latency)
						LabeledContent(L10n.Settings.load, value: load)
					}
					Button { router.openRemote() } label: {
						Label(L10n.Remote.title, systemImage: "display")
					}
					Button(L10n.Settings.rescan) { router.openPairing() }
				} else {
					Button { router.openPairing() } label: {
						Label(L10n.Settings.scanToConnect, systemImage: "qrcode.viewfinder")
					}
				}
			}

			if cloud.authenticated && !cloud.onlineDesktops.isEmpty {
				Section(L10n.Cloud.settingsComputersHeader) {
					ForEach(cloud.onlineDesktops) { desktop in
						HStack {
							VStack(alignment: .leading, spacing: 2) {
								Text(desktop.deviceName)
								if !desktop.osLabel.isEmpty {
									Text(desktop.osLabel).font(.caption).foregroundStyle(Theme.dim)
								}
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

			if model.paired {
				Section {
					Button(L10n.Settings.unpair, role: .destructive) { confirmUnpair = true }
						.frame(maxWidth: .infinity)
				} footer: {
					Text(L10n.Settings.unpairHint)
				}
			}
		}
		.listStyle(.insetGrouped)
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings.ignoresSafeArea())
		.navigationTitle(L10n.MouliUI.computerSettingsTitle)
		.navigationBarTitleDisplayMode(.inline)
		.alert(L10n.Settings.unpair, isPresented: $confirmUnpair) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Settings.unpair, role: .destructive) { model.unpair() }
		} message: {
			Text(L10n.Settings.unpairConfirm)
		}
	}

	private var linkSummary: String {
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

private func featureNotice(
	symbol: String,
	message: String,
	hint: String? = nil,
	actionTitle: String? = nil,
	action: (() -> Void)? = nil
) -> some View {
	VStack(spacing: 12) {
		Image(systemName: symbol)
			.font(.system(size: 36))
			.foregroundStyle(Theme.dim)
		Text(message)
			.font(.headline)
			.multilineTextAlignment(.center)
		if let hint {
			Text(hint)
				.font(.subheadline)
				.foregroundStyle(Theme.dim)
				.multilineTextAlignment(.center)
		}
		if let actionTitle, let action {
			Button(actionTitle, action: action)
				.buttonStyle(.borderedProminent)
				.padding(.top, 4)
		}
	}
	.padding(28)
	.background(Theme.card, in: .rect(cornerRadius: 22))
	.padding(24)
}
