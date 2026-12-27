package com.example.aivideostudio.horde

import com.example.aivideostudio.comfyui.ComfyUiAddress
import com.example.aivideostudio.comfyui.ComfyUiAuth
import com.example.aivideostudio.comfyui.ComfyUiHistory
import com.example.aivideostudio.comfyui.ComfyUiPollResult
import com.example.aivideostudio.comfyui.VideoSize
import com.example.aivideostudio.comfyui.WorkflowParameterFiller
import com.example.aivideostudio.comfyui.WorkflowParameters
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ComfyUiTest {

    @Test
    fun onlyOutputsAreReadFromHistory() {
        val body = """{"p1":{"prompt":[1,"p1",{"2":{"inputs":{"type":"wan","filename":"x"}}}],
            "outputs":{"14":{"images":[{"filename":"a.mp4","subfolder":"video","type":"output"}],"animated":[true]}},
            "status":{"status_str":"success"}}}"""
        val result = ComfyUiHistory.parse(body, "p1") as ComfyUiPollResult.Success
        assertEquals("a.mp4", result.outputFileNames.single())
        assertEquals("video", result.outputSubfolder)
        assertEquals("output", result.outputType)
    }

    @Test
    fun errorsFailAtOnceAndUnknownStaysPending() {
        val body = """{"p1":{"outputs":{},"status":{"status_str":"error",
            "messages":[["execution_error",{"exception_message":"out of memory"}]]}}}"""
        val result = ComfyUiHistory.parse(body, "p1") as ComfyUiPollResult.Failure
        assertTrue(result.message.contains("out of memory"))
        assertTrue(ComfyUiHistory.parse("{}", "p1") is ComfyUiPollResult.Pending)
    }

    @Test
    fun builtInWorkflowsBecomeValidJson() {
        for (name in listOf("wan_vace_14b.json", "wan_vace_1_3b.json", "wan_vace_14b_quality.json", "wan_vace_1_3b_quality.json")) {
            val raw = File("src/main/assets/workflows/$name").readText()
            val (width, height) = VideoSize.forOutput(1920, 1080)
            val filled = WorkflowParameterFiller().fill(
                raw,
                WorkflowParameters("a \"wolf\"", "blurry", 5L, width, height, 4, 1f,
                    VideoSize.FRAMES, VideoSize.FPS, null, "ref.png")
            )
            assertFalse(filled.contains("{{"))
            Json.parseToJsonElement(filled)
        }
    }

    @Test
    fun addressIsNormalized() {
        assertEquals("http://38.0.0.1:31355", ComfyUiAddress.normalize(" 38.0.0.1:31355/ "))
        assertEquals("http://38.0.0.1:31355", ComfyUiAddress.normalize("http://38.0.0.1:31355/?workflow=x#y"))
        assertEquals("https://example.org/comfy", ComfyUiAddress.normalize("https://example.org/comfy/"))
        assertEquals("", ComfyUiAddress.normalize("   "))
    }

    @Test
    fun loginDataIsSentButNeverShown() {
        assertEquals("http://1.2.3.4:5", ComfyUiAddress.normalize("http://user:pw@1.2.3.4:5/"))
        assertEquals("abc", ComfyUiAddress.tokenFromLink("http://1.2.3.4:5/?a=1&token=abc#x"))
        assertEquals("", ComfyUiAddress.tokenFromLink("http://1.2.3.4:5/"))
        assertEquals("Bearer abc", ComfyUiAuth.header(" abc "))
        assertEquals("Basic dmFzdGFpOmdlaGVpbQ==", ComfyUiAuth.header("vastai:geheim"))
        assertEquals(null, ComfyUiAuth.header("  "))
        assertEquals("Bearer abcdef", ComfyUiAuth.header("abc\ndef\n"))
        assertEquals("Basic dmFzdGFpOmdlaGVpbQ==", ComfyUiAuth.header("vastai:ge\nheim\n"))
    }
}
