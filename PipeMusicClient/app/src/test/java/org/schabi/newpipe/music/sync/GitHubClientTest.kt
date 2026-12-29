package org.schabi.newpipe.music.sync

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GitHubClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: GitHubClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = GitHubClient("test-token", apiBase = server.url("/").toString().removeSuffix("/"))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(code: Int, body: String, vararg headers: Pair<String, String>) {
        val builder = MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json")
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        server.enqueue(builder.build())
    }

    private fun repoJson(push: Boolean = true, private: Boolean = true) =
        """{"name":"pipemusic-sync","owner":{"login":"alice"},"default_branch":"trunk",
           "private":$private,"permissions":{"admin":true,"push":$push,"pull":true}}"""

    @Test
    fun `requests carry the token, api version and json accept header`() = runBlocking {
        json(200, """{"login":"alice"}""")
        assertEquals("alice", client.currentUser())
        val request = server.takeRequest()
        assertEquals("/user", request.url.encodedPath)
        assertEquals("Bearer test-token", request.headers["Authorization"])
        assertEquals("application/vnd.github+json", request.headers["Accept"])
        assertEquals("2022-11-28", request.headers["X-GitHub-Api-Version"])
        assertEquals("Banger Bin", request.headers["User-Agent"])
    }

    @Test
    fun `a rejected token is reported as auth error without leaking the token`() = runBlocking {
        json(401, """{"message":"Bad credentials"}""")
        try {
            client.currentUser()
            fail()
        } catch (e: GitHubAuthException) {
            assertFalse(e.message!!.contains("test-token"))
            assertEquals(SyncErrorKind.TOKEN_INVALID, SyncErrorKind.of(e))
        }
    }

    @Test
    fun `rate limit, forbidden and server errors are told apart`() = runBlocking {
        json(403, """{"message":"API rate limit exceeded"}""", "x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "1700000000")
        try {
            client.currentUser(); fail()
        } catch (e: GitHubRateLimitException) {
            assertEquals(1_700_000_000_000L, e.resetAtMillis)
            assertEquals(SyncErrorKind.RATE_LIMITED, SyncErrorKind.of(e))
        }
        json(403, """{"message":"Resource not accessible by personal access token"}""", "x-ratelimit-remaining" to "4999")
        try {
            client.currentUser(); fail()
        } catch (e: GitHubPermissionException) {
            assertEquals(SyncErrorKind.NO_PERMISSION, SyncErrorKind.of(e))
        }
        json(502, "<html>bad gateway</html>")
        try {
            client.currentUser(); fail()
        } catch (e: GitHubException) {
            assertEquals(502, e.status)
            assertEquals(SyncErrorKind.SERVER, SyncErrorKind.of(e))
        }
    }

    @Test
    fun `repository lookup parses permissions and returns null when missing`() = runBlocking {
        json(200, repoJson(push = false, private = false))
        val repo = client.repository("alice", "pipemusic-sync")!!
        assertEquals("alice/pipemusic-sync", repo.fullName)
        assertEquals("trunk", repo.defaultBranch)
        assertFalse(repo.canPush)
        assertFalse(repo.isPrivate)
        assertEquals("/repos/alice/pipemusic-sync", server.takeRequest().url.encodedPath)

        json(404, """{"message":"Not Found"}""")
        assertNull(client.repository("alice", "nope"))
    }

    @Test
    fun `created repositories are private and initialised`() = runBlocking {
        json(201, repoJson())
        val repo = client.createRepository("pipemusic-sync", "desc")
        assertTrue(repo.canPush)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/user/repos", request.url.encodedPath)
        val body = JSONObject(request.body!!.utf8())
        assertEquals("pipemusic-sync", body.getString("name"))
        assertTrue(body.getBoolean("private"))
        assertTrue(body.getBoolean("auto_init"))
    }

    @Test
    fun `reading a file decodes wrapped base64 and keeps the sha`() = runBlocking {
        val content = "{\"hello\":\"世界\"}\n".repeat(40).toByteArray()
        val wrapped = content.toByteString().base64().chunked(60).joinToString("\n")
        json(200, JSONObject().put("type", "file").put("encoding", "base64").put("sha", "abc123").put("content", wrapped).toString())

        val file = client.readFile("alice", "repo", "pipemusic/library.json", "main")!!

        assertArrayEquals(content, file.content)
        assertEquals("abc123", file.version)
        val request = server.takeRequest()
        assertEquals("/repos/alice/repo/contents/pipemusic/library.json", request.url.encodedPath)
        assertEquals("main", request.url.queryParameter("ref"))
    }

    @Test
    fun `large files are read through the blob api`() = runBlocking {
        val content = ByteArray(1_500_000) { (it % 251).toByte() }
        json(200, """{"type":"file","encoding":"none","sha":"big","content":"","size":1500000}""")
        json(200, JSONObject().put("encoding", "base64").put("content", content.toByteString().base64()).toString())

        val file = client.readFile("alice", "repo", "pipemusic/library.json", null)!!

        assertArrayEquals(content, file.content)
        assertNull(server.takeRequest().url.queryParameter("ref"))
        assertEquals("/repos/alice/repo/git/blobs/big", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `missing files and empty repositories read as null`() = runBlocking {
        json(404, """{"message":"Not Found"}""")
        assertNull(client.readFile("alice", "repo", "a.json", "main"))
        json(404, """{"message":"This repository is empty."}""")
        assertNull(client.readFile("alice", "repo", "a.json", "main"))
    }

    @Test
    fun `a directory at the sync path is an error`() = runBlocking {
        json(200, """[{"type":"file","name":"x"}]""")
        try {
            client.readFile("alice", "repo", "pipemusic", "main")
            fail()
        } catch (e: java.io.IOException) {
        }
    }

    @Test
    fun `writing sends base64 content with sha and branch and returns the new sha`() = runBlocking {
        json(200, """{"content":{"sha":"new-sha"},"commit":{"sha":"c"}}""")
        val content = "data ✓".toByteArray()

        val sha = client.writeFile("alice", "repo", "pipemusic/library.json", "main", content, "old-sha", "msg")

        assertEquals("new-sha", sha)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        val body = JSONObject(request.body!!.utf8())
        assertArrayEquals(content, body.getString("content").decodeBase64()!!.toByteArray())
        assertEquals("old-sha", body.getString("sha"))
        assertEquals("main", body.getString("branch"))
        assertEquals("msg", body.getString("message"))
    }

    @Test
    fun `creating a file sends no sha`() = runBlocking {
        json(201, """{"content":{"sha":"first"}}""")
        assertEquals("first", client.writeFile("alice", "repo", "f.json", null, byteArrayOf(1), null, "m"))
        val body = JSONObject(server.takeRequest().body!!.utf8())
        assertFalse(body.has("sha"))
        assertFalse(body.has("branch"))
    }

    @Test
    fun `stale or missing sha is reported as conflict`() = runBlocking {
        json(409, """{"message":"pipemusic/library.json does not match abc"}""")
        try {
            client.writeFile("alice", "repo", "f.json", "main", byteArrayOf(1), "stale", "m"); fail()
        } catch (e: SyncConflictException) {
        }
        json(422, """{"message":"Invalid request.\n\n\"sha\" wasn't supplied."}""")
        try {
            client.writeFile("alice", "repo", "f.json", "main", byteArrayOf(1), null, "m"); fail()
        } catch (e: SyncConflictException) {
        }
        json(422, """{"message":"Validation Failed"}""")
        try {
            client.writeFile("alice", "repo", "f.json", "main", byteArrayOf(1), null, "m"); fail()
        } catch (e: GitHubException) {
            assertEquals(422, e.status)
        }
    }

    @Test
    fun `path segments are encoded`() = runBlocking {
        json(404, """{"message":"Not Found"}""")
        client.readFile("alice", "repo", "my folder/a#b.json", "feature/x")
        val request = server.takeRequest()
        assertEquals("/repos/alice/repo/contents/my%20folder/a%23b.json", request.url.encodedPath)
        assertEquals("feature/x", request.url.queryParameter("ref"))
    }

    @Test
    fun `repository references are parsed from names, owner names and links`() {
        assertEquals(GitHubRepoRef("alice", "pipemusic-sync"), GitHubRepoRef.parse(" pipemusic-sync ", "alice"))
        assertEquals(GitHubRepoRef("bob", "music.backup"), GitHubRepoRef.parse("bob/music.backup", "alice"))
        assertEquals(GitHubRepoRef("bob", "x"), GitHubRepoRef.parse("https://github.com/bob/x.git", "alice"))
        assertEquals(GitHubRepoRef("bob", "x"), GitHubRepoRef.parse("github.com/bob/x/", "alice"))
        // full-width dash and spaces from CJK keyboards
        assertEquals(GitHubRepoRef("alice", "pipemusic-sync"), GitHubRepoRef.parse("pipe music－sync", "alice"))
        assertEquals(GitHubRepoRef("bob", "x"), GitHubRepoRef.parse("ｂｏｂ／x", "alice"))
        assertEquals("ghp_abc", normalizeInput(" ghp_ａｂｃ\n"))
        assertNull(GitHubRepoRef.parse("", "alice"))
        assertNull(GitHubRepoRef.parse("a/b/c", "alice"))
        assertNull(GitHubRepoRef.parse("bad*name", "alice"))
        assertNull(GitHubRepoRef.parse("..", "alice"))
        assertNull(GitHubRepoRef.parse("-bad/x", "alice"))
    }

    @Test
    fun `remote store reads and writes the default path`() = runBlocking {
        val store = GitHubRemoteStore(client, "alice", "repo", "main")
        json(404, """{"message":"Not Found"}""")
        assertNull(store.read())
        json(201, """{"content":{"sha":"s1"}}""")
        assertEquals("s1", store.write("x".toByteArray(), null))
        assertEquals("/repos/alice/repo/contents/pipemusic/library.json", server.takeRequest().url.encodedPath)
        val put = server.takeRequest()
        assertEquals(GitHubRemoteStore.COMMIT_MESSAGE, JSONObject(put.body!!.utf8()).getString("message"))
    }
}
