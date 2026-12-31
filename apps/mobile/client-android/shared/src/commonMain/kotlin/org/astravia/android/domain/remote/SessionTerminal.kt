package org.astravia.android.domain.remote

import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

enum class TerminalPhase { Idle, Opening, Running, Exited, Closing, CloseFailed, Closed, Cancelled, Failed, Busy }

data class TerminalState(
    val phase: TerminalPhase = TerminalPhase.Idle,
    val version: Long = 0,
    val text: String = "",
    val truncated: Boolean = false,
    val backend: String = "",
    val resizable: Boolean = false,
    val columns: Int = 80,
    val sending: Boolean = false,
)

/** One user-approved terminal. A new dialog always has a different id, even on the same session. */
class SessionTerminal internal constructor(
    private val scope: CoroutineScope,
    private val send: suspend (JsonObject) -> JsonElement?,
) {
    companion object {
        const val MAX_INPUT = 4096
        val widths = listOf(40, 80, 120)
    }

    private val id = UUID.randomUUID().toString()
    private val current = MutableStateFlow(TerminalState())
    val state = current.asStateFlow()
    private var polling: Job? = null

    fun open() {
        if (current.value.phase != TerminalPhase.Idle) return
        current.value = current.value.copy(phase = TerminalPhase.Opening)
        polling = scope.launch {
            receive(request("open") { put("cols", current.value.columns); put("rows", 24) })
            while (current.value.phase == TerminalPhase.Running) {
                delay(900)
                receive(request("read") { put("version", current.value.version) })
            }
        }
    }

    suspend fun write(data: String): Boolean {
        if (data.length !in 1..MAX_INPUT) return false
        return input("write") { put("data", data) }
    }

    suspend fun resize(columns: Int): Boolean {
        if (!current.value.resizable || columns !in widths) return false
        val accepted = input("resize") { put("cols", columns); put("rows", 24) }
        if (accepted) current.value = current.value.copy(columns = columns)
        return accepted
    }

    private suspend fun input(action: String, fields: JsonObjectBuilder.() -> Unit): Boolean {
        val before = current.value
        if (before.phase != TerminalPhase.Running || before.sending) return false
        current.value = before.copy(sending = true)
        return try {
            receive(request(action, fields))
        } finally {
            current.value = current.value.copy(sending = false)
        }
    }

    fun close() {
        when (current.value.phase) {
            TerminalPhase.Idle -> current.value = current.value.copy(phase = TerminalPhase.Closed)
            else -> finish(TerminalPhase.Closing)
        }
    }

    private fun finish(phase: TerminalPhase) {
        val before = current.value
        if (before.phase != TerminalPhase.Opening && before.phase != TerminalPhase.Running) return
        current.value = before.copy(phase = phase)
        polling?.cancel()
        // The dialog's scope is being cancelled. Release even a pending approval using the mirror's scope.
        if (phase == TerminalPhase.Closing || phase == TerminalPhase.Exited || phase == TerminalPhase.Failed) {
            scope.launch {
                val status = request("close")?.get("status")
                if (phase == TerminalPhase.Closing) {
                    val closed = status == JsonPrimitive("closed") || status == JsonPrimitive("cancelled")
                    current.value = current.value.copy(phase = if (closed) TerminalPhase.Closed else TerminalPhase.CloseFailed)
                }
            }
        }
    }

    private suspend fun request(action: String, fields: JsonObjectBuilder.() -> Unit = {}): JsonObject? {
        val payload = buildJsonObject {
            put("terminalId", id)
            put("action", action)
            fields()
        }
        return try {
            send(payload) as? JsonObject
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    private fun receive(reply: JsonObject?): Boolean {
        val before = current.value
        if (before.phase != TerminalPhase.Opening && before.phase != TerminalPhase.Running) return false
        fun stop(phase: TerminalPhase = TerminalPhase.Failed): Boolean {
            finish(phase)
            return false
        }
        if (reply == null) return stop()
        fun string(key: String) = (reply[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun primitive(key: String) = (reply[key] as? JsonPrimitive)?.takeUnless { it.isString }
        when (string("status")) {
            "cancelled" -> return stop(TerminalPhase.Cancelled)
            "closed" -> return stop(TerminalPhase.Closed)
            "busy" -> return stop(TerminalPhase.Busy)
            "ready" -> Unit
            else -> return stop()
        }
        val version = primitive("version")?.longOrNull?.takeIf { it >= 0 } ?: return stop()
        if (version < before.version) return true
        val exited = primitive("exited")?.booleanOrNull ?: return stop()
        current.value = before.copy(
            phase = TerminalPhase.Running,
            version = version,
            text = if ("text" in reply) string("text") ?: return stop() else before.text,
            backend = string("backend")?.takeIf { it in listOf("local", "ssh-helper", "ssh-tty") } ?: return stop(),
            truncated = primitive("truncated")?.booleanOrNull ?: return stop(),
            resizable = primitive("resize")?.booleanOrNull ?: return stop(),
        )
        if (exited) finish(TerminalPhase.Exited)
        return true
    }
}
