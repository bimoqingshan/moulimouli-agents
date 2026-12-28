package org.astravia.android.domain.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudSseParserTest {
    @Test
    fun parsesContentAndReasoningDeltas() {
        val reasoningLine = """data: {"choices":[{"delta":{"reasoning_content":"step 1"}}]}"""
        val reasoning = CloudSseParser.parseOpenAiSseDataLine(reasoningLine)
        assertNotNull(reasoning)
        assertEquals("step 1", reasoning.reasoningDelta)
        assertEquals("", reasoning.contentDelta)

        val contentLine = """data: {"choices":[{"delta":{"content":"Hello "}}]}"""
        val content = CloudSseParser.parseOpenAiSseDataLine(contentLine)
        assertNotNull(content)
        assertEquals("Hello ", content.contentDelta)
    }

    @Test
    fun parsesDoneAndIgnoresNoise() {
        val done = CloudSseParser.parseOpenAiSseDataLine("data: [DONE]")
        assertNotNull(done)
        assertTrue(done.done)

        assertNull(CloudSseParser.parseOpenAiSseDataLine(""))
        assertNull(CloudSseParser.parseOpenAiSseDataLine(": keep-alive"))
        assertNull(CloudSseParser.parseOpenAiSseDataLine("event: message"))
        assertNull(CloudSseParser.parseOpenAiSseDataLine("data: {broken json"))
        assertNull(CloudSseParser.parseOpenAiSseDataLine("""data: {"choices":[{"delta":{}}]}"""))
    }
}
