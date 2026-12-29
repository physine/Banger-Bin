package org.schabi.newpipe.music.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Base class of the errors reported by the GitHub API. Messages never contain the token. */
open class GitHubException(val status: Int, message: String) : IOException(message)

/** The token is wrong, expired or revoked (HTTP 401). */
class GitHubAuthException : GitHubException(401, "GitHub token rejected")

/** The token may not do this, e.g. a fine-grained token without contents write access. */
class GitHubPermissionException(status: Int, message: String) : GitHubException(status, message)

class GitHubRateLimitException(val resetAtMillis: Long) :
    GitHubException(403, "GitHub API rate limit exceeded")

class GitHubNotFoundException(message: String) : GitHubException(404, message)

data class GitHubRepo(
    val owner: String,
    val name: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val canPush: Boolean
) {
    val fullName: String get() = "$owner/$name"
}

/**
 * Folds full-width characters typed with CJK keyboards (`－`, `／`, full-width letters) to ASCII
 * and drops whitespace, which never belongs in a token or a repository name.
 */
fun normalizeInput(input: String): String =
    java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFKC)
        .filterNot { it.isWhitespace() }

/** Owner and name of a repository as typed by the user. */
data class GitHubRepoRef(val owner: String, val name: String) {
    companion object {
        private val NAME = Regex("^[A-Za-z0-9._-]{1,100}$")
        private val OWNER = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")

        /**
         * Accepts `name`, `owner/name` and repository links such as
         * `https://github.com/owner/name.git`. Returns null for anything else.
         */
        fun parse(input: String, defaultOwner: String): GitHubRepoRef? {
            var text = normalizeInput(input).removeSuffix("/")
            text = text.removePrefix("https://").removePrefix("http://")
            text = text.removePrefix("www.").removePrefix("github.com/")
            text = text.removeSuffix(".git")
            val parts = text.split('/').filter { it.isNotEmpty() }
            val ref = when (parts.size) {
                1 -> GitHubRepoRef(defaultOwner, parts[0])
                2 -> GitHubRepoRef(parts[0], parts[1])
                else -> return null
            }
            if (!OWNER.matches(ref.owner) || !NAME.matches(ref.name) ||
                ref.name == "." || ref.name == ".."
            ) {
                return null
            }
            return ref
        }
    }
}

/**
 * Minimal GitHub REST client for the sync feature: identify the token's user, find or create the
 * backup repository and read/write one file through the contents API.
 */
class GitHubClient(
    private val token: String,
    private val http: OkHttpClient = defaultHttpClient,
    private val apiBase: String = "https://api.github.com"
) {

    suspend fun currentUser(): String = withContext(Dispatchers.IO) {
        execute(request(url("user")).get().build()) { response ->
            val json = response.json()
            json.optString("login").ifBlank { throw IOException("GitHub returned no user") }
        }
    }

    /** Returns null when the repository does not exist or the token cannot see it. */
    suspend fun repository(owner: String, name: String): GitHubRepo? = withContext(Dispatchers.IO) {
        try {
            execute(request(url("repos", owner, name)).get().build()) { parseRepo(it.json()) }
        } catch (e: GitHubNotFoundException) {
            null
        }
    }

    /** Creates a private repository for the token's user, initialised with a README. */
    suspend fun createRepository(name: String, description: String): GitHubRepo =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("name", name)
                .put("description", description)
                .put("private", true)
                .put("auto_init", true)
                .toString()
                .toRequestBody(JSON)
            execute(request(url("user", "repos")).post(body).build()) { parseRepo(it.json()) }
        }

    /** Reads a file; returns null when it (or the whole branch of an empty repository) is missing. */
    suspend fun readFile(owner: String, repo: String, path: String, branch: String?): RemoteFile? =
        withContext(Dispatchers.IO) {
            val url = contentsUrl(owner, repo, path).newBuilder().apply {
                if (branch != null) {
                    addQueryParameter("ref", branch)
                }
            }.build()
            val json = try {
                execute(request(url).get().build()) { it.json() }
            } catch (e: GitHubNotFoundException) {
                return@withContext null
            }
            if (json.optString("type") != "file") {
                throw IOException("Sync path is not a file")
            }
            val sha = json.optString("sha").ifBlank { throw IOException("File without sha") }
            val content = if (json.optString("encoding") == "base64") {
                decode(json.optString("content"))
            } else {
                // Files larger than 1 MB come without content; read them as a git blob instead.
                readBlob(owner, repo, sha)
            }
            RemoteFile(content, sha)
        }

    /**
     * Creates or replaces a file. [sha] must be the current blob sha of an existing file and null
     * for a new one; anything else is reported as [SyncConflictException]. Returns the new sha.
     */
    suspend fun writeFile(
        owner: String,
        repo: String,
        path: String,
        branch: String?,
        content: ByteArray,
        sha: String?,
        message: String
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("message", message)
            .put("content", content.toByteString().base64())
            .apply {
                if (sha != null) {
                    put("sha", sha)
                }
                if (branch != null) {
                    put("branch", branch)
                }
            }
            .toString()
            .toRequestBody(JSON)
        val call = request(contentsUrl(owner, repo, path)).put(body).build()
        http.newCall(call).execute().use { response ->
            if (response.code == 409 || response.code == 422 && isShaMismatch(response)) {
                throw SyncConflictException()
            }
            check(response)
            response.json().optJSONObject("content")?.optString("sha")?.takeIf { it.isNotBlank() }
                ?: throw IOException("GitHub returned no file sha")
        }
    }

    private fun readBlob(owner: String, repo: String, sha: String): ByteArray =
        execute(request(url("repos", owner, repo, "git", "blobs", sha)).get().build()) {
            val json = it.json()
            if (json.optString("encoding") != "base64") {
                throw IOException("Unexpected blob encoding")
            }
            decode(json.optString("content"))
        }

    private fun decode(base64: String): ByteArray =
        base64.filterNot { it.isWhitespace() }.decodeBase64()?.toByteArray()
            ?: throw IOException("Invalid base64 content")

    private fun isShaMismatch(response: Response): Boolean {
        val message = runCatching { response.peekBody(64 * 1024).string() }.getOrDefault("")
        return message.contains("sha", ignoreCase = true)
    }

    private fun parseRepo(json: JSONObject): GitHubRepo {
        val owner = json.optJSONObject("owner")?.optString("login").orEmpty()
        val name = json.optString("name")
        if (owner.isBlank() || name.isBlank()) {
            throw IOException("GitHub returned an invalid repository")
        }
        val permissions = json.optJSONObject("permissions")
        return GitHubRepo(
            owner = owner,
            name = name,
            defaultBranch = json.optString("default_branch").ifBlank { "main" },
            isPrivate = json.optBoolean("private", false),
            canPush = permissions?.optBoolean("push", false) ?: false
        )
    }

    private fun url(vararg segments: String): HttpUrl =
        apiBase.toHttpUrl().newBuilder().apply { segments.forEach { addPathSegment(it) } }.build()

    private fun contentsUrl(owner: String, repo: String, path: String): HttpUrl =
        apiBase.toHttpUrl().newBuilder()
            .addPathSegment("repos")
            .addPathSegment(owner)
            .addPathSegment(repo)
            .addPathSegment("contents")
            .apply { path.split('/').filter { it.isNotEmpty() }.forEach { addPathSegment(it) } }
            .build()

    private fun request(url: HttpUrl): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")
        .header("User-Agent", "Banger Bin")

    private fun <T> execute(request: Request, block: (Response) -> T): T =
        http.newCall(request).execute().use { response ->
            check(response)
            block(response)
        }

    private fun check(response: Response) {
        if (response.isSuccessful) {
            return
        }
        val code = response.code
        val message = runCatching { JSONObject(response.peekBody(64 * 1024).string()) }
            .getOrNull()?.optString("message").orEmpty().take(200)
        when {
            code == 401 -> throw GitHubAuthException()
            (code == 403 || code == 429) && response.header("x-ratelimit-remaining") == "0" -> {
                val reset = response.header("x-ratelimit-reset")?.toLongOrNull() ?: 0
                throw GitHubRateLimitException(reset * 1000)
            }
            code == 429 -> throw GitHubRateLimitException(0)
            code == 403 -> throw GitHubPermissionException(code, "Forbidden: $message")
            code == 404 -> throw GitHubNotFoundException("Not found: $message")
            else -> throw GitHubException(code, "GitHub HTTP $code: $message")
        }
    }

    private fun Response.json(): JSONObject = try {
        JSONObject(body.string())
    } catch (e: JSONException) {
        throw IOException("GitHub returned invalid JSON", e)
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}

/** The sync file inside the user's repository. */
class GitHubRemoteStore(
    private val client: GitHubClient,
    private val owner: String,
    private val repo: String,
    private val branch: String?,
    private val path: String = DEFAULT_PATH
) : SyncRemoteStore {

    override suspend fun read(): RemoteFile? = client.readFile(owner, repo, path, branch)

    override suspend fun write(content: ByteArray, expectedVersion: String?): String =
        client.writeFile(owner, repo, path, branch, content, expectedVersion, COMMIT_MESSAGE)

    companion object {
        const val DEFAULT_PATH = "pipemusic/library.json"
        const val COMMIT_MESSAGE = "Update Banger Bin library"
    }
}
