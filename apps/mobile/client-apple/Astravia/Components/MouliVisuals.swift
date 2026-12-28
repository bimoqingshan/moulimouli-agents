import SwiftUI
import AstraviaKit

extension EnvironmentValues {
	@Entry var chatFontScale: CGFloat = 1.0
}

enum MouliBadgeColors {
	static let slate = Color(red: 0x6B / 255, green: 0x72 / 255, blue: 0x80 / 255)
	static let blue = Color(red: 0x25 / 255, green: 0x63 / 255, blue: 0xEB / 255)
	static let sky = Color(red: 0x0E / 255, green: 0xA5 / 255, blue: 0xE9 / 255)
	static let violet = Color(red: 0x7C / 255, green: 0x3A / 255, blue: 0xED / 255)
	static let teal = Color(red: 0x0D / 255, green: 0x94 / 255, blue: 0x88 / 255)
	static let orange = Color(red: 0xEA / 255, green: 0x58 / 255, blue: 0x0C / 255)
	static let green = Color(red: 0x16 / 255, green: 0xA3 / 255, blue: 0x4A / 255)
	static let userAvatarBg = Color(red: 0x9C / 255, green: 0xD9 / 255, blue: 0x5B / 255)
	static let userAvatarInk = Color(red: 0x2B / 255, green: 0x4B / 255, blue: 0x10 / 255)
}

/// MouliMouli brand avatar with soft blue circular halo, matching the hero auth, drawer, and settings style.
struct MouliBrandAvatar: View {
	var size: CGFloat
	var showBackdrop: Bool = true

	var body: some View {
		Canvas { ctx, sz in
			let w = sz.width
			let h = sz.height
			let cx = w / 2
			if showBackdrop {
				let bg = Path(ellipseIn: CGRect(x: w * 0.02, y: h * 0.02, width: w * 0.96, height: h * 0.96))
				ctx.fill(
					bg,
					with: .radialGradient(
						Gradient(colors: [
							Color(red: 0xCD / 255, green: 0xE5 / 255, blue: 0xFF / 255),
							Color(red: 0xB8 / 255, green: 0xDA / 255, blue: 0xFF / 255),
						]),
						center: CGPoint(x: cx, y: h * 0.46),
						startRadius: 0,
						endRadius: w * 0.50
					)
				)
			}
			// Shoulders & red scarf
			ctx.fill(
				Path(ellipseIn: CGRect(x: cx - w * 0.27, y: h * 0.53, width: w * 0.54, height: h * 0.54)),
				with: .color(Color(red: 0x1F / 255, green: 0x23 / 255, blue: 0x29 / 255))
			)
			ctx.fill(
				Path(roundedRect: CGRect(x: cx - w * 0.16, y: h * 0.59, width: w * 0.32, height: h * 0.16), cornerRadius: w * 0.08),
				with: .color(Color(red: 0xC6 / 255, green: 0x28 / 255, blue: 0x39 / 255))
			)
			// Hair
			ctx.fill(
				Path(ellipseIn: CGRect(x: cx - w * 0.28, y: h * 0.13, width: w * 0.56, height: h * 0.56)),
				with: .color(Color(red: 0x2B / 255, green: 0x1F / 255, blue: 0x1E / 255))
			)
			// Face
			ctx.fill(
				Path(ellipseIn: CGRect(x: cx - w * 0.205, y: h * 0.235, width: w * 0.41, height: h * 0.41)),
				with: .color(Color(red: 0xFC / 255, green: 0xE2 / 255, blue: 0xD4 / 255))
			)
			// Bangs
			let bangs = Path { p in
				p.addArc(center: CGPoint(x: cx, y: h * 0.31), radius: w * 0.22, startAngle: .degrees(190), endAngle: .degrees(350), clockwise: false)
				p.closeSubpath()
			}
			ctx.fill(bangs, with: .color(Color(red: 0x2B / 255, green: 0x1F / 255, blue: 0x1E / 255)))
			// Cheeks
			let cheekColor = Color(red: 0xF5 / 255, green: 0xA3 / 255, blue: 0xA3 / 255).opacity(0.45)
			ctx.fill(Path(ellipseIn: CGRect(x: cx - w * 0.153, y: h * 0.447, width: w * 0.076, height: w * 0.076)), with: .color(cheekColor))
			ctx.fill(Path(ellipseIn: CGRect(x: cx + w * 0.077, y: h * 0.447, width: w * 0.076, height: w * 0.076)), with: .color(cheekColor))
			// Eyes
			let eyeColor = Color(red: 0x24 / 255, green: 0x1A / 255, blue: 0x19 / 255)
			let eyeR = w * 0.036
			ctx.fill(Path(ellipseIn: CGRect(x: cx - w * 0.075 - eyeR, y: h * 0.445 - eyeR, width: eyeR * 2, height: eyeR * 2)), with: .color(eyeColor))
			ctx.fill(Path(ellipseIn: CGRect(x: cx + w * 0.075 - eyeR, y: h * 0.445 - eyeR, width: eyeR * 2, height: eyeR * 2)), with: .color(eyeColor))
			// Highlights
			let hiR = w * 0.013
			ctx.fill(Path(ellipseIn: CGRect(x: cx - w * 0.086 - hiR, y: h * 0.433 - hiR, width: hiR * 2, height: hiR * 2)), with: .color(.white))
			ctx.fill(Path(ellipseIn: CGRect(x: cx + w * 0.064 - hiR, y: h * 0.433 - hiR, width: hiR * 2, height: hiR * 2)), with: .color(.white))
			// Smile
			var smile = Path()
			smile.addArc(center: CGPoint(x: cx, y: h * 0.495), radius: w * 0.055, startAngle: .degrees(20), endAngle: .degrees(160), clockwise: false)
			ctx.stroke(smile, with: .color(Color(red: 0x8C / 255, green: 0x45 / 255, blue: 0x40 / 255)), style: StrokeStyle(lineWidth: max(1.2, w * 0.022), lineCap: .round))
		}
		.frame(width: size, height: size)
		.accessibilityHidden(true)
	}
}

/// Rounded-square colored badge matching the grouped settings card design.
struct SettingsIconBadge: View {
	var systemName: String
	var color: Color
	var size: CGFloat = 30

	var body: some View {
		RoundedRectangle(cornerRadius: 8, style: .continuous)
			.fill(color)
			.frame(width: size, height: size)
			.overlay {
				Image(systemName: systemName)
					.font(.system(size: size * 0.52, weight: .semibold))
					.foregroundStyle(.white)
			}
			.accessibilityHidden(true)
	}
}

struct UserAvatarCircle: View {
	var name: String
	var size: CGFloat = 36

	private var initial: String? {
		let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
		guard let ch = trimmed.first else { return nil }
		return String(ch).uppercased()
	}

	var body: some View {
		Circle()
			.fill(MouliBadgeColors.userAvatarBg)
			.frame(width: size, height: size)
			.overlay {
				if let initial {
					Text(initial)
						.font(.system(size: size * 0.44, weight: .bold))
						.foregroundStyle(MouliBadgeColors.userAvatarInk)
				} else {
					Image(systemName: "person.fill")
						.font(.system(size: size * 0.52))
						.foregroundStyle(MouliBadgeColors.userAvatarInk)
				}
			}
	}
}

struct DoubleLineMenuIcon: View {
	var color: Color = Theme.ink
	var size: CGFloat = 20

	var body: some View {
		Canvas { ctx, sz in
			let stroke = StrokeStyle(lineWidth: 2, lineCap: .round)
			let inset = sz.width * 0.14
			let end = sz.width - inset
			var p = Path()
			p.move(to: CGPoint(x: inset, y: sz.height * 0.36))
			p.addLine(to: CGPoint(x: end, y: sz.height * 0.36))
			p.move(to: CGPoint(x: inset, y: sz.height * 0.64))
			p.addLine(to: CGPoint(x: end, y: sz.height * 0.64))
			ctx.stroke(p, with: .color(color), style: stroke)
		}
		.frame(width: size, height: size)
	}
}
