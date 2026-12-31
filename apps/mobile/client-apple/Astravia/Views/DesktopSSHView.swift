import AstraviaKit
import SwiftUI

private extension RemoteSSHHost.Status {
	var title: String {
		switch self {
		case .connected: L10n.SSH.connected
		case .connecting: L10n.Common.connecting
		case .disconnected: L10n.SSH.disconnected
		case .unverifiable: L10n.SSH.unverifiable
		}
	}
}

private extension RemoteSSHForward {
	var stateLabel: String {
		switch status {
		case .active: L10n.SSH.active
		case .reconnecting: L10n.SSH.reconnecting
		case .failed: L10n.SSH.failed
		}
	}

	var route: String { "127.0.0.1:\(localPort) → \(remotePort)" }
}

private enum SSHEdit: Identifiable {
	case host(RemoteSSHHost?)
	case project(RemoteSSHHost)
	case forward(RemoteSSHHost)

	var title: String {
		switch self {
		case .host(nil): L10n.SSH.addHost
		case .host: L10n.SSH.editHost
		case .project: L10n.SSH.addProject
		case .forward: L10n.SSH.openForward
		}
	}
	var id: String { title }
}

struct DesktopSSHView: View {
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var catalog: DesktopSSHCatalog?
	@State private var editor: SSHEdit?
	@State private var remove: RemoteSSHHost?
	@State private var close: RemoteSSHForward?
	@State private var busy = false
	@State private var notice: String?
	@State private var failed = false

	private var available: Bool { model.online && model.link.desktop?.allowsSSH == true }

	var body: some View {
		List {
			if !available {
				Text(L10n.DesktopSettings.unavailable)
			} else if let catalog {
				Section {
					Button(L10n.SSH.addHost, systemImage: "plus") { editor = .host(nil) }
						.accessibilityIdentifier("ssh.new")
				} footer: {
					Text(L10n.SSH.security)
				}
				if catalog.hosts.isEmpty { Text(L10n.SSH.empty).foregroundStyle(Theme.dim) }
				ForEach(catalog.hosts) { host in
					Section {
						hostRow(host, catalog: catalog)
						ForEach(catalog.forwards.filter { $0.hostId == host.id }) { forward in
							forwardRow(forward)
						}
					}
				}
			} else if failed {
				Text(L10n.DesktopSettings.failed).foregroundStyle(Theme.red)
				Button(L10n.Common.retry) { Task { await refresh() } }
			} else { ProgressView(L10n.DesktopSettings.loading) }
		}
		.disabled(busy)
		.overlay {
			if busy && catalog != nil {
				ProgressView(L10n.DesktopSettings.wait).padding().background(.regularMaterial, in: .rect(cornerRadius: 16))
			}
		}
		.navigationTitle(L10n.SSH.title)
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			Button(L10n.Integrations.refresh, systemImage: "arrow.clockwise") { Task { await refresh() } }
				.disabled(busy || !available)
		}
		.task(id: available) { if available { await refresh() } }
		.onChange(of: model.desktop?.pairingId) { _, _ in
			editor = nil
			dismiss()
		}
		.sheet(item: $editor) { edit in
			if let catalog {
				SSHForm(edit: edit, catalog: catalog) { result in
					editor = nil
					Task { await refresh() }
					if case let .changed(port?) = result { notice = "\(L10n.SSH.bound) 127.0.0.1:\(port)" }
				}
			}
		}
		.alert(L10n.SSH.remove, isPresented: Binding(get: { remove != nil }, set: { if !$0 { remove = nil } }), presenting: remove) { host in
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.SSH.remove, role: .destructive) { perform(.removeHost(host)) }
		} message: { host in Text("\(host.label) · \(host.target)\n\(L10n.SSH.removeWarning)") }
		.alert(L10n.SSH.stop, isPresented: Binding(get: { close != nil }, set: { if !$0 { close = nil } }), presenting: close) { forward in
			Button(L10n.Common.cancel, role: .cancel) {}
			Button(L10n.SSH.stop, role: .destructive) { perform(.closeForward(forward)) }
		} message: { forward in Text(verbatim: forward.route) }
		.alert(L10n.SSH.title, isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
			Button(L10n.Common.close) {}
		} message: { Text(notice ?? "") }
	}

	private func hostRow(_ host: RemoteSSHHost, catalog: DesktopSSHCatalog) -> some View {
		VStack(alignment: .leading, spacing: 7) {
			LabeledContent(host.label, value: host.status.title).font(.headline)
			Text(verbatim: host.target + (host.port.map { ":\($0)" } ?? ""))
				.font(.footnote.monospaced()).foregroundStyle(Theme.dim)
			LabeledContent(L10n.SSH.projects, value: String(host.projectCount)).font(.caption)
			HStack {
				Button(L10n.SSH.test) { perform(.testHost(host)) }
					.accessibilityIdentifier("ssh.test.\(host.id)")
				Spacer()
				Button(L10n.Scheduled.edit) { editor = .host(host) }
				Menu {
					Button(L10n.SSH.addProject, systemImage: "folder.badge.plus") { editor = .project(host) }
					Button(L10n.SSH.openForward, systemImage: "arrow.right.arrow.left") { editor = .forward(host) }
					Button(L10n.SSH.remove, systemImage: "trash", role: .destructive) { remove = host }
						.disabled(!catalog.canRemove(host))
				} label: {
					Image(systemName: "ellipsis.circle").frame(width: 44, height: 44)
				}
				.accessibilityLabel(L10n.Integrations.actions)
				.accessibilityIdentifier("ssh.more.\(host.id)")
			}
			.buttonStyle(.borderless)
		}
	}

	private func forwardRow(_ forward: RemoteSSHForward) -> some View {
		VStack(alignment: .leading, spacing: 6) {
			if let label = forward.label { Text(verbatim: label) }
			Text(verbatim: forward.route).font(.footnote.monospaced())
			HStack {
				Text(forward.stateLabel).foregroundStyle(Theme.dim)
				Spacer()
				if forward.source == .plugin { Text(L10n.SSH.plugin).foregroundStyle(Theme.dim) }
				if forward.canRetry { Button(L10n.Common.retry) { perform(.retryForward(forward)) } }
				if forward.canClose { Button(L10n.SSH.stop, role: .destructive) { close = forward } }
			}
			.font(.subheadline)
			.buttonStyle(.borderless)
		}
	}

	private func refresh() async {
		guard !busy else { return }
		busy = true
		failed = false
		defer { busy = false }
		do { catalog = try await model.desktopSSH() }
		catch { catalog = nil; failed = true }
	}

	private func perform(_ action: DesktopSSHAction) {
		guard !busy, let catalog else { return }
		busy = true
		Task {
			do throws(DesktopSettingsIssue) {
				let result = try await model.manageDesktopSSH(action, in: catalog)
				switch result {
				case .tested(let ok): notice = ok ? L10n.SSH.success : L10n.SSH.failure
				case .changed(let port): notice = port.map { "\(L10n.SSH.bound) 127.0.0.1:\($0)" }
				}
			} catch {
				notice = error.message
			}
			busy = false
			await refresh()
		}
	}
}

private struct SSHForm: View {
	let edit: SSHEdit
	let catalog: DesktopSSHCatalog
	let saved: (DesktopSSHResult) -> Void
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@State private var name = ""
	@State private var target = ""
	@State private var port = ""
	@State private var remote = ""
	@State private var path = ""
	@State private var busy = false
	@State private var problem: DesktopSettingsIssue?

	init(edit: SSHEdit, catalog: DesktopSSHCatalog, saved: @escaping (DesktopSSHResult) -> Void) {
		self.edit = edit
		self.catalog = catalog
		self.saved = saved
		if case let .host(host?) = edit {
			_name = State(initialValue: host.label)
			_target = State(initialValue: host.target)
			_port = State(initialValue: host.port.map(String.init) ?? "")
		}
	}

	private var action: DesktopSSHAction? {
		guard port.isEmpty || Int(port) != nil else { return nil }
		let optionalName = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : name
		switch edit {
		case let .host(host): return .saveHost(host: host, label: name, target: target, port: Int(port))
		case let .project(host): return .addProject(host, remotePath: path, name: optionalName)
		case let .forward(host):
			guard let remotePort = Int(remote) else { return nil }
			return .openForward(host, remotePort: remotePort, localPort: Int(port), label: optionalName)
		}
	}

	var body: some View {
		NavigationStack {
			Form {
				switch edit {
				case let .host(host):
					Section {
						TextField(L10n.SSH.label, text: $name).accessibilityIdentifier("ssh.label")
						TextField(L10n.SSH.target, text: $target)
							.disabled(host?.targetEditable == false).accessibilityIdentifier("ssh.target")
						TextField(L10n.SSH.port, text: $port).keyboardType(.numberPad).disabled(host?.targetEditable == false)
					} footer: {
						Text(host?.targetEditable == false ? L10n.SSH.locked : L10n.SSH.hostHint)
					}
				case let .project(host):
					Section {
						TextField(L10n.SSH.path, text: $path).accessibilityIdentifier("ssh.path")
						TextField(L10n.SSH.optionalLabel, text: $name)
					} header: { Text(verbatim: host.label) } footer: { Text(L10n.SSH.pathHint) }
				case let .forward(host):
					Section {
						TextField(L10n.SSH.remotePort, text: $remote).keyboardType(.numberPad).accessibilityIdentifier("ssh.remote")
						TextField(L10n.SSH.localPort, text: $port).keyboardType(.numberPad)
						TextField(L10n.SSH.optionalLabel, text: $name)
					} header: { Text(verbatim: host.label) } footer: { Text(L10n.SSH.forwardHint) }
				}
				if let problem { Text(problem.message).foregroundStyle(Theme.red) }
				Section {
					Button(L10n.Common.save) { if let action { Task { await submit(action) } } }
						.disabled(!model.online || action?.isValid(in: catalog) != true || problem == .conflict)
						.accessibilityIdentifier("ssh.save")
				} footer: { Text(L10n.SSH.security) }
			}
			.textInputAutocapitalization(.never)
			.autocorrectionDisabled()
			.disabled(busy)
			.overlay {
				if busy { ProgressView(L10n.DesktopSettings.wait).padding().background(.regularMaterial, in: .rect(cornerRadius: 16)) }
			}
			.navigationTitle(edit.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) { Button(L10n.Common.close) { dismiss() } }
			}
			.interactiveDismissDisabled(busy)
		}
	}

	private func submit(_ action: DesktopSSHAction) async {
		guard !busy else { return }
		busy = true
		defer { busy = false }
		do { saved(try await model.manageDesktopSSH(action, in: catalog)) }
		catch { problem = error }
	}
}
