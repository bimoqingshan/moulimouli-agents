package org.astravia.android.domain.remote

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopSettingsClientTest {
    private fun json(source: String) = Json.parseToJsonElement(source).jsonObject

    @Test
    fun checksSelectedModelAndRejectsWrongSaveOrProbeReceipts() = runTest {
        val model = RemoteModelOption("p/chat", "Chat", "p", listOf("high"), supportsImage = false)
        val base = KnowledgeSettings("v1", true, 5, 2, "", "", listOf(model))
        val next = base.copy(modelKey = model.key, reasoningLevel = "high", intervalMinutes = 0, concurrency = 8)
        val sent = mutableListOf<JsonObject>()
        var response = json("""{"status":"tested","ok":"true"}""")
        val client = DesktopSettingsClient { method, args ->
            assertEquals(RemoteRequestMethod.KnowledgeSettings, method)
            sent += args
            response
        }
        assertEquals(SettingsReply.Failed, client.testKnowledge(""))
        assertEquals(SettingsReply.Failed, client.knowledge(next.copy(reasoningLevel = "low")))
        assertEquals(SettingsReply.Failed, client.knowledge(next.copy(intervalMinutes = 4)))
        assertEquals(SettingsReply.Failed, client.knowledge(next.copy(concurrency = 5)))
        assertTrue(sent.isEmpty())
        assertEquals(SettingsReply.Failed, client.testKnowledge(model.key))
        assertEquals(json("""{"action":"test","modelKey":"p/chat"}"""), sent.single())
        response = json("""{"status":"tested","ok":false}""")
        assertEquals(SettingsReply.Tested(false), client.testKnowledge(model.key))
        assertEquals(SettingsReply.Failed, client.knowledge(next))
        assertEquals(json("""{"action":"save","revision":"v1","enabled":true,"modelKey":"p/chat","reasoningLevel":"high","intervalMinutes":0,"concurrency":8}"""), sent.last())
        fun saved(settings: KnowledgeSettings) = buildJsonObject {
            put("status", "saved")
            put("settings", Json.encodeToJsonElement(settings))
        }
        response = saved(base)
        assertEquals(SettingsReply.Failed, client.knowledge(next))
        val confirmed = next.copy(revision = "v2")
        response = saved(confirmed)
        assertEquals(SettingsReply.Loaded(confirmed), client.knowledge(next))
    }

    @Test
    fun preservesDisabledDestinationsButRejectsNewDisabledOrMissingWebhooksAndUnconfirmedResults() = runTest {
        val original = WebhookNotification(listOf("off", "gone"), "always", "{{name}}")
        val task = TaskNotifications("job", 4, false, original, listOf(
            SavedWebhook("off", "Existing", false), SavedWebhook("other", "Other", false), SavedWebhook("on", "Enabled", true),
        ))
        val sent = mutableListOf<JsonObject>()
        var result = task
        val client = DesktopSettingsClient { method, args ->
            assertEquals(RemoteRequestMethod.AutomationNotifications, method)
            sent += args
            buildJsonObject {
                put("status", "saved")
                put("settings", Json.encodeToJsonElement(result))
            }
        }
        val next = WebhookNotification(listOf("off", "on"), "failure", "{{error}}")
        for (bad in listOf(original, next.copy(webhookIds = listOf("other")), next.copy(template = " "),
            next.copy(template = "🦉".repeat(4097)), next.copy(webhookIds = listOf("on", "on")))) {
            assertEquals(SettingsReply.Failed, client.saveNotifications(task, true, bad))
        }
        assertTrue(sent.isEmpty())
        result = task.copy(id = "unrelated", updatedAt = 5, notifyClaw = true, notification = next)
        assertEquals(SettingsReply.Failed, client.saveNotifications(task, true, next))
        result = result.copy(id = "job")
        assertEquals(SettingsReply.Loaded(result), client.saveNotifications(task, true, next))
        assertEquals(json("""{"action":"save","id":"job","updatedAt":4,"notifyClaw":true,"notification":{"webhookIds":["off","on"],"when":"failure","template":"{{error}}"}}"""), sent.last())
        val previous = result
        result = result.copy(updatedAt = 6, notification = null)
        assertEquals(SettingsReply.Loaded(result), client.saveNotifications(previous, true, null))
        assertEquals(JsonNull, sent.last()["notification"])
    }

    @Test
    fun enforcesIntegrationEditRulesAndSendsOnlyExplicitChanges() = runTest {
        val plugin = IntegrationItem(IntegrationKind.Plugin, "pkg", "Pkg", false, false, false, false)
        val server = IntegrationItem(IntegrationKind.Mcp, "srv", "Server", false, true, true, true, type = "sse")
        val provider = IntegrationItem(IntegrationKind.Provider, "src", "Source", true, true, true, true,
            type = "openai-responses", models = listOf("a/b"), urlEditable = true)
        val catalog = IntegrationCatalog("r", listOf(plugin, server, provider))
        val sent = mutableListOf<JsonObject>()
        var receipt = json("""{"status":"changed"}""")
        val client = DesktopSettingsClient { method, args ->
            assertEquals(RemoteRequestMethod.DesktopIntegrations, method)
            sent += args
            receipt
        }
        val edit = IntegrationDraft(server.kind, server, timeout = "100")
        val create = IntegrationDraft(IntegrationKind.Provider, id = "one", name = "One", url = "https://example.test/api", models = "a/b\nc")
        for (invalid in listOf(
            create.copy(id = "constructor"), create.copy(id = "Already"), create.copy(id = "src"), create.copy(id = "x".repeat(65)),
            create.copy(url = ""), create.copy(url = "http://example.test"), create.copy(url = "https://user@example.test"),
            create.copy(url = "https://example.test?a"), create.copy(url = "https://example.test#b"),
            create.copy(models = "a\n a"), create.copy(models = "a b"), create.copy(models = " "), create.copy(name = " "),
            edit.copy(id = "renamed"), edit.copy(type = "http"), edit.copy(timeout = "0"), edit.copy(timeout = "300001"),
            edit.copy(url = "https://example.test"),
        )) {
            assertEquals(SettingsReply.Failed, client.changeIntegration(catalog, IntegrationAction.Save(invalid)))
        }
        assertNull(IntegrationAction.Remove(plugin).payload(catalog))
        assertNull(IntegrationAction.Toggle(plugin).payload(catalog))
        assertNull(IntegrationAction.Test(server).payload(catalog))
        assertNull(IntegrationAction.Default(provider, "missing").payload(catalog))
        assertFalse(provider.copy(type = "unsupported").canEdit)
        assertTrue(sent.isEmpty())
        suspend fun send(action: IntegrationAction, expected: String) {
            assertEquals(SettingsReply.Changed, client.changeIntegration(catalog, action))
            assertEquals(json(expected), sent.last())
        }
        send(IntegrationAction.Save(edit), """{"action":"saveMcp","revision":"r","id":"srv","create":false,"type":"sse","startupTimeout":100}""")
        send(IntegrationAction.Save(create), """{"action":"saveProvider","revision":"r","id":"one","name":"One","create":true,"api":"openai-completions","url":"https://example.test/api","models":["a/b","c"]}""")
        send(IntegrationAction.Default(provider, "a/b"), """{"action":"setDefault","revision":"r","id":"src","model":"a/b"}""")
        send(IntegrationAction.Configure(provider.kind, provider), """{"action":"configure","kind":"provider","id":"src"}""")
        send(IntegrationAction.InstallPlugin, """{"action":"installPlugin","revision":"r"}""")
        send(IntegrationAction.Toggle(server), """{"action":"setEnabled","revision":"r","kind":"mcp","id":"srv","enabled":true}""")
        send(IntegrationAction.Remove(server), """{"action":"remove","revision":"r","kind":"mcp","id":"srv"}""")
        receipt = json("""{"status":"conflict"}""")
        assertEquals(SettingsReply.Conflict, client.changeIntegration(catalog, IntegrationAction.Save(edit)))
        receipt = json("""{"status":"tested","ok":true}""")
        assertEquals(SettingsReply.Failed, client.changeIntegration(catalog, IntegrationAction.Remove(server)))
        assertEquals(SettingsReply.Tested(true), client.changeIntegration(catalog, IntegrationAction.Test(plugin)))
        assertEquals(JsonPrimitive("test"), sent.last()["action"])
    }
}
