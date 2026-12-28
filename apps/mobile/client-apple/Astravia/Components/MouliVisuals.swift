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

/// Phases matching `home-dynamic-logo.tsx` in moulimouli-canvas.
nonisolated enum MouliLogoPhase: String, Sendable {
	case wordmark, play, idle, lookUp, working, waiting, done
}

/// Pure animation snapshot for one frame of the MouliMouli mascot logo.
nonisolated struct MouliLogoFrame: Sendable {
	var phase: MouliLogoPhase
	var headY: Double
	var headRotDeg: Double
	var headScaleX: Double
	var headScaleY: Double
	var eyeTx: Double
	var eyeTy: Double
	var eyeScaleX: Double
	var eyeScaleY: Double
	var eyeRotDeg: Double
	var pillOpacity: Double
	var playOpacity: Double
	var playScale: Double
	var smileOpacity: Double
	var smileScale: Double
	var orbitWorkingOpacity: Double
	var orbitDoneOpacity: Double
	var dashOffset1: Double
	var dashOffset2: Double
}

/// Pure 14.8-second 7-phase state machine ported from
/// `moulimouli-canvas/web/src/components/home/home-dynamic-logo.tsx`.
nonisolated enum MouliLogoMotion {
	static let cycleDurationMs: Double = 14_800
	static let replayOffsetMs: Double = 2_850

	static func smoothstep(_ edge0: Double, _ edge1: Double, _ x: Double) -> Double {
		guard edge1 > edge0 else { return x >= edge1 ? 1 : 0 }
		let t = max(0, min(1, (x - edge0) / (edge1 - edge0)))
		return t * t * (3 - 2 * t)
	}

	static func phaseAt(_ cycleMs: Double) -> (phase: MouliLogoPhase, progress: Double) {
		let wrapped = (cycleMs.truncatingRemainder(dividingBy: cycleDurationMs) + cycleDurationMs).truncatingRemainder(dividingBy: cycleDurationMs)
		if wrapped < 2_800 { return (.wordmark, wrapped / 2_800) }
		if wrapped < 5_300 { return (.play, (wrapped - 2_800) / 2_500) }
		if wrapped < 7_500 { return (.idle, (wrapped - 5_300) / 2_200) }
		if wrapped < 9_100 { return (.lookUp, (wrapped - 7_500) / 1_600) }
		if wrapped < 11_700 { return (.working, (wrapped - 9_100) / 2_600) }
		if wrapped < 13_000 { return (.waiting, (wrapped - 11_700) / 1_300) }
		return (.done, (wrapped - 13_000) / 1_800)
	}

	static let staticFrame = MouliLogoFrame(
		phase: .wordmark,
		headY: 0,
		headRotDeg: 0,
		headScaleX: 1,
		headScaleY: 1,
		eyeTx: 0,
		eyeTy: 0,
		eyeScaleX: 1,
		eyeScaleY: 1,
		eyeRotDeg: 0,
		pillOpacity: 1,
		playOpacity: 0,
		playScale: 0.55,
		smileOpacity: 0,
		smileScale: 0.82,
		orbitWorkingOpacity: 0,
		orbitDoneOpacity: 0,
		dashOffset1: 0,
		dashOffset2: 0
	)

	static func frame(elapsedMs: Double, nowMs: Double, clickPulse: Double = 0) -> MouliLogoFrame {
		let cycleMs = (elapsedMs.truncatingRemainder(dividingBy: cycleDurationMs) + cycleDurationMs).truncatingRemainder(dividingBy: cycleDurationMs)
		let (phase, progress) = phaseAt(cycleMs)

		let breath = sin(nowMs * 0.0022)
		var headY = breath * 0.9
		var headRot = breath * 0.8
		var headScaleX = 1 - breath * 0.008
		var headScaleY = 1 + breath * 0.01

		if clickPulse > 0.01 {
			headY -= clickPulse * 4.5
			headScaleX -= clickPulse * 0.04
			headScaleY += clickPulse * 0.055
		}

		var eyeTx = 0.0
		var eyeTy = 0.0
		var eyeScaleX = 1.0
		var eyeScaleY = 1.0
		var eyeRot = 0.0
		var pillOpacity = 1.0
		var playOpacity = 0.0
		var playScale = 0.55
		var smileOpacity = 0.0
		var smileScale = 0.82
		var orbitWorkingOpacity = 0.0
		var orbitDoneOpacity = 0.0

		let blinkWave = cycleMs.truncatingRemainder(dividingBy: 3_400) / 3_400
		var blinkScaleY = 1.0
		if (phase == .wordmark || phase == .idle) && blinkWave > 0.86 && blinkWave < 0.92 {
			let bt = (blinkWave - 0.86) / 0.06
			blinkScaleY = 1 - sin(bt * .pi) * 0.9
		}

		switch phase {
		case .wordmark:
			eyeScaleY = blinkScaleY
		case .play:
			let enter = smoothstep(0.0, 0.22, progress)
			let exit = 1 - smoothstep(0.76, 1.0, progress)
			let envelope = enter * exit
			pillOpacity = 1 - envelope
			playOpacity = envelope
			playScale = 0.58 + envelope * 0.44 + sin(progress * .pi * 2) * 0.04 * envelope
			headY -= envelope * 2.2
			headRot += sin(progress * .pi) * 3.8
			headScaleX += sin(progress * .pi) * 0.02
			headScaleY -= sin(progress * .pi) * 0.018
		case .idle:
			let settle = smoothstep(0, 0.24, progress)
			eyeScaleX = 0.9 + settle * 0.1
			eyeScaleY = (0.86 + settle * 0.14) * blinkScaleY
		case .lookUp:
			let env = smoothstep(0, 0.25, progress) * (1 - smoothstep(0.78, 1, progress))
			eyeTx = 4.1 * env
			eyeTy = -3.3 * env
			headY -= env * 3.1
			headRot -= env * 4.2
			headScaleX -= env * 0.015
			headScaleY += env * 0.024
		case .working:
			let env = smoothstep(0, 0.18, progress) * (1 - smoothstep(0.84, 1, progress))
			let bob = sin(progress * .pi * 4)
			headY += bob * 2.1 * env - env * 1.4
			headRot += sin(progress * .pi * 2) * 4.5 * env
			headScaleX += cos(progress * .pi * 4) * 0.026 * env
			headScaleY -= cos(progress * .pi * 4) * 0.028 * env
			eyeTx = sin(progress * .pi * 3) * 3.4 * env
			eyeTy = -1.2 * env
			eyeScaleY = 1 - env * 0.3
			eyeRot = -6.5 * env
			orbitWorkingOpacity = env * 0.88
		case .waiting:
			let env = smoothstep(0, 0.25, progress) * (1 - smoothstep(0.78, 1, progress))
			eyeScaleX = 1 + env * 0.24
			eyeScaleY = 1 - env * 0.76
			headY += env * 1.3
			headScaleX += env * 0.018
			headScaleY -= env * 0.022
		case .done:
			let enter = smoothstep(0, 0.22, progress)
			let exit = 1 - smoothstep(0.76, 1, progress)
			let env = enter * exit
			pillOpacity = 1 - env
			smileOpacity = env
			smileScale = 0.76 + env * 0.26
			let hop = sin(min(1, progress * 1.5) * .pi)
			headY -= hop * 4.6 * env
			headScaleX -= hop * 0.032 * env
			headScaleY += hop * 0.048 * env
			orbitDoneOpacity = env * 0.82
		}

		let dashOffset1 = -(nowMs * 0.065).truncatingRemainder(dividingBy: 240)
		let dashOffset2 = (nowMs * 0.052).truncatingRemainder(dividingBy: 240)

		return MouliLogoFrame(
			phase: phase,
			headY: headY,
			headRotDeg: headRot,
			headScaleX: headScaleX,
			headScaleY: headScaleY,
			eyeTx: eyeTx,
			eyeTy: eyeTy,
			eyeScaleX: eyeScaleX,
			eyeScaleY: eyeScaleY,
			eyeRotDeg: eyeRot,
			pillOpacity: max(0, min(1, pillOpacity)),
			playOpacity: max(0, min(1, playOpacity)),
			playScale: playScale,
			smileOpacity: max(0, min(1, smileOpacity)),
			smileScale: smileScale,
			orbitWorkingOpacity: max(0, min(1, orbitWorkingOpacity)),
			orbitDoneOpacity: max(0, min(1, orbitDoneOpacity)),
			dashOffset1: dashOffset1,
			dashOffset2: dashOffset2
		)
	}
}

/// Cached vector paths matching `MASCOT_HEAD_PATH` and orbit arcs in `home-dynamic-logo.tsx`.
nonisolated enum MouliMascotGeometry {
	static let headPath: Path = {
		var p = Path()
		p.move(to: CGPoint(x: 50.00, y: 42.43))
		p.addCurve(to: CGPoint(x: 29.10, y: 32.67), control1: CGPoint(x: 45.31, y: 36.96), control2: CGPoint(x: 38.87, y: 33.06))
		p.addCurve(to: CGPoint(x: 27.73, y: 13.72), control1: CGPoint(x: 23.44, y: 32.37), control2: CGPoint(x: 22.95, y: 22.51))
		p.addCurve(to: CGPoint(x: 24.02, y: 13.33), control1: CGPoint(x: 28.03, y: 13.04), control2: CGPoint(x: 26.27, y: 12.84))
		p.addCurve(to: CGPoint(x: 5.37, y: 33.84), control1: CGPoint(x: 11.33, y: 16.55), control2: CGPoint(x: 5.08, y: 25.83))
		p.addCurve(to: CGPoint(x: 9.67, y: 43.80), control1: CGPoint(x: 5.47, y: 38.13), control2: CGPoint(x: 7.23, y: 41.46))
		p.addCurve(to: CGPoint(x: 4.88, y: 61.57), control1: CGPoint(x: 6.45, y: 48.10), control2: CGPoint(x: 4.88, y: 53.96))
		p.addCurve(to: CGPoint(x: 4.88, y: 77.29), control1: CGPoint(x: 4.88, y: 67.14), control2: CGPoint(x: 4.88, y: 72.51))
		p.addCurve(to: CGPoint(x: 14.55, y: 86.96), control1: CGPoint(x: 4.88, y: 82.76), control2: CGPoint(x: 9.18, y: 86.96))
		p.addCurve(to: CGPoint(x: 24.22, y: 77.29), control1: CGPoint(x: 19.92, y: 86.96), control2: CGPoint(x: 24.22, y: 82.76))
		p.addCurve(to: CGPoint(x: 24.22, y: 63.23), control1: CGPoint(x: 24.22, y: 72.51), control2: CGPoint(x: 24.22, y: 67.63))
		p.addCurve(to: CGPoint(x: 32.62, y: 54.44), control1: CGPoint(x: 24.22, y: 57.28), control2: CGPoint(x: 27.73, y: 54.44))
		p.addCurve(to: CGPoint(x: 50.00, y: 64.01), control1: CGPoint(x: 39.06, y: 54.44), control2: CGPoint(x: 44.53, y: 62.35))
		p.addCurve(to: CGPoint(x: 67.38, y: 54.44), control1: CGPoint(x: 55.47, y: 62.35), control2: CGPoint(x: 60.94, y: 54.44))
		p.addCurve(to: CGPoint(x: 75.78, y: 63.23), control1: CGPoint(x: 72.27, y: 54.44), control2: CGPoint(x: 75.78, y: 57.28))
		p.addCurve(to: CGPoint(x: 75.78, y: 77.29), control1: CGPoint(x: 75.78, y: 67.63), control2: CGPoint(x: 75.78, y: 72.51))
		p.addCurve(to: CGPoint(x: 85.45, y: 86.96), control1: CGPoint(x: 75.78, y: 82.76), control2: CGPoint(x: 80.08, y: 86.96))
		p.addCurve(to: CGPoint(x: 95.12, y: 77.29), control1: CGPoint(x: 90.82, y: 86.96), control2: CGPoint(x: 95.12, y: 82.76))
		p.addCurve(to: CGPoint(x: 95.12, y: 61.57), control1: CGPoint(x: 95.12, y: 72.51), control2: CGPoint(x: 95.12, y: 67.14))
		p.addCurve(to: CGPoint(x: 90.33, y: 43.80), control1: CGPoint(x: 95.12, y: 53.96), control2: CGPoint(x: 93.55, y: 48.10))
		p.addCurve(to: CGPoint(x: 94.63, y: 33.84), control1: CGPoint(x: 92.77, y: 41.46), control2: CGPoint(x: 94.53, y: 38.13))
		p.addCurve(to: CGPoint(x: 75.98, y: 13.33), control1: CGPoint(x: 94.92, y: 25.83), control2: CGPoint(x: 88.67, y: 16.55))
		p.addCurve(to: CGPoint(x: 72.27, y: 13.72), control1: CGPoint(x: 73.73, y: 12.84), control2: CGPoint(x: 71.97, y: 13.04))
		p.addCurve(to: CGPoint(x: 70.90, y: 32.67), control1: CGPoint(x: 77.05, y: 22.51), control2: CGPoint(x: 76.56, y: 32.37))
		p.addCurve(to: CGPoint(x: 50.00, y: 42.43), control1: CGPoint(x: 61.13, y: 33.06), control2: CGPoint(x: 54.69, y: 36.96))
		p.closeSubpath()
		return p
	}()

	static let playPath: Path = {
		var p = Path()
		p.move(to: CGPoint(x: 44.8, y: 73.1))
		p.addLine(to: CGPoint(x: 57.9, y: 79.9))
		p.addLine(to: CGPoint(x: 44.8, y: 86.7))
		p.closeSubpath()
		return p
	}()

	static let leftSmilePath: Path = {
		var p = Path()
		p.move(to: CGPoint(x: 37.6, y: 82.8))
		p.addQuadCurve(to: CGPoint(x: 46.8, y: 82.8), control: CGPoint(x: 42.2, y: 74.6))
		return p
	}()

	static let rightSmilePath: Path = {
		var p = Path()
		p.move(to: CGPoint(x: 53.2, y: 82.8))
		p.addQuadCurve(to: CGPoint(x: 62.4, y: 82.8), control: CGPoint(x: 57.8, y: 74.6))
		return p
	}()

	static let orbit1Back: Path = ellipseArc(rx: 60, ry: 19, startDeg: 180, endDeg: 360)
	static let orbit1Front: Path = ellipseArc(rx: 60, ry: 19, startDeg: 0, endDeg: 180)
	static let orbit2Back: Path = ellipseArc(rx: 57, ry: 17, startDeg: 180, endDeg: 360)
	static let orbit2Front: Path = ellipseArc(rx: 57, ry: 17, startDeg: 0, endDeg: 180)

	private static func ellipseArc(rx: CGFloat, ry: CGFloat, startDeg: Double, endDeg: Double) -> Path {
		var p = Path()
		p.addArc(center: .zero, radius: rx, startAngle: .degrees(startDeg), endAngle: .degrees(endDeg), clockwise: false)
		return p.applying(CGAffineTransform(scaleX: 1, y: ry / rx))
	}

	static let orbit1Gradient = Gradient(colors: [
		Color(red: 0x38 / 255, green: 0xBD / 255, blue: 0xF8 / 255),
		Color(red: 0x81 / 255, green: 0x8C / 255, blue: 0xF8 / 255),
		Color(red: 0xF4 / 255, green: 0x72 / 255, blue: 0xB6 / 255),
	])

	static let orbit2Gradient = Gradient(colors: [
		Color(red: 0xFB / 255, green: 0xBF / 255, blue: 0x24 / 255),
		Color(red: 0xFB / 255, green: 0x71 / 255, blue: 0x85 / 255),
		Color(red: 0xA7 / 255, green: 0x8B / 255, blue: 0xFA / 255),
	])

	static func draw(in ctx: inout GraphicsContext, size: CGSize, frame: MouliLogoFrame, inkColor: Color) {
		let scale = min(size.width / 132, size.height / 118)
		let offsetX = (size.width - 132 * scale) / 2 + 16 * scale
		let offsetY = (size.height - 118 * scale) / 2 + 10 * scale
		let combinedOrbit2 = max(frame.orbitWorkingOpacity * 0.68, frame.orbitDoneOpacity)

		ctx.translateBy(x: offsetX, y: offsetY)
		ctx.scaleBy(x: scale, y: scale)

		// Back 3D orbital ribbons
		if frame.orbitWorkingOpacity > 0.005 {
			var layer = ctx
			layer.translateBy(x: 50, y: 56)
			layer.rotate(by: .degrees(-17))
			layer.opacity = frame.orbitWorkingOpacity * 0.72
			layer.stroke(
				orbit1Back,
				with: .linearGradient(orbit1Gradient, startPoint: CGPoint(x: -60, y: -19), endPoint: CGPoint(x: 60, y: 19)),
				style: StrokeStyle(lineWidth: 3.2, lineCap: .round, dash: [78, 162], dashPhase: frame.dashOffset1)
			)
		}
		if combinedOrbit2 > 0.005 {
			var layer = ctx
			layer.translateBy(x: 50, y: 52)
			layer.rotate(by: .degrees(14))
			layer.opacity = combinedOrbit2 * 0.65
			layer.stroke(
				orbit2Back,
				with: .linearGradient(orbit2Gradient, startPoint: CGPoint(x: 57, y: -17), endPoint: CGPoint(x: -57, y: 17)),
				style: StrokeStyle(lineWidth: 2.8, lineCap: .round, dash: [66, 174], dashPhase: frame.dashOffset2)
			)
		}

		// Mascot head silhouette
		do {
			var headCtx = ctx
			headCtx.translateBy(x: 50, y: 50 + frame.headY)
			headCtx.rotate(by: .degrees(frame.headRotDeg))
			headCtx.scaleBy(x: frame.headScaleX, y: frame.headScaleY)
			headCtx.translateBy(x: -50, y: -50)
			headCtx.fill(headPath, with: .color(inkColor))
		}

		// Expressive pill eyes
		if frame.pillOpacity > 0.005 {
			var eyeCtx = ctx
			eyeCtx.opacity = frame.pillOpacity
			eyeCtx.translateBy(x: frame.eyeTx, y: frame.eyeTy + frame.headY * 0.85)
			eyeCtx.translateBy(x: 50, y: 79.9)
			eyeCtx.rotate(by: .degrees(frame.eyeRotDeg))
			eyeCtx.translateBy(x: -50, y: -79.9)

			var leftCtx = eyeCtx
			leftCtx.translateBy(x: 42.24, y: 79.94)
			leftCtx.scaleBy(x: frame.eyeScaleX, y: frame.eyeScaleY)
			leftCtx.translateBy(x: -42.24, y: -79.94)
			leftCtx.fill(Path(roundedRect: CGRect(x: 37.89, y: 73.39, width: 8.69, height: 13.09), cornerRadius: 4.35), with: .color(inkColor))

			var rightCtx = eyeCtx
			rightCtx.translateBy(x: 57.76, y: 79.94)
			rightCtx.scaleBy(x: frame.eyeScaleX, y: frame.eyeScaleY)
			rightCtx.translateBy(x: -57.76, y: -79.94)
			rightCtx.fill(Path(roundedRect: CGRect(x: 53.42, y: 73.39, width: 8.69, height: 13.09), cornerRadius: 4.35), with: .color(inkColor))
		}

		// Play triangle morph
		if frame.playOpacity > 0.005 {
			var playCtx = ctx
			playCtx.opacity = frame.playOpacity
			playCtx.translateBy(x: 50, y: 79.9 + frame.headY * 0.85)
			playCtx.scaleBy(x: frame.playScale, y: frame.playScale)
			playCtx.translateBy(x: -50, y: -79.9)
			playCtx.fill(playPath, with: .color(inkColor))
			playCtx.stroke(playPath, with: .color(inkColor), style: StrokeStyle(lineWidth: 2.4, lineCap: .round, lineJoin: .round))
		}

		// Happy smile eyes
		if frame.smileOpacity > 0.005 {
			var smileCtx = ctx
			smileCtx.opacity = frame.smileOpacity
			smileCtx.translateBy(x: 50, y: 79.9 + frame.headY * 0.85)
			smileCtx.scaleBy(x: frame.smileScale, y: frame.smileScale)
			smileCtx.translateBy(x: -50, y: -79.9)
			let stroke = StrokeStyle(lineWidth: 3.5, lineCap: .round)
			smileCtx.stroke(leftSmilePath, with: .color(inkColor), style: stroke)
			smileCtx.stroke(rightSmilePath, with: .color(inkColor), style: stroke)
		}

		// Front 3D orbital ribbons
		if frame.orbitWorkingOpacity > 0.005 {
			var layer = ctx
			layer.translateBy(x: 50, y: 56)
			layer.rotate(by: .degrees(-17))
			layer.opacity = frame.orbitWorkingOpacity
			layer.stroke(
				orbit1Front,
				with: .linearGradient(orbit1Gradient, startPoint: CGPoint(x: -60, y: -19), endPoint: CGPoint(x: 60, y: 19)),
				style: StrokeStyle(lineWidth: 3.4, lineCap: .round, dash: [78, 162], dashPhase: frame.dashOffset1 - 70)
			)
		}
		if combinedOrbit2 > 0.005 {
			var layer = ctx
			layer.translateBy(x: 50, y: 52)
			layer.rotate(by: .degrees(14))
			layer.opacity = combinedOrbit2
			layer.stroke(
				orbit2Front,
				with: .linearGradient(orbit2Gradient, startPoint: CGPoint(x: 57, y: -17), endPoint: CGPoint(x: -57, y: 17)),
				style: StrokeStyle(lineWidth: 3.0, lineCap: .round, dash: [66, 174], dashPhase: frame.dashOffset2 + 62)
			)
		}
	}
}

/// Horizontal MouliMouli brand lockup (mascot + bold wordmark) matching Figure 1 in moulimouli-canvas.
/// Tapping replays the Play -> Working orbits -> Happy smile sequence.
struct MouliDynamicLogo: View {
	var iconHeight: CGFloat = 56
	var wordmarkSize: CGFloat = 34
	@Environment(\.accessibilityReduceMotion) private var reduceMotion
	@Environment(\.scenePhase) private var scenePhase
	@State private var startedAt = Date.now
	@State private var cycleOffsetMs: Double = 0
	@State private var clickPulseStart: Date?

	private var animated: Bool { !reduceMotion && scenePhase == .active }

	var body: some View {
		let ink = Theme.ink
		let iconWidth = iconHeight * (132.0 / 118.0)
		let gap = iconHeight * 0.22
		Button {
			guard !reduceMotion else { return }
			let now = Date.now
			startedAt = now
			cycleOffsetMs = MouliLogoMotion.replayOffsetMs
			clickPulseStart = now
		} label: {
			HStack(spacing: gap) {
				if animated {
					TimelineView(.animation(paused: !animated)) { timeline in
						let now = timeline.date
						let nowMs = now.timeIntervalSinceReferenceDate * 1000
						let elapsedMs = now.timeIntervalSince(startedAt) * 1000 + cycleOffsetMs
						let pulse: Double = {
							guard let start = clickPulseStart else { return 0 }
							let dtMs = max(0, now.timeIntervalSince(start) * 1000)
							let decayed = pow(0.88, dtMs / 16.6667)
							return decayed > 0.005 ? decayed : 0
						}()
						let frame = MouliLogoMotion.frame(elapsedMs: elapsedMs, nowMs: nowMs, clickPulse: pulse)
						Canvas { ctx, size in
							MouliMascotGeometry.draw(in: &ctx, size: size, frame: frame, inkColor: ink)
						}
						.frame(width: iconWidth, height: iconHeight)
						.accessibilityHidden(true)
					}
				} else {
					Canvas { ctx, size in
						MouliMascotGeometry.draw(in: &ctx, size: size, frame: MouliLogoMotion.staticFrame, inkColor: ink)
					}
					.frame(width: iconWidth, height: iconHeight)
					.accessibilityHidden(true)
				}
				Text(L10n.appName)
					.font(.system(size: wordmarkSize, weight: .heavy))
					.tracking(-wordmarkSize * 0.025)
					.foregroundStyle(ink)
					.lineLimit(1)
			}
			.padding(.horizontal, 8)
			.padding(.vertical, 4)
			.contentShape(.rect(cornerRadius: 18))
		}
		.buttonStyle(.plain)
	}
}

/// Static compact MouliMouli mascot mark matching the top-left sidebar logo in Figure 1.
struct MouliMascotMark: View {
	var size: CGFloat
	var color: Color = Theme.ink

	var body: some View {
		let ink = color
		Canvas { ctx, sz in
			MouliMascotGeometry.draw(in: &ctx, size: sz, frame: MouliLogoMotion.staticFrame, inkColor: ink)
		}
		.frame(width: size * (132.0 / 118.0), height: size)
		.accessibilityHidden(true)
	}
}

/// MouliMouli brand avatar matching `mouli-preset-avatar.tsx` (charcoal radial medallion
/// with the white MouliMouli mascot silhouette and pill eyes).
struct MouliBrandAvatar: View {
	var size: CGFloat
	var showBackdrop: Bool = true

	var body: some View {
		let fallbackInk = Theme.ink
		Canvas { ctx, sz in
			let w = sz.width
			let h = sz.height
			let cx = w / 2
			let cy = h / 2

			if showBackdrop {
				let circle = Path(ellipseIn: CGRect(x: 0, y: 0, width: w, height: h))
				ctx.fill(
					circle,
					with: .linearGradient(
						Gradient(colors: [
							Color(red: 0x2E / 255, green: 0x30 / 255, blue: 0x38 / 255),
							Color(red: 0x1C / 255, green: 0x1D / 255, blue: 0x23 / 255),
							Color(red: 0x11 / 255, green: 0x12 / 255, blue: 0x16 / 255),
						]),
						startPoint: CGPoint(x: w * 0.12, y: h * 0.08),
						endPoint: CGPoint(x: w * 0.88, y: h * 0.94)
					)
				)
				ctx.fill(
					circle,
					with: .radialGradient(
						Gradient(colors: [Color.white.opacity(0.10), .clear]),
						center: CGPoint(x: cx, y: h * 0.28),
						startRadius: 0,
						endRadius: w * 0.60
					)
				)
			}

			let mascotColor = showBackdrop ? Color(red: 0xFA / 255, green: 0xFA / 255, blue: 0xFA / 255) : fallbackInk
			let scale = showBackdrop ? w * 0.0068 : min(w, h) / 100
			let dx = showBackdrop ? w * 0.16 : (w - 100 * scale) / 2
			let dy = showBackdrop ? h * 0.16 : (h - 100 * scale) / 2

			var mascotCtx = ctx
			mascotCtx.translateBy(x: dx, y: dy)
			mascotCtx.scaleBy(x: scale, y: scale)
			mascotCtx.fill(MouliMascotGeometry.headPath, with: .color(mascotColor))
			mascotCtx.fill(Path(roundedRect: CGRect(x: 37.89, y: 73.39, width: 8.69, height: 13.09), cornerRadius: 4.35), with: .color(mascotColor))
			mascotCtx.fill(Path(roundedRect: CGRect(x: 53.42, y: 73.39, width: 8.69, height: 13.09), cornerRadius: 4.35), with: .color(mascotColor))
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
