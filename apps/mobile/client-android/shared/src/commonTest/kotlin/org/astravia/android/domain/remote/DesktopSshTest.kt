package org.astravia.android.domain.remote

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopSshTest {
    private val host = SshHost("dev", "Dev", "team@example.test", 2222, "connected", 1, false)
    private val forward = SshForward("dev", 8080, 1080, source = "manual", status = "failed")
    private val catalog = SshCatalog("v1", listOf(host), listOf(forward))
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject

    @Test
    fun keepsLockedHostIdentityAndNeverSendsInvalidOrReadOnlyEdits() = runTest {
        val sent = mutableListOf<JsonObject>()
        var reply = json("""{"status":"changed"}""")
        val client = DesktopSettingsClient { method, payload ->
            assertEquals(RemoteRequestMethod.DesktopSsh, method)
            sent += payload
            reply
        }
        val locked = SshAction.SaveHost(host, label = "Development")
        val add = SshAction.SaveHost(label = "New", target = "user@new")
        val project = SshAction.Project(host, "/home/user/project", "App")
        val binding = SshAction.Forward(host, remote = "3000")
        for (action in listOf(
            locked.copy(target = "other"), locked.copy(port = ""), locked.copy(port = "2223"), SshAction.Remove(host),
            add.copy(target = "-bad"), add.copy(target = "two hosts"), add.copy(target = "a@b@c"),
            add.copy(port = "65536"), add.copy(label = "x\ny"), add.copy(label = "x".repeat(129)),
            project.copy(path = "relative"), project.copy(path = "/a/../b"), project.copy(path = "/a/./b"),
            binding.copy(remote = "0"), binding.copy(local = "-1"), binding.copy(remote = "65536"),
        )) assertEquals(SettingsReply.Failed, client.changeSsh(catalog, action))
        for (readOnly in listOf(forward.copy(source = "plugin"), forward.copy(status = "reconnecting"))) {
            val changed = catalog.copy(forwards = listOf(readOnly))
            assertNull(SshAction.ChangeForward(host, readOnly, true).payload(changed))
            assertNull(SshAction.ChangeForward(host, readOnly, false).payload(changed))
        }
        val active = forward.copy(status = "active")
        assertNull(SshAction.ChangeForward(host, active, true).payload(catalog.copy(forwards = listOf(active))))
        assertEquals(emptyList(), sent)
        suspend fun check(action: SshAction, expected: String) {
            assertEquals(SettingsReply.Changed, client.changeSsh(catalog, action))
            assertEquals(json(expected), sent.last())
        }
        check(locked, """{"action":"saveHost","hostId":"dev","revision":"v1","label":"Development","target":"team@example.test","port":2222}""")
        check(add, """{"action":"saveHost","revision":"v1","label":"New","target":"user@new"}""")
        check(project, """{"action":"addProject","hostId":"dev","revision":"v1","name":"App","remotePath":"/home/user/project"}""")
        check(binding, """{"action":"openForward","hostId":"dev","revision":"v1","remotePort":3000}""")
        check(SshAction.ChangeForward(host, forward, true), """{"action":"retryForward","hostId":"dev","revision":"v1","remotePort":8080}""")
        check(SshAction.ChangeForward(host, forward, false), """{"action":"closeForward","hostId":"dev","revision":"v1","remotePort":8080}""")
        assertEquals(SettingsReply.Failed, client.changeSsh(catalog, SshAction.Test(host)))
        reply = json("""{"status":"tested","ok":true}""")
        assertEquals(SettingsReply.Tested(true), client.changeSsh(catalog, SshAction.Test(host)))
        reply = json("""{"status":"duplicate"}""")
        assertEquals(SettingsReply.Duplicate, client.changeSsh(catalog, project))
        reply = json("""{"status":"cancelled"}""")
        assertEquals(SettingsReply.Cancelled, client.changeSsh(catalog, binding))
        val empty = host.copy(projectCount = 0)
        reply = json("""{"status":"inUse"}""")
        assertEquals(SettingsReply.InUse, client.changeSsh(SshCatalog("v2", listOf(empty), emptyList()), SshAction.Remove(empty)))
    }
}
