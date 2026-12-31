package org.astravia.android.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.remote.DesktopSettingsClient
import org.astravia.android.domain.remote.IntegrationItem
import org.astravia.android.domain.remote.IntegrationKind
import org.astravia.android.domain.remote.KnowledgeSettings
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.remote.RemoteDeviceStatus
import org.astravia.android.domain.remote.RemoteModelOption
import org.astravia.android.domain.remote.SavedWebhook
import org.astravia.android.domain.remote.TaskNotifications
import org.astravia.android.domain.remote.WebhookNotification
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.remote.pairing.StoredDesktop
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod
import org.astravia.android.resources.Res
import org.astravia.android.resources.desktop_change_cancelled
import org.astravia.android.resources.desktop_change_conflict
import org.astravia.android.resources.desktop_integration_reachable
import org.astravia.android.ui.str
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DesktopOptionsFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun connected(advanced: Boolean = true) = MirrorState(
        ready = true, paired = true, desktop = StoredDesktop("key", "desk", "pair"),
        link = LinkSnapshot(
            LinkStatus.Online, peerOnline = true,
            desktop = RemoteDeviceStatus(
                "desk", null, emptyList(), false, 0, automations = true, knowledge = true,
                knowledgeSettings = advanced, automationNotifications = advanced, desktopIntegrations = advanced,
            ),
        ),
        automations = listOf(RemoteAutomationTask("job", "Report", updatedAt = 1)),
    )

    private fun node(tag: String) = rule.onNodeWithTag(tag)
    private fun click(tag: String) = node(tag).performScrollTo().performClick()
    private fun fill(tag: String, value: String) = node(tag).performScrollTo().performTextReplacement(value)
    private fun select(tag: String, option: String) {
        click(tag)
        click("$tag.$option")
    }

    private fun json(source: String) = Json.parseToJsonElement(source).jsonObject
    private fun status(value: String) = buildJsonObject { put("status", value) }
    private val JsonObject.action get() = getValue("action").jsonPrimitive.content

    @Test
    fun selectsAndProbesAKnowledgeModelThenReloadsAConflictBeforeSaving() {
        val model = RemoteModelOption("p/chat", "Chat", "p", listOf("high"), supportsImage = false)
        var settings = KnowledgeSettings("v1", false, 5, 3, "", "", listOf(model))
        val saves = mutableListOf<JsonObject>()
        var state by mutableStateOf(connected(advanced = false))
        fun reply(name: String) = buildJsonObject {
            put("status", name)
            put("settings", Json.encodeToJsonElement(settings))
        }
        val client = DesktopSettingsClient { method, payload ->
            assertEquals(RemoteRequestMethod.KnowledgeSettings, method)
            when (payload.action) {
                "get" -> reply("ready")
                "test" -> {
                    assertEquals(json("""{"action":"test","modelKey":"p/chat"}"""), payload)
                    json("""{"status":"tested","ok":true}""")
                }
                "save" -> {
                    saves += payload
                    if (saves.size == 1) {
                        settings = settings.copy(revision = "v2", enabled = true, intervalMinutes = 10, concurrency = 6)
                        status("conflict")
                    } else {
                        settings = settings.copy(revision = "v3", modelKey = model.key, reasoningLevel = "high")
                        reply("saved")
                    }
                }
                else -> error("Unexpected settings action")
            }
        }
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                KnowledgeBaseScreen(
                    workState = state, onRefresh = {}, onScan = {}, onCreateBase = {}, onDelete = { _, _, _ -> },
                    onListDir = { _, _ -> emptyList() }, onBatch = { error("Unrelated") }, onReadFile = { _, _, _ -> null },
                    onBack = {}, settings = client,
                )
            }
        }
        node("knowledge.settings").assertDoesNotExist()
        rule.runOnIdle { state = connected() }
        node("knowledge.settings").performClick()
        node("options.test").assertIsNotEnabled()
        click("knowledge.enabled")
        select("knowledge.interval", "10")
        select("knowledge.workers", "6")
        select("knowledge.model", "p/chat")
        select("knowledge.level", "high")
        click("options.test")
        node("options.result").assertTextContains(str(Res.string.desktop_integration_reachable))
        node("options.save").performClick()
        node("options.result").assertTextContains(str(Res.string.desktop_change_conflict))
        node("options.reload").performClick()
        node("knowledge.enabled").assertIsOn()
        select("knowledge.model", "p/chat")
        select("knowledge.level", "high")
        node("options.save").performClick()
        node("options.close").assertDoesNotExist()
        assertEquals(listOf("v1", "v2").map {
            json("""{"action":"save","revision":"$it","enabled":true,"intervalMinutes":10,"concurrency":6,"modelKey":"p/chat","reasoningLevel":"high"}""")
        }, saves)
        node("knowledge.settings").performClick()
        node("options.save").assertIsNotEnabled()
        node("knowledge.level").performScrollTo().assertTextContains("high")
    }

    @Test
    fun retriesTemplateAccessRemovesMissingDestinationsAndConfirmsTheTaskNotification() {
        var state by mutableStateOf(connected(advanced = false))
        var allowed = false
        var task = TaskNotifications("job", 1, false, WebhookNotification(listOf("gone"), "always", "Old"), listOf(
            SavedWebhook("off", "Disabled", false), SavedWebhook("ops", "Operations", true),
        ))
        val writes = mutableListOf<JsonObject>()
        val client = DesktopSettingsClient { method, args ->
            assertEquals(RemoteRequestMethod.AutomationNotifications, method)
            assertEquals("job", args.getValue("id").jsonPrimitive.content)
            if (!allowed) status("cancelled") else {
                if (args.action == "save") {
                    writes += args
                    task = task.copy(updatedAt = 2, notifyClaw = true, notification = WebhookNotification(listOf("ops"), "failure", "{{error}}"))
                }
                buildJsonObject {
                    put("status", if (args.action == "save") "saved" else "ready")
                    put("settings", Json.encodeToJsonElement(task))
                }
            }
        }
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                AutomationsScreen(
                    state = state, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }, onRunNow = { _, _ -> },
                    onCreate = { _, _ -> }, onDelete = {}, onPair = {}, settings = client,
                )
            }
        }
        node("auto.notify.job").assertDoesNotExist()
        rule.runOnIdle { state = connected() }
        node("auto.list").performScrollToNode(hasTestTag("auto.notify.job"))
        node("auto.notify.job").performClick()
        node("options.result").assertTextContains(str(Res.string.desktop_change_cancelled))
        node("notify.template").assertDoesNotExist()
        rule.runOnIdle { allowed = true }
        node("options.reload").performClick()
        click("notify.claw")
        node("notify.hook.off").assertIsNotEnabled()
        click("notify.hook.ops")
        node("options.save").assertIsNotEnabled()
        click("notify.remove.gone")
        select("notify.when", "failure")
        fill("notify.template", " ")
        node("options.save").assertIsNotEnabled()
        fill("notify.template", "{{error}}")
        node("options.save").performClick()
        node("options.close").assertDoesNotExist()
        assertEquals(json("""{"action":"save","id":"job","updatedAt":1,"notifyClaw":true,"notification":{"webhookIds":["ops"],"when":"failure","template":"{{error}}"}}"""), writes.single())
        node("auto.notify.job").performClick()
        node("notify.claw").assertIsOn()
        node("notify.hook.ops").assertIsOn()
        node("notify.template").performScrollTo().assertTextContains("{{error}}")
    }

    @Test
    fun requiresComputerApprovalThenRefreshesPluginsAndDiscoversEnabledMcpTools() {
        val plugin = IntegrationItem(IntegrationKind.Plugin, "demo", "Sample", false, false, true, true)
        val mcp = IntegrationItem(IntegrationKind.Mcp, "svc", "Service", true, true, true, true, type = "http")
        var state by mutableStateOf(connected(advanced = false))
        var enabled = false
        val actions = mutableListOf<JsonObject>()
        val client = DesktopSettingsClient { method, payload ->
            assertEquals(RemoteRequestMethod.DesktopIntegrations, method)
            if (payload.action != "list") actions += payload
            when (payload.action) {
                "list" -> buildJsonObject {
                    put("status", "ready")
                    put("revision", if (enabled) "v2" else "v1")
                    put("items", Json.encodeToJsonElement(listOf(plugin.copy(enabled = enabled), mcp)))
                }
                "installPlugin" -> status("cancelled")
                "setEnabled" -> {
                    enabled = true
                    status("changed")
                }
                "test" -> json("""{"status":"tested","ok":true,"toolCount":7}""")
                else -> error("Unexpected integration")
            }
        }
        rule.setContent { AstraviaTheme(ThemeMode.Light) { DesktopIntegrationsScreen(state, client, {}) } }
        node("integrations.add").assertDoesNotExist()
        rule.runOnIdle { state = connected() }
        node("integrations.add").performClick()
        node("options.result").assertTextContains(str(Res.string.desktop_change_cancelled))
        node("integration.demo.toggle").performClick()
        node("options.result").assertDoesNotExist()
        node("integrations.mcp").performClick()
        node("integration.svc.test").performClick()
        node("options.result").assertTextContains("7", substring = true)
        assertEquals(listOf(
            json("""{"action":"installPlugin","revision":"v1"}"""),
            json("""{"action":"setEnabled","revision":"v1","kind":"plugin","id":"demo","enabled":true}"""),
            json("""{"action":"test","kind":"mcp","id":"svc","revision":"v2"}"""),
        ), actions)
    }

    @Test
    fun addsAProviderAndSetsTheDefaultOnlyAfterTheComputerConfirms() {
        var provider: IntegrationItem? = null
        val changes = mutableListOf<JsonObject>()
        val client = DesktopSettingsClient { _, args ->
            if (args.action != "list") changes += args
            when (args.action) {
                "list" -> buildJsonObject {
                    put("status", "ready")
                    put("revision", "rev-" + changes.size)
                    put("items", Json.encodeToJsonElement(listOfNotNull(provider)))
                }
                "saveProvider" -> {
                    provider = IntegrationItem(IntegrationKind.Provider, "source", "Source", true, true, true, true,
                        type = "openai-responses", models = listOf("a", "b"))
                    status("changed")
                }
                "setDefault" -> {
                    provider = provider?.copy(defaultModel = "b")
                    status("changed")
                }
                else -> error("Unexpected provider action")
            }
        }
        rule.setContent { AstraviaTheme(ThemeMode.Light) { DesktopIntegrationsScreen(connected(), client, {}) } }
        click("integrations.provider")
        node("integrations.add").performClick()
        fill("integration.id", "source")
        fill("integration.name", "Source")
        select("integration.type", "openai-responses")
        fill("integration.url", "http://example.test")
        fill("integration.models", "a\nb")
        node("integration.save").assertIsNotEnabled()
        assertTrue(changes.isEmpty())
        fill("integration.url", "https://example.test")
        node("integration.save").performClick()
        node("integration.source").assertIsDisplayed()
        node("integration.source.model").performClick()
        click("integration.source.model.b")
        node("integration.source.default").assertIsEnabled().performClick()
        node("integration.source.default").assertIsNotEnabled()
        assertEquals(listOf(
            json("""{"action":"saveProvider","revision":"rev-0","create":true,"id":"source","name":"Source","api":"openai-responses","models":["a","b"],"url":"https://example.test"}"""),
            json("""{"action":"setDefault","revision":"rev-1","id":"source","model":"b"}"""),
        ), changes)
    }
}
