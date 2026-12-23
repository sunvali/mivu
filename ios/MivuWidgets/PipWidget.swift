import SwiftUI
import WidgetKit

/// Pip himself on the Home Screen: his mood and one line follow the day, with the calorie ring beside him.
struct PipWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "com.yakov103.mivu.pip", provider: CaloriesProvider()) { entry in
            PipWidgetView(snapshot: entry.snapshot, mood: entry.mood)
                .tint(.diaryAccent)
                .containerBackground(Color.diarySurface, for: .widget)
                .widgetURL(URL(string: "mivu://today"))
        }
        .configurationDisplayName("Pip")
        .description("Pip reacts to your day, from good morning to good night.")
        .supportedFamilies([.systemSmall])
        // Pip stands in the corner, as in the calories widget.
        .contentMarginsDisabled()
    }
}

extension PipMood {
    /// An approved sticker pose (design-system/mivu/stickers/widget.py), not the animation rig. The line carries the mood for VoiceOver.
    var pose: some View {
        Image(poseName).resizable().widgetAccentedRenderingMode(.accentedDesaturated).scaledToFit().accessibilityHidden(true)
    }
    private var poseName: String {
        switch self {
        case .hello: "PipHello"
        case .hungry: "PipHungry"
        case .yum: "PipYum"
        case .proud: "PipProud"
        case .goodNight: "PipGoodNight"
        case .content: "PipContent"
        }
    }

    /// What Pip says: short, kind and never about an amount. Text literals, so Xcode extracts them into the widget's catalog.
    var line: Text {
        switch self {
        case .hello: Text("Good morning!")
        case .hungry: Text("Time for a bite?")
        case .yum: Text("Yum! Meal saved.")
        case .proud: Text("Proud of you today!")
        case .goodNight: Text("Good night!")
        case .content: Text("Here when you need me.")
        }
    }
}

struct PipWidgetView: View {
    let snapshot: WidgetSnapshot?
    let mood: PipMood

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            mood.pose.frame(height: 92).padding([.trailing, .bottom], 4)
            VStack(alignment: .leading, spacing: 0) {
                if let snapshot, snapshot.hasDiary {
                    mood.line.font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryText)
                        .lineLimit(2).minimumScaleFactor(0.8)
                    Spacer(minLength: 4)
                    calories(snapshot)
                } else {
                    WidgetSetUpText()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .padding(16)
        }
        // Capped like the calories widget: the line, the ring and Pip share a fixed square.
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .accessibilityElement(children: .combine)
    }

    /// The ring fills toward the target, capped when over; without a target the figure stands alone with its unit.
    private func calories(_ snapshot: WidgetSnapshot) -> some View {
        let figure = Text(kcal(snapshot.eaten)).monospacedDigit().lineLimit(1).foregroundStyle(Color.diaryText)
        return Group {
            if snapshot.target != nil {
                figure.font(.caption.weight(.bold)).minimumScaleFactor(0.75)
                    .padding(.horizontal, 5)
                    .frame(width: 44, height: 44)
                    .background {
                        Circle().stroke(Color.diaryAccent.opacity(0.16), lineWidth: 5)
                        Circle().trim(from: 0, to: snapshot.ringFraction)
                            .stroke(Color.diaryAccent, style: StrokeStyle(lineWidth: 5, lineCap: .round))
                            .rotationEffect(.degrees(-90))
                            .widgetAccentable()
                    }
            } else {
                VStack(alignment: .leading, spacing: 0) {
                    figure.font(.headline)
                    Text("kcal").font(.caption2).foregroundStyle(Color.diarySecondary)
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spokenCalories(snapshot))
    }
}

#Preview("Pip", as: .systemSmall) { PipWidget() } timeline: {
    sampleEntry(eaten: 0, target: 2000); sampleEntry(eaten: 600, target: 2000, mood: .hungry)
    sampleEntry(eaten: 1360, target: 2000, mood: .yum); sampleEntry(eaten: 1900, target: 2000, mood: .proud)
    sampleEntry(eaten: 1900, target: 2000, mood: .goodNight); sampleEntry(eaten: 2400, target: 2000, mood: .content)
    sampleEntry(eaten: 1360, target: nil, mood: .content); sampleEntry(eaten: 0, target: nil, hasDiary: false)
}
