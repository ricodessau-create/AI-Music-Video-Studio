package com.example.aivideostudio.horde

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Base64

class AiHordeClientTest {

    private val server = MockWebServer()
    private lateinit var client: AiHordeClient
    private val request = AiHordeImageRequest("wolf", 1024, 576, 7L, emptyList())

    @Before
    fun start() {
        server.start()
        client = AiHordeClient(
            baseUrl = server.url("/api/v2").toString(),
            pollIntervalMillis = 1L,
            timeoutMillis = 5_000L
        )
    }

    @After
    fun stop() = server.shutdown()

    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code).setBody(body)

    @Test
    fun submitsPollsAndReturnsTheImage() = runBlocking {
        val image = byteArrayOf(1, 2, 3, 4)
        server.enqueue(json(429, """{"message":"busy"}"""))
        server.enqueue(json(202, """{"id":"abc"}"""))
        server.enqueue(json(200, """{"done":false,"queue_position":3,"wait_time":9,"is_possible":true}"""))
        server.enqueue(json(200, """{"done":true}"""))
        server.enqueue(json(200, """{"generations":[{"img":"${Base64.getEncoder().encodeToString(image)}"}]}"""))

        assertArrayEquals(image, client.generateImage(request))

        server.takeRequest()
        val submit = server.takeRequest()
        assertEquals("/api/v2/generate/async", submit.path)
        assertEquals("0000000000", submit.getHeader("apikey"))
        assertTrue(submit.body.readUtf8().contains("\"seed\":\"7\""))
    }

    @Test
    fun impossibleRequestIsCancelled() = runBlocking {
        server.enqueue(json(202, """{"id":"abc"}"""))
        server.enqueue(json(200, """{"done":false,"is_possible":false}"""))
        server.enqueue(json(200, "{}"))

        try {
            client.generateImage(request)
            fail()
        } catch (expected: AiHordeException) {
        }

        server.takeRequest()
        server.takeRequest()
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test
    fun serverErrorMessageReachesTheUser() = runBlocking {
        server.enqueue(json(401, """{"message":"No user matching sent API Key"}"""))
        try {
            client.generateImage(request)
            fail()
        } catch (expected: AiHordeException) {
            assertTrue(expected.message!!.contains("No user matching"))
        }
    }
}
