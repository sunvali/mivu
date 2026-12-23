import SwiftUI

/// iPhone Duo layout rules: the inner display is regular/regular in every pose, so
/// "sideways" comes from the window shape. Upright stays the normal phone layout.
enum DuoLayout {
    static let readableWidth: CGFloat = 700

    static func isWide(size: CGSize, horizontal: UserInterfaceSizeClass?, typeSize: DynamicTypeSize) -> Bool {
        horizontal == .regular && size.width > size.height && !typeSize.isAccessibilitySize
    }

    /// The closed Duo's outer screen and other short windows (keyboard excluded); zero is not measured yet.
    static func isShort(height: CGFloat) -> Bool { height > 0 && height < 700 }

    /// The anchor to scroll back to after a layout change: the first one on screen, in screen order.
    /// Nil at the first anchor: new scroll views start at the top, and scrolling to it would hide what stands above it.
    static func firstVisible(_ order: [String], visible: Set<String>) -> String? {
        let place = order.first(where: visible.contains)
        return place == order.first ? nil : place
    }

    enum Posture { case flat, book, table }

    /// Folded part-way, the crease's direction says how the Duo stands: an upright crease is a book,
    /// a level one is a table with a standing half above a flat half.
    static func posture(fold: CGRect?) -> Posture {
        guard let fold else { return .flat }
        return fold.width > fold.height ? .table : .book
    }

    /// The meal that just appeared or was revised (meal ID → revision), so the live day beside
    /// Coach can light it up. Nothing on first load.
    static func changedMeal(previous: [UUID: Int]?, current: [UUID: Int]) -> UUID? {
        guard let previous else { return nil }
        return current.first { id, revision in previous[id].map { $0 < revision } ?? true }?.key
    }
}

extension EnvironmentValues {
    @Entry var isWideLayout = false
    @Entry var duoPosture = DuoLayout.Posture.flat
    /// The window's real width class, kept before the root forces compact while upright.
    @Entry var windowSizeClass: UserInterfaceSizeClass? = nil
    /// True while `DuoBeside` is actively presenting its secondary column beside primary.
    @Entry var duoSidePaneActive = false
}

/// Measures the window and publishes the Duo layout. While not wide it forces the compact
/// width class, so the upright inner display renders exactly like a normal iPhone.
struct DuoLayoutRoot<Content: View>: View {
    @ViewBuilder let content: Content
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var size = CGSize.zero
    @State private var fold: CGRect?
    private let forcedWide = DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--wide-layout-ui-test")
    private let forcedPosture: DuoLayout.Posture? = {
        let arguments = ProcessInfo.processInfo.arguments
        guard DiaryLaunch.isUITest, let index = arguments.firstIndex(of: "--duo-posture-ui-test"), index + 1 < arguments.count else { return nil }
        return switch arguments[index + 1] { case "table": .table; case "book": .book; default: nil }
    }()

    var body: some View {
        let wide = forcedWide || DuoLayout.isWide(size: size, horizontal: sizeClass, typeSize: typeSize)
        content
            .environment(\.horizontalSizeClass, wide ? .regular : .compact)
            .environment(\.isWideLayout, wide)
            .environment(\.windowSizeClass, sizeClass)
            .environment(\.duoPosture, forcedPosture ?? DuoLayout.posture(fold: fold))
            // The whole window: the keyboard shortens the content, and an upright Duo must not read as sideways.
            .background { Color.clear.onGeometryChange(for: CGSize.self, of: \.size) { size = $0 }.ignoresSafeArea() }
            .modifier(FoldReader { fold = $0 })
    }
}

/// The Duo's crease while it is folded part-way, in this view's coordinates; nil when flat or on other iPhones.
private struct FoldReader: ViewModifier {
    let onChange: (CGRect?) -> Void
    func body(content: Content) -> some View {
        if #available(iOS 27.1, *) {
            content.onGeometryChange(for: CGRect?.self) { proxy in
                proxy.reservedRegions(kind: .division).first { $0.isActive }?.frame
            } action: { onChange($0) }
        } else { content }
    }
}

/// Two panes that meet exactly at the crease when the Duo is folded part-way, and split evenly otherwise.
/// Built from stacks rather than `ArrangementView`, so `primary` keeps its identity (and scroll position)
/// while `secondary` comes and goes as the Duo turns or folds.
struct DuoSplit<Primary: View, Secondary: View>: View {
    var axis: Axis = .horizontal
    var showsSecondary = true
    /// True slides `secondary` off the screen's edge but keeps it mounted: a navigation stack rebuilt beside
    /// another leaves the system's toolbar strip empty.
    var hidesSecondary = false
    /// False splits evenly even across a crease, for when the keyboard has taken over the flat half.
    var followsCrease = true
    /// True puts `secondary` first (left, or on top). `primary` keeps its identity either way.
    var secondaryLeading = false
    @ViewBuilder let primary: Primary
    @ViewBuilder let secondary: Secondary
    @State private var fold: CGRect?
    @State private var secondaryWidth: CGFloat?

    var body: some View {
        // Only a crease across this split's axis divides it; book splits side by side, table top and bottom.
        let crease = showsSecondary && !hidesSecondary && followsCrease ? fold.flatMap { (axis == .horizontal) == ($0.height > $0.width) ? $0 : nil } : nil
        let layout = axis == .horizontal ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
        // Zero minimums at a crease: a pane that reported an oversized height or width would shift
        // this split, move the crease in its coordinates, and re-lay out forever.
        let minimum: CGFloat? = crease == nil ? nil : 0
        layout {
            if showsSecondary, secondaryLeading { secondaryPane(upTo: crease, minimum); gap(crease) }
            // `primary` stays between the two conditionals so it never remounts as `secondary` comes and goes.
            pane(primary, upTo: showsSecondary && secondaryLeading ? nil : crease, minimum)
            if showsSecondary, !secondaryLeading { gap(crease); secondaryPane(upTo: nil, minimum) }
        }
        .modifier(FoldReader { fold = $0 })
    }

    /// The pane before the crease ends exactly at it (`upTo`); the other fills what is left.
    /// The crease size goes outside, so a flexible pane can't grow past the crease.
    private func pane(_ content: some View, upTo crease: CGRect?, _ minimum: CGFloat?) -> some View {
        content
            .frame(minWidth: minimum, maxWidth: .infinity, minHeight: minimum, maxHeight: .infinity)
            .frame(width: axis == .horizontal ? crease?.minX : nil, height: axis == .vertical ? crease?.minY : nil)
    }
    /// Hidden, the pane keeps its last width in a zero-wide frame at the outer edge, so it slides out rather than squeezes.
    private func secondaryPane(upTo crease: CGRect?, _ minimum: CGFloat?) -> some View {
        pane(secondary, upTo: crease, minimum)
            .frame(width: hidesSecondary ? secondaryWidth : nil)
            .onGeometryChange(for: CGFloat.self, of: \.size.width) { if !hidesSecondary { secondaryWidth = $0 } }
            .frame(width: hidesSecondary ? 0 : nil, alignment: secondaryLeading ? .trailing : .leading)
            .accessibilityHidden(hidesSecondary)
    }
    @ViewBuilder private func gap(_ crease: CGRect?) -> some View {
        if let crease { Color.clear.frame(width: axis == .horizontal ? crease.width : nil, height: axis == .vertical ? crease.height : nil) }
    }
}

/// Sideways, shows `secondary` beside `primary`, meeting at the crease in book pose; otherwise only `primary`.
/// The secondary column lays out like a phone.
struct DuoBeside<Primary: View, Secondary: View>: View {
    /// True puts `secondary` on the left.
    var secondaryLeading = false
    /// True while `primary` takes the whole screen sideways and `secondary` slides away. `primary` then lays
    /// out as it does upright (one readable column, records pushed over it), since nothing sits beside it.
    @Binding var primaryFills: Bool
    @ViewBuilder let primary: Primary
    @ViewBuilder let secondary: Secondary
    @Environment(\.isWideLayout) private var isWide
    @Environment(\.duoPosture) private var posture
    /// Only a flat sideways screen can expand: half-folded, one centred column would sit on the crease.
    private var canFill: Bool { isWide && posture == .flat }

    var body: some View {
        let fills = canFill && primaryFills
        DuoSplit(showsSecondary: isWide, hidesSecondary: fills, secondaryLeading: secondaryLeading) {
            primary
                .environment(\.isWideLayout, isWide && !fills)
                .transformEnvironment(\.horizontalSizeClass) { if fills { $0 = .compact } }
        } secondary: {
            secondary
                .environment(\.isWideLayout, false)
                .environment(\.horizontalSizeClass, .compact)
                .environment(\.duoSidePaneActive, isWide && !fills)
        }
        .background(Color.diaryCanvas)
        // Turning upright or folding ends it, so the control never claims a state the screen cannot show.
        .onChange(of: canFill) { _, can in if !can { primaryFills = false } }
    }
}

private struct DuoReadableWidth: ViewModifier {
    @Environment(\.isWideLayout) private var isWide
    @Environment(\.windowSizeClass) private var windowSizeClass
    func body(content: Content) -> some View {
        content
            .frame(maxWidth: windowSizeClass == .regular && !isWide ? DuoLayout.readableWidth : .infinity)
            .frame(maxWidth: .infinity)
            .background(Color.diaryCanvas)
    }
}

extension View {
    /// Caps upright inner-display content at a readable width; a no-op everywhere else.
    func duoReadableWidth() -> some View { modifier(DuoReadableWidth()) }
}

/// Keeps the reader's place when the Duo turns or folds and a screen swaps its one column for two (or back):
/// anchors report whether they are on screen, and the new scroll views move to the first one that was.
/// A plain class on purpose: visibility changes on every scroll and must not redraw the screen.
@MainActor final class DuoScrollMemory {
    fileprivate var visible: Set<String> = []
    fileprivate var pending: String?
    /// Call when the layout changes, with the anchors in screen order.
    func layoutChanged(order: [String]) {
        // iOS turns the app both ways for its app-switcher pictures, so this also runs on every trip to the background.
        pending = DuoLayout.firstVisible(order, visible: visible)
        visible = []
        // Every new scroll view gets its chance; then the place is spent, so coming back from a pushed screen never jumps.
        Task { try? await Task.sleep(for: .milliseconds(400)); pending = nil }
    }
}

extension View {
    /// Marks a row or card the screen can scroll back to.
    func duoScrollAnchor(_ id: String, in memory: DuoScrollMemory) -> some View {
        self.id(id).onScrollVisibilityChange(threshold: 0.3) { shown in
            if shown { memory.visible.insert(id) } else { memory.visible.remove(id) }
        }
    }
    /// On a scroll view that replaces another after a layout change: moves to the remembered anchor if it holds it.
    func duoRestoresScroll(_ memory: DuoScrollMemory) -> some View {
        ScrollViewReader { proxy in
            self.task {
                try? await Task.sleep(for: .milliseconds(50))
                if let anchor = memory.pending { proxy.scrollTo(anchor, anchor: .top) }
            }
        }
    }
}
