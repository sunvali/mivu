import Foundation
import Testing
@testable import Mivu

@Suite @MainActor struct DiaryBackupReliabilityTests {
    private func temporaryDirectory() throws -> URL {
        let url = URL.temporaryDirectory.appending(path: "BackupReliability-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }
    private func folder(_ root: URL, _ name: String) throws -> URL {
        let url = root.appending(path: name, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }
    private func edit(_ store: DiaryStore, _ id: UUID, times: Int) async throws {
        for index in 0..<times { try await store.updateProfile(DiaryProfile(id: id, name: "Synthetic edit \(index)")) }
    }

    @Test func ownBackupAcceptsMoreRevisionsThanTheLineageKeeps() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let store = DiaryStore(directory: root.appending(path: "Diary")), profile = DiaryProfile(name: "Synthetic offline")
        _ = try await store.createProfile(profile)
        // Past the two kept anchors, so only the own-write rule can prove the folder copy.
        try await edit(store, profile.id, times: 2)
        let backup = FolderBackup(directory: root.appending(path: "Metadata"))
        await backup.selectProfile(profile.id)
        try await backup.selectFolder(destination, profileID: profile.id)
        let generation = try await backup.generation(profileID: profile.id)
        try await backup.save(try await store.snapshotForExport(), generation: generation)
        // Choosing the same folder again renews its bookmark the way a stale bookmark is renewed.
        try await backup.selectFolder(destination, profileID: profile.id)
        #expect(await backup.status(profileID: profile.id).savedAt != nil)
        try await edit(store, profile.id, times: 300)
        let latest = try await store.snapshotForExport()
        try await backup.save(latest, generation: generation)
        #expect(try DiaryArchive.read(destination.appending(path: FolderBackup.filename(profileID: profile.id))) == latest)
    }

    @Test func restoreAcceptsAnArchiveFarAheadOfTheLastExchange() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let phone = DiaryStore(directory: root.appending(path: "Phone")), tablet = DiaryStore(directory: root.appending(path: "Tablet"))
        let profile = DiaryProfile(name: "Synthetic shared")
        _ = try await phone.createProfile(profile)
        _ = try await tablet.importProfile(try await phone.snapshotForExport())
        try await phone.updateProfile(DiaryProfile(id: profile.id, name: "Synthetic exchanged"))
        try await tablet.restore(try await phone.snapshotForExport())
        try await edit(tablet, profile.id, times: 300)
        let ahead = try await tablet.snapshotForExport()
        try await phone.restore(ahead)
        #expect(try await phone.snapshotForExport().profile.name == ahead.profile.name)
        // A phone that changed after the exchange still conflicts.
        try await phone.updateProfile(DiaryProfile(id: profile.id, name: "Synthetic fork"))
        try await edit(tablet, profile.id, times: 1)
        await #expect(throws: DiaryError.staleArchive) { try await phone.restore(try await tablet.snapshotForExport()) }
    }

    @Test func firstTransferToANewDeviceStaysRestorableAfterLongHistory() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let phone = DiaryStore(directory: root.appending(path: "Phone")), tablet = DiaryStore(directory: root.appending(path: "Tablet"))
        let profile = DiaryProfile(name: "Synthetic moved")
        _ = try await phone.createProfile(profile)
        try await edit(phone, profile.id, times: 5)
        _ = try await tablet.importProfile(try await phone.snapshotForExport())
        try await edit(tablet, profile.id, times: 300)
        let ahead = try await tablet.snapshotForExport()
        try await phone.restore(ahead)
        #expect(try await phone.snapshotForExport().profile.name == ahead.profile.name)
    }

    @Test func ownBackupSurvivesLongOfflineHistoryAfterARestore() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let phone = DiaryStore(directory: root.appending(path: "Phone")), tablet = DiaryStore(directory: root.appending(path: "Tablet"))
        let profile = DiaryProfile(name: "Synthetic offline restore")
        _ = try await phone.createProfile(profile)
        try await edit(phone, profile.id, times: 2)
        let backup = FolderBackup(directory: root.appending(path: "Metadata"))
        await backup.selectProfile(profile.id)
        try await backup.selectFolder(destination, profileID: profile.id)
        let generation = try await backup.generation(profileID: profile.id)
        try await backup.save(try await phone.snapshotForExport(), generation: generation)
        _ = try await tablet.importProfile(try await phone.snapshotForExport())
        try await edit(tablet, profile.id, times: 1)
        try await phone.restore(try await tablet.snapshotForExport())
        try await edit(phone, profile.id, times: 300)
        let latest = try await phone.snapshotForExport()
        try await backup.save(latest, generation: generation)
        #expect(try DiaryArchive.read(destination.appending(path: FolderBackup.filename(profileID: profile.id))) == latest)
    }

    @Test func olderBackupLosingToANewerOneRecordsNoConflict() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let store = DiaryStore(directory: root.appending(path: "Diary")), profile = DiaryProfile(name: "Synthetic overlap")
        _ = try await store.createProfile(profile)
        let older = try await store.snapshotForExport()
        try await edit(store, profile.id, times: 1)
        let backup = FolderBackup(directory: root.appending(path: "Metadata"))
        await backup.selectProfile(profile.id)
        try await backup.selectFolder(destination, profileID: profile.id)
        let generation = try await backup.generation(profileID: profile.id)
        try await backup.save(try await store.snapshotForExport(), generation: generation)
        await #expect(throws: DiaryError.staleArchive) { try await backup.save(older, generation: generation) }
        let status = await backup.status(profileID: profile.id)
        #expect(status.savedAt != nil && status.pendingError == nil)
    }

    @Test func aConflictIsNeverShownAsSaved() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let store = DiaryStore(directory: root.appending(path: "Diary")), profile = DiaryProfile(name: "Synthetic conflict")
        _ = try await store.createProfile(profile)
        let backup = FolderBackup(directory: root.appending(path: "Metadata"))
        await backup.selectProfile(profile.id)
        try await backup.selectFolder(destination, profileID: profile.id)
        let generation = try await backup.generation(profileID: profile.id)
        try await backup.save(try await store.snapshotForExport(), generation: generation)
        #expect(await backup.status(profileID: profile.id).shownSavedAt != nil)
        // Another phone moved the same diary's copy on.
        var other = try await store.snapshotForExport(); other.revision += 5; other.lineage = other.lineage.map { $0 + [UUID()] }
        try DiaryArchive.encode(other).write(to: destination.appending(path: FolderBackup.filename(profileID: profile.id)))
        try await edit(store, profile.id, times: 1)
        await #expect(throws: DiaryError.staleArchive) { try await backup.save(try await store.snapshotForExport(), generation: generation) }
        let status = await backup.status(profileID: profile.id)
        #expect(status.pendingError == DiaryError.staleArchive.localizedDescription && status.shownSavedAt == nil)
    }

    @Test func missingFolderIsNotReportedAsSaved() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let store = DiaryStore(directory: root.appending(path: "Diary")), profile = DiaryProfile(name: "Synthetic missing")
        _ = try await store.createProfile(profile)
        let backup = FolderBackup(directory: root.appending(path: "Metadata"))
        await backup.selectProfile(profile.id)
        try await backup.selectFolder(destination, profileID: profile.id)
        try await backup.save(try await store.snapshotForExport(), generation: try await backup.generation(profileID: profile.id))
        #expect(await backup.status(profileID: profile.id).savedAt != nil)
        try FileManager.default.removeItem(at: destination)
        #expect(await backup.status(profileID: profile.id).savedAt == nil)
    }

    @Test func missingFoldersBlockNeitherCleanupNorProfileRemoval() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let first = try folder(root, "First"), second = try folder(root, "Second")
        let store = DiaryStore(directory: root.appending(path: "Diary")), profile = DiaryProfile(name: "Synthetic moved")
        _ = try await store.createProfile(profile)
        let backup = FolderBackup(directory: root.appending(path: "Metadata"))
        await backup.selectProfile(profile.id)
        try await backup.selectFolder(first, profileID: profile.id)
        let generation = try await backup.generation(profileID: profile.id)
        try await backup.save(try await store.snapshotForExport(), generation: generation)
        try await backup.selectFolder(second, profileID: profile.id)
        try FileManager.default.removeItem(at: first)
        try await backup.save(try await store.snapshotForExport(), generation: generation)
        #expect(await backup.status(profileID: profile.id).pendingError == nil)
        try FileManager.default.removeItem(at: second)
        try await backup.removeProfile(profile.id)
    }

    @Test func switchingProfilesMidBackupRecordsNoFailure() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let store = DiaryStore(directory: root.appending(path: "Diary")), profile = DiaryProfile(name: "Synthetic switch")
        _ = try await store.createProfile(profile)
        let backup = FolderBackup(directory: root.appending(path: "Metadata"))
        await backup.selectProfile(profile.id)
        try await backup.selectFolder(destination, profileID: profile.id)
        let request = try await store.exportRequest(expectedProfileID: profile.id, backupGeneration: try await backup.generation(profileID: profile.id))
        let coordinator = DiaryExportCoordinator(store: store, temporaryDirectory: root,
            checkpoint: { stage, _ in if stage == .providerWrite { await backup.selectProfile(nil) } })
        await #expect(throws: DiaryError.wrongOwner) { try await backup.save(request, coordinator: coordinator) }
        await backup.selectProfile(profile.id)
        #expect(await backup.status(profileID: profile.id).pendingError != DiaryError.wrongOwner.localizedDescription)
    }

    @Test func failedBackupStillSavesTheRevisionQueuedMeanwhile() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let store = DiaryStore(directory: root.appending(path: "Diary")), gate = FirstWriteGate()
        let coordinator = DiaryExportCoordinator(store: store, temporaryDirectory: root,
            checkpoint: { stage, _ in if stage == .providerWrite { try await gate.pass() } })
        let model = DiaryViewModel(store: store, sampleMode: true, backup: FolderBackup(directory: root.appending(path: "Metadata")), exportCoordinator: coordinator)
        await model.load()
        let owner = try #require(model.readModel?.profile.id)
        await gate.arm {
            try await store.updateProfile(DiaryProfile(id: owner, name: "Synthetic newer"))
            try await model.refresh(profileID: owner)
        }
        await model.selectBackupFolder(destination); await model.waitForBackup()
        let saved = try DiaryArchive.read(destination.appending(path: FolderBackup.filename(profileID: owner)), expectedProfileID: owner)
        #expect(saved.profile.name == "Synthetic newer")
        model.enterBackground()
    }

    @Test func restoringADeletedProfileCanBackUpAgain() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let destination = try folder(root, "Shared")
        let store = DiaryStore(directory: root.appending(path: "Diary"))
        let model = DiaryViewModel(store: store, sampleMode: true, backup: FolderBackup(directory: root.appending(path: "Metadata")))
        await model.load()
        let owner = try #require(model.readModel?.profile.id)
        await model.selectBackupFolder(destination); await model.waitForBackup()
        let archive = try await store.snapshotForExport()
        await model.deleteProfile(owner)
        #expect(model.profiles.isEmpty)
        #expect(await model.importArchive(archive))
        await model.selectBackupFolder(destination); await model.waitForBackup()
        #expect(model.backupStatus.savedAt != nil)
        #expect(try DiaryArchive.read(destination.appending(path: FolderBackup.filename(profileID: owner)), expectedProfileID: owner).profile.id == owner)
        model.enterBackground()
    }

    @Test func failedRestoreLeavesNoStagingAndSweepsOldStaging() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let diary = root.appending(path: "Diary")
        let store = DiaryStore(directory: diary), profile = DiaryProfile(name: "Synthetic staging")
        _ = try await store.createProfile(profile)
        // Restore staging sits beside the profile folders.
        let abandoned = diary.appending(path: "diary-replacement-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: abandoned, withIntermediateDirectories: true)
        try FileManager.default.setAttributes([.modificationDate: Date(timeIntervalSinceNow: -2 * 3600)], ofItemAtPath: abandoned.path)
        var newer = try await store.snapshotForExport()
        newer.profile.name = "Synthetic newer"; newer.revision += 1; newer.lineage = (newer.lineage ?? []) + [UUID()]
        let coordinator = DiaryExportCoordinator(store: store, temporaryDirectory: root,
            checkpoint: { stage, _ in if stage == .replacementValidated { throw CancellationError() } })
        let ticket = try await coordinator.makeClone(try await store.exportRequest(expectedProfileID: profile.id))
        await #expect(throws: CancellationError.self) { try await coordinator.prepareReplacement(newer, replacing: ticket) }
        try await coordinator.release(ticket)
        try await store.restore(newer)
        let staging = try FileManager.default.contentsOfDirectory(atPath: diary.path).filter { $0.hasPrefix("diary-replacement-") }
        #expect(staging.isEmpty)
    }

    @Test func launchSweepsAbandonedStaging() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let store = DiaryStore(directory: root)
        _ = try await store.createProfile(DiaryProfile(name: "Synthetic sweep"))
        let abandoned = root.appending(path: "diary-replacement-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: abandoned, withIntermediateDirectories: true)
        try FileManager.default.setAttributes([.modificationDate: Date(timeIntervalSinceNow: -2 * 3600)], ofItemAtPath: abandoned.path)
        _ = try await store.profiles()
        #expect(!FileManager.default.fileExists(atPath: abandoned.path))
    }

    @Test func oneDamagedProfileDoesNotHideTheOthers() async throws {
        let root = try temporaryDirectory(); defer { try? FileManager.default.removeItem(at: root) }
        let store = DiaryStore(directory: root), healthy = DiaryProfile(name: "Synthetic healthy")
        _ = try await store.createProfile(healthy)
        let damaged = root.appending(path: UUID().uuidString + ".sqlite", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: damaged, withIntermediateDirectories: true)
        try Data("not a database".utf8).write(to: damaged.appending(path: "diary.sqlite"))
        #expect(try await store.profiles().map(\.id) == [healthy.id])
    }
}

/// Runs one action inside the first provider write, then fails that write.
private actor FirstWriteGate {
    private var action: (@Sendable () async throws -> Void)?
    func arm(_ action: @escaping @Sendable () async throws -> Void) { self.action = action }
    func pass() async throws {
        guard let action else { return }
        self.action = nil
        try await action()
        throw POSIXError(.EIO)
    }
}
