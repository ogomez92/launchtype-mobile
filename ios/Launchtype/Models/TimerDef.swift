import Foundation

/// One entry of `timers.json`, schema-compatible with the desktop app.
/// Countdowns keep the shape they always had; a stopwatch is an entry of its
/// own `type`, with the fields only it has.
struct TimerDef: Identifiable, Equatable, Sendable {
    var id: String
    var title: String
    var description: String
    var kind: TimerKind
    var sound: String?

    private static let countdownType = "timer"
    private static let stopwatchType = "stopwatch"

    init(
        id: String = UUID().uuidString.lowercased(),
        title: String,
        description: String = "",
        kind: TimerKind,
        sound: String? = nil
    ) {
        self.id = id
        self.title = title
        self.description = description
        self.kind = kind
        self.sound = sound
    }

    /// A countdown, spelled the way it was before stopwatches existed.
    init(
        id: String = UUID().uuidString.lowercased(),
        title: String,
        description: String = "",
        minutes: UInt64,
        repeating: Bool = false,
        sound: String? = nil
    ) {
        self.init(
            id: id,
            title: title,
            description: description,
            kind: .countdown(minutes: minutes, repeating: repeating),
            sound: sound
        )
    }

    /// Time from starting (or firing) to the next fire.
    var period: TimeInterval {
        switch kind {
        case .countdown(let minutes, _):
            TimeInterval(minutes * 60)
        case .stopwatch(let every, let unit):
            TimeInterval(max(every, 1)) * TimeInterval(unit.seconds)
        }
    }

    var isStopwatch: Bool {
        if case .stopwatch = kind {
            return true
        }
        return false
    }

    /// Whether firing schedules the next fire rather than stopping it.
    var repeats: Bool {
        switch kind {
        case .countdown(_, let repeating): repeating
        case .stopwatch: true
        }
    }

    /// Repeating countdowns come up running. A stopwatch does not: one
    /// sounding away the moment the app starts would be noise.
    var startsByItself: Bool {
        if case .countdown(_, true) = kind {
            return true
        }
        return false
    }
}

extension TimerDef: Codable {
    enum CodingKeys: String, CodingKey {
        case id
        case kind = "type"
        case title
        case description
        case minutes
        case repeating
        case every
        case unit
        case sound
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        title = try container.decode(String.self, forKey: .title)
        description = try container.decode(String.self, forKey: .description)
        sound = try container.decodeIfPresent(String.self, forKey: .sound)
        // Anything that is not a stopwatch is a countdown, as every entry was
        // before stopwatches existed, whatever its `type` said.
        let type = try container.decodeIfPresent(String.self, forKey: .kind) ?? Self.countdownType
        if type == Self.stopwatchType {
            kind = .stopwatch(
                every: try container.decode(UInt64.self, forKey: .every),
                unit: try container.decode(TickUnit.self, forKey: .unit)
            )
        } else {
            kind = .countdown(
                minutes: try container.decode(UInt64.self, forKey: .minutes),
                repeating: try container.decode(Bool.self, forKey: .repeating)
            )
        }
    }

    /// Each kind writes only the fields it has, so a countdown saves exactly
    /// as it always has.
    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(title, forKey: .title)
        try container.encode(description, forKey: .description)
        switch kind {
        case .countdown(let minutes, let repeating):
            try container.encode(Self.countdownType, forKey: .kind)
            try container.encode(minutes, forKey: .minutes)
            try container.encode(repeating, forKey: .repeating)
        case .stopwatch(let every, let unit):
            try container.encode(Self.stopwatchType, forKey: .kind)
            try container.encode(every, forKey: .every)
            try container.encode(unit, forKey: .unit)
        }
        // Always present, null when unset, like the desktop app writes it.
        try container.encode(sound, forKey: .sound)
    }
}
