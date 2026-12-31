import Foundation
import Observation

extension CloudProjectFile {
	public var isScript: Bool {
		let lower = path.lowercased()
		return kind == .text && (lower.hasSuffix(".js") || (lower.hasSuffix(".ts") && !lower.hasSuffix(".d.ts")))
	}

	func isScriptInput(for script: Self) -> Bool {
		workspaceId == script.workspaceId && kind == .text && id != script.id
	}
}

public struct CloudScriptResult: Sendable {
	public enum Status: String, Sendable {
		case ok
		case compileError = "compile_error"
		case runtimeError = "runtime_error"
		case timeout
		case memoryLimit = "memory_limit"
	}

	public let fileId: String
	public let revision: Int
	public let status: Status
	public let stdout, stderr: String
	public let truncated: Bool
	public let durationMs: Int

	static func parse(_ data: JSONValue, file: CloudProjectFile) throws -> Self {
		guard data["file_id"]?.stringValue == file.id,
		      data["revision"]?.numberValue.flatMap(Int.init(exactly:)) == file.revision,
		      let status = data["status"]?.stringValue.flatMap(Status.init(rawValue:)),
		      let stdout = data["stdout"]?.stringValue, let stderr = data["stderr"]?.stringValue,
		      stdout.utf8.count + stderr.utf8.count <= 65_536,
		      let truncated = data["truncated"]?.boolValue,
		      let durationMs = data["duration_ms"]?.numberValue.flatMap(Int.init(exactly:)), durationMs >= 0
		else { throw CloudFileIssue.failed }
		return Self(fileId: file.id, revision: file.revision, status: status, stdout: stdout, stderr: stderr,
		            truncated: truncated, durationMs: durationMs)
	}

	@MainActor public func outputDraft() -> CloudProjectDraft? {
		guard !stdout.isEmpty, CloudProjectFile.validText(stdout) else { return nil }
		return CloudProjectDraft(text: stdout)
	}
}

/// The sheet owns one execution at a time. Only saved ids and revisions are passed to the server.
@Observable
public final class CloudScriptRunner: Identifiable {
	public enum Phase {
		case idle, running, stopped, finished(CloudScriptResult), failed(CloudFileIssue)
	}

	public static let maxFiles = 4
	public static let maxBytes = 16_384

	public let id = UUID()
	public let files: CloudWorkspaceFiles
	public let file: CloudProjectFile
	private var input = ""
	public var stdin: String {
		get { input }
		set {
			guard !running, !input.utf8.elementsEqual(newValue.utf8) else { return }
			input = newValue
			discardOutput()
		}
	}
	public private(set) var selected: [CloudProjectFile] = [] {
		didSet { discardOutput() }
	}
	public private(set) var phase: Phase = .idle
	@ObservationIgnored private var request: Task<Void, Never>?

	public init(files: CloudWorkspaceFiles, file: CloudProjectFile) {
		self.files = files
		self.file = file
	}

	public var available: Bool { files.canOpenScript(file) }
	public var running: Bool { if case .running = phase { true } else { false } }
	public var canStart: Bool { files.canRun(file) && inputsReady }
	public var canSchedule: Bool { files.scheduleEnabled && inputsReady }
	private var inputsReady: Bool {
		guard available, !running, Self.validStdin(stdin) else { return false }
		if case .failed(let error) = phase, error == .conflict || error == .missing { return false }
		return true
	}
	public var candidates: [CloudProjectFile] { files.rows.filter { $0.isScriptInput(for: file) } }

	public static func validStdin(_ input: String) -> Bool {
		input.utf8.count <= maxBytes && !input.utf8.contains(0)
	}

	static func validInputs(file: CloudProjectFile, stdin: String, files: [CloudProjectFile]) -> Bool {
		file.isScript && validStdin(stdin) && files.count <= maxFiles && Set(files.map(\.id)).count == files.count &&
			files.allSatisfy { $0.isScriptInput(for: file) }
	}

	private func discardOutput() {
		if case .finished = phase { phase = .idle }
	}

	public func toggle(_ input: CloudProjectFile) {
		guard !running else { return }
		if let index = selected.firstIndex(where: { $0.id == input.id }) {
			selected.remove(at: index)
		} else if selected.count < Self.maxFiles, let current = candidates.first(where: { $0.id == input.id }) {
			selected.append(current)
		}
	}

	public func start() {
		guard canStart else { return }
		phase = .running
		request = Task { [weak self, files, file, stdin, selected] in
			// A workspace or account change must interrupt the in-flight URLSession task too.
			let monitor = Task { [weak self] in
				for await valid in Observations({ files.canRun(file) }) where !valid {
					self?.stop()
					break
				}
			}
			defer { monitor.cancel() }
			let outcome: Phase
			do throws(CloudFileIssue) {
				outcome = .finished(try await files.runProjectScript(file: file, stdin: stdin, files: selected))
			} catch { outcome = .failed(error) }
			guard !Task.isCancelled else { return }
			self?.request = nil
			self?.phase = outcome
		}
	}

	public func stop() {
		guard running else { return }
		request?.cancel()
		request = nil
		phase = .stopped
	}
}

