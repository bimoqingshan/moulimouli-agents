import SwiftUI
import AstraviaKit

extension FileOperationKind {
	var title: String {
		switch self {
		case .createFile: L10n.FileTools.createFile
		case .createFolder: L10n.FileTools.createFolder
		case .rename: L10n.FileTools.rename
		case .move: L10n.FileTools.move
		case .copy: L10n.FileTools.copy
		case .trash: L10n.FileTools.trash
		}
	}

	var icon: String {
		switch self {
		case .createFile: "doc.badge.plus"
		case .createFolder: "folder.badge.plus"
		case .rename: "pencil"
		case .move: "folder"
		case .copy: "doc.on.doc"
		case .trash: "trash"
		}
	}
}

struct FileOperationSheet: View {
	@Bindable var operation: DesktopFileOperation
	var onChanged: (String) -> Void
	@Environment(\.dismiss) private var dismiss
	@State private var confirming = false

	var body: some View {
		NavigationStack {
			Form {
				if let entry = operation.entry {
					Section(L10n.FileTools.source) {
						Label(entry.path, systemImage: entry.isDirectory ? "folder" : FileIcon.symbol(for: entry.name))
						if operation.count > 0 {
							if entry.isDirectory {
								LabeledContent(L10n.FileTools.count, value: operation.count.formatted())
							}
							LabeledContent(L10n.FileTools.size, value: FileIcon.size(Double(operation.bytes)))
						}
					}
				} else {
					LabeledContent(L10n.FileTools.destination, value: folderTitle)
				}
				if operation.kind.needsName {
					Section {
						TextField(L10n.FileTools.name, text: $operation.name)
							.textInputAutocapitalization(.never)
							.autocorrectionDisabled()
							.accessibilityIdentifier("fileAction.name")
						if !operation.name.isEmpty && !operation.validName {
							Text(L10n.FileTools.invalid).font(.footnote).foregroundStyle(.secondary)
						}
					}
				}
				if operation.kind.picksDirectory, operation.count > 0 {
					destination
				}
				if operation.busy {
					ProgressView()
				} else if !operation.available {
					Text(L10n.FileTools.permission)
				} else if let problem = operation.problem {
					Text(problem.message).foregroundStyle(.red).accessibilityIdentifier("fileAction.error")
					if operation.entry != nil && (problem == .readFailed || problem == .busy) {
						Button(L10n.Common.retry) { Task { await operation.prepare() } }
					}
				} else if operation.sameTarget, operation.kind == .copy {
					Text(L10n.FileTools.same).font(.footnote)
				}
			}
			.disabled(operation.busy)
			.navigationTitle(operation.kind.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.cancel) { dismiss() }.disabled(operation.busy)
				}
				ToolbarItem(placement: .confirmationAction) {
					Button(operation.kind.title, role: operation.kind == .trash ? .destructive : nil) {
						if operation.kind == .trash { confirming = true } else { submit() }
					}
					.disabled(!operation.canSubmit)
					.accessibilityIdentifier("fileAction.submit")
				}
			}
		}
		.alert(L10n.FileTools.trash, isPresented: $confirming) {
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.FileTools.trash, role: .destructive) { submit(confirmed: true) }
		} message: { Text(L10n.FileTools.confirmTrash) }
		.interactiveDismissDisabled(operation.busy)
		.presentationDetents([.large])
		.task { await operation.prepare() }
	}

	private var folderTitle: String { operation.directory.isEmpty ? L10n.Files.root : operation.directory }

	private var destination: some View {
		Section(L10n.FileTools.destination) {
			Label(folderTitle, systemImage: "folder.fill").foregroundStyle(Theme.blue)
			if !operation.directory.isEmpty {
				Button(L10n.FileTools.up, systemImage: "arrow.up") {
					Task { await operation.list(DesktopFileOperation.parent(of: operation.directory)) }
				}
			}
			ForEach(operation.folders) { folder in
				Button(folder.name, systemImage: "folder") { Task { await operation.list(folder.path) } }
					.accessibilityIdentifier("fileAction.folder.\(folder.path)")
			}
		}
	}

	private func submit(confirmed: Bool = false) {
		Task {
			if await operation.submit(confirmed: confirmed), let path = operation.resultPath {
				onChanged(path)
				dismiss()
			}
		}
	}
}
