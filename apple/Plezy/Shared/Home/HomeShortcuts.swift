import SwiftUI
import PlezyKit

/// Home's shortcuts. On Apple TV: a large tile per visible library (`LibraryTiles`), Home's other actions at the page's
/// foot (`HomeFooter`). On the other Apple platforms a row of chips: under Continue Watching (at the top without
/// it) and above the hubs, in every state of Home (loading, failed, empty), so Home's actions are always reachable. In
/// Compose's order: Watch Together (with the room's participant count), a chip per visible library in the libraries'
/// order where no sidebar lists them (iPhone, an iPad window of compact width; `libraries`: its kind's
/// symbol, as the sidebar has it, its title and, beside a namesake on another server, its server's name; it opens the
/// library in Libraries, `onOpenLibrary`), Server Tasks where they show (iPhone and iPad pull to
/// refresh, and ⌘R refreshes wherever Home shows, `HomeView`), and the profile menu (`HomeUserMenu`) in an iPad window
/// of compact width (iPhone's tab bar ends in the profile's tab; iPad and the Mac have it at the
/// sidebar's foot). Live TV and Downloads are destinations of the tab bar or sidebar, not chips here. One line of chips
/// (`ShortcutChip`) from the shelves' leading edge, scrolling sideways. The row
/// shows whole, once `shown` (`HomeUiState.shortcutsShown`), its place kept meanwhile and nothing in it shown, focused or
/// read: chips arriving one by one (the libraries) would push the row's chips along. Accessibility identifiers
/// `home.shortcuts` (the row), each chip's `home.<action>` and the libraries' `home.library.<i>`.
struct HomeShortcuts: View {
    let app: AppModel
    let focus: FocusState<String?>.Binding
    let libraries: [LibraryShortcutUi]
    let shown: Bool
    let onRefresh: () -> Void
    let onOpenLibrary: (String) -> Void

    @Environment(\.formFactor) private var formFactor
    @Environment(\.screenSides) private var sides
    @Environment(\.dimens) private var dimens
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    #endif

    init(
        app: AppModel, focus: FocusState<String?>.Binding, libraries: [LibraryShortcutUi], shown: Bool,
        onRefresh: @escaping () -> Void, onOpenLibrary: @escaping (String) -> Void
    ) {
        self.app = app
        self.focus = focus
        self.libraries = libraries
        self.shown = shown
        self.onRefresh = onRefresh
        self.onOpenLibrary = onOpenLibrary
    }

    #if os(tvOS)
    /// A library's tile's key in Home's focus.
    static func focusKey(library globalKey: String) -> String { "shortcut:library:\(globalKey)" }
    #endif

    var body: some View {
        #if os(tvOS)
        LibraryTiles(focus: focus, libraries: libraries, shown: shown, onOpen: onOpenLibrary)
        #else
        chips
        #endif
    }

    #if !os(tvOS)
    private var chips: some View {
        SideScroll {
            HStack(spacing: formFactor == .tv ? 16 : 8) {
                WatchTogetherChip(app: app)
                ForEach(Array(shownLibraries.enumerated()), id: \.element.globalKey) { index, library in
                    ShortcutChip(
                        title: library.serverName.map { "\(library.title) · \($0)" } ?? library.title,
                        systemImage: library.kind.librarySymbol, id: "home.library.\(index)"
                    ) {
                        onOpenLibrary(library.globalKey)
                    }
                }
                ServerTasksButton(app: app)
                #if os(iOS)
                if formFactor == .compact, UIDevice.current.userInterfaceIdiom == .pad { HomeUserMenu(app: app) }
                #endif
            }
            // The chips' glass (26 and later), one row of it, 8 pt apart.
            .glassGroup(spacing: 8)
            .padding(sides.insets)
            // Room for a keyboard's focus ring, which the row doesn't clip.
            .padding(.vertical, dimens.focusRoom)
        }
        .scrollClipDisabled()
        .clearOfVerticalBar()
        .opacity(shown ? 1 : 0)
        .disabled(!shown)
        .accessibilityHidden(!shown)
        .shelfFocusSection()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("home.shortcuts")
    }

    /// The sidebar lists the libraries (`AppShell`): iPad's at regular width and the Mac's, while Libraries shows.
    private var sidebarListsLibraries: Bool {
        guard app.shell.state.destinations.contains(.libraries) else { return false }
        #if os(macOS)
        return true
        #elseif os(iOS)
        return UIDevice.current.userInterfaceIdiom == .pad && horizontalSizeClass == .regular
        #else
        return false
        #endif
    }

    /// The libraries the row has a chip for: none where the sidebar lists them.
    private var shownLibraries: [LibraryShortcutUi] { sidebarListsLibraries ? [] : libraries }
    #endif
}

/// Watch Together's chip, named for the room with its participant count while in one. Identifier `home.watchTogether`.
private struct WatchTogetherChip: View {
    let app: AppModel

    var body: some View {
        let room = app.watchToolbar.state
        ShortcutChip(
            title: room.badge.map { "\(room.label) · \($0)" } ?? room.label,
            systemImage: room.inSession ? "person.2.fill" : "person.2", id: "home.watchTogether"
        ) {
            app.navigator.navigate(route: RouteWatchTogether.shared)
        }
    }
}

#if os(tvOS)
/// Apple TV's row of libraries under Continue Watching: a tile each (`LibraryTile`), a little narrower than
/// the wide cards above and as far apart: centred on the screen and still where they all fit, as four do, else scrolling
/// sideways. A focus section that lands on its first tile, so
/// Down from Continue Watching and Up from the shelf under it reach it. Until `shown` (`HomeUiState.shortcutsShown`) its
/// place is kept with nothing in it shown, focused or read; no row at all once shown without a library. Identifiers
/// `home.shortcuts` (the row) and `home.library.<i>`.
private struct LibraryTiles: View {
    let focus: FocusState<String?>.Binding
    let libraries: [LibraryShortcutUi]
    let shown: Bool
    let onOpen: (String) -> Void

    @Environment(\.dimens) private var dimens
    @Environment(\.screenSides) private var sides

    var body: some View {
        if !shown || !libraries.isEmpty {
            let width = (dimens.cardWidth(.wide) * 0.9).rounded()
            let size = CGSize(width: width, height: (width / LibraryTile.aspect).rounded())
            // A scroll slid the row under focus wherever its margins didn't fit: none where the tiles do.
            ViewThatFits(in: .horizontal) {
                tiles(size)
                SideScroll { tiles(size) }
                    .scrollClipDisabled()
            }
            .frame(maxWidth: .infinity)
            .opacity(shown ? 1 : 0)
            .disabled(!shown)
            .accessibilityHidden(!shown)
            .shelfFocusSection()
            .defaultFocus(focus, libraries.first.map(Self.key), priority: .userInitiated)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("home.shortcuts")
        }
    }

    private func tiles(_ size: CGSize) -> some View {
        HStack(spacing: dimens.gutter) {
            ForEach(Array(zip(libraries, LibraryTileLook.looks(for: libraries)).enumerated()), id: \.element.0.globalKey) { index, tile in
                let (library, look) = tile
                LibraryTile(library: library, look: look, size: size) { onOpen(library.globalKey) }
                    .focused(focus, equals: Self.key(library))
                    .accessibilityIdentifier("home.library.\(index)")
            }
        }
        .frame(minHeight: size.height)
        .padding(sides.insets)
        // Room for the focused tile, which the row doesn't clip.
        .padding(.vertical, dimens.focusRoom)
    }

    private static func key(_ library: LibraryShortcutUi) -> String { HomeShortcuts.focusKey(library: library.globalKey) }
}

/// A library's tile: its symbol before its name (over its server's beside a namesake) in white on its colour, half as
/// tall as an app's icon on Apple TV's Home Screen of its width. The system lifts, tilts and lights it under focus as it does an icon.
private struct LibraryTile: View {
    let library: LibraryShortcutUi
    let look: LibraryTileLook
    let size: CGSize
    let action: () -> Void

    static let aspect: CGFloat = 10 / 3

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 28, style: .continuous)
        Button(action: action) {
            HStack(spacing: 18) {
                Image(systemName: look.symbol)
                    .font(.system(size: 44, weight: .medium))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 0) {
                    Text(library.title).font(.headline.weight(.semibold))
                    if let server = library.serverName {
                        Text(server).font(.caption2.weight(.semibold)).opacity(0.8)
                    }
                }
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            }
            .foregroundStyle(.white)
            .padding(.horizontal, 24)
            .frame(width: size.width, height: size.height)
            .background(LinearGradient(colors: [look.top, look.bottom], startPoint: .top, endPoint: .bottom))
            .clipShape(shape)
            .contentShape(.hoverEffect, shape)
            .hoverEffect(.highlight)
        }
        .buttonStyle(.borderless)
        .buttonBorderShape(.roundedRectangle(radius: 28))
        .accessibilityLabel(library.serverName.map { "\(library.title) · \($0)" } ?? library.title)
    }
}

/// A library tile's symbol and its colour: muted, a little lighter at the top.
private struct LibraryTileLook {
    let symbol: String
    let top: Color
    let bottom: Color

    private init(_ symbol: String, _ colour: Colour) {
        self.symbol = symbol
        (top, bottom) = colour.stops
    }

    private enum Colour: CaseIterable {
        case blue, orange, purple, red, green, pink, teal

        var stops: (Color, Color) {
            switch self {
            case .blue: (Self.rgb(0x4F7CA8), Self.rgb(0x365B82))
            case .orange: (Self.rgb(0xB0845A), Self.rgb(0x85603F))
            case .purple: (Self.rgb(0x7770AB), Self.rgb(0x544E85))
            case .red: (Self.rgb(0xA8626A), Self.rgb(0x7D434C))
            case .green: (Self.rgb(0x5F9271), Self.rgb(0x416B50))
            case .pink: (Self.rgb(0xA8688A), Self.rgb(0x7C4763))
            case .teal: (Self.rgb(0x4F8F98), Self.rgb(0x356870))
            }
        }

        private static func rgb(_ hex: UInt32) -> Color {
            Color(red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
        }
    }

    /// Each library's look: by its name where that says more than its kind (4K, YouTube), else by its kind. A colour
    /// another tile before it has gives way to the first one free, while there is one.
    static func looks(for libraries: [LibraryShortcutUi]) -> [LibraryTileLook] {
        var used: Set<Colour> = []
        return libraries.map { library in
            let (symbol, own) = look(library)
            let colour = used.contains(own) ? Colour.allCases.first { !used.contains($0) } ?? own : own
            used.insert(colour)
            return LibraryTileLook(symbol, colour)
        }
    }

    private static func look(_ library: LibraryShortcutUi) -> (String, Colour) {
        let title = library.title.lowercased()
        if title.contains("youtube") { return ("play.rectangle.fill", .red) }
        if title.contains("4k") || title.contains("uhd") { return ("4k.tv.fill", .purple) }
        return switch library.kind {
        case .show: ("sparkles.tv.fill", .blue)
        case .artist: ("music.note", .pink)
        case .photo: ("photo.fill.on.rectangle.fill", .green)
        default: ("film.fill", .orange)
        }
    }
}

/// Home's actions at the foot of the page on Apple TV, under the last shelf: Watch Together while in a room (to get
/// back to it or leave it), Server Tasks where they show, Refresh and the profile menu (`HomeUserMenu`), as chips from
/// the shelves' leading edge. A focus section as wide as the page, so Down from any card of the last shelf reaches it.
/// Identifier `home.footer`, the chips' `home.<action>`.
struct HomeFooter: View {
    let app: AppModel
    let shown: Bool
    let onRefresh: () -> Void

    @Environment(\.dimens) private var dimens
    @Environment(\.screenSides) private var sides

    var body: some View {
        HStack(spacing: 16) {
            if app.watchToolbar.state.inSession { WatchTogetherChip(app: app) }
            ServerTasksButton(app: app)
            ShortcutChip(title: T.shared.common.refresh, systemImage: "arrow.clockwise", id: "home.refresh", action: onRefresh)
            HomeUserMenu(app: app)
        }
        .glassGroup(spacing: 8)
        .padding(sides.insets)
        .padding(.vertical, dimens.focusRoom)
        .frame(maxWidth: .infinity, alignment: .leading)
        .opacity(shown ? 1 : 0)
        .disabled(!shown)
        .accessibilityHidden(!shown)
        .shelfFocusSection()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("home.footer")
    }
}
#endif

/// The running profile's menu on Home where nothing else shows it (a chip in Apple TV's `HomeFooter` and in an iPad window of
/// compact width; iPhone has it on its tab bar's profile tab, iPad and the Mac at the sidebar's foot, `ProfileHeader`):
/// one list in the profile menus' order (`UserMenuStore`'s `leadingActions`, `profiles`, `trailingActions`): Settings,
/// the other profiles (a lock where a PIN guards one), Manage profiles and Log out (which asks first); off while a
/// switch runs. Identifiers `home.userMenu`, its entries `home.userMenu.<i>` and
/// `home.userMenu.<manage|settings|logout>`.
struct HomeUserMenu: View {
    let app: AppModel

    var body: some View {
        let state = app.userMenu.state
        let name = state.active?.name ?? T.shared.profiles.sectionTitle
        Menu {
            ProfileMenuEntries(state: state, store: app.session.userMenu, probe: "home.userMenu")
        } label: {
            ShortcutChipLabel(title: name, systemImage: "person.crop.circle")
        }
        .modifier(ChipStyle())
        .menuIndicator(.hidden)
        .accessibilityLabel(name)
        .accessibilityIdentifier("home.userMenu")
    }
}

/// One of Home's shortcuts: `ShortcutChipLabel` in the app's chip (`ChipStyle`), which swells under a press.
private struct ShortcutChip: View {
    let title: String
    let systemImage: String
    let id: String
    let action: () -> Void

    var body: some View {
        Button(action: action) { ShortcutChipLabel(title: title, systemImage: systemImage) }
            .arrowFocusButton()
            .modifier(ChipStyle())
            .accessibilityLabel(title)
            .accessibilityIdentifier(id)
    }
}

/// A shortcut chip's label: the symbol before the title (10 pt apart on Apple TV, else 6), one line, in the chips' font
/// (the body on Apple TV, else the subheadline), as the app's chips' labels are (`chipLabel`).
struct ShortcutChipLabel: View {
    let title: String
    let systemImage: String

    @Environment(\.formFactor) private var formFactor

    var body: some View {
        HStack(spacing: formFactor == .tv ? 10 : 6) {
            Image(systemName: systemImage).accessibilityHidden(true)
            Text(title).chipName(maxWidth: ChipMetrics.maxNameWidth(formFactor))
        }
        .chipLabel(formFactor)
    }
}

/// Home's Server Tasks (`AppSession.serverTasks`): on the Mac and Apple TV (and in TV mode), while a Plex server is
/// online, a shortcut chip that opens the servers' running tasks (`ServerTasksPanel`): a popover under it, on Apple TV a
/// `TrailingPanel`. Leaving Home closes it (`HomeView`). Identifier `home.serverTasks`.
struct ServerTasksButton: View {
    let app: AppModel

    var body: some View {
        let state = app.serverTasks.state
        let store = app.session.serverTasks
        let open = Binding(get: { app.serverTasks.state.open }, set: { if !$0 { store.close() } })
        let panel = {
            ServerTasksPanel(state: app.serverTasks.state) { server, uuid in store.cancel(serverId: server, uuid: uuid) }
        }
        Group {
            if state.shown {
                let chip = ShortcutChip(title: T.shared.serverTasks.title, systemImage: "waveform.path.ecg.rectangle", id: "home.serverTasks") {
                    store.toggle()
                }
                #if os(tvOS)
                // The panel covers Home's toast (`HomeView`), so a refused cancel says so at the panel's foot.
                chip.appSheet(isPresented: open, id: "home.serverTasks.sheet", size: .panel) {
                    panel().toast(app.serverTasks.state.message, id: "home.serverTasks.message", isError: true) { store.messageShown() }
                }
                #else
                chip.statePresentation(open) { base, shown in base.popover(isPresented: shown, arrowEdge: .bottom, content: panel) }
                #endif
            }
        }
    }
}

/// The Server Tasks: the title over Loading…, Failed to load tasks, No tasks running, or each server's tasks under its
/// name and their count: a task's title, subtitle and progress, and ✕ where it can be cancelled (a spinner while the cancel
/// is under way; a refusal shows in Home's toast, `HomeView`, on Apple TV at the panel's foot). In a popover 320 wide,
/// scrolling past 360 tall; on Apple TV a full-height scroll view (`ViewThatFits` laid the rows out on SwiftUI's async
/// renderer there, off the main actor, and crashed).
/// Identifiers `home.serverTasks.panel`, `home.serverTasks.cancel.<uuid>`.
private struct ServerTasksPanel: View {
    let state: ServerTasksUiState
    let onCancel: (String, String) -> Void

    @Environment(\.dimens) private var dimens
    /// The task whose ✕ has focus, by its `uuid`.
    @FocusState private var focus: String?

    var body: some View {
        let unit = dimens.unit
        VStack(alignment: .leading, spacing: 0) {
            Label(T.shared.serverTasks.title, systemImage: "waveform.path.ecg.rectangle")
                .font(.headline)
                .padding(.horizontal, 16 * unit)
                .padding(.vertical, 10 * unit)
                .accessibilityAddTraits(.isHeader)
            Divider()
            #if os(tvOS)
            ScrollView(.vertical) { content(unit) }
            #else
            // As tall as the tasks whatever the popover proposes: macOS 26 kept the height it opened with, Loading…'s,
            // when the content could do with less.
            ScrollView(.vertical) { content(unit) }
                .scrollBounceBehavior(.basedOnSize)
                .frame(maxHeight: 360 * unit)
                .fixedSize(horizontal: false, vertical: true)
            #endif
        }
        #if os(tvOS)
        .padding(.top, 48)
        .frame(maxHeight: .infinity, alignment: .top)
        // Nothing to focus without a task to cancel: the panel holds focus, so the remote's Menu closes it. With tasks
        // shown as it opens, the first ✕ takes focus.
        .holdsBackFocus(!state.groups.contains { $0.tasks.contains(where: \.cancellable) })
        .firstFocus($focus, to: state.groups.lazy.flatMap(\.tasks).first(where: \.cancellable)?.uuid)
        #else
        .frame(width: 320 * unit)
        #endif
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("home.serverTasks.panel")
    }

    @ViewBuilder
    private func content(_ unit: CGFloat) -> some View {
        let notice = { (text: String) in
            Text(text)
                .font(.subheadline)
                .foregroundStyle(Palette.onSurfaceVariant)
                .frame(maxWidth: .infinity)
                .padding(24 * unit)
        }
        switch state.load {
        case .loading:
            notice(T.shared.common.loading)
        case .error:
            VStack(spacing: 8 * unit) {
                Image(systemName: "exclamationmark.circle").foregroundStyle(Palette.error)
                Text(T.shared.serverTasks.failedToLoad).font(.subheadline)
            }
            .frame(maxWidth: .infinity)
            .padding(24 * unit)
        case .content:
            if state.groups.isEmpty {
                notice(T.shared.serverTasks.noTasks)
            } else {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(state.groups, id: \.serverId) { group in
                        HStack(spacing: 6 * unit) {
                            Text(group.name.uppercased())
                                .font(.caption2.weight(.medium))
                                .kerning(0.8)
                                .foregroundStyle(Palette.onSurfaceVariant)
                            Text("\(group.tasks.count)")
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(Palette.background)
                                .padding(.horizontal, 6 * unit)
                                .padding(.vertical, 1 * unit)
                                .background(Palette.onBackground, in: Capsule())
                        }
                        .padding(EdgeInsets(top: 12 * unit, leading: 16 * unit, bottom: 4 * unit, trailing: 16 * unit))
                        ForEach(group.tasks, id: \.uuid) { task in
                            TaskRow(task: task, cancelling: state.cancelling.contains(task.uuid), unit: unit, focus: $focus) {
                                onCancel(group.serverId, task.uuid)
                            }
                        }
                    }
                    Spacer().frame(height: 8 * unit)
                }
                #if os(tvOS)
                .focusSection()
                #endif
            }
        }
    }
}

/// A task: its title (medium), its subtitle (60 %), its progress as a 4 tall bar, and ✕ where it can be cancelled, a
/// spinner in its place while `cancelling`.
private struct TaskRow: View {
    let task: PlexActivity
    let cancelling: Bool
    let unit: CGFloat
    let focus: FocusState<String?>.Binding
    let onCancel: () -> Void
    @Environment(\.locale) private var locale

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            VStack(alignment: .leading, spacing: 2 * unit) {
                Text(task.title).font(.caption.weight(.medium)).lineLimit(1)
                if let subtitle = task.subtitle {
                    Text(subtitle).font(.caption).foregroundStyle(Palette.onSurfaceVariant).lineLimit(1)
                }
                GeometryReader { bar in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Palette.onBackground.opacity(0.15))
                        Capsule().fill(Palette.primary).frame(width: bar.size.width * CGFloat(min(max(task.progress, 0), 100)) / 100)
                    }
                }
                .frame(height: 4 * unit)
                .padding(.top, 4 * unit)
                .accessibilityValue((Double(task.progress) / 100).formatted(.percent.locale(locale)))
            }
            .foregroundStyle(Palette.onBackground)
            .frame(maxWidth: .infinity, alignment: .leading)
            if task.cancellable {
                Button(action: onCancel) {
                    Group {
                        if cancelling {
                            // Gray: seen on the plain circle and on Apple TV's white focused one alike.
                            ProgressView().controlSize(.small).tint(.gray).accessibilityHidden(true)
                        } else {
                            Image(systemName: "xmark")
                                .font(.system(size: 12 * unit, weight: .semibold))
                                #if !os(tvOS)
                                .foregroundStyle(Palette.onBackground)
                                #endif
                        }
                    }
                    .frame(width: 32 * unit, height: 32 * unit)
                }
                // A round surface: on Apple TV white with a dark ✕ while focused.
                .buttonStyle(SurfaceButtonStyle(fill: .clear, radius: 16 * unit))
                .accessibilityLabel(T.shared.common.cancel)
                .accessibilityValue(cancelling ? T.shared.common.loading : "")
                .accessibilityIdentifier("home.serverTasks.cancel.\(task.uuid)")
                .focused(focus, equals: task.uuid)
            }
        }
        .padding(EdgeInsets(top: 8 * unit, leading: 16 * unit, bottom: 4 * unit, trailing: 8 * unit))
    }
}
