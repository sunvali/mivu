import AppIntents
import SwiftUI
import WidgetKit

extension PipMood.Moment: TimelineEntry {}

struct CaloriesProvider: TimelineProvider {
    static let sample = PipMood.Moment(date: .now, snapshot: WidgetSnapshot(day: "", eaten: 1360, target: 2000, hasDiary: true,
                                                                             rolloverAt: .distantFuture, writtenAt: .now), mood: .yum)

    func placeholder(in context: Context) -> PipMood.Moment { Self.sample }

    func getSnapshot(in context: Context, completion: @escaping (PipMood.Moment) -> Void) {
        completion(context.isPreview ? Self.sample : PipMood.timeline(read(), from: .now, zone: zone)[0])
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<PipMood.Moment>) -> Void) {
        let now = Date()
        // The app reloads on every change. Between changes Pip's moods and the new day come from these entries,
        // and one reload a day keeps him going while the app stays closed.
        completion(Timeline(entries: PipMood.timeline(read(), from: now, zone: zone), policy: .after(now.addingTimeInterval(86_400))))
    }

    private var container: URL? { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: WidgetSnapshot.appGroup) }

    private func read() -> WidgetSnapshot? {
        container.flatMap { WidgetSnapshot.read(from: WidgetSnapshot.fileURL(in: $0)) }
    }

    /// Pip's clock is the phone's. Review hook, Debug only: a zone identifier in `widget-review-zone` beside the
    /// snapshot moves it, so any mood can be seen at any hour (docs/verification/2026-12-11-pip-mood-widget.md).
    private var zone: TimeZone {
        #if DEBUG
        if let name = container.flatMap({ try? String(contentsOf: $0.appending(path: "widget-review-zone"), encoding: .utf8) }),
           let zone = TimeZone(identifier: name.trimmingCharacters(in: .whitespacesAndNewlines)) { return zone }
        #endif
        return .current
    }
}

struct CaloriesWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "com.yakov103.mivu.calories", provider: CaloriesProvider()) { entry in
            CaloriesWidgetView(snapshot: entry.snapshot, mood: entry.mood)
                .tint(.diaryAccent)
                .containerBackground(Color.diarySurface, for: .widget)
                .widgetURL(URL(string: "mivu://today"))
        }
        .configurationDisplayName("Calories")
        .description("Today's calories, with Snap It and Coach one tap away.")
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular, .accessoryRectangular])
        // Pip stands in the corner, so the system families pad their own content instead.
        .contentMarginsDisabled()
    }
}

/// Mirrors the Today card: a bold intake figure, the goal bar, capsule actions and Pip beside them.
struct CaloriesWidgetView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var renderingMode
    let snapshot: WidgetSnapshot?
    let mood: PipMood
    /// The medium widget's Pip, and the room the goal bar and action row leave him at any widget width.
    private let mediumPip: CGFloat = 112
    private var pipReserve: CGFloat { mediumPip - 2 }

    var body: some View {
        switch family {
        case .accessoryCircular: circular
        case .accessoryRectangular: rectangular
        // Capped like system widgets: past this size the figure, actions and Pip cannot share a fixed widget.
        case .systemMedium: medium.dynamicTypeSize(...DynamicTypeSize.xLarge)
        default: small.dynamicTypeSize(...DynamicTypeSize.xLarge)
        }
    }

    // MARK: Home Screen

    private var small: some View {
        ZStack(alignment: .bottomTrailing) {
            pip(height: 76)
            VStack(alignment: .leading, spacing: 0) {
                if let snapshot, snapshot.hasDiary {
                    figure(snapshot, size: 32, eyebrow: false)
                    Spacer(minLength: 8)
                    // A target link wider than the bar wraps to a second line instead of running under Pip.
                    goalBar(snapshot).frame(width: snapshot.target == nil ? 78 : 56, alignment: .leading)
                } else {
                    WidgetSetUpText()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .padding(16)
        }
    }

    private var medium: some View {
        ZStack(alignment: .bottomTrailing) {
            // The bubble stands on Pip's head, so his line reads as his and not as a third button.
            VStack(alignment: .trailing, spacing: -4) {
                if snapshot?.hasDiary == true {
                    // A neutral tint, not the buttons' teal; a tint rather than a solid fill stays readable in tinted and clear modes.
                    mood.line.font(.caption.weight(.semibold)).foregroundStyle(Color.diaryText)
                        .lineLimit(1).minimumScaleFactor(0.85)
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(Color.diaryText.opacity(0.07), in: SpeechBubble(tailInset: 40))
                        .frame(maxWidth: 180, alignment: .trailing)
                        .padding(.trailing, 12)
                }
                pip(height: mediumPip)
            }
            VStack(alignment: .leading, spacing: 0) {
                if let snapshot, snapshot.hasDiary {
                    figure(snapshot, size: 38, eyebrow: true)
                    goalBar(snapshot).padding(.trailing, pipReserve).padding(.top, 10)
                    Spacer(minLength: 8)
                    HStack(spacing: 8) {
                        Button(intent: LogFoodIntent()) {
                            capsule("Snap It", systemImage: "camera.fill", fill: .diaryAccent, text: .diaryActionText)
                        }
                        Button(intent: OpenCoachIntent()) {
                            capsule("Coach", systemImage: "bubble.left.fill", fill: .diarySummarySurface, text: .diaryAccent)
                        }
                    }
                    .buttonStyle(.plain)
                    // Stops short of Pip; larger text shrinks the labels instead of sliding under him.
                    .padding(.trailing, pipReserve)
                } else {
                    WidgetSetUpText()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .padding(16)
        }
    }

    private func figure(_ snapshot: WidgetSnapshot, size: CGFloat, eyebrow: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            if eyebrow { Text("Today").font(.caption.weight(.semibold)).foregroundStyle(Color.diarySecondary) }
            Text(kcal(snapshot.eaten))
                .font(.system(size: size, weight: .bold)).tracking(-1).monospacedDigit()
                .lineLimit(1).minimumScaleFactor(0.6)
                .foregroundStyle(Color.diaryText)
            (snapshot.target.map { Text("of \(kcal($0)) kcal") } ?? Text("kcal recorded"))
                .font(.subheadline).lineLimit(1).minimumScaleFactor(0.8)
                .foregroundStyle(Color.diaryText)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spokenCalories(snapshot))
    }

    @ViewBuilder private func goalBar(_ snapshot: WidgetSnapshot) -> some View {
        if snapshot.target != nil {
            Capsule().fill(Color.diaryAccent.opacity(0.16))
                .overlay(alignment: .leading) {
                    GeometryReader { proxy in
                        Capsule().fill(Color.diaryAccent).widgetAccentable()
                            .frame(width: max(proxy.size.width * snapshot.ringFraction, snapshot.eaten > 0 ? 6 : 0))
                    }
                }
                .frame(height: 6)
                .accessibilityHidden(true)
        } else {
            Text("Set a target").font(.caption.weight(.semibold)).foregroundStyle(Color.diaryAccent)
        }
    }

    private func capsule(_ title: LocalizedStringKey, systemImage: String, fill: Color, text: Color) -> some View {
        HStack(spacing: 6) {
            Image(systemName: systemImage).imageScale(.small)
            Text(title)
        }
        .font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
        .foregroundStyle(text)
        .padding(.horizontal, 10)
        .frame(maxWidth: .infinity, minHeight: 44)
        // Tinted and clear Home Screens flatten every color to one tint, so a solid fill would swallow its own label.
        .background(renderingMode == .fullColor ? fill : fill.opacity(0.2), in: .capsule)
    }

    private func pip(height: CGFloat) -> some View {
        // The sticker carries its own margin, so it stands closer to the corner than the text does.
        // Mirrored in right-to-left layouts with the bubble, so its tail still finds his head.
        mood.pose.flipsForRightToLeftLayoutDirection(true).frame(height: height).padding([.trailing, .bottom], 6)
    }

    // MARK: Lock Screen

    @ViewBuilder private var circular: some View {
        if let snapshot, snapshot.hasDiary {
            Gauge(value: snapshot.ringFraction) {
                Text("kcal")
            } currentValueLabel: {
                Text(kcal(snapshot.eaten)).minimumScaleFactor(0.5)
            }
            .gaugeStyle(.accessoryCircularCapacity)
            .widgetAccentable()
            .accessibilityLabel(spokenCalories(snapshot))
        } else {
            Image(systemName: "fork.knife").font(.title2).widgetAccentable().accessibilityLabel("Set up Mivu")
        }
    }

    @ViewBuilder private var rectangular: some View {
        if let snapshot, snapshot.hasDiary {
            VStack(alignment: .leading, spacing: 2) {
                Text("Mivu").font(.headline).widgetAccentable()
                (snapshot.target.map { Text("\(kcal(snapshot.eaten)) / \(kcal($0)) kcal") } ?? Text("\(kcal(snapshot.eaten)) kcal recorded"))
                    .minimumScaleFactor(0.7).lineLimit(1)
                if snapshot.target != nil {
                    Gauge(value: snapshot.ringFraction) { EmptyView() }.gaugeStyle(.accessoryLinearCapacity)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(spokenCalories(snapshot))
        } else {
            Label("Set up Mivu", systemImage: "fork.knife").widgetAccentable()
        }
    }

}

/// Pip's speech bubble with its tail pointing down at his head. One path, so a translucent fill stays even where they join.
private struct SpeechBubble: Shape {
    /// The tail's distance from the trailing edge: over Pip's head in the medium widget.
    let tailInset: CGFloat

    func path(in rect: CGRect) -> Path {
        let x = rect.maxX - tailInset
        var tail = Path()
        tail.move(to: CGPoint(x: x - 6, y: rect.maxY - 2))
        tail.addLine(to: CGPoint(x: x, y: rect.maxY + 6))
        tail.addLine(to: CGPoint(x: x + 6, y: rect.maxY - 2))
        tail.closeSubpath()
        return Path(roundedRect: rect, cornerRadius: rect.height / 2).union(tail)
    }

    var layoutDirectionBehavior: LayoutDirectionBehavior { .mirrors }
}

/// The first-run text both Home Screen widgets show until a diary exists.
struct WidgetSetUpText: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Set up Mivu").font(.headline).foregroundStyle(Color.diaryText)
            Text("Pip will track your day here.").font(.caption).foregroundStyle(Color.diarySecondary)
        }
    }
}

func kcal(_ value: Double) -> String { Int(value.rounded()).formatted() }

// Text keys, not String(localized:): only SwiftUI keys are extracted into the widget's catalog.
func spokenCalories(_ snapshot: WidgetSnapshot) -> Text {
    snapshot.target.map { Text("\(kcal(snapshot.eaten)) of \(kcal($0)) calories eaten") } ?? Text("\(kcal(snapshot.eaten)) calories eaten")
}

func sampleEntry(eaten: Double, target: Double?, hasDiary: Bool = true, mood: PipMood = .hello) -> PipMood.Moment {
    PipMood.Moment(date: .now, snapshot: WidgetSnapshot(day: "2026-10-20", eaten: eaten, target: target, hasDiary: hasDiary,
                                                        rolloverAt: .distantFuture, writtenAt: .now), mood: mood)
}

#Preview("Small", as: .systemSmall) { CaloriesWidget() } timeline: {
    sampleEntry(eaten: 1360, target: 2000); sampleEntry(eaten: 2300, target: 2000); sampleEntry(eaten: 1360, target: nil)
    sampleEntry(eaten: 0, target: 2000); sampleEntry(eaten: 0, target: nil, hasDiary: false)
}
#Preview("Medium", as: .systemMedium) { CaloriesWidget() } timeline: {
    sampleEntry(eaten: 1360, target: 2000); sampleEntry(eaten: 1360, target: nil); sampleEntry(eaten: 0, target: nil, hasDiary: false)
    sampleEntry(eaten: 600, target: 2000, mood: .hungry); sampleEntry(eaten: 1360, target: 2000, mood: .yum)
    sampleEntry(eaten: 1900, target: 2000, mood: .proud); sampleEntry(eaten: 1900, target: 2000, mood: .goodNight)
    sampleEntry(eaten: 2400, target: 2000, mood: .content)
}
#Preview("Circular", as: .accessoryCircular) { CaloriesWidget() } timeline: {
    sampleEntry(eaten: 1360, target: 2000); sampleEntry(eaten: 0, target: nil, hasDiary: false)
}
#Preview("Rectangular", as: .accessoryRectangular) { CaloriesWidget() } timeline: {
    sampleEntry(eaten: 1360, target: 2000); sampleEntry(eaten: 1360, target: nil)
}
