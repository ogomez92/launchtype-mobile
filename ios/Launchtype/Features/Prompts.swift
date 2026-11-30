import SwiftUI

/// The app's alerts: the questions that must be asked before something
/// irreversible, and the failures worth interrupting for.
///
/// They live in one modifier rather than in `ContentView` because they are all
/// driven by model state and none of them belongs to the launcher's own
/// screen.
struct Prompts: ViewModifier {
    @Bindable var model: AppModel
    /// Called after any of these closes, with a URL to open if answering one
    /// finished a command — and so the search field gets the keyboard back
    /// either way: typing is the whole interface.
    var onDismiss: (URL?) -> Void

    func body(content: Content) -> some View {
        content
            .alert(
                "Delete vault entry",
                isPresented: presenting($model.pendingVaultDeletion),
                presenting: model.pendingVaultDeletion
            ) { _ in
                Button("Delete", role: .destructive) {
                    model.confirmVaultDeletion()
                    onDismiss(nil)
                }
                Button("Cancel", role: .cancel) {
                    model.pendingVaultDeletion = nil
                    onDismiss(nil)
                }
            } message: { entry in
                Text("""
                    Delete \(entry.name) from the vault? \
                    \(entry.kind.holdsFile ? "What is in it" : "The secret in it") cannot be recovered afterwards.
                    """)
            }
            .alert(
                "Vault key file missing",
                isPresented: presenting($model.vaultOrphanWarning),
                presenting: model.vaultOrphanWarning
            ) { _ in
                Button("Set up a new vault", role: .destructive) {
                    model.confirmVaultSetup()
                }
                Button("Cancel", role: .cancel) {
                    model.vaultOrphanWarning = nil
                    onDismiss(nil)
                }
            } message: { count in
                Text("""
                The vault folder holds \(count) encrypted files, but the key file that \
                goes with them is missing, so nothing can open them any more. Set up a \
                new, empty vault anyway?
                """)
            }
            .alert(
                "Replace this device's vault?",
                isPresented: Binding(
                    get: { model.pendingVaultImport != nil },
                    set: { presented in
                        if !presented {
                            model.cancelVaultImport()
                        }
                    }
                ),
                presenting: model.pendingVaultImport
            ) { _ in
                Button("Replace", role: .destructive) {
                    model.confirmVaultImport()
                    onDismiss(nil)
                }
                Button("Cancel", role: .cancel) {
                    model.cancelVaultImport()
                    onDismiss(nil)
                }
            } message: { candidate in
                Text("""
                There is already a vault on this device. Importing \(candidate.entryCount) \
                entries over it replaces its key file, and any entries already here will \
                stop opening.
                """)
            }
            .alert(
                "Import a Bitwarden export",
                isPresented: presenting($model.bitwardenPlan),
                presenting: model.bitwardenPlan
            ) { _ in
                Button("Add them") {
                    model.confirmBitwardenImport()
                    onDismiss(nil)
                }
                Button("Cancel", role: .cancel) {
                    model.bitwardenPlan = nil
                    onDismiss(nil)
                }
            } message: { plan in
                Text(plan.confirmationText)
            }
            .alert(
                "That day has already passed",
                isPresented: presenting($model.pastDayWarning),
                presenting: model.pastDayWarning
            ) { _ in
                Button("Continue") {
                    onDismiss(model.confirmPastDay())
                }
                Button("Re-enter date", role: .cancel) {
                    model.reenterPastDay()
                    onDismiss(nil)
                }
            } message: { day in
                Text("\(day) has already passed, so Google Calendar will not remind you of this event.")
            }
            .alert(
                model.alert?.title ?? "Launchtype",
                isPresented: presenting($model.alert),
                presenting: model.alert
            ) { _ in
                Button("OK") {
                    model.alert = nil
                    onDismiss(nil)
                }
            } message: { alert in
                Text(alert.message)
            }
    }

    /// An optional read as "is something presented", which is the shape
    /// SwiftUI's alerts want. Setting it false clears the value, so dismissing
    /// by any route — including the system's own — leaves no stale state.
    private func presenting<Value>(_ binding: Binding<Value?>) -> Binding<Bool> {
        Binding(
            get: { binding.wrappedValue != nil },
            set: { presented in
                if !presented {
                    binding.wrappedValue = nil
                }
            }
        )
    }
}

extension View {
    func prompts(model: AppModel, onDismiss: @escaping (URL?) -> Void) -> some View {
        modifier(Prompts(model: model, onDismiss: onDismiss))
    }
}
