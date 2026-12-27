package com.example.aivideostudio.storyboard

import com.example.aivideostudio.comfyui.LipSync
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LipSyncTest {
    @Test
    fun onlySingingScenes() {
        assertTrue(LipSync.isSinging("Close-up of Freja singing into the storm"))
        assertTrue(LipSync.isSinging("Freja sings"))
        assertFalse(LipSync.isSinging("Wide shot of a single raven rising"))
    }

    @Test
    fun everyLinkPointsToAnExistingNode() {
        val graph = Json.parseToJsonElement(
            LipSync.workflow("p", "face.png", "song.mp3", 12.0, 832, 480, 81, 7L)
        ).jsonObject
        graph.values.forEach { node ->
            node.jsonObject["inputs"]!!.jsonObject.values
                .filterIsInstance<kotlinx.serialization.json.JsonArray>()
                .forEach { assertTrue(it.jsonArray[0].jsonPrimitive.content in graph) }
        }
        assertEquals("12.0", graph["part"]!!.jsonObject["inputs"]!!.jsonObject["start_index"]!!.jsonPrimitive.content)
    }
}
