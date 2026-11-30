import Foundation

/// One of the bundled tones a timer, stopwatch or alarm can sound.
struct AlertSound: Identifiable, Equatable, Sendable {
    /// The file name made readable: `chime-carousel.wav` is "Chime Carousel".
    var name: String
    /// What the definition stores: the path relative to `sounds/`, such as
    /// `alarms/chime-carousel.wav` — the desktop app's stored value, so a
    /// timer made on either side sounds the same on both.
    var value: String

    var id: String { value }
}
