import SwiftUI
import PlezyKit

/// The order of the playlists pinned to Home (`PlaylistDetailState.pinOrder`) in a sheet, each its artwork and title;
/// Close in the bar. iPhone and iPad move a row by its reorder control (the list is editing), the Mac by dragging the
/// row; on Apple TV Select picks a row up (its symbol turns to the arrows), Up and Down move it, Select puts it down.
/// Each move is saved at once.
///
/// Accessibility identifiers: `playlist.pins`, `playlist.pins.close`, `playlist.pins.row.<index>`.
struct PinOrderSheet: View {
    let rows: [MediaCardUi]
    let store: PlaylistDetailStore

    #if os(tvOS)
    /// The key of the row picked up, which Up and Down move.
    @State private var moving: String?
    /// The focused row's key; the first row's as the sheet opens.
    @FocusState private var focusedRow: String?
    #endif

    var body: some View {
        SheetPage(
            id: "playlist.pins", title: T.shared.playlists.arrangePins,
            close: SheetAction(title: T.shared.common.close, id: "playlist.pins.close") { store.closePins() }
        ) {
            List {
                ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                    rowView(row, index: index)
                }
                #if !os(tvOS)
                .onMove { source, destination in
                    guard let from = source.first else { return }
                    store.movePin(from: Int32(from), to: Int32(destination > from ? destination - 1 : destination))
                }
                #endif
            }
            #if os(iOS)
            .environment(\.editMode, .constant(.active))
            #endif
            #if os(tvOS)
            .firstFocus($focusedRow, to: rows.first?.id)
            // As `ReorderFavoritesSheet`: with a row picked up, the row moves to its neighbour's place instead of focus.
            .onChange(of: focusedRow) { left, now in
                guard let moved = moving, left == moved, let now, now != moved else { return }
                let keys = rows.map(\.id)
                guard let from = keys.firstIndex(of: moved), let to = keys.firstIndex(of: now), abs(from - to) == 1 else {
                    moving = nil
                    return
                }
                store.movePin(from: Int32(from), to: Int32(to))
                Task { @MainActor in await FocusRestore.restore($focusedRow, to: moved, hold: 0.5, replacing: true) }
            }
            #endif
        }
    }

    @ViewBuilder
    private func rowView(_ row: MediaCardUi, index: Int) -> some View {
        #if os(tvOS)
        Button { moving = moving == row.id ? nil : row.id } label: { label(row) }
            .focused($focusedRow, equals: row.id)
            .accessibilityIdentifier("playlist.pins.row.\(index)")
        #else
        label(row)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("playlist.pins.row.\(index)")
        #endif
    }

    private func label(_ row: MediaCardUi) -> some View {
        HStack(spacing: 12) {
            #if os(tvOS)
            Image(systemName: moving == row.id ? "arrow.up.arrow.down" : "line.3.horizontal")
                .foregroundStyle(moving == row.id ? AnyShapeStyle(.tint) : AnyShapeStyle(Palette.onSurfaceVariant))
            #endif
            CardArtwork(card: row, size: CGSize(width: 60, height: 60))
                .clipShape(RoundedRectangle(cornerRadius: Radius.small, style: .continuous))
            Text(row.title).lineLimit(1)
            Spacer(minLength: 0)
        }
        .contentShape(Rectangle())
    }
}
