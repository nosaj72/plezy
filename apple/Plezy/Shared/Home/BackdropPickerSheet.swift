import SwiftUI
import PlezyKit

extension View {
    /// Choose Image's sheet, from a Continue Watching card's menu (`AppSession.backdropPicker`), over the screen the menu
    /// opened on.
    func backdropPicker(_ session: AppSession) -> some View {
        modifier(BackdropPickerOverlay(session: session))
    }
}

private struct BackdropPickerOverlay: ViewModifier {
    let session: AppSession
    @State private var picker: StoreObserver<BackdropPickerStore?>

    init(session: AppSession) {
        self.session = session
        _picker = State(initialValue: StoreObserver(session.backdropPicker))
    }

    func body(content: Content) -> some View {
        content
            .appSheet(item: picker.state, id: "backdropPicker.panel", size: .form, onDismiss: session.closeBackdropPicker) { store in
                BackdropPickerSheet(store: store, onClose: session.closeBackdropPicker).id(ObjectIdentifier(store))
            }
            .task { await picker.observe() }
    }
}

/// The images with the title in them to choose from for a Continue Watching card, three across: the automatic one first,
/// named on it; a check on the one in use, which takes focus as they load on Apple TV. Select takes one and closes the
/// sheet; Menu leaves it as it was.
///
/// Accessibility identifiers: `backdropPicker`, `backdropPicker.close`, `backdropPicker.tile.<index>`.
private struct BackdropPickerSheet: View {
    let store: BackdropPickerStore
    let onClose: () -> Void

    @State private var state: StoreObserver<BackdropPickerState>
    @FocusState private var focus: Int?

    #if os(tvOS)
    private static let spacing: CGFloat = 48
    #else
    private static let spacing: CGFloat = 12
    #endif

    init(store: BackdropPickerStore, onClose: @escaping () -> Void) {
        self.store = store
        self.onClose = onClose
        _state = State(initialValue: StoreObserver(store.state))
    }

    var body: some View {
        let state = state.state
        SheetPage(
            id: "backdropPicker", title: state.title,
            close: SheetAction(title: T.shared.common.close, id: "backdropPicker.close", action: onClose)
        ) {
            Group {
                if state.loading {
                    LoadingStateView()
                } else if let error = state.error {
                    ErrorStateView(message: error, onRetry: store.retry)
                } else if state.tiles.isEmpty {
                    EmptyStateView(message: state.emptyText, systemImage: "photo")
                } else {
                    grid(state.tiles)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .task { await self.state.observe() }
    }

    private func grid(_ tiles: [BackdropTileUi]) -> some View {
        ScrollView {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: Self.spacing), count: 3), spacing: Self.spacing) {
                ForEach(Array(tiles.enumerated()), id: \.offset) { index, tile in
                    BackdropTile(tile: tile) { store.select(index: Int32(index)) }
                        .focused($focus, equals: index)
                        .accessibilityIdentifier("backdropPicker.tile.\(index)")
                }
            }
            .padding(Self.spacing)
        }
        #if os(tvOS)
        .firstFocus($focus, to: tiles.firstIndex { $0.selected } ?? 0)
        #endif
    }
}

private struct BackdropTile: View {
    let tile: BackdropTileUi
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            RemoteImage(url: tile.imageUrl, contentMode: .fill) { _ in Palette.surfaceContainerHighest }
                .aspectRatio(16 / 9, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 8))
                .overlay(alignment: .topLeading) {
                    if let caption = tile.caption {
                        Text(caption)
                            .font(.caption.bold())
                            .foregroundStyle(.white)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 4)
                            .background(Capsule().fill(.black.opacity(0.7)))
                            .padding(10)
                    }
                }
                .overlay(alignment: .bottomTrailing) {
                    if tile.selected {
                        Image(systemName: "checkmark")
                            .font(.caption.bold())
                            .foregroundStyle(Palette.onPrimary)
                            .padding(8)
                            .background(Circle().fill(Palette.primary))
                            .padding(10)
                    }
                }
        }
        .cardButtonStyle()
        .accessibilityLabel(tile.label)
    }
}
