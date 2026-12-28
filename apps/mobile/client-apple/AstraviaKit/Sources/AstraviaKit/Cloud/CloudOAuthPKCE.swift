import CryptoKit
import Foundation

public struct PendingOAuthSession: Codable, Equatable, Sendable {
	public var state: String
	public var codeVerifier: String
	public var serverUrl: String
	public var createdAtMs: Double

	public init(state: String, codeVerifier: String, serverUrl: String, createdAtMs: Double) {
		self.state = state
		self.codeVerifier = codeVerifier
		self.serverUrl = serverUrl
		self.createdAtMs = createdAtMs
	}
}

public struct OAuthCallbackParams: Equatable, Sendable {
	public var code: String
	public var state: String

	public init(code: String, state: String) {
		self.code = code
		self.state = state
	}
}

/// Helper for MouliMouli browser-based OAuth S256 PKCE authorization on Apple platforms.
public enum CloudOAuthPKCE {
	public static let redirectURI = "astravia://oauth/callback"
	public static let sessionTTLMs: Double = 10 * 60 * 1000

	public static func createAuthorizeSession(
		serverUrl: String,
		clientVersion: String,
		deviceId: String,
		deviceName: String,
		nowMs: Double = WallClock.nowMs(),
		platform: String = "ios"
	) -> (session: PendingOAuthSession, authorizeURL: URL) {
		let cleanServer = serverUrl.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
		let verifier = randomBase64URL(byteCount: 32)
		let state = randomBase64URL(byteCount: 24)
		let challenge = sha256Base64URL(verifier)
		let encodedState = state.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? state
		let clientRedirect = "\(redirectURI)?state=\(encodedState)"

		var components = URLComponents(string: "\(cleanServer)/auth/deep-link")!
		components.queryItems = [
			URLQueryItem(name: "client_redirect", value: clientRedirect),
			URLQueryItem(name: "client", value: "mobile"),
			URLQueryItem(name: "client_version", value: clientVersion),
			URLQueryItem(name: "device_id", value: deviceId),
			URLQueryItem(name: "device_name", value: deviceName),
			URLQueryItem(name: "platform", value: platform),
			URLQueryItem(name: "code_challenge", value: challenge),
			URLQueryItem(name: "code_challenge_method", value: "S256"),
		]
		let session = PendingOAuthSession(
			state: state,
			codeVerifier: verifier,
			serverUrl: cleanServer,
			createdAtMs: nowMs
		)
		return (session, components.url!)
	}

	public static func sha256Base64URL(_ input: String) -> String {
		let digest = SHA256.hash(data: Data(input.utf8))
		return base64URLEncode(Data(digest))
	}

	public static func parseCallbackURL(_ url: URL) -> OAuthCallbackParams? {
		guard url.scheme?.lowercased() == "astravia",
		      url.host?.lowercased() == "oauth",
		      url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased() == "callback",
		      let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
		      let items = components.queryItems
		else { return nil }
		let code = items.first { $0.name == "code" }?.value?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
		let state = items.first { $0.name == "state" }?.value?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
		guard !code.isEmpty, !state.isEmpty else { return nil }
		return OAuthCallbackParams(code: code, state: state)
	}

	private static func randomBase64URL(byteCount: Int) -> String {
		var bytes = [UInt8](repeating: 0, count: byteCount)
		_ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
		return base64URLEncode(Data(bytes))
	}

	private static func base64URLEncode(_ data: Data) -> String {
		data.base64EncodedString()
			.replacingOccurrences(of: "+", with: "-")
			.replacingOccurrences(of: "/", with: "_")
			.replacingOccurrences(of: "=", with: "")
	}
}
