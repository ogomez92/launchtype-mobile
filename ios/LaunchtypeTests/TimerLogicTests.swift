import Foundation
import Testing
@testable import Launchtype

/// Port of the desktop `timers.rs` engine tests.
struct TimerLogicTests {
    private let t0 = Date(timeIntervalSince1970: 1_780_000_000)

    private func oneShot(minutes: UInt64) -> TimerDef {
        TimerDef(id: "one", title: "tea", minutes: minutes)
    }

    private func repeating(minutes: UInt64) -> TimerDef {
        TimerDef(id: "rep", title: "stretch", minutes: minutes, repeating: true)
    }

    @Test func oneShotFiresOnceAfterDeadline() {
        let engine = TimerEngine(timers: [oneShot(minutes: 5)], now: t0)
        #expect(!engine.isActive("one"))
        #expect(engine.toggle("one", now: t0) == true)
        #expect(engine.due(now: t0.addingTimeInterval(299)).isEmpty)
        #expect(engine.due(now: t0.addingTimeInterval(300)).count == 1)
        #expect(engine.due(now: t0.addingTimeInterval(301)).isEmpty)
        #expect(!engine.isActive("one"))
    }

    @Test func oneShotRetoggleResetsCountdown() {
        let engine = TimerEngine(timers: [oneShot(minutes: 5)], now: t0)
        #expect(engine.toggle("one", now: t0) == true)
        // Re-toggling a running one-shot restarts it rather than stopping it.
        #expect(engine.toggle("one", now: t0.addingTimeInterval(200)) == true)
        #expect(engine.due(now: t0.addingTimeInterval(300)).isEmpty)
        #expect(engine.due(now: t0.addingTimeInterval(500)).count == 1)
    }

    @Test func repeatingDefaultsOnAndReschedules() {
        let engine = TimerEngine(timers: [repeating(minutes: 10)], now: t0)
        #expect(engine.isActive("rep"))
        let fired = engine.due(now: t0.addingTimeInterval(600))
        #expect(fired.count == 1)
        // Rescheduled from fire time.
        #expect(engine.due(now: t0.addingTimeInterval(700)).isEmpty)
        #expect(engine.due(now: t0.addingTimeInterval(1200)).count == 1)
    }

    @Test func repeatingTogglesOnOff() {
        let engine = TimerEngine(timers: [repeating(minutes: 10)], now: t0)
        #expect(engine.toggle("rep", now: t0) == false)
        #expect(!engine.isActive("rep"))
        #expect(engine.due(now: t0.addingTimeInterval(6000)).isEmpty)
        #expect(engine.toggle("rep", now: t0) == true)
    }

    @Test func unknownIdIsNil() {
        let engine = TimerEngine(timers: [], now: t0)
        #expect(engine.toggle("ghost", now: t0) == nil)
    }

    @Test func addActivatesRepeatingTimersOnly() {
        let engine = TimerEngine(timers: [], now: t0)
        engine.add(oneShot(minutes: 5), now: t0)
        engine.add(repeating(minutes: 10), now: t0)
        #expect(!engine.isActive("one"))
        #expect(engine.isActive("rep"))
        #expect(engine.due(now: t0.addingTimeInterval(600)).map(\.id) == ["rep"])
    }

    @Test func updateRewritesTheDefinitionInPlace() {
        let engine = TimerEngine(timers: [oneShot(minutes: 5)], now: t0)
        var edited = oneShot(minutes: 9)
        edited.title = "coffee"
        edited.sound = "timers/marimba.wav"
        #expect(engine.update(edited, now: t0))
        #expect(engine.timers.count == 1, "the edit replaces, it does not append")
        #expect(engine.timers.first?.id == "one", "the id survives an edit")
        #expect(engine.timers.first?.title == "coffee")
        #expect(engine.timers.first?.sound == "timers/marimba.wav")
    }

    @Test func updateReschedulesOnlyARunningCountdown() {
        let engine = TimerEngine(timers: [oneShot(minutes: 5)], now: t0)
        // Stopped stays stopped.
        #expect(engine.update(oneShot(minutes: 9), now: t0))
        #expect(!engine.isActive("one"))

        // Running picks up the new period from the moment of the edit.
        _ = engine.toggle("one", now: t0)
        let later = t0.addingTimeInterval(60)
        #expect(engine.update(oneShot(minutes: 2), now: later))
        #expect(engine.remainingSeconds("one", now: later) == 120)

        #expect(!engine.update(TimerDef(id: "ghost", title: "x", minutes: 1), now: t0), "unknown id")
    }

    // MARK: - Stopwatches

    private func stopwatch(_ every: UInt64, _ unit: TickUnit, id: String = "sw") -> TimerDef {
        TimerDef(
            id: id,
            title: "talk",
            kind: .stopwatch(every: every, unit: unit),
            sound: "stopwatch/clock-tick.wav"
        )
    }

    @Test func stopwatchStartsStoppedAndSoundsUntilStopped() {
        let engine = TimerEngine(timers: [stopwatch(5, .minute)], now: t0)
        #expect(!engine.isActive("sw"), "a stopwatch never starts by itself")
        #expect(engine.due(now: t0.addingTimeInterval(3600)).isEmpty)

        #expect(engine.toggle("sw", now: t0) == true)
        for fire in 1...3 {
            let at = t0.addingTimeInterval(TimeInterval(300 * fire))
            #expect(engine.due(now: at.addingTimeInterval(-1)).isEmpty)
            #expect(engine.due(now: at).count == 1, "fire \(fire)")
        }
        #expect(engine.elapsedSeconds("sw", now: t0.addingTimeInterval(900)) == 900)

        #expect(engine.toggle("sw", now: t0.addingTimeInterval(960)) == false)
        #expect(engine.elapsedSeconds("sw", now: t0.addingTimeInterval(960)) == nil)
        #expect(engine.due(now: t0.addingTimeInterval(7200)).isEmpty)
    }

    @Test func stopwatchesRunSideBySide() {
        let engine = TimerEngine(timers: [stopwatch(1, .minute, id: "a"), stopwatch(5, .minute, id: "b")], now: t0)
        _ = engine.toggle("a", now: t0)
        _ = engine.toggle("b", now: t0)
        var fired = 0
        var firedFive = 0
        for second in 1...300 {
            for timer in engine.due(now: t0.addingTimeInterval(TimeInterval(second))) {
                fired += 1
                if timer.id == "b" {
                    firedFive += 1
                }
            }
        }
        #expect(fired == 6)
        #expect(firedFive == 1)
    }

    @Test func stopwatchEverySecond() {
        let engine = TimerEngine(timers: [stopwatch(1, .second)], now: t0)
        _ = engine.toggle("sw", now: t0)
        let fires = (1...10).reduce(0) { $0 + engine.due(now: t0.addingTimeInterval(TimeInterval($1))).count }
        #expect(fires == 10)
    }

    @Test func stopwatchKeepsToItsMarksWhenAFireComesLate() {
        let engine = TimerEngine(timers: [stopwatch(1, .minute)], now: t0)
        _ = engine.toggle("sw", now: t0)

        // The tick loop looks once a second, so a fire is often a little late.
        #expect(engine.due(now: t0.addingTimeInterval(60.9)).count == 1)
        #expect(engine.due(now: t0.addingTimeInterval(119)).isEmpty)
        #expect(engine.due(now: t0.addingTimeInterval(120)).count == 1)
        #expect(engine.elapsedSeconds("sw", now: t0.addingTimeInterval(120)) == 120)

        // Waking from sleep sounds once and picks up at the next mark.
        #expect(engine.due(now: t0.addingTimeInterval(605)).count == 1)
        #expect(engine.due(now: t0.addingTimeInterval(659)).isEmpty)
        #expect(engine.due(now: t0.addingTimeInterval(660)).count == 1)
    }

    @Test func aRunningStopwatchKeepsCountingThroughAnEdit() {
        let engine = TimerEngine(timers: [stopwatch(5, .minute)], now: t0)
        _ = engine.toggle("sw", now: t0)
        #expect(engine.update(stopwatch(1, .minute), now: t0.addingTimeInterval(90)))
        #expect(engine.isActive("sw"))
        #expect(engine.elapsedSeconds("sw", now: t0.addingTimeInterval(100)) == 100)
        #expect(engine.due(now: t0.addingTimeInterval(150)).count == 1)
    }

    @Test func spokenDurationLeavesOutZeroParts() {
        #expect(TimerEngine.spokenDuration(0) == "0 seconds")
        #expect(TimerEngine.spokenDuration(1) == "1 second")
        #expect(TimerEngine.spokenDuration(45) == "45 seconds")
        #expect(TimerEngine.spokenDuration(60) == "1 minute")
        #expect(TimerEngine.spokenDuration(300) == "5 minutes")
        #expect(TimerEngine.spokenDuration(3600) == "1 hour")
        #expect(TimerEngine.spokenDuration(3900) == "1 hour, 5 minutes")
        #expect(TimerEngine.spokenDuration(7261) == "2 hours, 1 minute, 1 second")
        #expect(TimerEngine.tickMessage(title: "talk", elapsedSeconds: 300) == "talk: 5 minutes")
        #expect(TimerEngine.tickMessage(title: "", elapsedSeconds: 90) == "1 minute, 30 seconds")
    }

    @Test func stopwatchIsItsOwnJSONEntry() throws {
        let json = """
            [{"id": "abc", "type": "timer", "title": "tea", "description": "ready", "minutes": 3, \
            "repeating": false, "sound": null}, {"id": "def", "type": "stopwatch", "title": "talk", \
            "description": "", "every": 5, "unit": "minute", "sound": "stopwatch/glass-ping.wav"}]
            """
        let defs = try JSONDecoder().decode([TimerDef].self, from: Data(json.utf8))
        #expect(defs[0].kind == .countdown(minutes: 3, repeating: false))
        #expect(defs[1].kind == .stopwatch(every: 5, unit: .minute))
        #expect(defs[1].sound == "stopwatch/glass-ping.wav")

        // Each kind writes only its own fields, and reads back as itself.
        let written = try JSONEncoder().encode(defs)
        let objects = try #require(try JSONSerialization.jsonObject(with: written) as? [[String: Any]])
        #expect(Set(objects[0].keys) == ["id", "type", "title", "description", "minutes", "repeating", "sound"])
        #expect(Set(objects[1].keys) == ["id", "type", "title", "description", "every", "unit", "sound"])
        #expect(objects[1]["type"] as? String == "stopwatch")
        #expect(try JSONDecoder().decode([TimerDef].self, from: written) == defs)
    }

    @Test func entriesWithoutATypeAreCountdowns() throws {
        let json = #"[{"id": "abc", "title": "tea", "description": "", "minutes": 3, "repeating": true}]"#
        let defs = try JSONDecoder().decode([TimerDef].self, from: Data(json.utf8))
        #expect(defs[0].kind == .countdown(minutes: 3, repeating: true))
        #expect(defs[0].sound == nil)
    }

    @Test func stopwatchLabel() {
        let timer = stopwatch(5, .minute)
        let engine = TimerEngine(timers: [timer], now: t0)
        #expect(engine.itemLabel(for: timer, now: t0) == "talk - stopwatch, sounds every 5 min (stopped)")
        _ = engine.toggle("sw", now: t0)
        #expect(
            engine.itemLabel(for: timer, now: t0.addingTimeInterval(75))
                == "talk - stopwatch, sounds every 5 min (running, 1:15 elapsed)"
        )
    }

    @Test func removeDropsDefinitionAndDeadline() {
        let engine = TimerEngine(timers: [repeating(minutes: 10)], now: t0)
        engine.remove("rep")
        #expect(engine.timers.isEmpty)
        #expect(!engine.anyActive)
        #expect(engine.due(now: t0.addingTimeInterval(6000)).isEmpty)
    }

    @Test func formatRemainingMatchesPython() {
        #expect(TimerEngine.formatRemaining(59) == "0:59")
        #expect(TimerEngine.formatRemaining(60) == "1:00")
        #expect(TimerEngine.formatRemaining(300) == "5:00")
        #expect(TimerEngine.formatRemaining(3600) == "1:00:00")
        #expect(TimerEngine.formatRemaining(3661) == "1:01:01")
        #expect(TimerEngine.formatRemaining(0) == "0:00")
    }

    @Test func labelsMatchTheDesktopShapes() {
        let engine = TimerEngine(timers: [oneShot(minutes: 5), repeating(minutes: 10)], now: t0)
        #expect(engine.itemLabel(for: oneShot(minutes: 5), now: t0) == "tea - 5 min (stopped)")
        _ = engine.toggle("one", now: t0)
        #expect(engine.itemLabel(for: oneShot(minutes: 5), now: t0) == "tea - 5 min (running, 5:00 left)")
        #expect(
            engine.itemLabel(for: repeating(minutes: 10), now: t0)
                == "stretch - every 10 min, repeating (running, 10:00 until repeat)"
        )
    }

    @Test func alarmLabelMatchesTheDesktopShape() {
        let alarm = AlarmDef(id: "a", title: "wake", hour: 7, minute: 5, enabled: true)
        #expect(alarm.label == "wake - 07:05 (on)")
        var off = alarm
        off.enabled = false
        #expect(off.label == "wake - 07:05 (off)")
    }
}
