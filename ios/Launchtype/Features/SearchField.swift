import SwiftUI

/// The search field — the whole interface. Focused on launch and after every
/// mode switch; return runs the first result and the keyboard stays up. While
/// a question is being asked it takes the answer instead, and says so: the
/// question is its placeholder and its VoiceOver label.
struct SearchField: View {
    @Bindable var model: AppModel
    var focused: FocusState<Bool>.Binding
    var onSubmit: () -> Void

    @State private var selection: TextSelection?

    var body: some View {
        TextField(model.fieldPrompt, text: $model.query, selection: $selection)
            .textFieldStyle(.roundedBorder)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .submitLabel(.go)
            .focused(focused)
            .onSubmit {
                onSubmit()
            }
            .onChange(of: model.selectAllRequests) {
                // The field has been filled with what an event has now:
                // select it, so typing replaces it.
                let text = model.query
                selection = TextSelection(range: text.startIndex..<text.endIndex)
            }
            .accessibilityLabel(model.fieldPrompt)
            .padding(.horizontal)
    }
}
