import Foundation
import Observation

public enum KnowledgeChange: String, Sendable {
	case deleteWiki, deleteEntries
}

public struct KnowledgeBatch: Sendable {
	public let action: KnowledgeChange
	public let entries: [RemoteKnowledgeEntry]

	public var title: String {
		action == .deleteWiki ? L10n.KnowledgeBatch.confirmWiki(entries.count) : L10n.KnowledgeBatch.confirmSources(entries.count)
	}

	public var message: String {
		let warning = action == .deleteWiki ? L10n.KnowledgeBatch.wikiWarning : L10n.KnowledgeBatch.deleteWarning
		return warning + "\n\n" + entries.map(\.name).joined(separator: "\n")
	}

	func payload(kbId: String, path: String) -> JSONValue? {
		let items = entries.compactMap { entry -> JSONValue? in
			guard let revision = entry.revision else { return nil }
			return ["id": .string(entry.id), "revision": .string(revision)]
		}
		guard !items.isEmpty, items.count == entries.count, items.count <= KnowledgeDirectory.limit else { return nil }
		return ["kbId": .string(kbId), "relPath": .string(path), "action": .string(action.rawValue), "items": .array(items)]
	}
}

enum KnowledgeBatchResult: Equatable {
	case confirmed(failed: Set<String>), busy, uncertain

	init(_ value: JSONValue?, batch: KnowledgeBatch) {
		guard let applied = value?["applied"]?.arrayValue, let failed = value?["failed"]?.arrayValue,
		      applied.count + failed.count == batch.entries.count,
		      Set((applied + failed).compactMap(\.stringValue)) == Set(batch.entries.map(\.id)) else {
			self = .uncertain
			return
		}
		self = .confirmed(failed: Set(failed.compactMap(\.stringValue)))
	}
}

/// Selection and confirmation belong to the directory and the pairing that loaded it.
@Observable
public final class KnowledgeDirectory {
	public static let limit = 50
	private let model: AppModel
	private let pairingId: String?
	private let kbId: String
	private let relPath: String
	public private(set) var entries: [RemoteKnowledgeEntry] = []
	public private(set) var loading = false
	public private(set) var loadFailed = false
	public private(set) var working = false
	public private(set) var selecting = false
	public private(set) var selected: Set<String> = []
	public private(set) var pending: KnowledgeBatch?
	public private(set) var notice: String?

	public init(model: AppModel, kbId: String, relPath: String) {
		self.model = model
		self.kbId = kbId
		self.relPath = relPath
		pairingId = model.desktop?.pairingId
	}

	public var canManage: Bool {
		pairingId != nil && pairingId == model.desktop?.pairingId && model.online &&
			model.link.desktop?.knowledge == true && model.link.desktop?.knowledgeBatch == true && !loadFailed
	}

	public var selectable: [RemoteKnowledgeEntry] { entries.filter { $0.revision != nil } }
	public var wikiCount: Int { entries.filter { selected.contains($0.id) && $0.hasWiki }.count }

	public func startSelection() {
		guard canManage, !working, !loading else { return }
		selecting = true
		notice = nil
	}

	public func finishSelection() {
		guard !working else { return }
		selected = []
		selecting = false
		notice = nil
		pending = nil
	}

	public func toggle(_ entry: RemoteKnowledgeEntry) {
		guard selecting, canManage, !working, !loading, entry.revision != nil else { return }
		notice = nil
		if selected.remove(entry.id) != nil { return }
		guard selected.count < Self.limit else { notice = L10n.KnowledgeBatch.limit; return }
		selected.insert(entry.id)
	}

	public func toggleAll() {
		guard selecting, canManage, !working, !loading, selectable.count <= Self.limit else { return }
		notice = nil
		selected = selected.count == selectable.count ? [] : Set(selectable.map(\.id))
	}

	public func prepare(_ action: KnowledgeChange, entry: RemoteKnowledgeEntry? = nil) {
		guard canManage, !working, !loading else { return }
		let targets = selectable.filter { row in
			(entry.map { $0 == row } ?? selected.contains(row.id)) && (action != .deleteWiki || row.hasWiki)
		}
		guard !targets.isEmpty, targets.count <= Self.limit else { return }
		pending = KnowledgeBatch(action: action, entries: targets)
	}

	public func cancel() { pending = nil }

	public func load() async {
		guard !working, !loading, pairingId == model.desktop?.pairingId else { return }
		notice = nil
		pending = nil
		await reload()
	}

	private func reload() async {
		loading = true
		defer { loading = false }
		guard let refreshed = await model.listKnowledgeDir(kbId: kbId, relPath: relPath),
		      pairingId == model.desktop?.pairingId else {
			loadFailed = true
			return
		}
		loadFailed = false
		let retained = Set(entries.filter { selected.contains($0.id) })
		entries = refreshed
		selected = Set(refreshed.filter { retained.contains($0) }.map(\.id))
	}

	public func confirm() async {
		guard let batch = pending, !working, !loading else { return }
		pending = nil
		guard canManage, let payload = batch.payload(kbId: kbId, path: relPath) else { return }
		working = true
		defer { working = false }
		let receipt = await model.applyKnowledgeBatch(batch, payload: payload)
		guard pairingId == model.desktop?.pairingId else { return }
		switch receipt {
		case .busy:
			notice = L10n.KnowledgeBatch.busy
			return
		case .uncertain:
			notice = L10n.KnowledgeBatch.uncertain
			selected = []
		case let .confirmed(failed):
			selected = failed
			let names = batch.entries.filter { failed.contains($0.id) }.map(\.name)
			notice = names.isEmpty ? L10n.KnowledgeBatch.applied(batch.entries.count) :
				L10n.KnowledgeBatch.failed(names.count) + "\n" + names.joined(separator: "\n")
		}
		await reload()
		selecting = !selected.isEmpty
		if pairingId == model.desktop?.pairingId { await model.refreshKnowledge() }
	}
}
