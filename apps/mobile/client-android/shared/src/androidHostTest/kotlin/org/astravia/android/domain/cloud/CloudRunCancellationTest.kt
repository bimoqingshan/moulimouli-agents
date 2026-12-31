package org.astravia.android.domain.cloud

import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** The stop action must disconnect the pending HTTP request, not just ignore its eventual result. */
class CloudRunCancellationTest {
    @Test
    fun cancellingAPendingRunDisconnectsTheServerBeforeItReplies() = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 5000
            val received = CompletableDeferred<Unit>()
            val closed = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val input = socket.getInputStream().bufferedReader()
                    val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    assertTrue(headers.first().startsWith("POST /api/v1/cloud-workspaces/cws_a/files/main/run "))
                    val length = headers.first { it.startsWith("Content-Length:", ignoreCase = true) }
                        .substringAfter(':').trim().toInt()
                    repeat(length) { check(input.read() != -1) }
                    received.complete(Unit)
                    try {
                        input.read()
                    } catch (_: SocketException) {
                        -1
                    }
                }
            }
            val call = async {
                CloudApiClient().runWorkspaceScript("http://127.0.0.1:" + server.localPort, "test", "cws_a", "main", 2)
            }
            try {
                withTimeout(6000) { received.await() }
                call.cancelAndJoin()
                assertTrue(call.isCancelled)
                assertEquals(-1, closed.await())
            } finally {
                call.cancel()
                closed.cancel()
            }
        }
    }
}
