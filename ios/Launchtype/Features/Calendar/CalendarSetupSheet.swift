import SwiftUI

/// Setting Google Calendar up: the script is already on the clipboard, the
/// steps say where it goes, and the one thing asked for is the web app URL
/// Google gives the script once it is deployed.
struct CalendarSetupSheet: View {
    /// The script, carrying its secret, for "copy it again".
    let script: String
    /// The URL stored now, when a calendar that is already set up is being
    /// corrected.
    let currentURL: String
    var onCopyScript: () -> Void
    var onSave: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var url: String
    @State private var refused = false
    @FocusState private var urlFocused: Bool

    init(
        script: String,
        currentURL: String,
        onCopyScript: @escaping () -> Void,
        onSave: @escaping (String) -> Void
    ) {
        self.script = script
        self.currentURL = currentURL
        self.onCopyScript = onCopyScript
        self.onSave = onSave
        _url = State(initialValue: currentURL)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Steps") {
                    Text("""
                        Launchtype reaches your calendar through a small script that runs under \
                        your own Google account, so no Google Cloud project is needed. The script \
                        has been copied to the clipboard.
                        """)
                    Text("1. Open Apps Script with the button below, signed in to Google. A new project opens.")
                    Text("2. Select everything in its editor and paste the script over it, then save.")
                    Text("""
                        3. Choose Deploy, New deployment, select type Web app. Execute as: Me. \
                        Who has access: Anyone. Deploy.
                        """)
                    Text("""
                        4. Authorize it when Google asks. Google warns that the app is not verified \
                        because it is your own script: choose Advanced, then go to the project.
                        """)
                    Text("5. Copy the web app URL Google shows, and paste it below.")
                }
                Section {
                    Button("Open Apps Script", systemImage: "safari") {
                        if let link = CalendarScript.newProjectURL {
                            openURL(link)
                        }
                    }
                    Button("Copy the script again", systemImage: "doc.on.doc", action: onCopyScript)
                }
                Section {
                    TextField("Web app URL", text: $url)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .submitLabel(.done)
                        .focused($urlFocused)
                        .onSubmit(save)
                } footer: {
                    if refused {
                        Text("Paste the web app URL from Apps Script. It starts with \(CalendarScript.webAppPrefix)")
                            .foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle("Set up Google Calendar")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save", action: save)
                }
            }
        }
    }

    private func save() {
        let trimmed = url.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix(CalendarScript.webAppPrefix) else {
            refused = true
            urlFocused = true
            AccessibilityNotification.Announcement(
                "Paste the web app URL from Apps Script. It starts with \(CalendarScript.webAppPrefix)"
            ).post()
            return
        }
        onSave(trimmed)
        dismiss()
    }
}
