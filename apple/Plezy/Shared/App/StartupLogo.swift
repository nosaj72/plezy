import SwiftUI

/// The pennington.dev logo, drawn at `time` seconds into its animation. In a dark room a dot draws a lowercase p in one
/// stroke and leaps off its end through the p's bowl, which it leaves a play button; the screen lights up behind it, and
/// the dot lands as the dot of "pennington.dev", the letters sliding out from it to either side. A pure function of
/// time, so any frame can be drawn on its own. Laid out on a 1920 x 1080 page, scaled to fit.
struct StartupLogo: View {
    /// Everything has come to rest.
    static let settled = 2.4

    let time: Double

    private static let page = CGSize(width: 1920, height: 1080)
    private static let blueLight = Color(red: 0.110, green: 0.290, blue: 0.780)
    private static let violetLight = Color(red: 0.420, green: 0.130, blue: 0.620)
    private static let ink = Color(red: 0.925, green: 0.945, blue: 1)
    private static let spark = Color(red: 1, green: 0.765, blue: 0.200)

    // The mark: the stem from its foot up, then the bowl clockwise from where the two meet, back to the stem.
    private static let lineWidth: CGFloat = 44
    private static let bowlRadius: CGFloat = 106
    private static let bowlCenter = CGPoint(x: 960, y: 370)
    private static let stemLength: CGFloat = 352
    private static let stemX = bowlCenter.x - bowlRadius

    // The wordmark.
    private static let baseline: CGFloat = 832
    private static let fontSize: CGFloat = 118
    private static let dotRadius: CGFloat = 13
    private static let dotGap: CGFloat = 11

    // The beats, in seconds.
    private static let appear = 0.10...0.35
    private static let draw = 0.35...1.20
    private static let leap = 1.20...1.62
    private static let press = 1.30...1.62
    private static let pulse = 1.32...2.00
    private static let light = 1.32...2.30
    private static let spread = 1.62...2.05

    var body: some View {
        Canvas { context, size in
            context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(.black))
            let scale = min(size.width / Self.page.width, size.height / Self.page.height)
            context.translateBy(x: (size.width - Self.page.width * scale) / 2, y: (size.height - Self.page.height * scale) / 2)
            context.scaleBy(x: scale, y: scale)
            drawLight(in: context)
            drawMark(in: context)
            drawPlay(in: context)
            let dot = drawWordmark(in: context)
            drawDot(in: context, landing: dot)
        }
        .accessibilityElement()
        .accessibilityLabel(Text(verbatim: "pennington.dev"))
        .accessibilityAddTraits(.isImage)
    }

    /// The light of a screen on the wall behind the mark, from the play button's press on.
    private func drawLight(in context: GraphicsContext) {
        let lit = Self.settle(progress(Self.light))
        guard lit > 0 else { return }
        func glow(_ color: Color, at center: CGPoint, radius: CGFloat, opacity: Double) {
            let reach = radius * (0.55 + 0.45 * lit)
            // Eased by hand: a straight fade to clear shows its edge.
            let stops = stride(from: 0.0, through: 1.0, by: 0.1).map { place in
                Gradient.Stop(color: color.opacity(opacity * lit * pow(1 - place, 2) * (1 + 2 * place)), location: place)
            }
            context.fill(
                Path(ellipseIn: CGRect(x: center.x - reach, y: center.y - reach, width: 2 * reach, height: 2 * reach)),
                with: .radialGradient(Gradient(stops: stops), center: center, startRadius: 0, endRadius: reach)
            )
        }
        glow(Self.blueLight, at: CGPoint(x: 620, y: 420), radius: 1050, opacity: 0.62)
        glow(Self.violetLight, at: CGPoint(x: 1330, y: 560), radius: 980, opacity: 0.55)

        let spread = progress(Self.pulse)
        if spread > 0, spread < 1 {
            let radius = Self.bowlRadius + 330 * Self.settle(spread)
            context.stroke(
                Path(ellipseIn: CGRect(x: Self.bowlCenter.x - radius, y: Self.bowlCenter.y - radius, width: 2 * radius, height: 2 * radius)),
                with: .color(Self.ink.opacity(0.35 * (1 - spread))),
                lineWidth: 10 * (1 - spread) + 1
            )
        }
    }

    /// The play symbol in the bowl: past its size as it comes, then back to it.
    private func drawPlay(in context: GraphicsContext) {
        let pressed = progress(Self.press)
        guard pressed > 0 else { return }
        let back = pressed - 1
        let size = 1 + 2.7 * back * back * back + 1.7 * back * back
        var play = context
        play.translateBy(x: Self.bowlCenter.x, y: Self.bowlCenter.y)
        play.scaleBy(x: size, y: size)
        play.fill(Self.play, with: .color(Self.spark))
        play.stroke(Self.play, with: .color(Self.spark), style: StrokeStyle(lineWidth: 14, lineCap: .round, lineJoin: .round))
    }

    private func drawMark(in context: GraphicsContext) {
        let drawn = Self.smooth(progress(Self.draw))
        guard drawn > 0 else { return }
        context.stroke(
            Self.mark.trimmedPath(from: 0, to: drawn),
            with: .color(Self.ink),
            style: StrokeStyle(lineWidth: Self.lineWidth, lineCap: .round, lineJoin: .round)
        )
    }

    /// Draws the letters that are out so far; returns where the dot between them rests.
    private func drawWordmark(in context: GraphicsContext) -> CGPoint {
        func text(_ string: String) -> GraphicsContext.ResolvedText {
            context.resolve(Text(verbatim: string)
                .font(.system(size: Self.fontSize, weight: .semibold, design: .rounded))
                .foregroundColor(Self.ink))
        }
        func width(_ string: String) -> CGFloat {
            string.isEmpty ? 0 : text(string).measure(in: Self.page).width
        }
        let name = "pennington", domain = "dev"
        let gap = Self.dotGap + Self.dotRadius
        let nameWidth = width(name)
        let left = (Self.page.width - nameWidth - width(domain) - 2 * gap) / 2
        let dotX = left + nameWidth + gap

        /// `word` from `x`, its letters coming out of the dot one after another, the nearest first.
        func draw(_ word: String, from x: CGFloat, nearestIsLast: Bool) {
            let letters = Array(word)
            for index in letters.indices {
                let order = nearestIsLast ? letters.count - 1 - index : index
                let start = Self.spread.lowerBound + 0.028 * Double(order)
                let out = Self.settle(Self.progress(time, from: start, to: start + 0.40))
                guard out > 0 else { continue }
                // Placed by the width of the word up to it, so the letters keep their kerning.
                let rest = x + width(String(letters[...index])) - width(String(letters[index]))
                var letter = context
                letter.opacity = min(1, out * 1.4)
                letter.draw(
                    text(String(letters[index])),
                    at: CGPoint(x: rest + (nearestIsLast ? 40 : -40) * (1 - out), y: Self.baseline),
                    anchor: UnitPoint(x: 0, y: baselineFraction(of: text(String(letters[index]))))
                )
            }
        }
        draw(name, from: left, nearestIsLast: true)
        draw(domain, from: dotX + gap, nearestIsLast: false)
        return CGPoint(x: dotX, y: Self.baseline - Self.dotRadius)
    }

    private func baselineFraction(of text: GraphicsContext.ResolvedText) -> CGFloat {
        text.firstBaseline(in: Self.page) / text.measure(in: Self.page).height
    }

    private func drawDot(in context: GraphicsContext, landing: CGPoint) {
        let grown = Self.settle(progress(Self.appear))
        guard grown > 0 else { return }
        let drawn = Self.smooth(progress(Self.draw))
        let leapt = progress(Self.leap)
        let tip = drawn > 0 ? (Self.mark.trimmedPath(from: 0, to: drawn).currentPoint ?? Self.foot) : Self.foot
        let markRadius = Self.lineWidth * 0.62

        var center = tip
        var radius = markRadius * grown
        var stretch: CGFloat = 1
        if leapt > 0 {
            // Up off the stroke's end, then falling: sideways at a steady pace, down as a thrown ball.
            let rise: CGFloat = 70
            let fall = landing.y - tip.y
            let speed = -(2 * rise + 2 * (rise * (rise + fall)).squareRoot())
            center.x = tip.x + (landing.x - tip.x) * leapt
            center.y = tip.y + speed * leapt + (fall - speed) * leapt * leapt
            radius = markRadius + (Self.dotRadius - markRadius) * leapt
        }
        // The landing: flattened, then back to round.
        let since = time - Self.leap.upperBound
        if since > 0 {
            stretch = 1 - 0.45 * exp(-9 * since) * cos(24 * since)
        }
        let wide = radius / stretch.squareRoot(), tall = radius * stretch
        let bottom = center.y + radius
        context.fill(
            Path(ellipseIn: CGRect(x: center.x - wide, y: bottom - 2 * tall, width: 2 * wide, height: 2 * tall)),
            with: .color(Self.spark)
        )
    }

    private static let foot = CGPoint(x: stemX, y: bowlCenter.y - bowlRadius + stemLength)

    private static let mark = Path { path in
        path.move(to: foot)
        path.addLine(to: CGPoint(x: stemX, y: bowlCenter.y))
        path.addArc(center: bowlCenter, radius: bowlRadius, startAngle: .degrees(180), endAngle: .degrees(540), clockwise: false)
    }

    /// The play symbol about its own centre; its stroke rounds the corners.
    private static let play = Path { path in
        for corner in 0..<3 {
            let angle = Double(corner) * 2 * .pi / 3
            let point = CGPoint(x: 37 * cos(angle), y: 37 * sin(angle))
            if corner == 0 { path.move(to: point) } else { path.addLine(to: point) }
        }
        path.closeSubpath()
    }

    private func progress(_ beat: ClosedRange<Double>) -> Double {
        Self.progress(time, from: beat.lowerBound, to: beat.upperBound)
    }

    private static func progress(_ time: Double, from start: Double, to end: Double) -> Double {
        min(max((time - start) / (end - start), 0), 1)
    }

    /// Slow at both ends.
    private static func smooth(_ x: Double) -> Double { x * x * (3 - 2 * x) }

    /// Fast, then easing to rest.
    private static func settle(_ x: Double) -> Double { 1 - pow(1 - x, 3) }
}
