#if DEBUG
import SwiftUI

/// Debug screen for judging Pip's motion at shipping sizes; launch with `-PipRigPreview`, or with
/// `-PipRigPreviewPlayAll` to run through everything by itself for a recording.
/// Every `PipGestureLibrary.all` entry gets a button, so a new gesture is reviewable immediately.
struct PipRigPreview: View {
    @State private var surface = CompanionSurface.today
    @State private var rigs = PipRenderer.shared.map { [PipRigView(renderer: $0), PipRigView(renderer: $0)] } ?? []
    @State private var caption = " "

    var body: some View {
        VStack(spacing: 12) {
            Picker("Surface", selection: $surface) {
                Text("Today").tag(CompanionSurface.today)
                Text("Coach").tag(CompanionSurface.coach)
                Text("Progress").tag(CompanionSurface.progress)
            }
            .pickerStyle(.segmented)
            HStack(alignment: .bottom, spacing: 24) {
                ForEach(Array(zip(rigs, [260.0, 64])), id: \.1) { rig, size in CompanionRigHost(rig: rig).frame(width: size, height: size) }
            }
            // Drag across him: he watches the finger.
            .contentShape(Rectangle())
            .gesture(DragGesture().onChanged { drag in
                let point = CGPoint(x: max(-1, min(1, (drag.location.x - 130) / 130)), y: max(-1, min(1, (drag.location.y - 110) / 130)))
                rigs.forEach { $0.look(at: point) }
            }.onEnded { _ in rigs.forEach { $0.look(at: nil) } })
            Text(caption).font(.headline).accessibilityIdentifier("pip-caption")
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 8)], spacing: 8) {
                    button("Play all") { await playAll() }
                    button("Blink") { rigs.forEach { $0.blink() } }
                    ForEach(PipGestureLibrary.all, id: \.name) { gesture in
                        button(gesture.name) { await play(gesture) }
                    }
                }
            }
        }
        .onChange(of: surface, initial: true) {
            rigs.forEach { $0.rest(on: surface.stance); $0.start() }
        }
        .task { if ProcessInfo.processInfo.arguments.contains("-PipRigPreviewPlayAll") { await playAll() } }
        .padding()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.diaryCanvas)
    }

    private func button(_ title: String, _ action: @escaping () async -> Void) -> some View {
        Button(title) { Task { await action() } }
            .buttonStyle(.bordered)
            .frame(minHeight: 44)
            .accessibilityLabel(title)
    }

    private func play(_ gesture: PipGesture) async {
        caption = gesture.name
        rigs.forEach { $0.play(gesture) { _ in } }
        try? await Task.sleep(for: .seconds(gesture.duration + 0.6))
    }

    private func playAll() async {
        for gesture in PipGestureLibrary.all { await play(gesture) }
        caption = "done"
    }
}

#Preview { PipRigPreview() }
#endif
