import SwiftUI

struct CompanionView: View {
    let presentation: CompanionOutput
    let darkMode: Bool
    let size: CGFloat
    let runtime: CompanionRuntime
    var surface: CompanionSurface = .today
    var onTouch: (CompanionTouch) -> Void = { _ in }

    /// Coach is `size` wide; Today is `size` tall. Both match the rig's crop so nothing overflows.
    private var frame: CGSize {
        let crop = PipRigView.frame(for: surface.stance), aspect = crop.width / crop.height
        // Whole points, so the composer below lands on pixel boundaries.
        return surface == .coach ? CGSize(width: size, height: (size / aspect).rounded()) : CGSize(width: size * aspect, height: size)
    }

    private var animated: Bool { presentation.playback == .animated }

    var body: some View {
        Group {
            if presentation.playback != .hidden, let rig = runtime.rig {
                CompanionRigHost(rig: rig)
                    .id(ObjectIdentifier(rig))
                    .task { await runtime.reconcileMount(rig) }
            } else {
                // Until the runtime attaches a rig. The square fallback overflows its crop by transparent margin only, like the rig's framing.
                Image(runtime.fallbackAssetName(for: surface)).resizable().scaledToFit()
                    .frame(width: max(frame.width, frame.height), height: max(frame.width, frame.height))
            }
        }
        .frame(width: frame.width, height: frame.height)
        .environment(\.colorScheme, darkMode ? .dark : .light)
        .contentShape(Rectangle())
        // A hold must not also count as a tap, so the pat is tried first and the tap only follows its failure.
        .gesture(LongPressGesture(minimumDuration: 0.35).onEnded { _ in
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            onTouch(.pat)
        }.exclusively(before: TapGesture().onEnded {
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
            onTouch(.tap)
        }), including: animated ? .all : .none)
        .accessibilityHidden(true)
    }
}

struct CompanionRigHost: UIViewRepresentable {
    let rig: PipRigView

    func makeCoordinator() -> PipRigView { rig }
    func makeUIView(context: Context) -> UIView { Container(rig: rig) }
    func updateUIView(_ view: UIView, context: Context) { Self.update(rig, in: view) }
    /// A fold swaps the layout, and the container on its way out still gets updates: it must not take him back from the new one.
    static func update(_ rig: PipRigView, in container: UIView) {
        if rig.window == nil { install(rig, in: container) }
    }
    static func install(_ rig: PipRigView, in container: UIView) {
        guard rig.superview !== container else { return }
        rig.removeFromSuperview()
        rig.translatesAutoresizingMaskIntoConstraints = false
        container.addSubview(rig)
        NSLayoutConstraint.activate([
            rig.leadingAnchor.constraint(equalTo: container.leadingAnchor), rig.trailingAnchor.constraint(equalTo: container.trailingAnchor),
            rig.topAnchor.constraint(equalTo: container.topAnchor), rig.bottomAnchor.constraint(equalTo: container.bottomAnchor)
        ])
    }
    static func dismantleUIView(_ view: UIView, coordinator: PipRigView) {
        guard coordinator.superview === view else { return }
        coordinator.removeFromSuperview()
    }

    /// Whichever container reaches the screen holds him, even if another one took him while both were still off it.
    final class Container: UIView {
        private let rig: PipRigView
        init(rig: PipRigView) {
            self.rig = rig
            super.init(frame: .zero)
            CompanionRigHost.update(rig, in: self)
        }
        @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
        override func didMoveToWindow() {
            super.didMoveToWindow()
            if window != nil { CompanionRigHost.install(rig, in: self) }
        }
    }
}
