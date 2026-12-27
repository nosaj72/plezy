#if os(tvOS)
import OSLog
import PlezyKit
import UIKit

/// What the person's Apple TVs share (`AppPlatform.sharedValues`): iCloud's key-value store of the account the Apple TV
/// is signed in to, which Plezy-tvOS.entitlements gives the app. The system carries the values between the devices in
/// its own time and keeps them on this one while it is offline or signed out of iCloud. The app asks for the latest as
/// it starts and each time it comes back to the front.
@MainActor
final class CloudValues: @preconcurrency SharedValues {
    nonisolated private static let log = Logger(subsystem: "com.edde746.plezy", category: "icloud")

    private let store = NSUbiquitousKeyValueStore.default
    private var observers: [any NSObjectProtocol] = []
    private var listeners: [() -> Void] = []

    init() {
        let center = NotificationCenter.default
        observers = [
            center.addObserver(forName: NSUbiquitousKeyValueStore.didChangeExternallyNotification, object: store, queue: .main) { [weak self] note in
                let reason = note.userInfo?[NSUbiquitousKeyValueStoreChangeReasonKey] as? Int ?? -1
                Self.log.info("iCloud values changed, reason \(reason)")
                MainActor.assumeIsolated { self?.arrived() }
            },
            center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.synchronize() }
            },
        ]
        synchronize()
    }

    func read(key: String) -> String? { store.string(forKey: key) }

    func write(key: String, value: String) {
        store.set(value, forKey: key)
        synchronize()
    }

    func onArrival(listener: @escaping () -> Void) { listeners.append(listener) }

    private func arrived() {
        for listener in listeners { listener() }
    }

    private func synchronize() {
        if !store.synchronize() { Self.log.error("iCloud's key-value store is not available to this build") }
    }
}
#endif
