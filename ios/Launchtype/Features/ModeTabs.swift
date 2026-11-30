import SwiftUI

/// The mode selector: one button that opens the list of modes. There are too
/// many for a row of tabs, and a menu is one stop for VoiceOver on the way to
/// the search field rather than nine. Typing a mode's trigger character into
/// the empty field switches too, as on the desktop.
struct ModeTabs: View {
    @Bindable var model: AppModel

    var body: some View {
        Picker("Mode", selection: $model.mode) {
            ForEach(Mode.allCases) { mode in
                Text("\(mode.title) (\(String(mode.triggerChar)))").tag(mode)
            }
        }
        .pickerStyle(.menu)
        .padding(.horizontal)
    }
}
