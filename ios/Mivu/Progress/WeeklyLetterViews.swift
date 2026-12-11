import SwiftUI

/// "Pip wrote you a letter": one tappable row, a card on Progress and a line in the morning check-in.
struct WeeklyLetterRow: View {
    let letter: WeeklyLetter
    let action: () -> Void
    /// Pip grows with the text beside him.
    @ScaledMetric(relativeTo: .subheadline) private var pipSize: CGFloat = 44
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                // At the largest text sizes the words need the whole row.
                if !typeSize.isAccessibilitySize {
                    Image("PipPreview").resizable().scaledToFit().frame(width: pipSize, height: pipSize).accessibilityHidden(true)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("Pip wrote you a letter").font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryText)
                    Text(letter.dates).font(.subheadline).foregroundStyle(Color.diarySecondary)
                }
                .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 8)
                Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
            }
            .frame(minHeight: 44).contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityIdentifier("pipLetter")
    }
}

/// The letter, with Share. The picture is drawn before the button shows, so a tap never waits.
struct WeeklyLetterSheet: View {
    let letter: WeeklyLetter
    @Environment(\.dismiss) private var dismiss
    @Environment(\.layoutDirection) private var direction
    @AppStorage("weightUnit") private var unit = "kg"
    @State private var picture: UIImage?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    WeeklyLetterPaper(dates: letter.dates, lines: letter.lines, unit: unit)
                    if let picture {
                        ShareLink(item: Image(uiImage: picture),
                                  message: Text(String(localized: "Pip wrote me a letter about my week in Mivu. Try it:") + " " + MivuLinks.shareLetter.absoluteString),
                                  preview: SharePreview(Text("A letter from Pip"), image: Image(uiImage: picture))) {
                            Label { Text("Share", comment: "Button: opens the share sheet with the picture of Pip's letter") } icon: { Image(systemName: "square.and.arrow.up") }
                                .foregroundStyle(Color.diaryActionText).frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent).buttonBorderShape(.capsule).tint(.diaryAccent).controlSize(.large)
                        .accessibilityIdentifier("sharePipLetter")
                        Text("The picture leaves out your weight and protein.")
                            .font(.footnote).foregroundStyle(Color.diarySecondary).multilineTextAlignment(.center)
                    }
                }
                // A letter, not a banner: on the open Duo it keeps a page's width.
                .frame(maxWidth: 520).frame(maxWidth: .infinity)
                .padding(20)
            }
            .background(Color.diaryCanvas)
            .navigationTitle("Pip’s letter").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .task { picture = WeeklyLetterPaper.picture(of: letter, direction: direction) }
        }
    }
}

/// The letter itself: in the sheet with every line, and as the shared picture with the lines that may leave the phone.
struct WeeklyLetterPaper: View {
    let dates: String
    let lines: [WeeklyLetter.Line]
    var unit = "kg"
    /// The shared picture also says where Pip lives.
    var branded = false
    // An approved sticker still: ImageRenderer cannot draw the Core Animation rig. Pip's artwork never flips.
    private static let pip = Bundle.main.url(forResource: "love-it", withExtension: "png").flatMap { UIImage(contentsOfFile: $0.path) }

    var body: some View {
        VStack(spacing: 16) {
            if let pip = Self.pip {
                Image(uiImage: pip).resizable().scaledToFit().frame(width: 132, height: 132).accessibilityHidden(true)
            }
            VStack(spacing: 4) {
                Text("A letter from Pip").font(.title2.weight(.bold)).foregroundStyle(Color.diaryText).accessibilityAddTraits(.isHeader)
                Text(dates).font(.subheadline).foregroundStyle(Color.diarySecondary)
            }
            .multilineTextAlignment(.center)
            VStack(alignment: .leading, spacing: 12) {
                ForEach(lines.indices, id: \.self) { index in
                    Text(lines[index].text(unit: unit)).fixedSize(horizontal: false, vertical: true)
                }
                Text("Pip").font(.headline.italic()).frame(maxWidth: .infinity, alignment: .trailing)
            }
            .font(.body).foregroundStyle(Color.diaryText).frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine).accessibilityIdentifier("pipLetterText")
            if branded {
                Divider()
                HStack {
                    Text("Mivu").font(.headline).foregroundStyle(Color.diaryAccent)
                    Spacer()
                    Text(verbatim: "mivuapp.com").font(.subheadline).foregroundStyle(Color.diarySecondary)
                }
            }
        }
        .diaryProgressCard()
    }

    /// Drawn the same on every phone: one width, one text size, light colours. Only the language and its direction follow the app.
    @MainActor static func picture(of letter: WeeklyLetter, direction: LayoutDirection) -> UIImage? {
        let renderer = ImageRenderer(content: WeeklyLetterPaper(dates: letter.dates, lines: letter.sharedLines, branded: true)
            .frame(width: 360).padding(24).background(Color.diaryCanvas)
            .environment(\.layoutDirection, direction).environment(\.colorScheme, .light).dynamicTypeSize(.large))
        renderer.scale = 3
        return renderer.uiImage
    }
}
