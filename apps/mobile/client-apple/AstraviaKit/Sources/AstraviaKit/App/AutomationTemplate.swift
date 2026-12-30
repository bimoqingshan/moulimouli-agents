import Foundation

/// The desktop scheduler's recommended tasks. Resolve the copy in the phone's current language.
public struct AutomationTemplate: Identifiable {
	public let id: String
	public let scheduleLabel: String
	public let draft: RemoteAutomationCreateRequest

	public static var all: [Self] {
		[
			Self(
				id: "morningBrief", scheduleLabel: L10n.TaskTemplate.morningBriefSchedule,
				draft: RemoteAutomationCreateRequest(
					name: L10n.TaskTemplate.morningBriefName, prompt: L10n.TaskTemplate.morningBriefPrompt,
					scheduleKind: "weekly", hour: 9, weekdays: [1, 2, 3, 4, 5]
				)
			),
			Self(
				id: "dailySummary", scheduleLabel: L10n.TaskTemplate.dailySummarySchedule,
				draft: RemoteAutomationCreateRequest(
					name: L10n.TaskTemplate.dailySummaryName, prompt: L10n.TaskTemplate.dailySummaryPrompt,
					scheduleKind: "daily", hour: 18
				)
			),
			Self(
				id: "weeklyReview", scheduleLabel: L10n.TaskTemplate.weeklyReviewSchedule,
				draft: RemoteAutomationCreateRequest(
					name: L10n.TaskTemplate.weeklyReviewName, prompt: L10n.TaskTemplate.weeklyReviewPrompt,
					scheduleKind: "weekly", hour: 17, weekdays: [5]
				)
			),
		]
	}
}
