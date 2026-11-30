import Foundation

/// What a stopwatch's interval is counted in.
enum TickUnit: String, Codable, CaseIterable, Identifiable, Sendable {
    case second
    case minute
    case hour

    var id: String { rawValue }

    var seconds: Int {
        switch self {
        case .second: 1
        case .minute: 60
        case .hour: 3600
        }
    }

    /// The plural the timer form's unit picker shows.
    var title: String {
        switch self {
        case .second: "seconds"
        case .minute: "minutes"
        case .hour: "hours"
        }
    }
}
