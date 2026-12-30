import Foundation
import Testing
@testable import AstraviaKit

struct AutomationCronTests {
	@Test func expandsListsRangesStepsAndSundayWithoutRewritingOtherFields() throws {
		let raw = "  */15  8-12/2,18 \t1,15 1-3,7 5-7  "
		let plan = try #require(AutomationCron(raw))
		#expect(plan.matchesEitherDay)
		#expect(plan.selection(for: .minute) == [0, 15, 30, 45])
		#expect(plan.selection(for: .hour) == [8, 10, 12, 18])
		#expect(plan.selection(for: .day) == [1, 15])
		#expect(plan.selection(for: .month) == [1, 2, 3, 7])
		#expect(plan.selection(for: .weekday) == [5, 6, 0])
		#expect(plan.replacing(.weekday, with: [0, 5, 6]) == raw)
		#expect(plan.replacing(.hour, with: [11, 10, 7, 9, 6]) == "  */15  6,7,9-11 \t1,15 1-3,7 5-7  ")
		#expect(plan.replacing(.minute, with: []) == "  *  8-12/2,18 \t1,15 1-3,7 5-7  ")
		#expect(AutomationCron("5/20 9 * * 7")?.selection(for: .minute) == [5, 25, 45])
	}

	@Test func keepsTextOnlyFieldsAndRejectsIncompleteOrInvalidPickerValues() throws {
		for raw in ["", "1 2 3 4", "0 1 2 3 4 5"] { #expect(AutomationCron(raw) == nil) }
		for day in ["L", "15W", "?", "0", "1-32", "9-1", "*/0", "3,,5", "2,", "1/"] {
			let plan = try #require(AutomationCron("0 9 \(day) * MON#2"))
			#expect(plan.selection(for: .day) == nil)
			#expect(plan.replacing(.day, with: [1]) == nil)
			#expect(plan.selection(for: .weekday) == nil)
			#expect(plan.replacing(.month, with: [2]) == "0 9 \(day) 2 MON#2")
		}
		let plan = try #require(AutomationCron("* * * * *"))
		#expect(!plan.matchesEitherDay)
		for field in AutomationCron.Field.allCases {
			#expect(plan.selection(for: field) == [])
			#expect(plan.replacing(field, with: [field.values.upperBound + 1]) == nil)
			#expect(plan.replacing(field, with: [field.values.lowerBound - 1]) == nil)
			let text = try #require(plan.replacing(field, with: Set(field.values)))
			#expect(AutomationCron(text)?.selection(for: field) == Set(field.values))
		}
	}
}
