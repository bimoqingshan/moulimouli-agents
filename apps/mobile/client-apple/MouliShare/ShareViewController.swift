import AstraviaKit
import UIKit

final class ShareViewController: UIViewController {
	private let message = UILabel()
	private let save = UIButton(configuration: .filled())
	private let cancel = UIButton(configuration: .plain())

	override func viewDidLoad() {
		super.viewDidLoad()
		view.backgroundColor = .systemBackground
		message.text = L10n.IncomingShare.explain
		message.numberOfLines = 0
		message.font = .preferredFont(forTextStyle: .body)
		message.adjustsFontForContentSizeCategory = true
		save.setTitle(L10n.IncomingShare.save, for: .normal)
		save.addTarget(self, action: #selector(saveDraft), for: .touchUpInside)
		cancel.setTitle(L10n.Common.cancel, for: .normal)
		cancel.addTarget(self, action: #selector(cancelShare), for: .touchUpInside)
		let stack = UIStackView(arrangedSubviews: [message, save, cancel])
		stack.axis = .vertical
		stack.spacing = 16
		stack.translatesAutoresizingMaskIntoConstraints = false
		view.addSubview(stack)
		NSLayoutConstraint.activate([
			stack.leadingAnchor.constraint(equalTo: view.layoutMarginsGuide.leadingAnchor),
			stack.trailingAnchor.constraint(equalTo: view.layoutMarginsGuide.trailingAnchor),
			stack.centerYAnchor.constraint(equalTo: view.safeAreaLayoutGuide.centerYAnchor),
		])
	}

	@objc private func cancelShare() {
		extensionContext?.cancelRequest(withError: CocoaError(.userCancelled))
	}

	@objc private func saveDraft() {
		guard let context = extensionContext else { return }
		save.isEnabled = false
		cancel.isEnabled = false
		Task {
			do {
				guard let inbox = SharedDraftInbox.shared else { throw CocoaError(.fileWriteNoPermission) }
				let writer = try SharedDraftInbox.Writer(inbox: inbox)
				for case let item as NSExtensionItem in context.inputItems {
					let providers = item.attachments ?? []
					if providers.isEmpty, let text = item.attributedContentText?.string {
						try writer.append(text: text)
					}
					for provider in providers { try await writer.append(provider) }
				}
				try writer.save()
				context.completeRequest(returningItems: nil)
			} catch {
				message.text = L10n.IncomingShare.failed
				save.isEnabled = true
				cancel.isEnabled = true
			}
		}
	}
}
