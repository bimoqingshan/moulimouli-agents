package org.astravia.android.domain.work

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.link.LinkChannel

class RemoteUploadTest {
    private val fields = buildJsonObject { put("name", "paper.pdf") }

    @Test
    fun aLargeFileRequiresSupportAndCanSwitchChannelsAfterTheFirstReceipt() = runTest {
        val data = ByteArray(RemoteApi.MAX_UPLOAD_BYTES + 50) { it.toByte() }
        assertFailsWith<DesktopUpdateRequired> {
            RemoteUpload.send(data, fields, false, { LinkChannel.Lan }) { error("old desktop cannot receive this") }
        }
        var channel = LinkChannel.Lan
        val bytes = java.io.ByteArrayOutputStream()
        val complete = buildJsonObject { put("uploadId", "ready") }
        val response = RemoteUpload.send(data, fields, true, { channel }) { body ->
            assertEquals(fields["name"], body["name"])
            assertFalse("data" in body)
            val chunk = body.getValue("chunk").jsonObject
            assertEquals(bytes.size(), chunk.getValue("offset").jsonPrimitive.int)
            assertEquals(data.size, chunk.getValue("total").jsonPrimitive.int)
            val part = Base64.decode(chunk.getValue("data").jsonPrimitive.content)
            if (bytes.size() == 0) {
                assertEquals(RemoteApi.MAX_UPLOAD_BYTES, part.size)
                assertFalse("transferId" in chunk)
            } else {
                assertEquals(JsonPrimitive("id"), chunk["transferId"])
                assertTrue(part.size <= 128 * 1024)
            }
            bytes.write(part)
            channel = LinkChannel.P2p
            if (bytes.size() == data.size) complete else buildJsonObject {
                put("transferId", "id")
                put("nextOffset", bytes.size())
            }
        }
        assertEquals(complete, response)
        assertContentEquals(data, bytes.toByteArray())
    }

    @Test
    fun repeatedOffsetCancelsOnlyTheOriginalTransfer() = runTest {
        val frames = mutableListOf<JsonObject>()
        assertFailsWith<IllegalStateException> {
            RemoteUpload.send(ByteArray(300_000), fields, true, { LinkChannel.P2p }) { body ->
                frames.add(body.getValue("chunk").jsonObject)
                buildJsonObject { put("transferId", "id"); put("nextOffset", 128 * 1024) }
            }
        }
        assertEquals(3, frames.size)
        assertEquals(JsonPrimitive("id"), frames.last()["transferId"])
        assertEquals(JsonPrimitive(true), frames.last()["cancel"])
    }
}
