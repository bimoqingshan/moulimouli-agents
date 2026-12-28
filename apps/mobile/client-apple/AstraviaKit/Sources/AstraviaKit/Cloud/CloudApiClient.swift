import Foundation

public protocol CloudAPI: Sendable {
	func login(serverUrl: String, username: String, password: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult
	func login2FA(serverUrl: String, challenge: String, code: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult
	func register(serverUrl: String, username: String, password: String, nickname: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult
	func refresh(serverUrl: String, refreshToken: String) async throws -> (accessToken: String, refreshToken: String)
	func logout(serverUrl: String, accessToken: String, refreshToken: String?) async
	func fetchMe(serverUrl: String, accessToken: String) async throws -> CloudUser
	func fetchSubscription(serverUrl: String, accessToken: String) async throws -> CloudSubscription
	func fetchModels(serverUrl: String, accessToken: String) async throws -> [CloudModelOption]
	func listConversations(serverUrl: String, accessToken: String) async throws -> [CloudConversationSummary]
	func createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String) async throws -> CloudConversationSummary
	func getConversation(serverUrl: String, accessToken: String, conversationId: String) async throws -> (CloudConversationSummary, [CloudMessage])
	func updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, pinned: Bool?) async throws -> CloudConversationSummary
	func deleteConversation(serverUrl: String, accessToken: String, conversationId: String) async throws
	func appendMessages(serverUrl: String, accessToken: String, conversationId: String, messages: [CloudMessage]) async throws -> (CloudConversationSummary, [CloudMessage])
	func listOnlineDesktops(serverUrl: String, accessToken: String) async throws -> [CloudOnlineDesktop]
	func requestDesktopPair(serverUrl: String, accessToken: String, targetDeviceId: String, mobileDeviceId: String, mobileDeviceName: String, mobileIdentityKey: String) async throws -> CloudPairRequestState
	func pollDesktopPairRequest(serverUrl: String, accessToken: String, requestId: String) async throws -> CloudPairRequestState
	func streamChatCompletion(
		serverUrl: String,
		accessToken: String,
		model: String,
		messages: [CloudMessage],
		onDelta: @MainActor (String) -> Void,
		onReasoningDelta: @MainActor (String) -> Void
	) async throws
}

public final class URLSessionCloudAPI: CloudAPI, Sendable {
	public nonisolated init() {}

	public nonisolated func login(serverUrl: String, username: String, password: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/login",
			method: "POST",
			body: [
				"username": username,
				"password": password,
				"device_id": deviceId,
				"device_name": deviceName,
				"platform": "ios",
				"client": "mobile",
			]
		)
		return try parseAuthResult(data)
	}

	public nonisolated func login2FA(serverUrl: String, challenge: String, code: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/login/2fa",
			method: "POST",
			body: [
				"challenge": challenge,
				"code": code,
				"device_id": deviceId,
				"device_name": deviceName,
				"platform": "ios",
				"client": "mobile",
			]
		)
		return try parseAuthResult(data)
	}

	public nonisolated func register(serverUrl: String, username: String, password: String, nickname: String, deviceId: String, deviceName: String) async throws -> CloudAuthResult {
		var body: [String: Any] = [
			"username": username,
			"password": password,
			"device_id": deviceId,
			"device_name": deviceName,
			"platform": "ios",
			"client": "mobile",
		]
		if !nickname.isEmpty { body["nickname"] = nickname }
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/auth/register", method: "POST", body: body)
		return try parseAuthResult(data)
	}

	public nonisolated func refresh(serverUrl: String, refreshToken: String) async throws -> (accessToken: String, refreshToken: String) {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/refresh",
			method: "POST",
			body: ["refresh_token": refreshToken]
		)
		let access = data["access_token"]?.stringValue ?? ""
		let nextRefresh = data["refresh_token"]?.stringValue ?? refreshToken
		guard !access.isEmpty else {
			throw CloudAPIError(statusCode: 401, code: 40100, message: "Invalid refresh response")
		}
		return (access, nextRefresh.isEmpty ? refreshToken : nextRefresh)
	}

	public nonisolated func logout(serverUrl: String, accessToken: String, refreshToken: String?) async {
		var body: [String: Any] = [:]
		if let refreshToken, !refreshToken.isEmpty { body["refresh_token"] = refreshToken }
		_ = try? await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/auth/logout",
			method: "POST",
			bearer: accessToken,
			body: body
		)
	}

	public nonisolated func fetchMe(serverUrl: String, accessToken: String) async throws -> CloudUser {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/users/me", method: "GET", bearer: accessToken)
		return CloudUser(
			id: Int(data["id"]?.numberValue ?? 0),
			username: data["username"]?.stringValue ?? "",
			nickname: data["nickname"]?.stringValue ?? "",
			email: data["email"]?.stringValue ?? "",
			avatar: data["avatar"]?.stringValue ?? "",
			isActive: data["is_active"]?.boolValue ?? true,
			createdAt: data["created_at"]?.stringValue ?? ""
		)
	}

	public nonisolated func fetchSubscription(serverUrl: String, accessToken: String) async throws -> CloudSubscription {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/subscription/me", method: "GET", bearer: accessToken)
		let windows = (data["windows"]?.arrayValue ?? []).map { obj in
			CloudSubscriptionWindow(
				kind: obj["kind"]?.stringValue ?? "month",
				limit: Int64(obj["limit"]?.numberValue ?? 0),
				consumed: Int64(obj["consumed"]?.numberValue ?? 0),
				resetAt: obj["reset_at"]?.stringValue ?? ""
			)
		}
		return CloudSubscription(
			active: data["active"]?.boolValue ?? false,
			goEnabled: data["go_enabled"]?.boolValue ?? false,
			tierId: data["tier_id"]?.stringValue ?? "",
			tierName: data["tier_name"]?.stringValue ?? "",
			badgeText: data["badge_text"]?.stringValue ?? "",
			description: data["description"]?.stringValue ?? "",
			windows: windows,
			expiresAt: data["expires_at"]?.stringValue
		)
	}

	public nonisolated func fetchModels(serverUrl: String, accessToken: String) async throws -> [CloudModelOption] {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/providers/models.json", method: "GET", bearer: accessToken)
		guard let providers = data["providers"]?.objectValue else { return [] }
		var seen = Set<String>()
		var results: [CloudModelOption] = []
		for provider in providers.values {
			for item in provider["models"]?.arrayValue ?? [] {
				let category = item["category"]?.stringValue ?? "text"
				guard category == "text" else { continue }
				let modelId = (item["modelId"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? (item["id"]?.stringValue ?? "")
				guard !modelId.isEmpty, seen.insert(modelId).inserted else { continue }
				results.append(
					CloudModelOption(
						id: item["id"]?.stringValue ?? modelId,
						modelId: modelId,
						name: item["name"]?.stringValue ?? modelId,
						vendor: item["vendor"]?.stringValue ?? "",
						category: category,
						reasoning: item["reasoning"]?.boolValue ?? false,
						contextWindow: Int(item["contextWindow"]?.numberValue ?? 0)
					)
				)
			}
		}
		return results
	}

	public nonisolated func listConversations(serverUrl: String, accessToken: String) async throws -> [CloudConversationSummary] {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats", method: "GET", bearer: accessToken)
		return (data["conversations"]?.arrayValue ?? []).map(parseConversation)
	}

	public nonisolated func createConversation(serverUrl: String, accessToken: String, model: String, title: String, systemPrompt: String) async throws -> CloudConversationSummary {
		var body: [String: Any] = ["model": model]
		if !title.isEmpty { body["title"] = title }
		if !systemPrompt.isEmpty { body["system_prompt"] = systemPrompt }
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats", method: "POST", bearer: accessToken, body: body)
		return parseConversation(data)
	}

	public nonisolated func getConversation(serverUrl: String, accessToken: String, conversationId: String) async throws -> (CloudConversationSummary, [CloudMessage]) {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)", method: "GET", bearer: accessToken)
		guard let convValue = data["conversation"] else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Invalid conversation response")
		}
		let messages = (data["messages"]?.arrayValue ?? []).map(parseMessage)
		return (parseConversation(convValue), messages)
	}

	public nonisolated func updateConversation(serverUrl: String, accessToken: String, conversationId: String, title: String?, model: String?, pinned: Bool?) async throws -> CloudConversationSummary {
		var body: [String: Any] = [:]
		if let title { body["title"] = title }
		if let model { body["model"] = model }
		if let pinned { body["pinned"] = pinned }
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)", method: "PATCH", bearer: accessToken, body: body)
		return parseConversation(data)
	}

	public nonisolated func deleteConversation(serverUrl: String, accessToken: String, conversationId: String) async throws {
		_ = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)", method: "DELETE", bearer: accessToken)
	}

	public nonisolated func appendMessages(serverUrl: String, accessToken: String, conversationId: String, messages: [CloudMessage]) async throws -> (CloudConversationSummary, [CloudMessage]) {
		let encoded = messages.map { msg -> [String: Any] in
			var item: [String: Any] = ["role": msg.role, "content": msg.content]
			if !msg.id.isEmpty { item["id"] = msg.id }
			if !msg.reasoning.isEmpty { item["reasoning"] = msg.reasoning }
			if !msg.model.isEmpty { item["model"] = msg.model }
			return item
		}
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/cloud-chats/\(conversationId)/messages",
			method: "POST",
			bearer: accessToken,
			body: ["messages": encoded]
		)
		guard let convValue = data["conversation"] else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Invalid append response")
		}
		let saved = (data["messages"]?.arrayValue ?? []).map(parseMessage)
		return (parseConversation(convValue), saved)
	}

	public nonisolated func listOnlineDesktops(serverUrl: String, accessToken: String) async throws -> [CloudOnlineDesktop] {
		let data = try await sendJSON(url: "\(normalize(serverUrl))/api/v1/remote-devices", method: "GET", bearer: accessToken)
		return (data["devices"]?.arrayValue ?? []).compactMap { obj in
			let deviceId = obj["device_id"]?.stringValue ?? ""
			guard !deviceId.isEmpty else { return nil }
			return CloudOnlineDesktop(
				deviceId: deviceId,
				deviceName: (obj["device_name"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? deviceId,
				osLabel: obj["os_label"]?.stringValue ?? "",
				desktopIdentityKey: obj["desktop_identity_key"]?.stringValue ?? "",
				lanEndpoints: (obj["lan_endpoints"]?.arrayValue ?? []).compactMap(\.stringValue),
				relayBaseUrl: obj["relay_base_url"]?.stringValue ?? "",
				runningSessions: Int(obj["running_sessions"]?.numberValue ?? 0),
				lastSeenAt: Int64(obj["last_seen_at"]?.numberValue ?? 0)
			)
		}
	}

	public nonisolated func requestDesktopPair(serverUrl: String, accessToken: String, targetDeviceId: String, mobileDeviceId: String, mobileDeviceName: String, mobileIdentityKey: String) async throws -> CloudPairRequestState {
		var body: [String: Any] = [
			"mobile_device_id": mobileDeviceId,
			"mobile_device_name": mobileDeviceName,
		]
		if !mobileIdentityKey.isEmpty { body["mobile_identity_key"] = mobileIdentityKey }
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/remote-devices/\(targetDeviceId)/pair-request",
			method: "POST",
			bearer: accessToken,
			body: body
		)
		return parsePairRequest(data)
	}

	public nonisolated func pollDesktopPairRequest(serverUrl: String, accessToken: String, requestId: String) async throws -> CloudPairRequestState {
		let data = try await sendJSON(
			url: "\(normalize(serverUrl))/api/v1/remote-devices/pair-requests/\(requestId)",
			method: "GET",
			bearer: accessToken
		)
		return parsePairRequest(data)
	}

	public func streamChatCompletion(
		serverUrl: String,
		accessToken: String,
		model: String,
		messages: [CloudMessage],
		onDelta: @MainActor (String) -> Void,
		onReasoningDelta: @MainActor (String) -> Void
	) async throws {
		guard let url = URL(string: "\(normalize(serverUrl))/llm/v1/chat/completions") else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid server URL")
		}
		var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 120)
		request.httpMethod = "POST"
		request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
		request.setValue("application/json", forHTTPHeaderField: "Content-Type")
		request.setValue("text/event-stream", forHTTPHeaderField: "Accept")
		let payload: [String: Any] = [
			"model": model,
			"stream": true,
			"messages": messages.map { ["role": $0.role, "content": $0.content] },
		]
		request.httpBody = try JSONSerialization.data(withJSONObject: payload)

		let (bytes, response) = try await URLSession.shared.bytes(for: request)
		guard let http = response as? HTTPURLResponse else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
		}
		guard (200...299).contains(http.statusCode) else {
			var errData = Data()
			for try await byte in bytes {
				errData.append(byte)
				if errData.count > 8192 { break }
			}
			let raw = String(data: errData, encoding: .utf8) ?? ""
			let msg = extractErrorMessage(raw)
			throw CloudAPIError(statusCode: http.statusCode, code: http.statusCode, message: msg.isEmpty ? "HTTP \(http.statusCode)" : msg)
		}
		for try await line in bytes.lines {
			try Task.checkCancellation()
			guard let chunk = CloudSseParser.parseOpenAiSseDataLine(line) else { continue }
			if !chunk.reasoningDelta.isEmpty { onReasoningDelta(chunk.reasoningDelta) }
			if !chunk.contentDelta.isEmpty { onDelta(chunk.contentDelta) }
			if chunk.done { break }
		}
	}

	private nonisolated func sendJSON(url: String, method: String, bearer: String? = nil, body: [String: Any]? = nil) async throws -> JSONValue {
		guard let parsed = URL(string: url) else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid URL")
		}
		var request = URLRequest(url: parsed, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
		request.httpMethod = method
		request.setValue("application/json", forHTTPHeaderField: "Accept")
		if let bearer, !bearer.isEmpty {
			request.setValue("Bearer \(bearer)", forHTTPHeaderField: "Authorization")
		}
		if let body {
			request.setValue("application/json", forHTTPHeaderField: "Content-Type")
			request.httpBody = try JSONSerialization.data(withJSONObject: body)
		}
		let (data, response) = try await URLSession.shared.data(for: request)
		guard let http = response as? HTTPURLResponse else {
			throw CloudAPIError(statusCode: 0, code: -1, message: "Invalid HTTP response")
		}
		let root = try? JSONValue.parse(data)
		let code = Int(root?["code"]?.numberValue ?? Double(http.statusCode))
		let raw = String(data: data, encoding: .utf8) ?? ""
		let msg = (root?["message"]?.stringValue).flatMap { $0.isEmpty ? nil : $0 } ?? extractErrorMessage(raw)
		if !(200...299).contains(http.statusCode) || (root?["code"] != nil && code != 0) {
			throw CloudAPIError(statusCode: http.statusCode, code: code, message: msg.isEmpty ? "Request failed (\(http.statusCode))" : msg)
		}
		return root?["data"] ?? .object([:])
	}

	private nonisolated func parseAuthResult(_ data: JSONValue) throws -> CloudAuthResult {
		if data["two_factor_required"]?.boolValue == true {
			return .twoFactorRequired(challenge: data["challenge"]?.stringValue ?? "")
		}
		let access = data["access_token"]?.stringValue ?? ""
		let refresh = data["refresh_token"]?.stringValue ?? ""
		guard !access.isEmpty else {
			throw CloudAPIError(statusCode: 500, code: 50000, message: "Missing access token")
		}
		return .authenticated(accessToken: access, refreshToken: refresh)
	}

	private nonisolated func parseConversation(_ obj: JSONValue) -> CloudConversationSummary {
		CloudConversationSummary(
			id: obj["id"]?.stringValue ?? "",
			title: obj["title"]?.stringValue ?? "",
			model: obj["model"]?.stringValue ?? "",
			systemPrompt: obj["system_prompt"]?.stringValue ?? "",
			pinned: obj["pinned"]?.boolValue ?? false,
			messageCount: Int(obj["message_count"]?.numberValue ?? 0),
			lastMessagePreview: obj["last_message_preview"]?.stringValue ?? "",
			createdAt: Int64(obj["created_at"]?.numberValue ?? 0),
			updatedAt: Int64(obj["updated_at"]?.numberValue ?? 0)
		)
	}

	private nonisolated func parseMessage(_ obj: JSONValue) -> CloudMessage {
		CloudMessage(
			id: obj["id"]?.stringValue ?? "",
			conversationId: obj["conversation_id"]?.stringValue ?? "",
			role: obj["role"]?.stringValue ?? "assistant",
			content: obj["content"]?.stringValue ?? "",
			reasoning: obj["reasoning"]?.stringValue ?? "",
			model: obj["model"]?.stringValue ?? "",
			createdAt: Int64(obj["created_at"]?.numberValue ?? 0)
		)
	}

	private nonisolated func parsePairRequest(_ obj: JSONValue) -> CloudPairRequestState {
		CloudPairRequestState(
			requestId: obj["request_id"]?.stringValue ?? "",
			targetDeviceId: obj["target_device_id"]?.stringValue ?? "",
			status: obj["status"]?.stringValue ?? "",
			inviteUri: obj["invite_uri"]?.stringValue
		)
	}

	private nonisolated func extractErrorMessage(_ raw: String) -> String {
		guard let root = try? JSONValue.parse(raw) else { return "" }
		if let msg = root["error"]?["message"]?.stringValue, !msg.isEmpty { return msg }
		return root["message"]?.stringValue ?? ""
	}

	private nonisolated func normalize(_ url: String) -> String {
		var trimmed = url.trimmingCharacters(in: .whitespacesAndNewlines)
		while trimmed.hasSuffix("/") { trimmed.removeLast() }
		return trimmed.isEmpty ? defaultCloudServerUrl : trimmed
	}
}
