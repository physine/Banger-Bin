package org.schabi.newpipe.music.enrichment

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DeepSeekClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun input(id: String = "1") = DeepSeekTrackInput(
        id = id,
        rawTitle = "Song",
        uploader = "Uploader",
        durationSec = 180L,
        source = "YOUTUBE",
        descriptionSnippet = "",
        embeddedTags = DeepSeekEmbeddedTags()
    )

    private fun successBody(id: String = "1"): String {
        val result = JSONObject()
            .put("id", id)
            .put("title", "Song")
            .put("primaryArtist", "Artist")
            .put("featuredArtists", JSONArray())
            .put("album", JSONObject.NULL)
            .put("year", JSONObject.NULL)
            .put("genres", JSONArray().put("Pop"))
            .put("versionTags", JSONArray())
            .put("uploaderOrLabel", "Label")
            .put("confidence", 0.9)
        val content = JSONObject().put("results", JSONArray().put(result)).toString()
        return JSONObject()
            .put("model", "deepseek-chat")
            .put(
                "choices",
                JSONArray().put(
                    JSONObject().put(
                        "message",
                        JSONObject().put("content", content)
                    )
                )
            )
            .put("usage", JSONObject().put("total_tokens", 77))
            .toString()
    }

    private fun enqueue(code: Int, body: String = "{}", vararg headers: Pair<String, String>) {
        val builder = MockResponse.Builder()
            .code(code)
            .body(body)
            .addHeader("Content-Type", "application/json")
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        server.enqueue(builder.build())
    }

    private fun client(
        maxRetries: Int = 2,
        delays: MutableList<Long>? = null
    ) = DeepSeekClient(
        apiKey = "test-key",
        model = "deepseek-chat",
        endpoint = server.url("/chat/completions").toString(),
        maxRetries = maxRetries,
        retryDelay = { wait -> delays?.add(wait) }
    )

    @Test
    fun `request has the required model temperature response format and prompts`() = runBlocking {
        enqueue(200, successBody())
        val result = client().enrich(listOf(input()))
        assertEquals(1, result.results.size)
        assertEquals("1", result.results.first().id)
        assertEquals(77L, result.totalTokens)
        val request = server.takeRequest()
        assertEquals("/chat/completions", request.url.encodedPath)
        assertEquals("Bearer test-key", request.headers["Authorization"])
        val raw = request.body!!.utf8()
        val body = JSONObject(raw)
        assertEquals("deepseek-chat", body.getString("model"))
        assertEquals(0.1, body.getDouble("temperature"), 0.0001)
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
        val messages = body.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals(
            DeepSeekPrompt.SYSTEM_PROMPT,
            messages.getJSONObject(0).getString("content")
        )
        val user = messages.getJSONObject(1).getString("content")
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertTrue(user.contains("Canonical genre whitelist"))
        assertTrue(user.contains("\"rawTitle\":\"Song\""))
        assertFalse(raw.contains("test-key"))
        assertFalse(raw.contains("api_key"))
    }

    @Test
    fun `rate limit and server errors retry with exponential backoff`() = runBlocking {
        val delays = mutableListOf<Long>()
        enqueue(503)
        enqueue(429)
        enqueue(200, successBody())
        val result = client(maxRetries = 2, delays = delays).enrich(listOf(input()))
        assertEquals(1, result.results.size)
        assertEquals(listOf(1000L, 2000L), delays)
    }

    @Test
    fun `retry-after header is honored`() = runBlocking {
        val delays = mutableListOf<Long>()
        enqueue(429, "{}", "Retry-After" to "3")
        enqueue(200, successBody())
        client(maxRetries = 1, delays = delays).enrich(listOf(input()))
        assertEquals(listOf(3000L), delays)
    }

    @Test
    fun `a rejected key is permanent and not retried`() = runBlocking {
        val delays = mutableListOf<Long>()
        enqueue(401)
        try {
            client(maxRetries = 2, delays = delays).enrich(listOf(input()))
            fail("expected permanent exception")
        } catch (e: DeepSeekPermanentException) {
            assertEquals(401, e.statusCode)
            assertFalse(e.message.orEmpty().contains("test-key"))
        }
        assertTrue(delays.isEmpty())
    }

    @Test
    fun `network errors are retried and then reported as retryable`() = runBlocking {
        val delays = mutableListOf<Long>()
        val client = DeepSeekClient(
            apiKey = "test-key",
            model = "deepseek-chat",
            endpoint = "http://127.0.0.1:1/chat/completions",
            maxRetries = 1,
            retryDelay = { wait -> delays.add(wait) }
        )
        try {
            client.enrich(listOf(input()))
            fail("expected retryable exception")
        } catch (e: DeepSeekRetryableException) {
            assertTrue(e.message.orEmpty().contains("network"))
        }
        assertEquals(listOf(1000L), delays)
    }
}
