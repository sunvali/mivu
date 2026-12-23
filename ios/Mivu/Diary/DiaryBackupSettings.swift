import SwiftUI
import UniformTypeIdentifiers

private struct DiaryExportDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    let data: Data
    init(data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw DiaryError.invalidData }
        self.data = data
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}

struct DiaryBackupSettings: View {
    @Bindable var model: DiaryViewModel
    @State private var folderPicker = false
    @State private var importPicker = false
    @State private var imported: DiarySnapshot?
    @State private var confirmRestore = false
    @State private var importing = false
    var body: some View {
        Group {
            if model.readModel != nil {
            if model.backupStatus.configured {
                if let date = model.backupStatus.shownSavedAt {
                    VStack(alignment: .leading, spacing: 8) {
                        Label("Saved to backup folder", systemImage: "checkmark.circle").font(.headline)
                        Text(date, format: .dateTime.day().month().hour().minute()).font(.subheadline).foregroundStyle(Color.diarySecondary)
                    }.padding(.vertical, 8)
                } else { Label("Backup pending", systemImage: "clock") }
                if let error = model.backupStatus.pendingError {
                    Text(error == DiaryError.staleArchive.localizedDescription
                         ? String(localized: "Backup copies conflict. Your local diary and existing backup are preserved. Export a copy and resolve the folder copy in Files before retrying.")
                         : String(localized: "Backup pending. Check that the folder is available, then retry. Your local diary is saved."))
                        .font(.subheadline).foregroundStyle(Color.diarySecondary)
                }
                Button("Retry backup") { model.retryBackup() }.frame(minHeight: 44)
            } else { Text("No backup folder selected").foregroundStyle(Color.diarySecondary) }
            Button("Choose private backup folder") { folderPicker = true }.frame(minHeight: 44)
            Text("Choose a private Files folder. Folder acknowledgement does not confirm remote upload.").font(.subheadline).foregroundStyle(Color.diarySecondary)
            DiaryExportButton(model: model)
            }
            Button("Restore from diary archive") { importPicker = true }.frame(minHeight: 44).disabled(importing)
            if importing { ProgressView("Reading archive") }
        }
        .fileImporter(isPresented: $folderPicker, allowedContentTypes: [.folder]) { result in
            switch result {
            case .success(let url): Task { await model.selectBackupFolder(url) }
            case .failure: model.errorMessage = String(localized: "Could not choose this backup folder. Your local diary is preserved.")
            }
        }
        .fileImporter(isPresented: $importPicker, allowedContentTypes: [.json]) { result in
            switch result {
            case .success(let url):
                importing = true
                Task {
                    defer { importing = false }
                    do {
                        let archive = try await Task.detached { try DiaryArchive.read(url) }.value
                        guard !model.profiles.contains(where: { $0.id == archive.profile.id }) || model.readModel?.profile.id == archive.profile.id else {
                            model.errorMessage = String(localized: "This archive belongs to another local profile. Select that profile before restoring."); return
                        }
                        imported = archive; confirmRestore = true
                    } catch { model.errorMessage = String(localized: "Could not read this diary archive. Your local diary is preserved.") }
                }
            case .failure: model.errorMessage = String(localized: "Could not read this diary archive. Your local diary is preserved.")
            }
        }
        .confirmationDialog("Restore \(imported?.profile.name ?? String(localized: "this private diary"))?", isPresented: $confirmRestore, titleVisibility: .visible) {
            Button("Restore diary", role: .destructive) { if let archive = imported { Task { if await model.importArchive(archive) { imported = nil } } } }
            Button("Cancel", role: .cancel) { imported = nil }
        } message: {
            if imported?.profile.id == model.readModel?.profile.id { Text("Replace \(model.readModel?.profile.name ?? String(localized: "the selected profile")) with \(imported?.profile.name ?? String(localized: "the validated archive")) (\(imported?.meals.count ?? 0) meals). Older or deleted records cannot overwrite newer changes.") }
            else { Text("Import \(imported?.profile.name ?? String(localized: "the archived profile")) (\(imported?.meals.count ?? 0) meals) as a separate private local diary. The selected profile is preserved.") }
        }
    }
}

/// Saves the selected diary as a JSON archive through the system file exporter.
struct DiaryExportButton: View {
    @Bindable var model: DiaryViewModel
    var title: LocalizedStringKey = "Export diary and photos"
    var caption: LocalizedStringKey?
    @State private var exportPicker = false
    @State private var exportDocument: DiaryExportDocument?
    @State private var exported = false
    @State private var preparing = false

    var body: some View {
        Group {
        Button {
            guard let token = model.selection, !preparing else { return }
            preparing = true
            Task {
                defer { preparing = false }
                do {
                    let request = try await model.store.exportRequest(expectedProfileID: token.identity.profileID)
                    let ticket = try await model.exportCoordinator.makeClone(request)
                    do {
                        let data = try await model.exportCoordinator.archiveData(ticket)
                        try await model.exportCoordinator.release(ticket)
                        guard model.selection == token else { return }
                        exportDocument = DiaryExportDocument(data: data); exportPicker = true
                    } catch { try? await model.exportCoordinator.release(ticket); throw error }
                } catch { model.errorMessage = String(localized: "Could not prepare an export. Your local diary is preserved.") }
            }
        } label: {
            VStack(spacing: 2) {
                Text(title).fixedSize(horizontal: false, vertical: true)
                if let caption { Text(caption).font(.footnote).foregroundStyle(Color.diarySecondary).fixedSize(horizontal: false, vertical: true) }
            }.frame(minHeight: 44)
        }
        .disabled(model.selection == nil || preparing || exportPicker)
        if exported { Label("Export saved", systemImage: "checkmark.circle").font(.subheadline) }
        }
        .fileExporter(isPresented: $exportPicker, document: exportDocument, contentType: .json, defaultFilename: "Mivu-private-diary") { result in
            switch result {
            case .success: exported = true
            case .failure: model.errorMessage = String(localized: "Export was not saved. Your local diary is preserved.")
            }
        }
        // The archive can be hundreds of megabytes; drop it once the exporter closes, saved or cancelled.
        .onChange(of: exportPicker) { _, open in if !open { exportDocument = nil } }
    }
}
