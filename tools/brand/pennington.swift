// This fork's Apple TV artwork: the p of the startup logo (apple/Plezy/Shared/App/StartupLogo.swift, whose shapes and
// colours these are), as the layered app icon, the Top Shelf images and the logo inside the app.
//   xcrun swift tools/brand/pennington.swift <repository root> <folder for the previews>
import AppKit
import SwiftUI

let ink = Color(red: 0.925, green: 0.945, blue: 1)
let spark = Color(red: 1, green: 0.765, blue: 0.200)
let blueLight = Color(red: 0.110, green: 0.290, blue: 0.780)
let violetLight = Color(red: 0.420, green: 0.130, blue: 0.620)

struct Layers: OptionSet {
    let rawValue: Int
    static let light = Layers(rawValue: 1), mark = Layers(rawValue: 2), play = Layers(rawValue: 4)
    static let all: Layers = [.light, .mark, .play]
}

/// The logo, its p `height` of the canvas's height tall. In the mark's own units the bowl's radius is 106, its middle
/// is the origin, and the p reaches from -128 to 268.
struct Logo: View {
    let layers: Layers
    let height: CGFloat

    var body: some View {
        Canvas { context, size in
            if layers.contains(.light) {
                context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(.black))
                func glow(_ color: Color, x: CGFloat, y: CGFloat, reach: CGFloat, opacity: Double) {
                    let center = CGPoint(x: size.width * x, y: size.height * y)
                    let stops = stride(from: 0.0, through: 1.0, by: 0.1).map { place in
                        Gradient.Stop(color: color.opacity(opacity * pow(1 - place, 2) * (1 + 2 * place)), location: place)
                    }
                    context.fill(
                        Path(CGRect(origin: .zero, size: size)),
                        with: .radialGradient(Gradient(stops: stops), center: center, startRadius: 0, endRadius: reach * max(size.width, size.height * 1.6))
                    )
                }
                glow(blueLight, x: 0.30, y: 0.38, reach: 0.62, opacity: 0.80)
                glow(violetLight, x: 0.72, y: 0.60, reach: 0.58, opacity: 0.72)
            }
            let scale = size.height * height / 396
            context.translateBy(x: size.width / 2, y: size.height / 2 - 70 * scale)
            context.scaleBy(x: scale, y: scale)
            if layers.contains(.mark) {
                let mark = Path { path in
                    path.move(to: CGPoint(x: -106, y: 246))
                    path.addLine(to: CGPoint(x: -106, y: 0))
                    path.addArc(center: .zero, radius: 106, startAngle: .degrees(180), endAngle: .degrees(540), clockwise: false)
                }
                context.stroke(mark, with: .color(ink), style: StrokeStyle(lineWidth: 44, lineCap: .round, lineJoin: .round))
            }
            if layers.contains(.play) {
                let play = Path { path in
                    path.addLines((0..<3).map { corner in
                        let angle = Double(corner) * 2 * .pi / 3
                        return CGPoint(x: 40 * cos(angle), y: 40 * sin(angle))
                    })
                    path.closeSubpath()
                }
                context.fill(play, with: .color(spark))
                context.stroke(play, with: .color(spark), style: StrokeStyle(lineWidth: 14, lineCap: .round, lineJoin: .round))
            }
        }
    }
}

@MainActor func write(_ view: some View, _ width: Int, _ height: Int, opaque: Bool, to path: String) {
    let renderer = ImageRenderer(content: view.frame(width: CGFloat(width), height: CGFloat(height)))
    let alpha: CGImageAlphaInfo = opaque ? .noneSkipLast : .premultipliedLast
    let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: alpha.rawValue)!
    context.draw(renderer.cgImage!, in: CGRect(x: 0, y: 0, width: width, height: height))
    let png = NSBitmapImageRep(cgImage: context.makeImage()!).representation(using: .png, properties: [:])!
    try! png.write(to: URL(fileURLWithPath: path))
}

MainActor.assumeIsolated {
    let root = CommandLine.arguments[1]
    let brand = root + "/apple/Brand.xcassets/App Icon & Top Shelf Image.brandassets/"
    let layers: [(String, Layers)] = [("Back", .light), ("Middle", .mark), ("Front", .play)]
    for (name, layer) in layers {
        let content = "/\(name).imagestacklayer/Content.imageset/\(name)"
        let logo = Logo(layers: layer, height: 0.66)
        write(logo, 400, 240, opaque: layer == .light, to: brand + "App Icon.imagestack" + content + ".png")
        write(logo, 800, 480, opaque: layer == .light, to: brand + "App Icon.imagestack" + content + "@2x.png")
        write(logo, 1280, 768, opaque: layer == .light, to: brand + "App Icon - App Store.imagestack" + content + ".png")
    }
    let shelf = Logo(layers: .all, height: 0.52)
    write(shelf, 1920, 720, opaque: true, to: brand + "Top Shelf Image.imageset/top-shelf.png")
    write(shelf, 2320, 720, opaque: true, to: brand + "Top Shelf Image Wide.imageset/top-shelf-wide.png")
    write(shelf, 4640, 1440, opaque: true, to: brand + "Top Shelf Image Wide.imageset/top-shelf-wide@2x.png")
    // A tile of its own, so the light p shows on the light themes too.
    let tile = Logo(layers: .all, height: 0.68).clipShape(RoundedRectangle(cornerRadius: 81, style: .continuous))
    write(tile, 360, 360, opaque: false, to: root + "/apple/Plezy/Shared/Onboarding/AccountMarks.xcassets/logo.plezy.imageset/logo.png")
    // For cwebp: the default icon's thumbnail in the icon picker (app_icons/previews/default-tvos.webp).
    write(Logo(layers: .all, height: 0.68), 216, 216, opaque: true, to: CommandLine.arguments[2] + "/default-tvos.png")
    let icon = Logo(layers: .all, height: 0.66).clipShape(RoundedRectangle(cornerRadius: 90, style: .continuous))
    write(icon, 1280, 768, opaque: false, to: CommandLine.arguments[2] + "/icon.png")
}
