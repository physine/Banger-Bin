package org.schabi.newpipe.music.sync

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * End-to-end tests against the real GitHub API. They only run when a token is provided:
 *
 *     PIPEMUSIC_GITHUB_TEST_TOKEN=ghp_... ./gradlew :app:testDebugUnitTest --tests "*GitHubLiveSyncTest"
 *
 * The token needs the `repo` scope. A private repository named [REPO] is created on first use
 * and every test works in its own folder, which is deleted afterwards.
 */
class GitHubLiveSyncTest {

    private val token: String? = System.getenv("PIPEMUSIC_GITHUB_TEST_TOKEN")
        ?: System.getProperty("pipemusic.github.testToken")
    private lateinit var client: GitHubClient
    private lateinit var owner: String
    private lateinit var branch: String
    private val run = "run-" + System.currentTimeMillis() + "-" + (1000..9999).random()
    private val createdPaths = LinkedHashSet<String>()

    @Before
    fun setUp() = runBlocking {
        assumeTrue("PIPEMUSIC_GITHUB_TEST_TOKEN not set", !token.isNullOrBlank())
        client = GitHubClient(token!!)
        owner = client.currentUser()
        val repo = client.repository(owner, REPO) ?: client.createRepository(REPO, "PipeMusic sync tests")
        assertTrue(repo.canPush)
        assertTrue("test repository must be private", repo.isPrivate)
        branch = repo.defaultBranch
    }

    @After
    fun tearDown() = runBlocking {
        if (token.isNullOrBlank()) {
            return@runBlocking
        }
        createdPaths.forEach { path -> runCatching { deleteFile(path) } }
    }

    private fun path(name: String) = "tests/$run/$name".also { createdPaths.add(it) }

    private fun store(path: String) = GitHubRemoteStore(client, owner, REPO, branch, path)

    @Test
    fun `token identifies the user and unknown repositories read as missing`() = runBlocking {
        assertTrue(owner.isNotBlank())
        assertNull(client.repository(owner, "pipemusic-does-not-exist-$run"))
    }

    @Test
    fun `invalid token is rejected`() = runBlocking {
        try {
            GitHubClient("ghp_invalidinvalidinvalidinvalidinvalid00").currentUser()
            fail("expected auth failure")
        } catch (e: GitHubAuthException) {
            assertEquals(SyncErrorKind.TOKEN_INVALID, SyncErrorKind.of(e))
        }
    }

    @Test
    fun `two devices sync additions, removals, renames and deletions through GitHub`() = runBlocking {
        val remote = store(path("library.json"))
        assertNull(remote.read())

        val phone = Device(
            remote,
            library(
                playlist("p", "Road trip 🚗", "a", "b", "c"),
                playlist("q", "Lo-fi", "x"),
                favorites = listOf("a")
            )
        )
        assertTrue(phone.sync().uploaded)

        val tablet = Device(remote)
        val first = tablet.sync()
        assertTrue(first.changedLocal)
        assertTrue(tablet.library.sameContent(phone.library))

        phone.edit { it.addTo("p", "phone").removeFrom("p", "a").copy(favorites = listOf(track("a"), track("phone"))) }
        tablet.edit { it.addTo("p", "tablet").rename("p", "Road trip").without("q") }

        phone.sync()
        tablet.sync()
        phone.sync()

        val stored = SyncCodec.decode(remote.read()!!.content)
        assertEquals(listOf("b", "c", "tablet", "phone"), stored.ids("p"))
        assertEquals("Road trip", stored.playlists.single().name)
        assertNull(stored.ids("q"))
        assertEquals(setOf("a", "phone"), stored.favoriteIds())
        assertTrue(phone.library.sameContent(stored))
        assertTrue(tablet.library.sameContent(stored))

        // A sync without changes does not create a commit.
        val version = remote.read()!!.version
        val idle = phone.sync()
        assertTrue(!idle.uploaded && !idle.changedLocal)
        assertEquals(version, remote.read()!!.version)
    }

    @Test
    fun `stale and missing shas are rejected by GitHub as conflicts`() = runBlocking {
        val remote = store(path("conflict.json"))
        val v1 = remote.write(SyncCodec.encode(library(playlist("p", "A", "a")), 1, "test"), null)
        val v2 = remote.write(SyncCodec.encode(library(playlist("p", "A", "a", "b")), 2, "test"), v1)
        assertTrue(v1 != v2)
        try {
            remote.write(SyncCodec.encode(library(), 3, "test"), v1)
            fail("stale sha must conflict")
        } catch (expected: SyncConflictException) {
        }
        try {
            remote.write(SyncCodec.encode(library(), 3, "test"), null)
            fail("missing sha must conflict")
        } catch (expected: SyncConflictException) {
        }
        assertEquals(listOf("a", "b"), SyncCodec.decode(remote.read()!!.content).ids("p"))
    }

    @Test
    fun `an upload racing another device is retried and merged`() = runBlocking {
        val path = path("race.json")
        val remote = store(path)
        val phone = Device(remote, library(playlist("p", "Mix", "a")))
        phone.sync()
        val tablet = Device(store(path))
        tablet.sync()

        phone.edit { it.addTo("p", "phone") }
        tablet.edit { it.addTo("p", "tablet") }
        var raced = false
        val racingRemote = object : SyncRemoteStore {
            override suspend fun read() = remote.read()
            override suspend fun write(content: ByteArray, expectedVersion: String?): String {
                if (!raced) {
                    raced = true
                    tablet.sync() // the other device wins the race
                }
                return remote.write(content, expectedVersion)
            }
        }
        val engine = LibrarySyncEngine(phone.local, racingRemote, phone.base, "test")

        engine.sync()

        val stored = SyncCodec.decode(remote.read()!!.content)
        assertEquals(listOf("a", "phone", "tablet"), stored.ids("p"))
        assertTrue(phone.library.sameContent(stored))
        tablet.sync()
        assertTrue(tablet.library.sameContent(stored))
    }

    @Test
    fun `libraries larger than one megabyte round trip through the blob api`() = runBlocking {
        val remote = store(path("large.json"))
        val tracks = (1..4000).map {
            SyncTrack(0, "https://www.youtube.com/watch?v=video$it", "Song number $it with a long title ".repeat(4), "Artist $it", "Album $it", 180_000L + it, "https://i.ytimg.com/vi/video$it/hqdefault.jpg")
        }
        val big = SyncLibrary(listOf(SyncPlaylist("big", "Everything", 1, tracks)))
        val bytes = SyncCodec.encode(big, 1, "test")
        assertTrue("fixture must exceed 1 MB, was ${bytes.size}", bytes.size > 1_100_000)

        remote.write(bytes, null)
        val read = remote.read()
        assertNotNull(read)

        val decoded = SyncCodec.decode(read!!.content)
        assertEquals(4000, decoded.playlists.single().tracks.size)
        assertEquals(big.normalized(), decoded)
    }

    @Test
    fun `a newer format in the repository is left untouched`() = runBlocking {
        val remote = store(path("future.json"))
        val future = """{"format":"pipemusic.library","version":99,"playlists":[]}""".toByteArray()
        val version = remote.write(future, null)
        val phone = Device(remote, library(playlist("p", "Mix", "a")))
        try {
            phone.sync()
            fail("expected unsupported format")
        } catch (expected: UnsupportedSyncFormatException) {
        }
        assertEquals(version, remote.read()!!.version)
    }

    private fun deleteFile(path: String) {
        val file = runBlocking { client.readFile(owner, REPO, path, branch) } ?: return
        val body = JSONObject()
            .put("message", "Remove PipeMusic test file")
            .put("sha", file.version)
            .put("branch", branch)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val url = "https://api.github.com/repos/$owner/$REPO/contents/$path"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .delete(body)
            .build()
        GitHubClient.defaultHttpClient.newCall(request).execute().close()
    }

    private companion object {
        const val REPO = "pipemusic-sync-test"
    }
}
