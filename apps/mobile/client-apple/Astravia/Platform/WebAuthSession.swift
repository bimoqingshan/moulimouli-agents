import AuthenticationServices
import UIKit

@MainActor
final class WebAuthSession: NSObject, ASWebAuthenticationPresentationContextProviding {
	private var session: ASWebAuthenticationSession?
	private var finishCurrent: (@MainActor (Result<URL?, Error>) -> Void)?

	func cancel() {
		let active = session
		session = nil
		let finish = finishCurrent
		finishCurrent = nil
		active?.cancel()
		finish?(.success(nil))
	}

	func start(url: URL, callbackScheme: String = "astravia") async throws -> URL? {
		cancel()
		return try await withCheckedThrowingContinuation { continuation in
			var resumed = false
			let finish: @MainActor (Result<URL?, Error>) -> Void = { [weak self] result in
				guard !resumed else { return }
				resumed = true
				self?.session = nil
				self?.finishCurrent = nil
				continuation.resume(with: result)
			}
			self.finishCurrent = finish
			let authSession = Self.makeSession(url: url, callbackScheme: callbackScheme) { @Sendable callbackURL, error in
				Task { @MainActor in
					if let error {
						if let authError = error as? ASWebAuthenticationSessionError, authError.code == .canceledLogin {
							finish(.success(nil))
						} else {
							finish(.failure(error))
						}
						return
					}
					finish(.success(callbackURL))
				}
			}
			authSession.presentationContextProvider = self
			authSession.prefersEphemeralWebBrowserSession = false
			self.session = authSession
			guard authSession.canStart, authSession.start() else {
				finish(.success(nil))
				return
			}
		}
	}

	private nonisolated static func makeSession(
		url: URL,
		callbackScheme: String,
		completion: @escaping @Sendable (URL?, (any Error)?) -> Void
	) -> sending ASWebAuthenticationSession {
		ASWebAuthenticationSession(url: url, callbackURLScheme: callbackScheme) { callbackURL, error in
			completion(callbackURL, error)
		}
	}

	func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
		let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
		let activeScene = scenes.first { $0.activationState == .foregroundActive } ?? scenes.first
		if let keyWindow = activeScene?.windows.first(where: \.isKeyWindow) {
			return keyWindow
		}
		if let window = activeScene?.windows.first {
			return window
		}
		if let anyWindow = scenes.flatMap(\.windows).first {
			return anyWindow
		}
		if let activeScene {
			return UIWindow(windowScene: activeScene)
		}
		return UIWindow()
	}
}
