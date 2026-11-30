import SwiftUI

/// Add or edit one of the user's own `{{name}}` variables: a name and the
/// text it stands for. The text may itself be written in terms of other
/// variables, the clock ones and the questions included.
struct VariableEditor: View {
    let original: PlaceholderEntry?
    var onSave: (_ name: String, _ text: String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var name: String
    @State private var text: String

    init(original: PlaceholderEntry?, onSave: @escaping (String, String) -> Void) {
        self.original = original
        self.onSave = onSave
        _name = State(initialValue: original?.name ?? "")
        _text = State(initialValue: original?.text ?? "")
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Name", text: $name)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                } footer: {
                    if let nameError, !name.isEmpty {
                        Text(nameError)
                            .foregroundStyle(.red)
                    } else {
                        Text("Written as {{\(trimmedName.isEmpty ? "name" : trimmedName)}} in a snippet or a command.")
                    }
                }
                Section("Text") {
                    TextEditor(text: $text)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .accessibilityLabel("Text")
                }
            }
            .navigationTitle(original == nil ? "Add Variable" : "Edit Variable")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(trimmedName, text)
                        dismiss()
                    }
                    .disabled(nameError != nil || text.isEmpty)
                }
            }
        }
    }

    private var trimmedName: String {
        name.trimmingCharacters(in: .whitespaces)
    }

    /// Why the name will not do: empty, holding a brace, or one of the names
    /// that already mean something everywhere else.
    private var nameError: String? {
        Placeholders.nameError(for: name)
    }
}
