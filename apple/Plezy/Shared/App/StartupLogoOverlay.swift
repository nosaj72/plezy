#if os(tvOS)
import SwiftUI
import UIKit

/// This fork's opening: the pennington.dev logo over the whole screen as the app starts, while the app loads behind it.
/// It plays once per process, so coming back from the home screen doesn't show it again. Any press of the remote ends
/// it early, and the press goes no further: what's behind can't be seen yet. With Reduce Motion the logo stands still.
struct StartupLogoOverlay: View {
    let onEnd: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var clock = Clock()

    /// How long the finished logo stays: after its animation, or in all with Reduce Motion.
    private static let hold = 0.6, stillHold = 1.5

    /// Whether this launch shows it: not a development session's, whose UI tests look at the screen at once.
    static var plays: Bool {
        #if DEBUG
        !CommandLine.arguments.contains { $0.hasPrefix("--dev") }
        #else
        true
        #endif
    }

    var body: some View {
        TimelineView(.animation) { timeline in
            let time = clock.time(at: timeline.date)
            let ended = time >= (reduceMotion ? Self.stillHold : StartupLogo.settled + Self.hold)
            StartupLogo(time: reduceMotion ? StartupLogo.settled : time)
                .onChange(of: ended) { _, ended in if ended { onEnd() } }
        }
        .environment(\.layoutDirection, .leftToRight)
        .background(PressCatcher(onPress: onEnd))
        .ignoresSafeArea()
    }

    /// The animation's time: the sum of the frames' lengths, a long one counted short, so a main thread busy with the
    /// app's start holds the logo for a moment instead of jumping over a part of it.
    private final class Clock {
        private var last: Date?
        private var elapsed = 0.0

        func time(at date: Date) -> Double {
            if let last { elapsed += min(max(date.timeIntervalSince(last), 0), 1.0 / 30) }
            last = date
            return elapsed
        }
    }
}

/// Takes every press of the remote in its window while it is there: a recognizer on the window hears the presses of
/// whatever view has the focus, and keeps them from it.
private struct PressCatcher: UIViewRepresentable {
    let onPress: () -> Void

    func makeUIView(context: Context) -> CatcherView { CatcherView() }

    func updateUIView(_ view: CatcherView, context: Context) { view.onPress = onPress }

    final class CatcherView: UIView {
        var onPress: () -> Void = {}
        private lazy var recognizer: UITapGestureRecognizer = {
            let recognizer = UITapGestureRecognizer(target: self, action: #selector(pressed))
            recognizer.allowedPressTypes = [UIPress.PressType.select, .menu, .playPause].map { NSNumber(value: $0.rawValue) }
            return recognizer
        }()

        override func willMove(toWindow newWindow: UIWindow?) {
            super.willMove(toWindow: newWindow)
            window?.removeGestureRecognizer(recognizer)
            newWindow?.addGestureRecognizer(recognizer)
        }

        @objc private func pressed() { onPress() }
    }
}
#endif
