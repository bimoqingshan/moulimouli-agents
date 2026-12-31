import Foundation
import Observation

extension RemoteDeviceStatus {
	public var allowsSessionTerminal: Bool { sessionTerminal == true && desktopControl != false }
}

/// One approval on one connection. A new terminal always gets a new id and no retained output.
@Observable
public final class SessionTerminal {
	public enum Backend: String, Sendable {
		case local, helper = "ssh-helper", tty = "ssh-tty"
	}

	public enum Phase: Sendable {
		case idle, opening, ready, exited, closing, closed, busy, cancelled, failed, disconnected
	}

	public static let columns = [40, 80, 120]
	public static let inputLimit = 4096
	public private(set) var phase = Phase.idle
	public private(set) var text = ""
	public private(set) var version = 0
	public private(set) var truncated = false
	public private(set) var backend: Backend?
	public private(set) var canResize = false
	public private(set) var width = 80
	public private(set) var sending = false
	public let terminalId = UUID().uuidString
	private let sessionId: String
	@ObservationIgnored private weak var owner: ChannelManager?
	@ObservationIgnored private var unsubscribe: (() -> Void)?

	init(sessionId: String, owner: ChannelManager) {
		self.sessionId = sessionId
		self.owner = owner
	}

	public func open() async {
		guard phase == .idle else { return }
		guard let owner, owner.snapshot.isUsable, owner.snapshot.desktop?.allowsSessionTerminal == true else {
			phase = .disconnected
			return
		}
		phase = .opening
		unsubscribe = owner.subscribe { [weak self] link in
			if !link.isUsable || link.desktop?.allowsSessionTerminal != true { self?.finish(.disconnected) }
		}
		_ = await request(["action": "open", "cols": 80, "rows": 24], opening: true)
	}

	public func read() async {
		guard phase == .ready else { return }
		_ = await request(["action": "read", "version": .number(Double(version))])
	}

	public func write(_ data: String) async -> Bool {
		guard phase == .ready, !sending, !data.isEmpty, data.utf16.count <= Self.inputLimit else { return false }
		sending = true
		defer { sending = false }
		return await request(["action": "write", "data": .string(data)])
	}

	public func resize(columns: Int) async -> Bool {
		guard phase == .ready, !sending, canResize, Self.columns.contains(columns) else { return false }
		sending = true
		defer { sending = false }
		guard await request(["action": "resize", "cols": .number(Double(columns)), "rows": 24]) else { return false }
		width = columns
		return true
	}

	public func close() async {
		if phase == .idle { phase = .closed; return }
		guard phase == .opening || phase == .ready || phase == .exited else { return }
		phase = .closing
		let reply = await send(["action": "close"])
		guard phase == .closing else { return }
		finish(reply?["status"] == "closed" || reply?["status"] == "cancelled" ? .closed : .failed)
	}

	private func send(_ fields: [String: JSONValue], opening: Bool = false) async -> JSONValue? {
		guard let owner, owner.snapshot.isUsable, owner.snapshot.desktop?.allowsSessionTerminal == true else { return nil }
		var payload = fields
		payload["terminalId"] = .string(terminalId)
		return try? await owner.request(.sessionTerminal, payload: .object(payload), sessionId: sessionId, timeoutMs: opening ? 120_000 : nil)
	}

	private func request(_ fields: [String: JSONValue], opening: Bool = false) async -> Bool {
		let reply = await send(fields, opening: opening)
		// Closing also cancels an approval in progress. A late open or read cannot revive it.
		guard phase == (opening ? .opening : .ready) else { return false }
		switch reply?["status"]?.stringValue {
		case "ready":
			guard let revision = reply?["version"]?.numberValue.flatMap(Int.init(exactly:)), revision >= 0,
			      let backend = reply?["backend"]?.stringValue.flatMap(Backend.init(rawValue:)),
			      let truncated = reply?["truncated"]?.boolValue, let exited = reply?["exited"]?.boolValue,
			      let resize = reply?["resize"]?.boolValue, reply?["text"] == nil || reply?["text"]?.stringValue != nil
			else { await releaseOnFailure(); return false }
			guard revision >= version else { return true }
			version = revision
			if let text = reply?["text"]?.stringValue { self.text = text }
			self.backend = backend
			self.truncated = truncated
			canResize = resize
			phase = exited ? .exited : .ready
			return true
		case "busy": finish(.busy)
		case "closed": finish(.closed)
		case "cancelled": finish(.cancelled)
		default: await releaseOnFailure()
		}
		return false
	}

	// A lost or malformed acknowledgement can leave the computer's terminal running.
	private func releaseOnFailure() async {
		await close()
		if phase == .closed { phase = .failed }
	}

	private func finish(_ state: Phase) {
		unsubscribe?()
		unsubscribe = nil
		phase = state
	}
}
