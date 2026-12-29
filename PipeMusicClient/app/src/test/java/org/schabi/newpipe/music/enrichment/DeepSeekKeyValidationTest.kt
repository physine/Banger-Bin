package org.schabi.newpipe.music.enrichment

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class DeepSeekKeyValidationTest {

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

    private fun enqueue(code: Int, body: String = "{}") {
        server.enqueue(
            MockResponse.Builder()
                .code(code)
                .body(body)
                .addHeader("Content-Type", "application/json")
                .build()
        )
    }

    private fun endpoint(): String = server.url("/models").toString()

    @Test
    fun `key check uses the models endpoint with bearer auth and returns models`() = runBlocking {
        enqueue(
            200,
            """{"object":"list","data":[
                {"id":"deepseek-flash","object":"model","name":"DeepSeek-V4.1-Flash"},
                {"id":"deepseek-v4-pro","object":"model","name":"DeepSeek V4 Pro"}
            ]}"""
        )
        val result = DeepSeekKeyValidator.verify(
            apiKey = "sk-test",
            endpoint = endpoint(),
            http = OkHttpClient()
        )
        assertTrue(result is DeepSeekKeyCheckResult.Valid)
        val models = (result as DeepSeekKeyCheckResult.Valid).models
        assertEquals(listOf("deepseek-flash", "deepseek-v4-pro"), models.map { it.id })
        assertEquals("DeepSeek-V4.1-Flash", models.first().displayName)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/models", request.url.encodedPath)
        assertEquals("Bearer sk-test", request.headers["Authorization"])
    }

    @Test
    fun `a rejected key is invalid`() = runBlocking {
        listOf(401, 403).forEach { code ->
            enqueue(code)
            assertEquals(
                DeepSeekKeyCheckResult.Invalid,
                DeepSeekKeyValidator.verify("sk-bad", endpoint(), OkHttpClient())
            )
        }
    }

    @Test
    fun `server limitations and unknown statuses are unverified`() = runBlocking {
        enqueue(500)
        assertEquals(
            DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.SERVER),
            DeepSeekKeyValidator.verify("sk-test", endpoint(), OkHttpClient())
        )
        enqueue(429)
        assertEquals(
            DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.SERVER),
            DeepSeekKeyValidator.verify("sk-test", endpoint(), OkHttpClient())
        )
        enqueue(404)
        assertEquals(
            DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.UNEXPECTED),
            DeepSeekKeyValidator.verify("sk-test", endpoint(), OkHttpClient())
        )
    }

    @Test
    fun `network errors leave the key unverified`() = runBlocking {
        val dead = MockWebServer()
        dead.start()
        val url = dead.url("/models").toString()
        dead.close()
        val result = DeepSeekKeyValidator.verify(
            "sk-test",
            url,
            OkHttpClient.Builder()
                .connectTimeout(500, TimeUnit.MILLISECONDS)
                .readTimeout(500, TimeUnit.MILLISECONDS)
                .callTimeout(1, TimeUnit.SECONDS)
                .build()
        )
        assertEquals(
            DeepSeekKeyCheckResult.Unverified(DeepSeekKeyProblem.NETWORK),
            result
        )
    }

    @Test
    fun `blank keys are rejected without a network call`() = runBlocking {
        assertEquals(
            DeepSeekKeyCheckResult.Invalid,
            DeepSeekKeyValidator.verify(" ", endpoint(), OkHttpClient())
        )
    }

    @Test
    fun `model catalog parses names and ignores malformed entries`() {
        val models = DeepSeekModelCatalog.parseModels(
            """{"object":"list","data":[
                {"id":"deepseek-flash","name":"DeepSeek-V4.1-Flash"},
                {"id":"deepseek-v4-pro"},
                {"id":""},
                {"name":"missing id"}
            ]}"""
        )
        assertEquals(listOf("deepseek-flash", "deepseek-v4-pro"), models.map { it.id })
        assertEquals("deepseek-flash", models.first().id)
        assertTrue(models.first().label.contains("DeepSeek-V4.1-Flash"))
        assertTrue(models.last().label == "deepseek-v4-pro")
        assertTrue(DeepSeekModelCatalog.parseModels("not json").isEmpty())
    }

    @Test
    fun `model options use fetched models and always include the current choice`() {
        val fetched = listOf(
            DeepSeekModelInfo("deepseek-flash", "DeepSeek-V4.1-Flash"),
            DeepSeekModelInfo("deepseek-v4-pro", "DeepSeek V4 Pro")
        )
        val flashSelected = DeepSeekModelCatalog.merge("deepseek-flash", fetched)
        assertEquals(listOf("deepseek-flash", "deepseek-v4-pro", "deepseek-chat"), flashSelected.map { it.id })
        val withLegacy = DeepSeekModelCatalog.merge("deepseek-chat", fetched)
        assertEquals("deepseek-chat", withLegacy.first().id)
        assertEquals("DeepSeek Chat", withLegacy.first().displayName)
        assertEquals(listOf("deepseek-chat", "deepseek-flash", "deepseek-v4-pro"), withLegacy.map { it.id })
        assertEquals(DeepSeekModelCatalog.FALLBACK, DeepSeekModelCatalog.merge("", emptyList()))
    }
}
