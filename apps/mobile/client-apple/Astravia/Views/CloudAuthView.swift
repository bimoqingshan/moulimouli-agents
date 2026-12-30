import SwiftUI
import AstraviaKit

struct CloudAuthView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.dismiss) private var dismiss

	private enum AuthTab: Hashable { case login, register }
	private enum AuthStage: Hashable { case hero, credentials }

	@Environment(\.openURL) private var openURL
	@State private var stage: AuthStage = .hero
	@State private var tab: AuthTab = .login
	@State private var username = ""
	@State private var password = ""
	@State private var nickname = ""
	@State private var serverUrl = ""
	@State private var showServer = false
	@State private var agreedTerms = false
	@State private var twoFactorChallenge: String?
	@State private var twoFactorCode = ""
	@State private var busy = false
	@State private var errorMessage: String?
	@State private var webAuth = WebAuthSession()

	var onAuthenticated: () -> Void

	var body: some View {
		VStack(spacing: 0) {
			// Minimal top bar
			ZStack {
				if stage == .credentials || twoFactorChallenge != nil {
					HStack {
						Button {
							if twoFactorChallenge != nil {
								twoFactorChallenge = nil
							} else {
								stage = .hero
							}
							errorMessage = nil
						} label: {
							Image(systemName: "chevron.left")
								.font(.system(size: 16, weight: .semibold))
								.foregroundStyle(Theme.ink)
								.frame(width: 36, height: 36)
								.background(Theme.card2, in: .circle)
						}
						Spacer()
					}
				}
				Text(headerTitle)
					.font(.subheadline)
					.foregroundStyle(Theme.ink.opacity(0.72))
				HStack {
					Spacer()
					Button {
						dismiss()
					} label: {
						Image(systemName: "xmark")
							.font(.system(size: 15, weight: .semibold))
							.foregroundStyle(Theme.ink)
							.frame(width: 36, height: 36)
							.background(Theme.card2, in: .circle)
					}
					.accessibilityIdentifier("cloud.auth.close")
				}
			}
			.padding(.horizontal, 16)
			.padding(.top, 14)
			.padding(.bottom, 8)

			if stage == .hero && twoFactorChallenge == nil {
				heroContent
			} else {
				credentialsForm
			}

			// Bottom terms & server help footer
			VStack(spacing: 6) {
				HStack(spacing: 6) {
					Button {
						agreedTerms.toggle()
						if agreedTerms && errorMessage == L10n.MouliUI.authTermsRequired {
							errorMessage = nil
						}
					} label: {
						ZStack {
							Circle()
								.fill(agreedTerms ? Theme.ink : Theme.card2)
								.frame(width: 18, height: 18)
							if agreedTerms {
								Image(systemName: "checkmark")
									.font(.system(size: 10, weight: .bold))
									.foregroundStyle(Theme.page)
							}
						}
					}
					.buttonStyle(.plain)
					.accessibilityLabel(L10n.MouliUI.authTermsPrefix)

					HStack(spacing: 0) {
						Text(L10n.MouliUI.authTermsPrefix)
							.foregroundStyle(Theme.dim)
						Button(L10n.MouliUI.authTermsUserAgreement) {
							openLegalPage("/user-agreement")
						}
						.buttonStyle(.plain)
						.foregroundStyle(Theme.blue)
						.fontWeight(.medium)
						Text(L10n.MouliUI.authTermsAnd)
							.foregroundStyle(Theme.dim)
						Button(L10n.MouliUI.authTermsPrivacyPolicy) {
							openLegalPage("/privacy-policy")
						}
						.buttonStyle(.plain)
						.foregroundStyle(Theme.blue)
						.fontWeight(.medium)
					}
					.font(.caption)
				}

				Button {
					showServer.toggle()
					if showServer { stage = .credentials }
				} label: {
					Text(L10n.MouliUI.authHelpServer)
						.font(.caption)
						.foregroundStyle(Theme.blue)
				}
			}
			.padding(.horizontal, 24)
			.padding(.vertical, 14)
		}
		.background(Theme.page.ignoresSafeArea())
		.onAppear { serverUrl = cloud.serverUrl }
		.onDisappear { webAuth.cancel() }
	}

	private var heroContent: some View {
		ScrollView {
			VStack(spacing: 0) {
				Spacer(minLength: 64)
				MouliDynamicLogo(iconHeight: 60, wordmarkSize: 36)
				Text(L10n.MouliUI.authHeroGreeting)
					.font(.system(size: 18, weight: .medium))
					.foregroundStyle(Theme.ink.opacity(0.78))
					.multilineTextAlignment(.center)
					.padding(.top, 18)

				VStack(spacing: 14) {
					Button {
						startQuickAuth()
					} label: {
						HStack {
							Image(systemName: "safari")
								.font(.system(size: 18, weight: .medium))
							Text(L10n.MouliUI.authQuickLoginCta)
								.font(.system(size: 16, weight: .semibold))
								.frame(maxWidth: .infinity)
								.padding(.trailing, 18)
						}
						.foregroundStyle(Theme.pillInk)
						.padding(.horizontal, 22)
						.frame(height: 54)
						.background(Theme.pill, in: .capsule)
					}
					.disabled(busy)
					.accessibilityIdentifier("cloud.auth.quickBrowser")

					Button {
						stage = .credentials
						tab = .login
						errorMessage = nil
					} label: {
						HStack {
							Image(systemName: "person")
								.font(.system(size: 18, weight: .medium))
							Text(L10n.MouliUI.authPasswordLoginCta)
								.font(.system(size: 16, weight: .medium))
								.frame(maxWidth: .infinity)
								.padding(.trailing, 18)
						}
						.foregroundStyle(Theme.ink)
						.padding(.horizontal, 22)
						.frame(height: 54)
						.background(Theme.page, in: .capsule)
						.overlay(Capsule().stroke(Theme.line, lineWidth: 1))
					}
					.disabled(busy)
					.accessibilityIdentifier("cloud.auth.openCredentials")
				}
				.padding(.top, 42)
				.padding(.horizontal, 28)

				if let errorMessage, !errorMessage.isEmpty {
					Text(errorMessage)
						.font(.footnote)
						.foregroundStyle(Theme.red)
						.multilineTextAlignment(.center)
						.padding(.top, 14)
						.padding(.horizontal, 28)
						.accessibilityIdentifier("cloud.auth.error")
				}
				Spacer(minLength: 32)
			}
			.frame(maxWidth: .infinity)
		}
	}

	private var credentialsForm: some View {
		Form {
			if twoFactorChallenge == nil {
				Section {
					Picker("", selection: $tab) {
						Text(L10n.Cloud.authTabLogin).tag(AuthTab.login)
						Text(L10n.Cloud.authTabRegister).tag(AuthTab.register)
					}
					.pickerStyle(.segmented)
					.listRowBackground(Color.clear)
					.listRowInsets(EdgeInsets())
				}

				Section {
					TextField(L10n.Cloud.authUsername, text: $username)
						.textContentType(.username)
						.autocorrectionDisabled()
						.textInputAutocapitalization(.never)
						.accessibilityIdentifier("cloud.auth.username")
					SecureField(L10n.Cloud.authPassword, text: $password)
						.textContentType(tab == .register ? .newPassword : .password)
						.accessibilityIdentifier("cloud.auth.password")
					if tab == .register {
						TextField(L10n.Cloud.authNickname, text: $nickname)
							.accessibilityIdentifier("cloud.auth.nickname")
					}
				}

				if showServer {
					Section {
						TextField(L10n.Cloud.authServer, text: $serverUrl)
							.keyboardType(.URL)
							.autocorrectionDisabled()
							.textInputAutocapitalization(.never)
					}
				}
			} else {
				Section {
					Text(L10n.Cloud.auth2FAHint)
						.font(.subheadline)
						.foregroundStyle(.secondary)
					TextField(L10n.Cloud.auth2FACode, text: $twoFactorCode)
						.keyboardType(.numberPad)
						.accessibilityIdentifier("cloud.auth.2fa")
				}
			}

			if let errorMessage, !errorMessage.isEmpty {
				Section {
					Text(errorMessage)
						.font(.footnote)
						.foregroundStyle(Theme.red)
						.accessibilityIdentifier("cloud.auth.error")
				}
			}

			Section {
				Button {
					submit()
				} label: {
					HStack {
						Spacer()
						if busy {
							ProgressView().tint(Theme.pillInk)
						} else {
							Text(submitTitle)
								.font(.headline)
								.foregroundStyle(Theme.pillInk)
						}
						Spacer()
					}
					.padding(.vertical, 6)
				}
				.listRowBackground(Theme.pill)
				.disabled(busy)
				.accessibilityIdentifier("cloud.auth.submit")
			}
		}
		.scrollContentBackground(.hidden)
		.background(Theme.pageSettings)
	}

	private var headerTitle: String {
		if twoFactorChallenge != nil { return L10n.Cloud.authTitle2FA }
		if stage == .credentials {
			return tab == .register ? L10n.Cloud.authTitleRegister : L10n.Cloud.authTitleLogin
		}
		return L10n.MouliUI.authHeroBadge
	}

	private var submitTitle: String {
		if twoFactorChallenge != nil { return L10n.Cloud.authSubmitVerify }
		return tab == .register ? L10n.Cloud.authSubmitRegister : L10n.Cloud.authSubmitLogin
	}

	private func openLegalPage(_ path: String) {
		let base = CloudOAuthPKCE.normalizeServerURL(showServer && !serverUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? serverUrl : cloud.serverUrl)
		if let url = URL(string: "\(base)\(path)") {
			openURL(url)
		}
	}

	private func startQuickAuth() {
		guard !busy else { return }
		guard agreedTerms else {
			errorMessage = L10n.MouliUI.authTermsRequired
			return
		}
		busy = true
		errorMessage = nil
		let targetServer = showServer ? serverUrl : nil
		let version = (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "1.0.0"
		let authorizeURL = cloud.startBrowserOAuth(serverUrl: targetServer, clientVersion: version)
		Task {
			defer { busy = false }
			do {
				guard let callbackURL = try await webAuth.start(url: authorizeURL) else { return }
				let ok = try await cloud.completeBrowserOAuth(callbackURL: callbackURL)
				if ok {
					onAuthenticated()
				} else {
					errorMessage = L10n.Cloud.authQuickStateMismatch
				}
			} catch {
				errorMessage = error.localizedDescription
			}
		}
	}

	private func submit() {
		guard !busy else { return }
		guard agreedTerms else {
			errorMessage = L10n.MouliUI.authTermsRequired
			return
		}
		if let challenge = twoFactorChallenge {
			guard !twoFactorCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
				errorMessage = L10n.Cloud.authCodeRequired
				return
			}
			busy = true
			errorMessage = nil
			Task {
				defer { busy = false }
				do {
					let result = try await cloud.login2FA(challenge: challenge, code: twoFactorCode)
					if case .authenticated = result { onAuthenticated() }
				} catch {
					errorMessage = error.localizedDescription
				}
			}
			return
		}

		guard !username.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, !password.isEmpty else {
			errorMessage = L10n.Cloud.authRequired
			return
		}
		if tab == .register && password.count < 8 {
			errorMessage = L10n.Cloud.authPasswordShort
			return
		}
		busy = true
		errorMessage = nil
		let targetServer = showServer ? serverUrl : nil
		Task {
			defer { busy = false }
			do {
				let result = tab == .login
					? try await cloud.login(username: username, password: password, serverUrl: targetServer)
					: try await cloud.register(username: username, password: password, nickname: nickname, serverUrl: targetServer)
				switch result {
				case .authenticated:
					onAuthenticated()
				case let .twoFactorRequired(challenge):
					twoFactorChallenge = challenge
					twoFactorCode = ""
				}
			} catch {
				errorMessage = error.localizedDescription
			}
		}
	}
}
