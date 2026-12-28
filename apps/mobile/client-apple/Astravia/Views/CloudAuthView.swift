import SwiftUI
import AstraviaKit

struct CloudAuthView: View {
	@Environment(CloudChatModel.self) private var cloud
	@Environment(\.dismiss) private var dismiss

	private enum AuthTab: Hashable { case login, register }

	@State private var tab: AuthTab = .login
	@State private var username = ""
	@State private var password = ""
	@State private var nickname = ""
	@State private var serverUrl = ""
	@State private var showServer = false
	@State private var twoFactorChallenge: String?
	@State private var twoFactorCode = ""
	@State private var busy = false
	@State private var errorMessage: String?
	@State private var webAuth = WebAuthSession()

	var onAuthenticated: () -> Void

	var body: some View {
		NavigationStack {
			Form {
				if twoFactorChallenge == nil {
					if tab == .login {
						Section {
							Button {
								startQuickAuth()
							} label: {
								Label(L10n.Cloud.authQuickBrowser, systemImage: "safari")
									.font(.headline)
									.frame(maxWidth: .infinity, alignment: .center)
							}
							.disabled(busy)
							.accessibilityIdentifier("cloud.auth.quickBrowser")
						} footer: {
							Text(L10n.Cloud.authOrPassword)
								.frame(maxWidth: .infinity, alignment: .center)
						}
					}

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

					Section {
						DisclosureGroup(L10n.Cloud.authServerToggle, isExpanded: $showServer) {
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
								ProgressView()
							} else {
								Text(submitTitle)
									.font(.headline)
							}
							Spacer()
						}
					}
					.disabled(busy)
					.accessibilityIdentifier("cloud.auth.submit")
				}
			}
			.navigationTitle(navigationTitle)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .topBarLeading) {
					Button(L10n.Common.cancel) { dismiss() }
				}
			}
			.onAppear { serverUrl = cloud.serverUrl }
		}
	}

	private var navigationTitle: String {
		if twoFactorChallenge != nil { return L10n.Cloud.authTitle2FA }
		return tab == .register ? L10n.Cloud.authTitleRegister : L10n.Cloud.authTitleLogin
	}

	private var submitTitle: String {
		if twoFactorChallenge != nil { return L10n.Cloud.authSubmitVerify }
		return tab == .register ? L10n.Cloud.authSubmitRegister : L10n.Cloud.authSubmitLogin
	}

	private func startQuickAuth() {
		guard !busy else { return }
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
