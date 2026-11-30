import SwiftUI

/// The single screen: the mode menu, the always-focused search field, and the
/// results list. VoiceOver reading order is mode → field → results. The
/// header carries the mode-dependent Add button — Cancel, while a question is
/// being asked in the field — (leading) and the backup menu: export
/// everything as a zip, import a backup zip, import a vault folder from the
/// desktop app (trailing).
struct ContentView: View {
    @Bindable var model: AppModel
    @FocusState private var searchFocused: Bool
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    /// What the file picker was opened for. The picker clears the model's
    /// value as it closes, before its result arrives, so the purpose is kept
    /// here to route the result by.
    @State private var activePick: FilePick?

    var body: some View {
        NavigationStack {
            VStack {
                ModeTabs(model: model)
                SearchField(model: model, focused: $searchFocused) {
                    open(model.submit())
                }
                if model.vaultWorking {
                    ProgressView("Working on the vault")
                }
                ResultsList(model: model) { item in
                    open(model.activate(item))
                } onEdit: { item in
                    model.edit(item)
                }
            }
            .navigationTitle("Launchtype")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    if model.pending != nil {
                        Button("Cancel", systemImage: "xmark") {
                            model.cancelPending()
                            searchFocused = true
                        }
                    } else if let itemName = model.mode.itemName {
                        Button("Add \(itemName)", systemImage: "plus") {
                            model.add()
                            searchFocused = true
                        }
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Menu("Backup", systemImage: "square.and.arrow.up") {
                        ShareLink(
                            item: BackupArchive(),
                            preview: SharePreview("Launchtype backup")
                        ) {
                            Label("Export all data", systemImage: "square.and.arrow.up")
                        }
                        Button("Import backup", systemImage: "square.and.arrow.down") {
                            model.filePick = .backup
                        }
                        Button("Import vault folder", systemImage: "lock.square") {
                            model.filePick = .vaultFolder
                        }
                    }
                }
            }
        }
        .sheet(item: $model.editor) {
            model.sheetDismissed()
            // The keyboard must never drop — typing is the whole interface.
            searchFocused = true
        } content: { sheet in
            EditorSheetView(sheet: sheet, model: model)
        }
        // One picker for everything that is picked: a backup zip, a vault
        // folder, a Bitwarden export, a file or folder for the vault, and the
        // folder a vault document is saved into.
        .fileImporter(
            isPresented: pickerPresented,
            allowedContentTypes: (model.filePick ?? activePick)?.contentTypes ?? [.item]
        ) { result in
            if let pick = activePick {
                model.filePicked(result, for: pick)
            }
            activePick = nil
            searchFocused = true
        }
        .onChange(of: model.filePick) { _, pick in
            if let pick {
                activePick = pick
            }
        }
        .prompts(model: model) { url in
            open(url)
        }
        .onAppear {
            searchFocused = true
        }
        .onChange(of: scenePhase) { _, phase in
            // Sleeping tasks do not run while the app is suspended, so the
            // vault's idle deadline is applied again the moment it can matter.
            if phase == .active {
                model.sceneBecameActive()
            }
        }
        .onChange(of: model.mode) {
            model.modeChanged()
            searchFocused = true
        }
        .onChange(of: model.query) { oldValue, newValue in
            model.queryChanged(from: oldValue, to: newValue)
        }
    }

    private var pickerPresented: Binding<Bool> {
        Binding(
            get: { model.filePick != nil },
            set: { presented in
                if !presented {
                    model.filePick = nil
                }
            }
        )
    }

    private func open(_ url: URL?) {
        if let url {
            openURL(url)
        }
        // The keyboard must never drop — typing is the whole interface.
        searchFocused = true
    }
}
