import AuthenticationServices
import UIKit

@MainActor
final class WebAuthSession: NSObject, ASWebAuthenticationPresentationContextProviding {
	private var session: ASWebAuthenticationSession?

	func start(url: URL, callbackScheme: String = "astravia") async throws -> URL? {
		try await withCheckedThrowingContinuation { continuation in
			let authSession = ASWebAuthenticationSession(url: url, callbackURLScheme: callbackScheme) { [weak self] callbackURL, error in
				Task { @MainActor in
					self?.session = nil
					if let error {
						if let authError = error as? ASWebAuthenticationSessionError, authError.code == .canceledLogin {
							continuation.resume(returning: nil)
						} else {
							continuation.resume(throwing: error)
						}
						return
					}
					continuation.resume(returning: callbackURL)
				}
			}
			authSession.presentationContextProvider = self
			authSession.prefersEphemeralWebBrowserSession = false
			self.session = authSession
			if !authSession.start() {
				self.session = nil
				continuation.resume(returning: nil)
			}
		}
	}

	func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
		UIApplication.shared.connectedScenes
			.compactMap { $0 as? UIWindowScene }
			.flatMap(\.windows)
			.first(where: \.isKeyWindow) ?? UIWindow()
	}
}
