package org.astravia.android.domain.remote

import java.util.TimeZone
import org.astravia.android.domain.work.AutomationDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class RemoteAutomationsAndMemoryTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun preservesTheCalendarDayAcrossUtcAndRejectsTheSpringTimeGap() {
        val asia = TimeZone.getTimeZone("Asia/Shanghai")
        val eveningUtc = 17 * 3_600_000L
        val date = AutomationDate.from(eveningUtc, asia)
        assertEquals(86_400_000L, date.dayUtc)
        assertEquals(1, date.hour)
        assertEquals(eveningUtc, date.instant(asia))
        val pacific = TimeZone.getTimeZone("America/Los_Angeles")
        // March 8, 2026 at 02:30 jumps to 03:30 in this zone.
        assertNull(AutomationDate(1_772_928_000_000L, 2, 30).instant(pacific))
    }

    @Test
    fun readsDeviceStatusFlagsForAutomationsAndMemory() {
        val raw =
            json.parseToJsonElement(
                """
                {
                  "deviceName": "Studio Mac",
                  "lanEndpoints": [],
                  "relayEnabled": true,
                  "runningSessionCount": 2,
                  "automations": true,
                  "memory": true
                }
                """.trimIndent(),
            )
        val status = RemoteApi.readDeviceStatus(raw)
        assertNotNull(status)
        assertTrue(status.automations)
        assertTrue(status.memory)
    }

    @Test
    fun readsAutomationTasksAndSerializesCreatePayload() {
        val raw =
            json.parseToJsonElement(
                """
                {
                  "tasks": [
                    {
                      "id": "t-1",
                      "name": "Morning Digest",
                      "prompt": "Summarize updates",
                      "enabled": true,
                      "scheduleKind": "daily",
                      "scheduleSummary": "Daily 09:00",
                      "projectCwd": "/work",
                      "projectName": "Work",
                      "running": false,
                      "lastStatus": "success"
                    },
                    { "missingId": true }
                  ]
                }
                """.trimIndent(),
            )
        val tasks = checkNotNull(RemoteApi.readAutomationTasks(raw))
        assertEquals(1, tasks.size)
        assertEquals("Morning Digest", tasks.first().name)
        assertTrue(tasks.first().enabled)
        assertEquals("success", tasks.first().lastStatus)

        val payload =
            RemoteAutomationCreateRequest(
                name = "Weekly Review",
                prompt = "Draft notes",
                scheduleKind = "weekly",
                hour = 10,
                minute = 30,
                weekdays = listOf(1, 5),
            ).toJson()
        assertEquals("weekly", payload["scheduleKind"]?.toString()?.trim('"'))
        assertNotNull(payload["weekdays"])
    }

    @Test
    fun readsMemorySnapshotSafely() {
        val raw =
            json.parseToJsonElement(
                """
                {
                  "user": { "content": "Prefer Chinese", "exists": true, "label": "MEMORY.md" },
                  "project": { "content": "", "exists": false, "label": "my-app" }
                }
                """.trimIndent(),
            )
        val snapshot = RemoteApi.readMemorySnapshot(raw)
        assertNotNull(snapshot)
        assertTrue(snapshot.user.exists)
        assertEquals("Prefer Chinese", snapshot.user.content)
        assertNotNull(snapshot.project)
        assertFalse(snapshot.project.exists)

        assertNull(RemoteApi.readMemorySnapshot(json.parseToJsonElement("{}").jsonObject))
    }
}
