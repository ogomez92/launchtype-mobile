import Foundation

/// What a timer does once it is running.
enum TimerKind: Equatable, Sendable {
    /// Counts `minutes` down and sounds once. A repeating countdown starts
    /// over each time it fires.
    case countdown(minutes: UInt64, repeating: Bool)
    /// Has no end: counts up from when it is started and sounds every `every`
    /// `unit`s until it is stopped. Several can run side by side, say one
    /// sounding each minute of a talk and another marking every fifth.
    case stopwatch(every: UInt64, unit: TickUnit)
}
