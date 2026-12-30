package org.astravia.android.domain.work

import kotlin.io.encoding.Base64
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.link.LinkChannel

internal class DesktopUpdateRequired : Exception()

/** A continuation is valid only on the same target and after the acknowledged offset. */
internal object RemoteUpload {
    suspend fun send(
        data: ByteArray,
        fields: JsonObject,
        chunked: Boolean,
        channel: () -> LinkChannel?,
        request: suspend (JsonObject) -> JsonElement?,
    ): JsonElement? {
        require(data.isNotEmpty() && data.size <= RemoteFileReader.MAX_FILE_BYTES)
        fun limit() = RemoteFileReader.chunkBytes(channel()) ?: RemoteApi.MAX_UPLOAD_BYTES
        val singleLimit = if (chunked) limit() else RemoteApi.MAX_UPLOAD_BYTES
        if (data.size <= singleLimit) return request(JsonObject(fields + ("data" to JsonPrimitive(Base64.encode(data)))))
        if (!chunked) throw DesktopUpdateRequired()
        fun payload(chunk: JsonObject) = JsonObject(fields + ("chunk" to chunk))
        var offset = 0
        var transfer: String? = null
        try {
            while (offset < data.size) {
                currentCoroutineContext().ensureActive()
                val end = minOf(offset + limit(), data.size)
                val chunk =
                    buildJsonObject {
                        put("offset", offset)
                        put("total", data.size)
                        put("data", Base64.encode(data, offset, end))
                        transfer?.let { put("transferId", it) }
                    }
                val response = request(payload(chunk))
                if (end == data.size) return response
                val receipt = response as? JsonObject
                val id = (receipt?.get("transferId") as? JsonPrimitive)?.takeIf { it.isString }?.content
                val next = receipt?.get("nextOffset") as? JsonPrimitive
                check(!id.isNullOrEmpty() && (transfer == null || transfer == id) && next?.intOrNull == end && !next.isString)
                transfer = id
                offset = end
            }
            error("Missing upload receipt")
        } catch (error: Throwable) {
            transfer?.let { id ->
                runCatching { request(payload(buildJsonObject { put("transferId", id); put("cancel", true) })) }
            }
            throw error
        }
    }
}
