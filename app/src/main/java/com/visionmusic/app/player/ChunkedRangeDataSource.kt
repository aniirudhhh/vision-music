package com.visionmusic.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * Fetches progressive `googlevideo.com` URLs in bounded `Range` chunks instead of a single
 * open-ended GET. YouTube throttles unbounded reads to near-playback speed, while bounded
 * ranges stream at full line rate for instant buffering and smooth playback.
 *
 * Any URL without a `clen` query parameter (e.g. JioSaavn 320 kbps) passes straight through.
 */
@UnstableApi
class ChunkedRangeDataSource(
    private val upstream: DataSource,
    private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
) : DataSource {
    private var baseSpec: DataSpec? = null
    private var position = 0L
    private var bytesRemaining = 0L
    private var chunkRemaining = 0L
    private var chunkOpen = false
    private var passthrough = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        baseSpec = dataSpec
        position = dataSpec.position
        val total = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        if (total == null || dataSpec.uri.host?.endsWith("googlevideo.com") != true) {
            passthrough = true
            chunkOpen = true
            return upstream.open(dataSpec)
        }
        passthrough = false
        val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) total else minOf(total, position + dataSpec.length)
        bytesRemaining = (end - position).coerceAtLeast(0L)
        if (bytesRemaining > 0L) openNextChunk()
        return bytesRemaining
    }

    private fun openNextChunk() {
        val len = minOf(chunkBytes, bytesRemaining)
        val spec = requireNotNull(baseSpec).buildUpon()
            .setPosition(position)
            .setLength(len)
            .build()
        upstream.open(spec)
        chunkRemaining = len
        chunkOpen = true
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (passthrough) return upstream.read(buffer, offset, length)
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        if (!chunkOpen || chunkRemaining == 0L) {
            closeCurrentChunk()
            openNextChunk()
        }
        val toRead = minOf(length.toLong(), chunkRemaining).toInt()
        val read = upstream.read(buffer, offset, toRead)
        if (read == C.RESULT_END_OF_INPUT) {
            val expectedChunk = chunkRemaining
            closeCurrentChunk()
            // Avoid infinite recursion if upstream returns EOF unexpectedly on a truncated range
            return if (bytesRemaining > 0L && expectedChunk > 0L && bytesRemaining < (baseSpec?.length ?: Long.MAX_VALUE)) {
                val prevPos = position
                openNextChunk()
                if (position == prevPos && chunkRemaining == expectedChunk) {
                    C.RESULT_END_OF_INPUT
                } else {
                    read(buffer, offset, length)
                }
            } else {
                C.RESULT_END_OF_INPUT
            }
        }
        position += read
        bytesRemaining -= read
        chunkRemaining -= read
        return read
    }

    private fun closeCurrentChunk() {
        if (chunkOpen) {
            chunkOpen = false
            runCatching { upstream.close() }
        }
    }

    override fun getUri(): Uri? = upstream.uri ?: baseSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        closeCurrentChunk()
        baseSpec = null
    }

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            ChunkedRangeDataSource(upstreamFactory.createDataSource(), chunkBytes)
    }

    companion object {
        const val DEFAULT_CHUNK_BYTES: Long = 2L * 1024L * 1024L // 2 MB — fewer round-trips on seek & stream
    }
}
