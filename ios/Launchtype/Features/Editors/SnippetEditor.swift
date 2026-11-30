import SwiftUI

/// Add/edit form for a snippet. The shortcut becomes the file name, so it
/// cannot contain dots or slashes and must not collide with another snippet —
/// that would silently overwrite the other file.
struct SnippetEditor: View {
    let original: Snippet?
    var isShortcutTaken: (String) -> Bool
    var onSave: (String, String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var shortcut: String
    @State private var content: String

    init(
        original: Snippet?,
        isShortcutTaken: @escaping (String) -> Bool,
        onSave: @escaping (String, String) -> Void
    ) {
        self.original = original
        self.isShortcutTaken = isShortcutTaken
        self.onSave = onSave
        _shortcut = State(initialValue: original?.shortcut ?? "")
        _content = State(initialValue: original?.content ?? "")
    }

    var body: some View {
        NavigationStack {
            Form {
                TextField("Shortcut", text: $shortcut)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Section {
                    TextEditor(text: $content)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .accessibilityLabel("Content")
                } header: {
                    Text("Content")
                } footer: {
                    Text("""
                        Write {{a name}} where something changes each time and you are asked for it \
                        when the snippet is copied. {{date}}, {{fecha}}, {{time}}, {{hora}} and your \
                        own variables are filled in without asking.
                        """)
                }
            }
            .navigationTitle(original == nil ? "Add Snippet" : "Edit Snippet")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(trimmedShortcut, content)
                        dismiss()
                    }
                    .disabled(!isValid)
                }
            }
        }
    }

    private static let forbidden: Set<Character> = ["/", "\\", ":", "*", "?", "\"", "<", ">", "|", "\0"]

    private var trimmedShortcut: String {
        shortcut.trimmingCharacters(in: .whitespaces).lowercased()
    }

    private var isValid: Bool {
        !trimmedShortcut.isEmpty
            && !trimmedShortcut.contains(".")
            // The shortcut is, directly, a file name: nothing that could
            // climb out of the snippets folder, and nothing Windows refuses,
            // so the file still copies across to the desktop app.
            && !trimmedShortcut.contains(where: { Self.forbidden.contains($0) })
            && !content.isEmpty
            && !isShortcutTaken(trimmedShortcut)
    }
}
