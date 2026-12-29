package org.schabi.newpipe.music.stream

import java.util.concurrent.ConcurrentHashMap

/**
 * Cancel requests for playlist downloads. A playlist batch runs as one WorkManager worker that
 * processes its songs sequentially, so cancelling one song cannot be expressed by cancelling a
 * per-song unique work item. The batch worker checks this in-process set while it runs.
 */
object DownloadCancellation {

    private val requested = ConcurrentHashMap<Long, Boolean>()

    fun request(trackId: Long) {
        requested[trackId] = true
    }

    fun clear(trackId: Long) {
        requested.remove(trackId)
    }

    fun isRequested(trackId: Long): Boolean = requested.containsKey(trackId)
}
