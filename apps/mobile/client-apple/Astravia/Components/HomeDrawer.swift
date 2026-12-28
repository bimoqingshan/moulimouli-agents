import SwiftUI
import UIKit
import AstraviaKit

extension EnvironmentValues {
	/// True while Home stays pinned beside the slot on wide windows (iPad / Stage Manager).
	@Entry var homeBeside = false
	/// Exact width of the active detail pane, known before a newly pushed page lays out.
	@Entry var slotWidth: CGFloat = 0
}

/// Layered drawer occupying ~84% width on compact devices; the main canvas shifts right
/// with rounded corners and closes when tapped. Pinned beside the slot on wide iPad windows.
struct HomeDrawer<Content: View, Drawer: View>: View {
	var enabled: Bool
	@ViewBuilder var content: Content
	@ViewBuilder var drawer: Drawer
	@Environment(Router.self) private var router
	@Environment(\.horizontalSizeClass) private var horizontalSizeClass
	@State private var drag: CGFloat = 0

	var body: some View {
		GeometryReader { proxy in
			let width = proxy.size.width
			let canPin = horizontalSizeClass == .regular && AdaptiveLayout.showsSidebarBeside(windowWidth: width, paired: enabled)
			let pinned = canPin && router.sidebarVisible
			let sidebar = CGFloat(AdaptiveLayout.sidebarWidth(for: width))
			let drawerWidth = canPin ? sidebar : min(width * 0.84, 340)
			let base: CGFloat = router.drawerOpen ? 1 : 0
			let progress: CGFloat = canPin ? 0 : (drawerWidth > 0 ? min(max(base + drag / drawerWidth, 0), 1) : base)
			let open = !canPin && router.drawerOpen
			let slotWidth = pinned ? max(0, width - sidebar) : width
			let cornerRadius: CGFloat = canPin ? 0 : progress * 24

			ZStack(alignment: .leading) {
				if enabled {
					drawer
						.frame(width: drawerWidth)
						.offset(x: canPin ? (router.sidebarVisible ? 0 : -sidebar) : (progress - 1) * drawerWidth * 0.22)
						.opacity(canPin ? 1 : Double(0.6 + 0.4 * progress))
						.allowsHitTesting(pinned || open)
						.accessibilityHidden(!pinned && !open)
						.accessibilityAction(.escape) { if !canPin { router.closeDrawer() } }
						.gesture(DrawerPan(
							opens: false,
							canBegin: { !canPin && router.drawerOpen },
							onChange: { drag = min(0, $0) },
							onEnd: { settle(translation: $0, velocity: $1, width: drawerWidth, beside: canPin) }
						))
				}

				content
					.frame(width: slotWidth)
					.environment(\.slotWidth, slotWidth)
					.clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
					.shadow(color: Color.black.opacity(canPin ? 0 : 0.14 * Double(progress)), radius: 18, x: -6, y: 0)
					.overlay {
						if !canPin && progress > 0.01 {
							Color.black.opacity(0.03 * Double(progress))
								.ignoresSafeArea()
								.contentShape(Rectangle())
								.onTapGesture {
									withAnimation(.snappy) {
										drag = 0
										router.drawerOpen = false
									}
								}
						}
					}
					.offset(x: pinned ? sidebar : (canPin ? 0 : progress * drawerWidth))
					.accessibilityHidden(open)
					.gesture(DrawerPan(
						opens: true,
						canBegin: { !canPin && enabled && !router.drawerOpen },
						onChange: { drag = max(0, $0) },
						onEnd: { settle(translation: $0, velocity: $1, width: drawerWidth, beside: canPin) }
					))
			}
			.frame(width: width, height: proxy.size.height, alignment: .leading)
			.environment(\.homeBeside, canPin)
			.onChange(of: canPin, initial: true) { _, isBeside in
				router.homeBeside = isBeside
				if isBeside {
					drag = 0
					router.drawerOpen = false
				}
			}
		}
	}

	private func settle(translation: CGFloat, velocity: CGFloat, width: CGFloat, beside: Bool) {
		guard !beside else { return }
		let reached = (router.drawerOpen ? 1 : 0) + translation / max(width, 1)
		let open = abs(velocity) > 500 ? velocity > 0 : reached > 0.45
		withAnimation(.snappy) {
			drag = 0
			router.drawerOpen = open
		}
	}
}

/// Minimalist double-line drawer toggle on compact devices, sidebar toggle on iPad.
struct DrawerButton: View {
	@Environment(Router.self) private var router
	@Environment(\.homeBeside) private var homeBeside

	var body: some View {
		Button {
			tapHaptic()
			if homeBeside {
				router.toggleSidebar()
			} else {
				router.openDrawer()
			}
		} label: {
			if homeBeside {
				Image(systemName: "sidebar.left")
			} else {
				DoubleLineMenuIcon(color: Theme.ink)
			}
		}
		.accessibilityLabel(L10n.Home.title)
		.accessibilityIdentifier("drawer.open")
	}
}

private struct DrawerPan: UIGestureRecognizerRepresentable {
	var opens: Bool
	var canBegin: () -> Bool
	var onChange: (CGFloat) -> Void
	var onEnd: (CGFloat, CGFloat) -> Void

	func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator(opens: opens) }

	func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
		let pan = UIPanGestureRecognizer()
		pan.delegate = context.coordinator
		return pan
	}

	func updateUIGestureRecognizer(_ pan: UIPanGestureRecognizer, context: Context) {
		context.coordinator.canBegin = canBegin
	}

	func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
		if opens, pan.state == .began { dismissKeyboard() }
		let translation = pan.translation(in: pan.view).x
		switch pan.state {
		case .began, .changed: onChange(translation)
		case .ended: onEnd(translation, pan.velocity(in: pan.view).x)
		case .cancelled, .failed: onEnd(0, 0)
		default: break
		}
	}

	final class Coordinator: NSObject, UIGestureRecognizerDelegate {
		let opens: Bool
		var canBegin: () -> Bool = { false }

		init(opens: Bool) { self.opens = opens }

		func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
			guard canBegin(), let pan = recognizer as? UIPanGestureRecognizer, let view = pan.view else { return false }
			let velocity = pan.velocity(in: view)
			guard (velocity.x > 0) == opens, abs(velocity.x) > abs(velocity.y) * 1.5 else { return false }
			if opens {
				let start = pan.location(in: nil).x - pan.translation(in: nil).x
				return start <= 24
			}
			var hit = view.hitTest(pan.location(in: view), with: nil)
			while let current = hit, current !== view {
				if let scroll = current as? UIScrollView, scrollsSideways(scroll) { return false }
				hit = current.superview
			}
			return true
		}

		func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
			guard let scroll = other.view as? UIScrollView else { return false }
			return !scrollsSideways(scroll)
		}

		private func scrollsSideways(_ scroll: UIScrollView) -> Bool {
			scroll.contentSize.width > scroll.bounds.width + 1
		}
	}
}
