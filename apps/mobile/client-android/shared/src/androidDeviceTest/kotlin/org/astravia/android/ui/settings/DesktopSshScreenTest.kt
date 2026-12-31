package org.astravia.android.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.astravia.android.domain.remote.RemoteDeviceStatus
import org.astravia.android.domain.remote.SshForward
import org.astravia.android.domain.remote.SshHost
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.remote.pairing.StoredDesktop
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.resources.Res
import org.astravia.android.resources.desktop_change_cancelled
import org.astravia.android.resources.ssh_duplicate
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DesktopSshScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun connected(allowed: Boolean = true) = MirrorState(
        ready = true, paired = true, desktop = StoredDesktop("key", "desk", "pair"),
        link = LinkSnapshot(
            LinkStatus.Online, peerOnline = true,
            desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, desktopSsh = true, projectManagement = allowed),
        ),
    )
    private fun node(key: String) = rule.onNodeWithTag("ssh.$key")
    private fun fill(key: String, value: String) = node(key).performScrollTo().performTextReplacement(value)
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject
    private val host = SshHost("dev", "Server", "admin@dev", status = "connected", projectCount = 0, targetEditable = true)

    @Test
    fun createsAHostAndAddsAnAbsoluteProjectOnlyAfterApproval() {
        var state by mutableStateOf(connected(false))
        var saved: SshHost? = null
        var projectRefreshes = 0
        val changes = mutableListOf<JsonObject>()
        val client = DesktopSettingsClient { method, payload ->
            assertEquals(RemoteRequestMethod.DesktopSsh, method)
            when (payload.getValue("action").jsonPrimitive.content) {
                "list" -> buildJsonObject {
                    put("status", "ready")
                    put("revision", if (saved == null) "first" else "second")
                    put("hosts", Json.encodeToJsonElement(listOfNotNull(saved)))
                    put("forwards", Json.encodeToJsonElement(emptyList<SshForward>()))
                }
                "saveHost" -> {
                    changes += payload
                    if (changes.size == 1) json("""{"status":"cancelled"}""") else {
                        saved = host
                        json("""{"status":"changed"}""")
                    }
                }
                "addProject" -> {
                    changes += payload
                    if (changes.size == 3) json("""{"status":"duplicate"}""") else {
                        saved = host.copy(projectCount = 1, targetEditable = false)
                        json("""{"status":"changed"}""")
                    }
                }
                else -> error("Unexpected SSH action")
            }
        }
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) { DesktopSshScreen(state, client, { projectRefreshes++ }, {}) }
        }
        node("add").assertDoesNotExist()
        rule.runOnIdle { state = connected() }
        node("add").performClick()
        fill("label", "Server")
        fill("target", "-bad")
        node("save").assertIsNotEnabled()
        fill("target", "admin@dev")
        assertTrue(changes.isEmpty())
        node("save").performClick()
        rule.onNodeWithTag("options.result").assertTextContains(str(Res.string.desktop_change_cancelled))
        node("dev").assertDoesNotExist()
        node("save").performClick()
        node("dev").assertIsDisplayed()
        node("dev.project").performClick()
        fill("path", "/home/../dev")
        node("save").assertIsNotEnabled()
        fill("path", "/home/reports")
        node("save").performClick()
        rule.onNodeWithTag("options.result").assertTextContains(str(Res.string.ssh_duplicate))
        assertEquals(0, projectRefreshes)
        fill("path", "/home/dev")
        node("save").performClick()
        node("dev.remove").assertIsNotEnabled()
        node("dev.edit").performClick()
        node("target").assertIsNotEnabled()
        node("port").assertIsNotEnabled()
        node("cancel").performClick()
        assertEquals(1, projectRefreshes)
        assertEquals(json("""{"action":"saveHost","revision":"first","target":"admin@dev","label":"Server"}"""), changes[1])
        assertEquals(json("""{"action":"addProject","hostId":"dev","revision":"second","remotePath":"/home/dev"}"""), changes.last())
    }

    @Test
    fun showsAssignedPortsRetriesAFailedForwardAndLeavesPluginForwardsReadOnly() {
        var forward: SshForward? = null
        val plugin = SshForward("dev", 1234, 5678, source = "plugin", status = "active")
        val changes = mutableListOf<JsonObject>()
        val client = DesktopSettingsClient { _, payload ->
            val action = payload.getValue("action").jsonPrimitive.content
            if (action == "list") buildJsonObject {
                put("status", "ready")
                put("revision", "v" + changes.size)
                put("hosts", Json.encodeToJsonElement(listOf(host)))
                put("forwards", Json.encodeToJsonElement(listOfNotNull(forward, plugin)))
            } else {
                changes += payload
                when (action) {
                    "openForward" -> forward = SshForward("dev", 8080, 12345, source = "manual", status = "failed")
                    "retryForward" -> forward = forward?.copy(status = "active")
                    "closeForward" -> forward = null
                    else -> error("Unexpected SSH action")
                }
                json("""{"status":"changed"}""")
            }
        }
        rule.setContent { AstraviaTheme(ThemeMode.Light) { DesktopSshScreen(connected(), client, {}, {}) } }
        node("dev.1234").assertExists()
        node("dev.1234.close").assertDoesNotExist()
        node("dev.remove").assertIsNotEnabled()
        node("dev.forward").performClick()
        fill("remote", "8080")
        fill("local", "65536")
        node("save").assertIsNotEnabled()
        fill("local", "")
        node("save").performClick()
        node("dev.8080").assertTextContains("12345", substring = true)
        node("dev.8080.retry").performClick()
        node("dev.8080.retry").assertDoesNotExist()
        node("dev.8080.close").performClick()
        node("dev.8080").assertDoesNotExist()
        node("dev.1234").assertExists()
        assertEquals(listOf(
            json("""{"action":"openForward","revision":"v0","hostId":"dev","remotePort":8080}"""),
            json("""{"action":"retryForward","revision":"v1","hostId":"dev","remotePort":8080}"""),
            json("""{"action":"closeForward","revision":"v2","hostId":"dev","remotePort":8080}"""),
        ), changes)
    }
}
