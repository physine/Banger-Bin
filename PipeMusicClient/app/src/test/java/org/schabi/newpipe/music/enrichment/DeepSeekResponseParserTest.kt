package org.schabi.newpipe.music.enrichment

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DeepSeekResponseParserTest {

    private fun input(id: String) = DeepSeekTrackInput(
        id = id,
        rawTitle = "Song $id",
        uploader = "Uploader",
        durationSec = 180L,
        source = "YOUTUBE",
        descriptionSnippet = "",
        embeddedTags = DeepSeekEmbeddedTags()
    )

    private fun envelope(content: String, tokens: Long? = 123L): String {
        val root = JSONObject()
            .put("model", "deepseek-chat")
            .put(
                "choices",
                JSONArray().put(
                    JSONObject().put(
                        "message",
                        JSONObject().put("role", "assistant").put("content", content)
                    )
                )
            )
        if (tokens != null) {
            root.put("usage", JSONObject().put("total_tokens", tokens))
        }
        return root.toString()
    }

    private fun resultJson(id: String, title: String = "Song"): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("primaryArtist", "Artist")
        .put("featuredArtists", JSONArray())
        .put("album", JSONObject.NULL)
        .put("year", JSONObject.NULL)
        .put("genres", JSONArray().put("Pop"))
        .put("versionTags", JSONArray())
        .put("uploaderOrLabel", "Label")
        .put("confidence", 0.9)

    @Test
    fun `parses nested chat completions content and usage`() {
        val content = JSONObject()
            .put("results", JSONArray().put(resultJson("1")).put(resultJson("999")))
            .toString()
        val parsed = DeepSeekResponseParser.parseApiResponse(
            envelope(content, 1234L),
            listOf(input("1"))
        )
        assertEquals(1, parsed.results.size)
        assertEquals("1", parsed.results.first().id)
        assertEquals(1234L, parsed.totalTokens)
        assertEquals("deepseek-chat", parsed.modelUsed)
    }

    @Test
    fun `code fenced model content is tolerated`() {
        val content = "```json\n" +
            JSONObject().put("results", JSONArray().put(resultJson("1"))).toString() +
            "\n```"
        val parsed = DeepSeekResponseParser.parseApiResponse(
            envelope(content),
            listOf(input("1"))
        )
        assertEquals(1, parsed.results.size)
    }

    @Test
    fun `missing usage is estimated locally`() {
        val content = JSONObject()
            .put("results", JSONArray().put(resultJson("1")))
            .toString()
        val parsed = DeepSeekResponseParser.parseApiResponse(
            envelope(content, tokens = null),
            listOf(input("1"))
        )
        assertTrue(parsed.totalTokens > 0L)
    }

    @Test
    fun `results with no requested ids are rejected`() {
        val content = JSONObject()
            .put("results", JSONArray().put(resultJson("999")))
            .toString()
        try {
            DeepSeekResponseParser.parseApiResponse(envelope(content), listOf(input("1")))
            fail("expected protocol exception")
        } catch (e: DeepSeekProtocolException) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun `malformed envelopes are rejected`() {
        listOf(
            "not json",
            JSONObject().put("choices", JSONArray()).toString(),
            envelope("not json"),
            envelope(JSONObject().put("results", JSONArray()).toString())
        ).forEach { body ->
            try {
                DeepSeekResponseParser.parseApiResponse(body, listOf(input("1")))
                fail("expected protocol exception for $body")
            } catch (e: DeepSeekProtocolException) {
                assertNotNull(e.message)
            }
        }
    }
}
