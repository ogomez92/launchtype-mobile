import SwiftUI

/// The sound row of the timer and alarm forms: the bundled tones of one
/// category, plus "Default sound" for none. Each pick plays as it is chosen,
/// so the list can be auditioned without saving.
struct AlertSoundPicker: View {
    let category: AlertSoundCatalog.Category
    @Binding var selection: String
    /// Plays a stored sound value, for the audition.
    var preview: (String) -> Void

    var body: some View {
        let sounds = AlertSoundCatalog.sounds(in: category)
        Picker("Sound", selection: $selection) {
            Text("Default sound").tag("")
            ForEach(sounds) { sound in
                Text(sound.name).tag(sound.value)
            }
            // A value from the desktop app that names a file of the user's
            // own is kept and shown, rather than silently reset by an edit.
            if !selection.isEmpty, !sounds.contains(where: { $0.value == selection }) {
                Text(selection).tag(selection)
            }
        }
        .onChange(of: selection) {
            if !selection.isEmpty {
                preview(selection)
            }
        }
    }
}
