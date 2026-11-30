import Foundation

/// Timer engine — countdowns and stopwatches, a pure port of the desktop
/// `timers.rs` with the clock injected so the semantics are unit-testable.
/// Definitions persist to `timers.json`; live deadlines are in-memory only.
final class TimerEngine {
    private(set) var timers: [TimerDef]
    /// Timer id → next deadline. Absent means inactive.
    private var nextFire: [String: Date] = [:]
    /// When each running stopwatch was started, for the elapsed time its list
    /// label shows.
    private var started: [String: Date] = [:]

    /// Repeating countdowns default to on whenever they are loaded.
    init(timers: [TimerDef], now: Date) {
        self.timers = timers
        for timer in timers where timer.startsByItself {
            nextFire[timer.id] = now.addingTimeInterval(timer.period)
        }
    }

    var anyActive: Bool { !nextFire.isEmpty }

    func isActive(_ timerId: String) -> Bool {
        nextFire[timerId] != nil
    }

    /// Run/toggle a timer. Returns the new active state, or nil for an
    /// unknown id. Non-repeating countdowns (re)start each run; repeating
    /// ones and stopwatches switch on and off.
    func toggle(_ timerId: String, now: Date) -> Bool? {
        guard let timer = timers.first(where: { $0.id == timerId }) else {
            return nil
        }
        if timer.repeats, isActive(timerId) {
            nextFire[timerId] = nil
            started[timerId] = nil
            return false
        }
        if timer.isStopwatch {
            started[timerId] = now
        }
        nextFire[timerId] = now.addingTimeInterval(timer.period)
        return true
    }

    /// Add a definition. Repeating countdowns activate immediately, matching
    /// how they come up on load.
    func add(_ timer: TimerDef, now: Date) {
        timers.append(timer)
        if timer.startsByItself {
            nextFire[timer.id] = now.addingTimeInterval(timer.period)
        }
    }

    /// Replace a timer's definition in place, keeping its list position. A
    /// timer that was running restarts against the new period: leaving the
    /// old deadline would ignore an edited `minutes` until the next fire. A
    /// stopped timer stays stopped, and a running stopwatch keeps counting
    /// from when it was started. Returns false for an unknown id.
    @discardableResult
    func update(_ timer: TimerDef, now: Date) -> Bool {
        guard let index = timers.firstIndex(where: { $0.id == timer.id }) else {
            return false
        }
        let running = nextFire[timer.id] != nil
        if running, timer.isStopwatch {
            if started[timer.id] == nil {
                started[timer.id] = now
            }
        } else {
            started[timer.id] = nil
        }
        timers[index] = timer
        nextFire[timer.id] = running ? now.addingTimeInterval(timer.period) : nil
        return true
    }

    func remove(_ timerId: String) {
        timers.removeAll { $0.id == timerId }
        nextFire[timerId] = nil
        started[timerId] = nil
    }

    /// Seconds left until the timer next fires, or nil when inactive.
    func remainingSeconds(_ timerId: String, now: Date) -> Int? {
        guard let deadline = nextFire[timerId] else {
            return nil
        }
        return max(0, Int((deadline.timeIntervalSince(now)).rounded()))
    }

    /// Seconds since a running stopwatch was started, or nil when it is
    /// stopped (or is not a stopwatch).
    func elapsedSeconds(_ timerId: String, now: Date) -> Int? {
        guard let start = started[timerId] else {
            return nil
        }
        return max(0, Int(now.timeIntervalSince(start)))
    }

    /// Timers whose deadline has passed. Repeating countdowns reschedule from
    /// `now`, one-shot ones deactivate. Stopwatches keep to their marks, so a
    /// fire that comes a moment late does not push every later one back and
    /// the time they announce stays on whole intervals.
    func due(now: Date) -> [TimerDef] {
        var fired: [TimerDef] = []
        for timer in timers {
            guard let deadline = nextFire[timer.id], now >= deadline else {
                continue
            }
            fired.append(timer)
            if timer.isStopwatch {
                nextFire[timer.id] = Self.nextMark(after: deadline, period: timer.period, now: now)
            } else if timer.repeats {
                nextFire[timer.id] = now.addingTimeInterval(timer.period)
            } else {
                nextFire[timer.id] = nil
            }
        }
        return fired
    }

    /// The desktop's "{title} - {descriptor} ({state})" list label.
    func itemLabel(for timer: TimerDef, now: Date) -> String {
        let descriptor: String
        let state: String
        switch timer.kind {
        case .countdown(let minutes, let repeating):
            if let remaining = remainingSeconds(timer.id, now: now) {
                state = Self.runningState(remaining, verb: repeating ? "until repeat" : "left")
            } else {
                state = "stopped"
            }
            descriptor = repeating ? "every \(minutes) min, repeating" : "\(minutes) min"
        case .stopwatch(let every, let unit):
            if let elapsed = elapsedSeconds(timer.id, now: now) {
                state = Self.runningState(elapsed, verb: "elapsed")
            } else {
                state = "stopped"
            }
            switch unit {
            case .second: descriptor = "stopwatch, sounds every \(every) sec"
            case .minute: descriptor = "stopwatch, sounds every \(every) min"
            case .hour: descriptor = "stopwatch, sounds every \(every) h"
            }
        }
        return "\(timer.title) - \(descriptor) (\(state))"
    }

    /// The first interval mark after `now`, counting from `deadline`. Marks
    /// missed altogether, by a device that was asleep, are skipped rather
    /// than made up.
    static func nextMark(after deadline: Date, period: TimeInterval, now: Date) -> Date {
        let periodMilliseconds = max(1, Int((period * 1000).rounded()))
        let lateMilliseconds = Int((now.timeIntervalSince(deadline) * 1000).rounded(.towardZero))
        let missed = lateMilliseconds / periodMilliseconds
        return deadline.addingTimeInterval(TimeInterval(periodMilliseconds * (missed + 1)) / 1000)
    }

    /// "running, 4:59 left" and the like.
    private static func runningState(_ seconds: Int, verb: String) -> String {
        "running, \(formatRemaining(seconds)) \(verb)"
    }

    /// Render remaining seconds as `M:SS` (or `H:MM:SS` past an hour).
    static func formatRemaining(_ seconds: Int) -> String {
        let hours = seconds / 3600
        let minutes = (seconds % 3600) / 60
        let secs = seconds % 60
        let paddedSecs = secs < 10 ? "0\(secs)" : "\(secs)"
        if hours > 0 {
            let paddedMinutes = minutes < 10 ? "0\(minutes)" : "\(minutes)"
            return "\(hours):\(paddedMinutes):\(paddedSecs)"
        }
        return "\(minutes):\(paddedSecs)"
    }

    /// Seconds in words for the screen reader, which makes a poor job of
    /// `1:05:00`: "1 hour, 5 minutes". Parts that are zero are left out.
    static func spokenDuration(_ seconds: Int) -> String {
        let hours = seconds / 3600
        let minutes = (seconds % 3600) / 60
        let secs = seconds % 60
        var parts: [String] = []
        if hours > 0 {
            parts.append(hours == 1 ? "1 hour" : "\(hours) hours")
        }
        if minutes > 0 {
            parts.append(minutes == 1 ? "1 minute" : "\(minutes) minutes")
        }
        if secs > 0 || parts.isEmpty {
            parts.append(secs == 1 ? "1 second" : "\(secs) seconds")
        }
        return parts.joined(separator: ", ")
    }

    /// What a stopwatch says each time it sounds: "talk: 5 minutes".
    static func tickMessage(title: String, elapsedSeconds: Int) -> String {
        let time = spokenDuration(elapsedSeconds)
        return title.isEmpty ? time : "\(title): \(time)"
    }
}
