import Foundation

/// An editable five-field draft. Only the desktop scheduler decides if and when it can run.
public struct AutomationCron {
	public enum Field: Int, CaseIterable, Sendable {
		case minute, hour, day, month, weekday

		public var values: ClosedRange<Int> {
			switch self {
			case .minute: 0...59
			case .hour: 0...23
			case .day: 1...31
			case .month: 1...12
			case .weekday: 0...6
			}
		}
	}

	private let expression: String
	private let fields: [Substring]

	public init?(_ expression: String) {
		let fields = expression.split(whereSeparator: \.isWhitespace)
		guard fields.count == Field.allCases.count else { return nil }
		self.expression = expression
		self.fields = fields
	}

	public var normalized: String { fields.joined(separator: " ") }

	public subscript(field: Field) -> String { String(fields[field.rawValue]) }

	/// Empty means any value. Unsupported syntax stays editable in the text field only.
	public func selection(for field: Field) -> Set<Int>? {
		let token = fields[field.rawValue]
		if token == "*" { return [] }
		let range = field.values
		var result = Set<Int>()
		for part in token.split(separator: ",", omittingEmptySubsequences: false) {
			guard let match = part.wholeMatch(of: /(\*|[0-9]+)(?:-([0-9]+))?(?:\/([0-9]+))?/),
			      let step = Int(match.3 ?? "1"), step > 0 else { return nil }
			let start: Int
			if match.1 == "*" {
				guard match.2 == nil else { return nil }
				start = range.lowerBound
			} else {
				guard let number = Int(match.1) else { return nil }
				start = number
			}
			let end: Int
			if let last = match.2 {
				guard let number = Int(last) else { return nil }
				end = number
			} else {
				end = match.1 == "*" || match.3 != nil ? range.upperBound : start
			}
			let limit = field == .weekday ? 7 : range.upperBound
			guard start >= range.lowerBound, start <= end, end <= limit else { return nil }
			for value in start...end where (value - start).isMultiple(of: step) {
				result.insert(field == .weekday ? value % 7 : value)
			}
		}
		return result
	}

	public var matchesEitherDay: Bool {
		selection(for: .day)?.isEmpty == false && selection(for: .weekday)?.isEmpty == false
	}

	public func replacing(_ field: Field, with values: Set<Int>) -> String? {
		guard let current = selection(for: field), values.allSatisfy(field.values.contains) else { return nil }
		guard current != values else { return expression }
		let token = fields[field.rawValue]
		return expression.replacingCharacters(in: token.startIndex..<token.endIndex, with: Self.format(values))
	}

	private static func format(_ values: Set<Int>) -> String {
		if values.isEmpty { return "*" }
		let sorted = values.sorted()
		var parts: [String] = []
		var i = 0
		while i < sorted.count {
			let start = i
			while i + 1 < sorted.count && sorted[i + 1] == sorted[i] + 1 { i += 1 }
			if i - start >= 2 {
				parts.append("\(sorted[start])-\(sorted[i])")
			} else {
				parts.append(contentsOf: sorted[start...i].map(String.init))
			}
			i += 1
		}
		return parts.joined(separator: ",")
	}
}
