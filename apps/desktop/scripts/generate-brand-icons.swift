import AppKit
import CoreGraphics
import Foundation

let desktopRoot = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
let buildDirectory = desktopRoot.appendingPathComponent("build")
let brandingDirectory = desktopRoot.appendingPathComponent("branding")
let logoPath = brandingDirectory.appendingPathComponent("moulimouli-logo-light.png")
let iconSizes = [16, 24, 32, 48, 64, 128, 256]

func require(_ condition: @autoclosure () -> Bool, _ message: String) throws {
    if !condition() {
        throw NSError(domain: "MouliMouliIconGenerator", code: 1, userInfo: [NSLocalizedDescriptionKey: message])
    }
}

enum IconStyle {
    case app, dock, menuBar
}

func renderIcon(size: Int, style: IconStyle = .app) throws -> Data {
    guard let source = NSImage(contentsOf: logoPath),
          let sourceCG = source.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
        throw NSError(domain: "MouliMouliIconGenerator", code: 2, userInfo: [NSLocalizedDescriptionKey: "Unable to read \(logoPath.path)"])
    }

    guard let bitmap = NSBitmapImageRep(
        bitmapDataPlanes: nil,
        pixelsWide: size,
        pixelsHigh: size,
        bitsPerSample: 8,
        samplesPerPixel: 4,
        hasAlpha: true,
        isPlanar: false,
        colorSpaceName: .deviceRGB,
        bytesPerRow: 0,
        bitsPerPixel: 0
    ), let context = NSGraphicsContext(bitmapImageRep: bitmap) else {
        throw NSError(domain: "MouliMouliIconGenerator", code: 3, userInfo: [NSLocalizedDescriptionKey: "Unable to allocate \(size)x\(size) bitmap"])
    }

    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = context
    context.imageInterpolation = .high
    if style == .app {
        let inset = CGFloat(size) * 0.08
        let rounded = CGRect(x: inset, y: inset, width: CGFloat(size) - inset * 2, height: CGFloat(size) - inset * 2)
        NSColor(calibratedRed: 0.035, green: 0.043, blue: 0.075, alpha: 1).setFill()
        NSBezierPath(roundedRect: rounded, xRadius: CGFloat(size) * 0.22, yRadius: CGFloat(size) * 0.22).fill()
    }

    let side = CGFloat(size) * (style == .app ? 0.76 : 0.86)
    let rect = CGRect(x: (CGFloat(size) - side) / 2, y: (CGFloat(size) - side) / 2, width: side, height: side)
    NSGraphicsContext.current?.cgContext.interpolationQuality = .high
    NSGraphicsContext.current?.cgContext.draw(sourceCG, in: rect)
    if style == .menuBar {
        context.cgContext.setBlendMode(.sourceIn)
        context.cgContext.setFillColor(NSColor.black.cgColor)
        context.cgContext.fill(CGRect(x: 0, y: 0, width: size, height: size))
    }
    NSGraphicsContext.restoreGraphicsState()

    guard let data = bitmap.representation(using: .png, properties: [:]) else {
        throw NSError(domain: "MouliMouliIconGenerator", code: 4, userInfo: [NSLocalizedDescriptionKey: "Unable to encode PNG"])
    }
    return data
}

func writeICO(_ entries: [(Int, Data)], to url: URL) throws {
    var bytes = Data()
    func append16(_ value: UInt16) {
        bytes.append(UInt8(value & 0xff))
        bytes.append(UInt8((value >> 8) & 0xff))
    }
    func append32(_ value: UInt32) {
        append16(UInt16(value & 0xffff))
        append16(UInt16((value >> 16) & 0xffff))
    }

    append16(0)
    append16(1)
    append16(UInt16(entries.count))
    var offset = UInt32(6 + entries.count * 16)
    for (size, png) in entries {
        bytes.append(size == 256 ? 0 : UInt8(size))
        bytes.append(size == 256 ? 0 : UInt8(size))
        bytes.append(0)
        bytes.append(0)
        append16(1)
        append16(32)
        append32(UInt32(png.count))
        append32(offset)
        offset += UInt32(png.count)
    }
    for (_, png) in entries { bytes.append(png) }
    try bytes.write(to: url, options: .atomic)
}

do {
    try require(FileManager.default.fileExists(atPath: logoPath.path), "Missing source logo: \(logoPath.path)")
    try FileManager.default.createDirectory(at: buildDirectory, withIntermediateDirectories: true)

    try renderIcon(size: 512).write(to: buildDirectory.appendingPathComponent("icon.png"), options: .atomic)
    try renderIcon(size: 1024, style: .dock).write(to: buildDirectory.appendingPathComponent("icon-dock.png"), options: .atomic)

    let menuBarDirectory = buildDirectory.appendingPathComponent("tray/mac", isDirectory: true)
    try FileManager.default.createDirectory(at: menuBarDirectory, withIntermediateDirectories: true)
    for (size, name) in [(22, "trayTemplate.png"), (44, "trayTemplate@2x.png")] {
        try renderIcon(size: size, style: .menuBar).write(to: menuBarDirectory.appendingPathComponent(name), options: .atomic)
    }

    let icoEntries = try iconSizes.map { ($0, try renderIcon(size: $0)) }
    try writeICO(icoEntries, to: buildDirectory.appendingPathComponent("icon.ico"))

    let iconset = buildDirectory.appendingPathComponent("moulimouli.iconset", isDirectory: true)
    try? FileManager.default.removeItem(at: iconset)
    try FileManager.default.createDirectory(at: iconset, withIntermediateDirectories: true)
    for size in [16, 32, 128, 256, 512] {
        try renderIcon(size: size).write(to: iconset.appendingPathComponent("icon_\(size)x\(size).png"), options: .atomic)
        if size <= 256 {
            try renderIcon(size: size * 2).write(to: iconset.appendingPathComponent("icon_\(size)x\(size)@2x.png"), options: .atomic)
        }
    }
    let process = Process()
    process.executableURL = URL(fileURLWithPath: "/usr/bin/iconutil")
    process.arguments = ["-c", "icns", iconset.path, "-o", buildDirectory.appendingPathComponent("icon.icns").path]
    try process.run()
    process.waitUntilExit()
    try require(process.terminationStatus == 0, "iconutil failed with exit code \(process.terminationStatus)")
    try FileManager.default.removeItem(at: iconset)
    print("Generated app, Dock, and macOS menu bar icons from \(logoPath.path)")
} catch {
    fputs("[generate-brand-icons] \(error.localizedDescription)\n", stderr)
    exit(1)
}
