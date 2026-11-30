import Foundation
import Testing
@testable import Launchtype

/// The modes and the characters that switch to them — the desktop app's.
struct ModeTests {
    @Test func everyModeKeepsItsDesktopTrigger() {
        #expect(Mode.forTrigger(".") == .commands)
        #expect(Mode.forTrigger("-") == .snippets)
        #expect(Mode.forTrigger("_") == .variables)
        #expect(Mode.forTrigger(":") == .emoji)
        #expect(Mode.forTrigger("[") == .timers)
        #expect(Mode.forTrigger("]") == .alarms)
        #expect(Mode.forTrigger("%") == .calendar)
        #expect(Mode.forTrigger("\"") == .check)
        #expect(Mode.forTrigger("*") == .vault)
        #expect(Mode.forTrigger("a") == nil)
        #expect(Mode.forTrigger(" ") == nil)
        #expect(Set(Mode.allCases.map(\.triggerChar)).count == Mode.allCases.count)
    }

    /// The iOS keyboard turns a typed double quote into a curly one.
    @Test func curlyQuotesReachDoesItWorkToo() {
        #expect(Mode.forTrigger("\u{201C}") == .check)
        #expect(Mode.forTrigger("\u{201D}") == .check)
    }

    @Test func onlyModesThatHoldThingsOfferAdd() {
        #expect(Mode.emoji.itemName == nil)
        #expect(Mode.check.itemName == nil)
        #expect(Mode.calendar.itemName == "event")
        #expect(!Mode.check.searches)
        #expect(Mode.calendar.searches)
    }

    @Test func rowsOfferOnlyWhatCanBeDoneToThem() throws {
        let event = CalendarEvent(id: "e", startKey: "", title: "Dentist", when: .at(.now))
        let row = ResultItem(id: "e", label: "Dentist", kind: .calendarEvent(event))
        #expect(row.isEditable)
        #expect(!row.isDeletable, "an event can be changed from here but not removed")
        let action = ResultItem(id: "a", label: "Set up", kind: .calendarAction(.setup))
        #expect(!action.isEditable && !action.isDeletable)
        let variable = ResultItem(id: "v", label: "x", kind: .variable(PlaceholderEntry(name: "sig", text: "x")))
        #expect(variable.isEditable && variable.isDeletable)
    }

    @Test func bundledToneNamesAreMadeReadable() {
        #expect(AlertSoundCatalog.displayName("chime-carousel") == "Chime Carousel")
        #expect(AlertSoundCatalog.displayName("clock_tick") == "Clock Tick")
    }
}
