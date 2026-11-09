package org.schabi.newpipe.music.sync

import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Sync bookkeeping kept in app-private files: the library as of the last successful sync (the
 * merge base) and the link between local playlist rows and their sync uids.
 */
class SyncStateStore(
    private val dir: File,
    private val warn: (String) -> Unit = { Log.w(TAG, it) }
) : SyncBaseStore {

    private val baseFile get() = File(dir, "base.json")
    private val linksFile get() = File(dir, "links.json")
    private val lock = Any()

    @Volatile
    var remoteVersion: String? = null
        private set

    override fun loadBase(): SyncLibrary? = synchronized(lock) {
        val file = baseFile
        if (!file.exists()) {
            return null
        }
        return try {
            val json = JSONObject(file.readText())
            remoteVersion = json.optString("remoteVersion").takeIf { it.isNotBlank() }
            SyncCodec.decode(json.getJSONObject("library").toString().toByteArray())
        } catch (e: Exception) {
            // A broken base only means the next sync unites both sides instead of deleting.
            warn("Sync base unreadable: ${e.javaClass.simpleName}")
            null
        }
    }

    override fun saveBase(library: SyncLibrary, remoteVersion: String?) = synchronized(lock) {
        val encoded = JSONObject(String(SyncCodec.encode(library, 0, "base"), Charsets.UTF_8))
        val json = JSONObject().put("library", encoded)
        if (remoteVersion != null) {
            json.put("remoteVersion", remoteVersion)
        }
        writeAtomically(baseFile, json.toString())
        this.remoteVersion = remoteVersion
    }

    /** Local playlist id -> sync uid. */
    fun loadLinks(): Map<Long, String> = synchronized(lock) {
        val file = linksFile
        if (!file.exists()) {
            return emptyMap()
        }
        return try {
            val json = JSONObject(file.readText())
            buildMap {
                json.keys().forEach { key ->
                    val id = key.toLongOrNull() ?: return@forEach
                    val uid = json.optString(key)
                    if (uid.isNotBlank()) {
                        put(id, uid)
                    }
                }
            }
        } catch (e: Exception) {
            warn("Sync links unreadable: ${e.javaClass.simpleName}")
            emptyMap()
        }
    }

    fun saveLinks(links: Map<Long, String>) = synchronized(lock) {
        val json = JSONObject()
        links.forEach { (id, uid) -> json.put(id.toString(), uid) }
        writeAtomically(linksFile, json.toString())
    }

    /** Forgets everything; the next sync then treats both sides as new and unites them. */
    fun clear() = synchronized(lock) {
        baseFile.delete()
        linksFile.delete()
        remoteVersion = null
    }

    private fun writeAtomically(target: File, text: String) {
        dir.mkdirs()
        val temp = File(dir, target.name + ".tmp")
        temp.writeText(text)
        if (!temp.renameTo(target)) {
            target.delete()
            if (!temp.renameTo(target)) {
                temp.delete()
                throw java.io.IOException("Could not write ${target.name}")
            }
        }
    }

    private companion object {
        const val TAG = "MusicSync"
    }
}
