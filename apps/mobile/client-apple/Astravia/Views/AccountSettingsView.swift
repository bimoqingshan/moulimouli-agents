import SwiftUI
import UIKit
import AstraviaKit

struct AccountSettingsView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.dismiss) private var dismiss
	@Environment(\.openURL) private var openURL

	@State private var redeemInput = ""
	@State private var redeemBusy = false
	@State private var statusNotice: String?
	@State private var statusError: String?
	@State private var editNicknameOpen = false
	@State private var nicknameDraft = ""
	@State private var changePasswordOpen = false
	@State private var oldPassword = ""
	@State private var newPassword = ""
	@State private var confirmPassword = ""
	@State private var confirmSignOut = false
	@State private var deleteAccountOpen = false
	@State private var deletePassword = ""
	@State private var deleteBusy = false
	@State private var deleteError: String?

	var body: some View {
		List {
			if let statusNotice, !statusNotice.isEmpty {
				Section {
					Text(statusNotice).font(.footnote).foregroundStyle(Theme.green)
				}
			}
			if let statusError, !statusError.isEmpty {
				Section {
					Text(statusError).font(.footnote).foregroundStyle(Theme.red)
				}
			}

			Section(L10n.Cloud.accountProfileHeader) {
				LabeledContent(L10n.Cloud.accountNickname, value: cloud.user?.displayName ?? "")
				LabeledContent(L10n.Cloud.accountUsername, value: cloud.user?.username ?? "")
				if let email = cloud.user?.email, !email.isEmpty {
					LabeledContent(L10n.Cloud.accountEmail, value: email)
				}
				Button(L10n.Cloud.accountEditNickname) {
					nicknameDraft = cloud.user?.displayName ?? ""
					editNicknameOpen = true
				}
				.foregroundStyle(Theme.ink)
			}

			Section(L10n.Cloud.accountSubscriptionHeader) {
				if let sub = cloud.subscription, sub.active || !sub.windows.isEmpty {
					HStack {
						Text(sub.tierName.isEmpty ? sub.badgeText : sub.tierName)
							.font(.headline)
						Spacer()
						if !sub.badgeText.isEmpty {
							Pill(text: sub.badgeText, tone: .green)
						}
					}
					if let win = sub.windows.first, win.limit > 0 {
						VStack(alignment: .leading, spacing: 6) {
							ProgressView(value: Double(min(win.consumed, win.limit)), total: Double(win.limit))
							HStack {
								Text(L10n.Cloud.accountQuotaUsed(sub.currency.formatQuota(win.consumed), sub.currency.formatQuota(win.limit)))
								Spacer()
								Text(L10n.Cloud.drawerQuotaRemaining(sub.currency.formatQuota(win.remaining)))
							}
							.font(.caption)
							.foregroundStyle(.secondary)
							if sub.tierId != "wallet", !win.resetAt.isEmpty {
								Text(L10n.Cloud.accountResetAt(String(win.resetAt.prefix(10))))
									.font(.caption2)
									.foregroundStyle(.secondary)
							}
						}
					}
					if let exp = sub.expiresAt, !exp.isEmpty {
						LabeledContent(L10n.Cloud.accountExpiresAt(String(exp.prefix(10))), value: "")
					}
				} else {
					Text(L10n.Cloud.accountNoSubscription)
						.foregroundStyle(.secondary)
				}

				Button {
					statusError = nil
					Task {
						do {
							if let url = try await cloud.createWebHandoffUrl(next: "/wallet") {
								openURL(url)
							}
						} catch {
							statusError = error.localizedDescription
						}
					}
				} label: {
					Label(L10n.Cloud.accountOpenWallet, systemImage: "wallet.bifold")
				}
				.foregroundStyle(Theme.ink)
			}

			Section(L10n.Cloud.accountRedeemHeader) {
				HStack {
					TextField(L10n.Cloud.accountRedeemHint, text: $redeemInput)
						.autocorrectionDisabled()
						.textInputAutocapitalization(.characters)
					if redeemBusy {
						ProgressView().controlSize(.small)
					} else {
						Button(L10n.Cloud.accountRedeemAction) {
							let code = redeemInput.trimmingCharacters(in: .whitespacesAndNewlines)
							guard !code.isEmpty else { return }
							redeemBusy = true
							statusError = nil
							statusNotice = nil
							Task {
								defer { redeemBusy = false }
								do {
									let result = try await cloud.redeemCode(code)
									redeemInput = ""
									statusNotice = L10n.Cloud.accountRedeemSuccess(result.currency.formatQuota(result.quotaTokens))
								} catch {
									statusError = error.localizedDescription
								}
							}
						}
						.disabled(redeemInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
					}
				}
			}

			Section(L10n.Cloud.accountUsageHeader) {
				Picker("", selection: Binding(
					get: { cloud.usageDays },
					set: { cloud.refreshUsage(days: $0) }
				)) {
					Text(L10n.Cloud.accountUsage7d).tag(7)
					Text(L10n.Cloud.accountUsage30d).tag(30)
				}
				.pickerStyle(.segmented)
				.listRowBackground(Color.clear)
				.listRowInsets(EdgeInsets())

				if let series = cloud.usageSeries, !series.points.isEmpty {
					HStack {
						metric(L10n.Cloud.accountUsageRequests, "\(series.totalRequests)")
						Spacer()
						metric(L10n.Cloud.accountUsageTokens, compactCount(series.totalTokens))
						Spacer()
						metric(L10n.Cloud.accountUsageCredits, series.currency.formatUsdCost(series.totalCredits))
					}
					.padding(.vertical, 4)

					let maxVal = max(1.0, series.points.map { $0.tokens > 0 ? Double($0.tokens) : $0.credits }.max() ?? 1.0)
					HStack(alignment: .bottom, spacing: 3) {
						ForEach(series.points) { point in
							let v = point.tokens > 0 ? Double(point.tokens) : point.credits
							RoundedRectangle(cornerRadius: 2)
								.fill(Theme.pill)
								.frame(maxWidth: .infinity)
								.frame(height: max(4, CGFloat(v / maxVal) * 56))
						}
					}
					.frame(height: 60)
					.padding(.vertical, 4)
				} else if cloud.loadingUsage {
					ProgressView()
				} else {
					Text(L10n.Cloud.accountUsageEmpty)
						.font(.footnote)
						.foregroundStyle(.secondary)
				}
			}

			Section(L10n.Cloud.accountSecurityHeader) {
				Button {
					oldPassword = ""
					newPassword = ""
					confirmPassword = ""
					changePasswordOpen = true
				} label: {
					Label(L10n.Cloud.accountChangePassword, systemImage: "lock")
				}
				.foregroundStyle(Theme.ink)
			}

			Section(L10n.Cloud.accountAnnouncementsHeader) {
				if cloud.announcements.isEmpty {
					Text(L10n.Cloud.accountNoAnnouncements)
						.font(.footnote)
						.foregroundStyle(.secondary)
				} else {
					ForEach(cloud.announcements) { item in
						DisclosureGroup {
							Text(item.content)
								.font(.footnote)
								.foregroundStyle(.secondary)
								.padding(.top, 4)
								.onAppear {
									if !item.read { cloud.markAnnouncementRead(item.id) }
								}
						} label: {
							HStack {
								Text(item.title).font(.subheadline.weight(.medium))
								Spacer()
								if !item.createdAt.isEmpty {
									Text(String(item.createdAt.prefix(10)))
										.font(.caption2)
										.foregroundStyle(.secondary)
								}
							}
						}
					}
				}
			}

			Section {
				Button(L10n.Cloud.authSignOut, role: .destructive) { confirmSignOut = true }
					.frame(maxWidth: .infinity)
			}

			Section {
				Button(L10n.MouliUI.accountDeleteAction, role: .destructive) {
					deletePassword = ""
					deleteError = nil
					deleteAccountOpen = true
				}
				.frame(maxWidth: .infinity)
			}
		}
		.navigationTitle(L10n.Cloud.settingsAccountTitle)
		.navigationBarTitleDisplayMode(.inline)
		.task {
			if cloud.authenticated {
				cloud.refreshUsage()
				cloud.refreshAnnouncements()
			}
		}
		.alert(L10n.Cloud.accountEditNickname, isPresented: $editNicknameOpen) {
			TextField(L10n.Cloud.accountNickname, text: $nicknameDraft)
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Cloud.save) {
				let next = nicknameDraft.trimmingCharacters(in: .whitespacesAndNewlines)
				guard !next.isEmpty else { return }
				Task {
					do {
						_ = try await cloud.updateNickname(next)
						statusError = nil
						statusNotice = L10n.Cloud.accountNicknameSaved
					} catch {
						statusError = error.localizedDescription
					}
				}
			}
		}
		.sheet(isPresented: $changePasswordOpen) {
			NavigationStack {
				Form {
					SecureField(L10n.Cloud.accountOldPassword, text: $oldPassword)
					SecureField(L10n.Cloud.accountNewPassword, text: $newPassword)
					SecureField(L10n.Cloud.accountConfirmPassword, text: $confirmPassword)
				}
				.navigationTitle(L10n.Cloud.accountChangePassword)
				.navigationBarTitleDisplayMode(.inline)
				.toolbar {
					ToolbarItem(placement: .topBarLeading) {
						Button(L10n.Common.cancel) { changePasswordOpen = false }
					}
					ToolbarItem(placement: .topBarTrailing) {
						Button(L10n.Cloud.save) {
							guard newPassword.count >= 8 else {
								statusError = L10n.Cloud.authPasswordShort
								changePasswordOpen = false
								return
							}
							guard newPassword == confirmPassword else {
								statusError = L10n.Cloud.accountPasswordMismatch
								changePasswordOpen = false
								return
							}
							Task {
								do {
									try await cloud.changePassword(oldPassword: oldPassword, newPassword: newPassword)
									statusError = nil
									statusNotice = L10n.Cloud.accountPasswordUpdated
								} catch {
									statusError = error.localizedDescription
								}
								changePasswordOpen = false
							}
						}
						.disabled(oldPassword.isEmpty || newPassword.isEmpty)
					}
				}
			}
			.presentationDetents([.medium])
		}
		.alert(L10n.Cloud.authSignOut, isPresented: $confirmSignOut) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.Cloud.authSignOut, role: .destructive) {
				cloud.signOut()
				dismiss()
			}
		} message: {
			Text(L10n.Cloud.authSignOutConfirm)
		}
		.sheet(isPresented: $deleteAccountOpen) {
			NavigationStack {
				Form {
					Section {
						Text(L10n.MouliUI.accountDeleteMessage)
							.font(.subheadline)
							.foregroundStyle(.secondary)
					}
					Section {
						SecureField(L10n.MouliUI.accountDeletePasswordHint, text: $deletePassword)
							.textContentType(.password)
					}
					if let deleteError, !deleteError.isEmpty {
						Section {
							Text(deleteError)
								.font(.footnote)
								.foregroundStyle(Theme.red)
						}
					}
					Section {
						Button(role: .destructive) {
							deleteBusy = true
							deleteError = nil
							Task {
								defer { deleteBusy = false }
								do {
									try await cloud.deleteAccount(password: deletePassword)
									deleteAccountOpen = false
									dismiss()
								} catch {
									deleteError = error.localizedDescription
								}
							}
						} label: {
							HStack {
								Spacer()
								if deleteBusy {
									ProgressView()
								} else {
									Text(L10n.MouliUI.accountDeleteConfirm)
								}
								Spacer()
							}
						}
						.disabled(deleteBusy)
					}
				}
				.navigationTitle(L10n.MouliUI.accountDeleteTitle)
				.navigationBarTitleDisplayMode(.inline)
				.toolbar {
					ToolbarItem(placement: .topBarLeading) {
						Button(L10n.Common.cancel) { deleteAccountOpen = false }
					}
				}
			}
			.presentationDetents([.medium])
		}
	}

	private func metric(_ label: String, _ value: String) -> some View {
		VStack(alignment: .leading, spacing: 2) {
			Text(value).font(.headline)
			Text(label).font(.caption).foregroundStyle(.secondary)
		}
	}

	private func compactCount(_ value: Int64) -> String {
		if value >= 1_000_000 { return String(format: "%.1fM", Double(value) / 1_000_000.0) }
		if value >= 1_000 { return String(format: "%.1fK", Double(value) / 1_000.0) }
		return "\(value)"
	}
}
