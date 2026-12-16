import Foundation
import Testing
import UIKit
@testable import Mivu

@Suite struct MealPhotoStageTests {
    @Test @MainActor func photoScrollViewRefitsPortraitAndLandscapeAtUnchangedBoundsAndResetsZoom() {
        let portrait = solidImage(width: 200, height: 400, color: .systemRed)
        let landscape = solidImage(width: 400, height: 200, color: .systemBlue)
        let view = PhotoScrollView(image: portrait)
        let delegate = PhotoZoomDelegate()
        view.delegate = delegate
        view.bounds = CGRect(x: 0, y: 0, width: 300, height: 300)
        view.layoutIfNeeded()

        #expect(abs(view.imageView.frame.width - 150) < 1)
        #expect(abs(view.imageView.frame.height - 300) < 1)
        #expect(abs(view.contentInset.left - 75) < 1)

        view.setZoomScale(2.5, animated: false)
        #expect(abs(view.zoomScale - 2.5) < 0.01)

        // Switching to a landscape image inside the exact same bounds must reset zoom and refit without distortion.
        view.setImage(landscape)
        view.layoutIfNeeded()

        #expect(abs(view.zoomScale - 1) < 0.01)
        #expect(abs(view.imageView.frame.width - 300) < 1)
        #expect(abs(view.imageView.frame.height - 150) < 1)
        #expect(abs(view.contentSize.width - 300) < 1)
        #expect(abs(view.contentSize.height - 150) < 1)
        #expect(abs(view.contentInset.top - 75) < 1)
        #expect(abs(view.contentInset.left) < 1)

        // Switching back to portrait at the same bounds refits again.
        view.setImage(portrait)
        view.layoutIfNeeded()
        #expect(abs(view.imageView.frame.width - 150) < 1)
        #expect(abs(view.imageView.frame.height - 300) < 1)
        _ = delegate
    }

    @Test @MainActor func stageLoaderShowsLoadingAndRejectsStaleOrCancelledFetch() async throws {
        let profileID = UUID()
        let selection = DiarySelectionOwnership(identity: CoachTimelineIdentity(profileID: profileID, timelineGeneration: UUID()), selectionEpoch: 1)
        let photoA = DiaryPhotoReference(profileID: profileID, owner: .meal(UUID()), photoID: UUID(),
                                         createdAt: Date(timeIntervalSince1970: 1_800_000_000), role: .before, contentToken: UUID())
        let photoB = DiaryPhotoReference(profileID: profileID, owner: .meal(UUID()), photoID: UUID(),
                                         createdAt: Date(timeIntervalSince1970: 1_800_000_001), role: .after, contentToken: UUID())
        let photoC = DiaryPhotoReference(profileID: profileID, owner: .meal(UUID()), photoID: UUID(),
                                         createdAt: Date(timeIntervalSince1970: 1_800_000_002), role: .unspecified, contentToken: UUID())
        let portraitData = try #require(solidImage(width: 80, height: 160, color: .systemRed).pngData())
        let landscapeData = try #require(solidImage(width: 160, height: 80, color: .systemBlue).pngData())

        let loader = MealPhotoStageLoader()
        // Before any fetch finishes, the stage is loading rather than prematurely unavailable.
        #expect(loader.state.isLoading)

        let gateA = FetchGate()
        let fetchA = Task { @MainActor in
            await loader.load(photo: photoA, selection: selection, isChangingProfile: false,
                              currentSelection: { selection }, currentChangingProfile: { false }) { _, _ in
                try await gateA.wait()
                return portraitData
            }
        }
        await gateA.waitUntilEntered()
        #expect(loader.state.isLoading)

        // Switch to photo B before photo A finishes.
        await loader.load(photo: photoB, selection: selection, isChangingProfile: false,
                          currentSelection: { selection }, currentChangingProfile: { false }) { _, _ in
            landscapeData
        }
        guard case .loaded(let loadedB) = loader.state else {
            Issue.record("Expected photo B to load")
            return
        }
        #expect(loadedB.size.width > loadedB.size.height)

        // Stale completion for photo A must not overwrite photo B.
        await gateA.release(throwing: nil)
        await fetchA.value
        guard case .loaded(let afterStaleSuccess) = loader.state else {
            Issue.record("Stale fetch overwrote loaded photo B")
            return
        }
        #expect(afterStaleSuccess.size.width > afterStaleSuccess.size.height)

        // A cancelled/failing fetch for an older request must not overwrite a newer loaded photo.
        let gateC = FetchGate()
        let fetchC = Task { @MainActor in
            await loader.load(photo: photoC, selection: selection, isChangingProfile: false,
                              currentSelection: { selection }, currentChangingProfile: { false }) { _, _ in
                try await gateC.wait()
                return portraitData
            }
        }
        await gateC.waitUntilEntered()
        #expect(loader.state.isLoading)
        fetchC.cancel()
        await loader.load(photo: photoB, selection: selection, isChangingProfile: false,
                          currentSelection: { selection }, currentChangingProfile: { false }) { _, _ in
            landscapeData
        }
        await gateC.release(throwing: CancellationError())
        await fetchC.value
        guard case .loaded(let afterCancelledError) = loader.state else {
            Issue.record("Cancelled fetch overwrote newer photo B")
            return
        }
        #expect(afterCancelledError.size.width > afterCancelledError.size.height)

        // An active fetch that genuinely fails transitions to unavailable.
        await loader.load(photo: photoC, selection: selection, isChangingProfile: false,
                          currentSelection: { selection }, currentChangingProfile: { false }) { _, _ in
            throw DiaryError.notFound
        }
        #expect(loader.state.isUnavailable)
    }

    private func solidImage(width: Int, height: Int, color: UIColor) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: width, height: height), format: format).image { context in
            color.setFill()
            context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        }
    }
}

private final class PhotoZoomDelegate: NSObject, UIScrollViewDelegate {
    func viewForZooming(in scrollView: UIScrollView) -> UIView? { (scrollView as? PhotoScrollView)?.imageView }
}

private actor FetchGate {
    private var entered = false
    private var waitEntered: CheckedContinuation<Void, Never>?
    private var resumeFetch: CheckedContinuation<Void, Error>?

    func wait() async throws {
        entered = true
        waitEntered?.resume()
        waitEntered = nil
        try await withCheckedThrowingContinuation { resumeFetch = $0 }
    }

    func waitUntilEntered() async {
        if entered { return }
        await withCheckedContinuation { waitEntered = $0 }
    }

    func release(throwing error: Error?) {
        if let error { resumeFetch?.resume(throwing: error) }
        else { resumeFetch?.resume() }
        resumeFetch = nil
    }
}
