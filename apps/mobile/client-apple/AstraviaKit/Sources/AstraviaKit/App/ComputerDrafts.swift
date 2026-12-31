import Observation

/// Isolate typing from the conversation view and keep the same controller
/// when a share temporarily opens a different draft.
@Observable
public final class ComposerController {
	public var draft = PromptDraft()

	public init() {}

	public func accepted(_ sent: PromptDraft) {
		if draft == sent { draft.clear() }
		else if let materials = sent.materials, draft.materials == materials { draft.materials = nil }
	}

	public func restoreIfEmpty(_ failed: PromptDraft) {
		if draft.isEmpty { draft = failed }
	}
}

/// Owned by one paired computer. A project draft must not be delivered to a
/// different project when switching between cloud and computer chat.
@Observable
public final class ComputerDrafts {
	public enum Target: Hashable {
		case newSession(projectCwd: String? = nil)
		case session(String)
	}

	public private(set) var target: Target = .newSession()
	public private(set) var composer = ComposerController()
	@ObservationIgnored private var parked: [Target: ComposerController] = [:]
	@ObservationIgnored private var resolvedSessionID: String?

	public init() {}

	public func open(_ next: Target) {
		guard next != target else { return }
		if composer.draft != PromptDraft() { parked[resolvedSessionID.map(Target.session) ?? target] = composer }
		resolvedSessionID = nil
		composer = parked.removeValue(forKey: next) ?? ComposerController()
		target = next
	}

	/// Keep the local route alive until its first prompt settles, but index
	/// its draft by the desktop ID used when reopening from the drawer.
	public func resolveSession(_ local: String, as id: String) {
		if target == .session(local) { resolvedSessionID = id }
		else if let draft = parked.removeValue(forKey: .session(local)) { parked[.session(id)] = draft }
	}

	public func selectProject(_ cwd: String?) {
		let next = Target.newSession(projectCwd: cwd)
		guard case .newSession = target, next != target else { return }
		if parked[next] != nil { open(next); return }
		composer.draft.clearReferences()
		target = next
	}

	public func forgetSession(_ id: String) {
		if target == .session(id) || resolvedSessionID == id {
			composer.draft.clear()
			open(.newSession())
		}
		parked.removeValue(forKey: .session(id))
	}

	public func importShare(_ shared: PromptDraft, online: Bool, expected: Target) throws -> Bool {
		guard online, target == expected else { return false }
		if case .session = target {
			var merged = parked[.newSession()]?.draft ?? PromptDraft()
			try merged.mergeSharedDraft(shared)
			open(.newSession())
			composer.draft = merged
		} else {
			try composer.draft.mergeSharedDraft(shared)
		}
		return true
	}
}
