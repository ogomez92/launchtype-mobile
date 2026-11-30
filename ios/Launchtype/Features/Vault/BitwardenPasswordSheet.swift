import SwiftUI

/// Asks for the password a protected Bitwarden export was made with.
///
/// Stays up while the key is stretched — about a second at Bitwarden's
/// defaults — and when the password is wrong, with the field ready for
/// another try.
struct BitwardenPasswordSheet: View {
    /// Returns whether the export opened.
    var onSubmit: (String) async -> Bool

    @Environment(\.dismiss) private var dismiss
    @State private var password = ""
    @State private var working = false
    @State private var wrongPassword = false
    @FocusState private var passwordFocused: Bool

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    SecureField("Export password", text: $password)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.go)
                        .focused($passwordFocused)
                        .onSubmit(submit)
                } footer: {
                    if wrongPassword {
                        Text("That is not the password this export was protected with.")
                            .foregroundStyle(.red)
                    } else {
                        Text("""
                            This export is password protected. Enter the password that was chosen \
                            when it was exported from Bitwarden.
                            """)
                    }
                }
                if working {
                    ProgressView("Opening the export")
                }
            }
            .disabled(working)
            .navigationTitle("Import a Bitwarden export")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Open", action: submit)
                        .disabled(password.isEmpty || working)
                }
            }
            .onAppear {
                passwordFocused = true
            }
        }
    }

    private func submit() {
        guard !password.isEmpty, !working else {
            return
        }
        working = true
        wrongPassword = false
        Task {
            let opened = await onSubmit(password)
            working = false
            if opened {
                dismiss()
            } else {
                wrongPassword = true
                password = ""
                passwordFocused = true
            }
        }
    }
}
