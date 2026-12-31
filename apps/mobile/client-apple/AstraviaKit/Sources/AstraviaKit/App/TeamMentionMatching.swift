import Foundation

/// Finds complete `@handle` tokens and returns the offsets used by the team protocol.
/// Matching a complete token prevents `@dev` from being selected inside `@developer`.
public func teamMessageMentions(text: String, members: [RemoteTeamMemberSummary]) -> [RemoteTeamMessageMention] {
	var matches: [RemoteTeamMessageMention] = []
	for member in members.sorted(by: { $0.handle.utf16.count > $1.handle.utf16.count }) {
		let token = "@\(member.handle)"
		var searchStart = text.startIndex
		while searchStart < text.endIndex, let range = text.range(of: token, options: .literal, range: searchStart..<text.endIndex) {
			let start = range.lowerBound
			let end = range.upperBound
			if isTeamMentionBoundary(text, range: range) {
				let startOffset = start.utf16Offset(in: text)
				let endOffset = end.utf16Offset(in: text)
				if !matches.contains(where: { $0.start < endOffset && startOffset < $0.end }) {
					matches.append(RemoteTeamMessageMention(participantId: member.id, handle: member.handle, start: startOffset, end: endOffset))
				}
			}
			searchStart = end
		}
	}
	return matches.sorted { $0.start == $1.start ? $0.end < $1.end : $0.start < $1.start }
}

private func isTeamMentionBoundary(_ text: String, range: Range<String.Index>) -> Bool {
	let scalars = text.unicodeScalars
	if let before = scalars[..<range.lowerBound].last, isTeamMentionWordCharacter(before) { return false }
	if let after = scalars[range.upperBound...].first, isTeamMentionWordCharacter(after) { return false }
	return true
}

private func isTeamMentionWordCharacter(_ scalar: Unicode.Scalar) -> Bool {
	switch scalar.properties.generalCategory {
	case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter,
	     .decimalNumber, .letterNumber, .otherNumber: true
	default: scalar == "_"
	}
}
