import SwiftUI

/// Add/edit form for a timer: a countdown that sounds once (or over and
/// over), or a stopwatch that sounds every so often until stopped. The
/// numbers are plain number fields — faster than a stepper under VoiceOver
/// for large values.
struct TimerEditor: View {
    /// The two things the Type picker offers.
    private enum Variety: String, CaseIterable, Identifiable {
        case countdown
        case stopwatch

        var id: String { rawValue }

        var title: String {
            switch self {
            case .countdown: "Timer (counts down, then sounds once)"
            case .stopwatch: "Stopwatch (sounds every so often until stopped)"
            }
        }
    }

    let original: TimerDef?
    var previewSound: (String) -> Void
    var onSave: (TimerDef) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var title: String
    @State private var description: String
    @State private var variety: Variety
    @State private var minutes: Int
    @State private var repeating: Bool
    @State private var every: Int
    @State private var unit: TickUnit
    /// Kept apart per type: a stopwatch tick is no sound for a countdown to
    /// end on, so switching type must not carry one across.
    @State private var countdownSound: String
    @State private var stopwatchSound: String

    init(
        original: TimerDef?,
        previewSound: @escaping (String) -> Void,
        onSave: @escaping (TimerDef) -> Void
    ) {
        self.original = original
        self.previewSound = previewSound
        self.onSave = onSave
        _title = State(initialValue: original?.title ?? "")
        _description = State(initialValue: original?.description ?? "")
        var minutes = 5
        var repeating = false
        var every = 1
        var unit = TickUnit.minute
        var variety = Variety.countdown
        switch original?.kind {
        case .countdown(let storedMinutes, let storedRepeating):
            minutes = Int(storedMinutes)
            repeating = storedRepeating
        case .stopwatch(let storedEvery, let storedUnit):
            every = Int(storedEvery)
            unit = storedUnit
            variety = .stopwatch
        case nil:
            break
        }
        _minutes = State(initialValue: minutes)
        _repeating = State(initialValue: repeating)
        _every = State(initialValue: every)
        _unit = State(initialValue: unit)
        _variety = State(initialValue: variety)
        let sound = original?.sound ?? ""
        _countdownSound = State(initialValue: variety == .countdown ? sound : "")
        _stopwatchSound = State(initialValue: variety == .stopwatch ? sound : "")
    }

    var body: some View {
        NavigationStack {
            Form {
                TextField("Title", text: $title)
                TextField("Description (optional)", text: $description)
                Picker("Type", selection: $variety) {
                    ForEach(Variety.allCases) { variety in
                        Text(variety.title).tag(variety)
                    }
                }
                switch variety {
                case .countdown:
                    Section {
                        LabeledContent("Minutes") {
                            TextField("Minutes", value: $minutes, format: .number)
                                .keyboardType(.numberPad)
                                .multilineTextAlignment(.trailing)
                        }
                        Toggle("Repeating (fires every X minutes until disabled)", isOn: $repeating)
                        AlertSoundPicker(category: .timers, selection: $countdownSound, preview: previewSound)
                    }
                case .stopwatch:
                    Section {
                        LabeledContent("Sound every") {
                            TextField("Sound every", value: $every, format: .number)
                                .keyboardType(.numberPad)
                                .multilineTextAlignment(.trailing)
                        }
                        Picker("Unit", selection: $unit) {
                            ForEach(TickUnit.allCases) { unit in
                                Text(unit.title).tag(unit)
                            }
                        }
                        AlertSoundPicker(category: .stopwatch, selection: $stopwatchSound, preview: previewSound)
                    } footer: {
                        Text("""
                            A stopwatch sounding more often than once a minute is heard only while \
                            Launchtype is open.
                            """)
                    }
                }
            }
            .navigationTitle(original == nil ? "Add Timer" : "Edit Timer")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(built)
                        dismiss()
                    }
                    .disabled(!isValid)
                }
            }
        }
    }

    private var isValid: Bool {
        guard !title.trimmingCharacters(in: .whitespaces).isEmpty else {
            return false
        }
        switch variety {
        case .countdown: return minutes >= 1
        case .stopwatch: return every >= 1
        }
    }

    private var built: TimerDef {
        let kind: TimerKind
        let sound: String
        switch variety {
        case .countdown:
            kind = .countdown(minutes: UInt64(max(minutes, 1)), repeating: repeating)
            sound = countdownSound
        case .stopwatch:
            kind = .stopwatch(every: UInt64(max(every, 1)), unit: unit)
            sound = stopwatchSound
        }
        return TimerDef(
            id: original?.id ?? UUID().uuidString.lowercased(),
            title: title.trimmingCharacters(in: .whitespaces),
            description: description.trimmingCharacters(in: .whitespaces),
            kind: kind,
            sound: sound.isEmpty ? nil : sound
        )
    }
}
