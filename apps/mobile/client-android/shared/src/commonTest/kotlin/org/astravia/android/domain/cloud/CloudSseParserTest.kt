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

    @Test
    fun parsesCloudAgentSseEvents() {
        val thinking = CloudSseParser.parseCloudAgentSseEvent("thinking", """data: {"delta":"plan"}""")
        assertEquals(CloudAgentEvent.Thinking("plan"), thinking)

        val progress = CloudSseParser.parseCloudAgentSseEvent("tool_progress", """data: {"id":"t1","name":"generate_video","status":"running","progress":0.5,"task_id":"vt1","detail":"rendering"}""")
        assertEquals(CloudAgentEvent.ToolProgress("t1", "generate_video", "running", 0.5, "vt1", "rendering"), progress)

        val artifact = CloudSseParser.parseCloudAgentSseEvent("artifact", """data: {"kind":"pptx","name":"presentation.pptx","mime_type":"application/vnd.openxmlformats-officedocument.presentationml.presentation","asset_id":"s1","preview_asset_id":"p1","preview_url":"https://api.example.com/p1","title":"Q4 Deck","status":"succeeded","page_count":8,"size_bytes":42000}""")
        assertTrue(artifact is CloudAgentEvent.Artifact)
        assertEquals("pptx", artifact.attachment.kind)
        assertEquals("s1", artifact.attachment.assetId)
        assertEquals("p1", artifact.attachment.previewAssetId)
        assertEquals(8, artifact.attachment.pageCount)
        assertEquals(42000L, artifact.attachment.sizeBytes)
        assertEquals("Q4 Deck", artifact.attachment.title)
    }
}
