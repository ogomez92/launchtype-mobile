import SwiftUI

/// The results list. Deliberately unlabeled, like the desktop list — a
/// container label would make the screen reader prefix every row with it.
/// Rows that can be changed carry Edit and Delete as swipe actions and as
/// VoiceOver custom actions, so they show up in the rotor.
struct ResultsList: View {
    @Bindable var model: AppModel
    var onActivate: (ResultItem) -> Void
    var onEdit: (ResultItem) -> Void

    var body: some View {
        List(model.results) { item in
            ResultRow(item: item) {
                onActivate(item)
            }
            .swipeActions(edge: .trailing) {
                if item.isDeletable {
                    Button("Delete", systemImage: "trash", role: .destructive) {
                        model.delete(item)
                    }
                }
                if item.isEditable {
                    Button("Edit", systemImage: "pencil") {
                        onEdit(item)
                    }
                }
            }
            .accessibilityActions {
                if item.isEditable {
                    Button("Edit") {
                        onEdit(item)
                    }
                }
                if item.isDeletable {
                    Button("Delete") {
                        model.delete(item)
                    }
                }
            }
        }
        .listStyle(.plain)
    }
}
