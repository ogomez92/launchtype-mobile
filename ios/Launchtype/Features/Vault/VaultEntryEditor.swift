import SwiftUI

/// Add or edit a vault entry.
///
/// The secret is shown in the clear rather than masked. A masked field is read
/// out by VoiceOver as nothing at all, which would leave no way to check what
/// was typed or what is stored — and the vault is already open by the time
/// this sheet is up, so masking here would buy shoulder-surfing cover and
/// nothing else. It is multi-line so recovery codes and keys fit.
///
/// A new entry can instead hold a file or a folder, which is picked after the
/// form; an existing one of those can only be renamed, since there is no
/// secret text to show.
struct VaultEntryEditor: View {
    let original: VaultEntryDraft?
    var onSave: (VaultEntryDraft) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var name: String
    @State private var shortcut: String
    @State private var secret: String
    @State private var kind: VaultEntryKind
    @State private var seedError: String?

    init(original: VaultEntryDraft?, onSave: @escaping (VaultEntryDraft) -> Void) {
        self.original = original
        self.onSave = onSave
        _name = State(initialValue: original?.name ?? "")
        _shortcut = State(initialValue: original?.shortcut ?? "")
        _secret = State(initialValue: original?.secret ?? "")
        _kind = State(initialValue: original?.kind ?? .password)
    }

    /// An existing file or folder entry: name and shortcut only.
    private var renamingFile: Bool {
        original?.kind.holdsFile == true
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(kind.holdsFile && original == nil ? "Name (optional)" : "Name", text: $name)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField("Shortcut (optional)", text: $shortcut)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                } footer: {
                    if renamingFile {
                        Text("Activating this entry asks where to save a copy of it.")
                    } else if kind.holdsFile {
                        Text("""
                            You are asked which \(kind == .folder ? "folder" : "file") after saving. \
                            Leave the name empty to use its own. A copy is encrypted in; the original \
                            is left where it was.
                            """)
                    }
                }
                if !renamingFile {
                    Picker("This entry holds", selection: $kind) {
                        Text("A password or other secret text").tag(VaultEntryKind.password)
                        Text("An authenticator seed (activating copies the current code)")
                            .tag(VaultEntryKind.totp)
                        // Only a new entry: the contents of an existing one
                        // are not text that could become a file.
                        if original == nil {
                            Text("A file (activating saves a copy of it where you choose)")
                                .tag(VaultEntryKind.file)
                            Text("A folder (activating saves a copy of it where you choose)")
                                .tag(VaultEntryKind.folder)
                        }
                    }
                }
                if !kind.holdsFile {
                    Section {
                        TextEditor(text: $secret)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .accessibilityLabel("Secret")
                    } header: {
                        Text("Secret")
                    } footer: {
                        if let seedError {
                            Text(seedError)
                                .foregroundStyle(.red)
                        } else {
                            Text("Encrypted before it reaches the disk. It is never written anywhere in the clear.")
                        }
                    }
                }
            }
            .navigationTitle(original == nil ? "Add to the Vault" : "Edit Vault Entry")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(kind.holdsFile && original == nil ? "Choose" : "Save", action: save)
                        .disabled(!isValid)
                }
            }
        }
    }

    private var isValid: Bool {
        if kind.holdsFile {
            // A new file takes its own name when none is given.
            return original == nil || !name.trimmingCharacters(in: .whitespaces).isEmpty
        }
        return !name.trimmingCharacters(in: .whitespaces).isEmpty && !secret.isEmpty
    }

    private func save() {
        // A seed that will never produce a code is refused here, where it can
        // be corrected, rather than discovered the day the code is needed.
        if kind == .totp {
            do {
                _ = try Totp.parse(secret)
            } catch {
                let message = error.errorDescription ?? "That is not a valid authenticator seed."
                seedError = message
                AccessibilityNotification.Announcement(message).post()
                return
            }
        }
        onSave(VaultEntryDraft(
            id: original?.id,
            name: name.trimmingCharacters(in: .whitespaces),
            shortcut: shortcut.trimmingCharacters(in: .whitespaces).lowercased(),
            secret: kind.holdsFile ? "" : secret,
            kind: kind
        ))
        dismiss()
    }
}
