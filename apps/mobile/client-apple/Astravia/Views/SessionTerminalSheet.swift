import AstraviaKit
import SwiftUI

struct SessionTerminalSheet: View {
	let sessionId: String
	@Environment(AppModel.self) private var model
	@Environment(\.dismiss) private var dismiss
	@Environment(\.scenePhase) private var scenePhase
	@State private var terminal: SessionTerminal?
	@State private var input = ""
	@State private var confirmEnd = false

	private var available: Bool { model.online && model.link.desktop?.allowsSessionTerminal == true }

	var body: some View {
		NavigationStack {
			VStack(alignment: .leading, spacing: 12) {
				if let terminal, terminal.phase == .ready || terminal.phase == .exited {
					console(terminal)
					if terminal.phase == .ready {
						keyboard(terminal)
					} else {
						Text(L10n.Terminal.exited).foregroundStyle(Theme.dim)
						Button(L10n.Common.close) { dismiss() }
					}
				} else if let terminal, terminal.phase == .opening || terminal.phase == .closing {
					ProgressView(terminal.phase == .opening ? L10n.Terminal.waiting : L10n.Terminal.closing)
					if terminal.phase == .opening {
						Button(L10n.Common.cancel) { Task { await terminal.close() } }
							.accessibilityIdentifier("terminal.cancel")
					}
				} else {
					Text(model.session(sessionId)?.projectCwd ?? "").font(.footnote.monospaced())
					Text(L10n.Terminal.warning).foregroundStyle(Theme.dim)
					if let terminal { Text(status(terminal.phase)).font(.callout) }
					Button(L10n.Terminal.open, systemImage: "terminal") {
						guard let session = model.sessionTerminal(sessionId) else { return }
						input = ""
						terminal = session
						Task { await session.open() }
					}
					.buttonStyle(.borderedProminent)
					.disabled(!available)
					.accessibilityIdentifier("terminal.open")
				}
			}
			.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
			.padding()
			.navigationTitle(L10n.Terminal.title)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button(L10n.Common.close) {
						if terminal?.phase == .ready { confirmEnd = true }
						else { dismiss() }
					}
				}
				if terminal?.phase == .ready {
					ToolbarItem(placement: .destructiveAction) {
						Button(L10n.Terminal.end, role: .destructive) { confirmEnd = true }
							.accessibilityIdentifier("terminal.end")
					}
				}
			}
			.alert(L10n.Terminal.end, isPresented: $confirmEnd) {
				Button(L10n.Common.cancel, role: .cancel) {}
				Button(L10n.Terminal.end, role: .destructive) {
					if let terminal { Task { await terminal.close() } }
				}
			} message: {
				Text(L10n.Terminal.endWarning)
			}
			.interactiveDismissDisabled(terminal?.phase == .ready)
			.task(id: terminal?.phase) {
				guard let terminal else { return }
				while terminal.phase == .ready, !Task.isCancelled {
					do { try await Task.sleep(for: .milliseconds(900)) } catch { return }
					await terminal.read()
				}
			}
			.onChange(of: model.desktop?.pairingId) { _, _ in dismiss() }
			.onChange(of: scenePhase) { _, phase in
				if phase == .background, let terminal { Task { await terminal.close() } }
			}
			.onDisappear {
				if let terminal { Task { await terminal.close() } }
			}
		}
	}

	@ViewBuilder private func console(_ session: SessionTerminal) -> some View {
		HStack {
			Text(backend(session.backend)).font(.caption.weight(.medium))
			Spacer()
			if session.canResize && session.phase == .ready {
				Picker(L10n.Terminal.columns, selection: Binding(
					get: { session.width },
					set: { value in Task { _ = await session.resize(columns: value) } }
				)) {
					ForEach(SessionTerminal.columns, id: \.self) { count in
						Text(verbatim: "\(count) × 24").tag(count)
					}
				}
				.disabled(session.sending)
				.accessibilityIdentifier("terminal.width")
			} else if !session.canResize {
				Text(L10n.Terminal.fixed).font(.caption).foregroundStyle(Theme.dim)
			}
		}
		if session.truncated { Text(L10n.Terminal.truncated).font(.caption).foregroundStyle(Theme.dim) }
		ScrollView([.vertical, .horizontal]) {
			Text(verbatim: session.text)
				.font(.system(.footnote, design: .monospaced))
				.fixedSize()
				.textSelection(.enabled)
				.padding(10)
				.accessibilityIdentifier("terminal.output")
		}
		.defaultScrollAnchor(.bottomLeading)
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.background(Theme.card2, in: .rect(cornerRadius: 10))
	}

	@ViewBuilder private func keyboard(_ session: SessionTerminal) -> some View {
		ScrollView(.horizontal, showsIndicators: false) {
			HStack {
				Button(L10n.Terminal.interrupt) { send(session, data: "\u{03}") }
				Button(L10n.Terminal.tab) { send(session, data: "\t") }
				Button(L10n.Terminal.up, systemImage: "arrow.up") { send(session, data: "\u{1b}[A") }
				Button(L10n.Terminal.down, systemImage: "arrow.down") { send(session, data: "\u{1b}[B") }
				Button(L10n.Terminal.backspace, systemImage: "delete.left") { send(session, data: "\u{7f}") }
			}
			.buttonStyle(.bordered)
			.disabled(session.sending)
		}
		TextField(L10n.Terminal.input, text: $input)
			.textFieldStyle(.roundedBorder)
			.font(.body.monospaced())
			.textInputAutocapitalization(.never)
			.autocorrectionDisabled()
			.onSubmit { send(session, data: input + "\r", clear: true) }
			.accessibilityIdentifier("terminal.input")
		let length = input.utf16.count
		if length >= SessionTerminal.inputLimit {
			Text(L10n.Terminal.limit).font(.caption).foregroundStyle(Theme.red)
		}
		HStack {
			Button(L10n.Terminal.raw) { send(session, data: input, clear: true) }
				.disabled(input.isEmpty || length > SessionTerminal.inputLimit)
				.accessibilityIdentifier("terminal.raw")
			Spacer()
			Button(L10n.Terminal.enter, systemImage: "return") { send(session, data: input + "\r", clear: true) }
				.buttonStyle(.borderedProminent)
				.disabled(length >= SessionTerminal.inputLimit)
				.accessibilityIdentifier("terminal.enter")
		}
		.disabled(session.sending)
	}

	private func send(_ session: SessionTerminal, data: String, clear: Bool = false) {
		guard !session.sending, data.utf16.count <= SessionTerminal.inputLimit else { return }
		let original = input
		if clear { input = "" }
		Task {
			if await !session.write(data), clear, input.isEmpty, terminal === session { input = original }
		}
	}

	private func backend(_ backend: SessionTerminal.Backend?) -> String {
		switch backend {
		case .local: L10n.Terminal.local
		case .helper: L10n.Terminal.helper
		case .tty: L10n.Terminal.tty
		case nil: ""
		}
	}

	private func status(_ phase: SessionTerminal.Phase) -> String {
		switch phase {
		case .closed: L10n.Terminal.closed
		case .cancelled: L10n.DesktopSettings.cancelled
		case .busy: L10n.Terminal.busy
		case .failed: L10n.Terminal.failed
		case .disconnected: L10n.Terminal.disconnected
		default: ""
		}
	}
}
