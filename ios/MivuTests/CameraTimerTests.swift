import Testing
@testable import Mivu

@MainActor struct CameraTimerTests {
    @Test func countsDownThenFiresOnce() async throws {
        let timer = CameraTimer()
        var fired = 0
        timer.start(seconds: 1) { fired += 1 }
        #expect(timer.remaining == 1)
        try await Task.sleep(for: .seconds(1.5))
        #expect(fired == 1)
        #expect(timer.remaining == nil)
    }

    @Test func cancelledTimerNeverFires() async throws {
        let timer = CameraTimer()
        var fired = 0
        timer.start(seconds: 1) { fired += 1 }
        timer.cancel() // a pose change, the app leaving the foreground, or the camera closing
        try await Task.sleep(for: .seconds(1.5))
        #expect(fired == 0)
        #expect(timer.remaining == nil)
    }
}
