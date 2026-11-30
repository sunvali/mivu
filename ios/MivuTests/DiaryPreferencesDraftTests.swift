import Foundation
import Testing
@testable import Mivu

@Suite struct DiaryPreferencesDraftTests {
    @Test func missingProfileUsesDeviceTimezoneAndSavedProfileKeepsItsZone() {
        var draft = DiaryPreferencesDraft()
        draft.synchronize(nil, restoreGeneration: 0)
        #expect(draft.timezone == TimeZone.current.identifier)
        let profile = DiaryProfile(name: "Synthetic", timeZoneID: "Asia/Jerusalem")
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(draft.timezone == "Asia/Jerusalem")
        draft.useSaved(nil)
        #expect(draft.timezone == TimeZone.current.identifier)
        #expect(!draft.isDirty)
    }

    @Test func isDirtyTracksEditsSaveSynchronizationConflictAndRevert() {
        var profile = DiaryProfile(name: "Synthetic profile")
        var draft = DiaryPreferencesDraft()
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(!draft.isDirty)

        draft.timezone = "Europe/London"
        draft.preferences = "Synthetic preference"
        #expect(draft.isDirty)

        profile = draft.applying(to: profile)
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(!draft.isDirty)

        draft.preferences = "Unsaved synthetic preference"
        profile.preferences = "Concurrent saved preference"
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(draft.preferences == "Unsaved synthetic preference")
        #expect(draft.hasConflict)
        #expect(draft.isDirty)

        draft.useSaved(profile)
        #expect(!draft.isDirty)
    }

    @Test func sameProfileRefreshMergesUntouchedFieldWithoutDiscardingUnsavedEdit() {
        var profile = DiaryProfile(name: "Synthetic profile")
        var draft = DiaryPreferencesDraft()
        draft.synchronize(profile, restoreGeneration: 0)
        draft.preferences = "Unsaved synthetic restriction"

        profile.timeZoneID = "Europe/London"
        draft.synchronize(profile, restoreGeneration: 0)

        #expect(draft.timezone == "Europe/London")
        #expect(draft.preferences == "Unsaved synthetic restriction")
        let merged = draft.applying(to: profile)
        #expect(merged.timeZoneID == "Europe/London")
        #expect(merged.preferences == "Unsaved synthetic restriction")
    }

    @Test func overlappingExternalEditKeepsDraftVisibleWithoutOverwritingSavedValue() {
        var profile = DiaryProfile(name: "Synthetic profile")
        var draft = DiaryPreferencesDraft()
        draft.synchronize(profile, restoreGeneration: 0)
        draft.preferences = "Unsaved synthetic restriction"

        profile.preferences = "New saved synthetic restriction"
        draft.synchronize(profile, restoreGeneration: 0)

        #expect(draft.preferences == "Unsaved synthetic restriction")
        #expect(draft.hasConflict)
        #expect(draft.applying(to: profile).preferences == "New saved synthetic restriction")
        draft.useSaved(profile)
        #expect(!draft.hasConflict)
        #expect(draft.preferences == "New saved synthetic restriction")
    }

    @Test func dietChipsAreDraftedSavedAndKeptBesideOtherTags() {
        var profile = DiaryProfile(name: "Synthetic profile")
        profile.dietTags = ["Pregnant or breastfeeding"]
        var draft = DiaryPreferencesDraft()
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(!draft.isDirty && draft.dietTags == ["Pregnant or breastfeeding"])

        draft.dietTags.append("Celiac")
        #expect(draft.isDirty && !draft.conflicts(with: profile))
        profile = draft.applying(to: profile)
        #expect(profile.dietTags == ["Pregnant or breastfeeding", "Celiac"] && profile.about == nil)
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(!draft.isDirty)

        draft.dietTags.append("Vegan")
        profile.dietTags = ["Gluten-free"] // Pip switched chips while the draft was open.
        #expect(draft.conflicts(with: profile))
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(draft.hasConflict && draft.dietTags.contains("Vegan"), "The draft is kept, never silently replaced")
        profile.preferences = "Synthetic change elsewhere"
        draft.synchronize(profile, restoreGeneration: 0)
        #expect(draft.hasConflict && draft.applying(to: profile).dietTags == ["Gluten-free"], "A later text change never lets the draft overwrite the switched chip")
    }
}
