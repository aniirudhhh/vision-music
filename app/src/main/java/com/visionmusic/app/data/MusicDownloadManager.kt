package com.visionmusic.app.data

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class DownloadStorageMode(val id: String, val label: String, val subtitle: String) {
    IN_APP("in_app", "In-app storage", "Private inside VISION Music"),
    GALLERY("gallery", "Device storage (Music)", "Saved in Music/VISION Music for other apps");

    companion object {
        fun fromId(id: String?): DownloadStorageMode =
            entries.firstOrNull { it.id == id } ?: IN_APP
    }
}

@Serializable
data class DownloadedTrack(
    val song: SongItem,
    val storageMode: String = DownloadStorageMode.IN_APP.id,
    val localPath: String? = null,
    val publicUri: String? = null,
    val mimeType: String = "audio/mp4",
    val sourceName: String = "",
    val bitrateKbps: Int = 0,
    val sizeBytes: Long = 0L,
    val isAutoDownloaded: Boolean = false,
    val completedAtMs: Long = 0L,
) {
    val isPublic: Boolean get() = publicUri != null
    val playUri: String? get() = publicUri ?: localPath?.let { Uri.fromFile(File(it)).toString() }

    fun isAvailable(context: Context? = null): Boolean {
        if (publicUri != null) {
            return if (context != null) MusicDownloadManager.publicFileExists(context, publicUri) else true
        }
        val path = localPath ?: return false
        return File(path).let { it.exists() && it.length() > 0L }
    }
}

data class ActiveTrackDownload(
    val song: SongItem,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val statusText: String = "Queued",
    val error: String? = null,
    val isAuto: Boolean = false,
    val attempt: Int = 1,
)

/**
 * Robust single-copy download manager for VISION Music.
 *
 * - Supports both private **In-app storage** (`filesDir/downloads/`) and public
 *   **Device storage / Music** (`Music/VISION Music` via `MediaStore.Audio.Media`,
 *   visible in Music/Files/Media apps with zero runtime permissions on Android 10+).
 * - Bounded concurrency (`Semaphore(2)`), automatic retry with stream re-resolution,
 *   atomic `.part` temp files, startup cleanup, cancel/retry/delete, and automatic
 *   pruning of missing externally-deleted files.
 * - Automatic downloads for liked and/or played tracks with Wi-Fi-only guard and cap.
 */
object MusicDownloadManager {
    private const val TAG = "VisionDownloads"
    private const val INDEX_FILE = "music_downloads_v1.json"
    private const val PENDING_FILE = "music_downloads_pending_v1.json"
    private const val PRIVATE_DIR = "downloads"
    private const val STAGE_DIR = "dl_stage"
    private const val PUBLIC_SUBDIR = "VISION Music"
    private const val MAX_CONCURRENT = 2
    private const val MAX_RETRIES = 3

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val semaphore = Semaphore(MAX_CONCURRENT)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val indexLock = Any()
    private val pendingLock = Any()
    private var initSignal = CompletableDeferred<Unit>()

    @Volatile
    private var appContext: Context? = null
    private var privateDir: File? = null
    private var stageDir: File? = null
    private var indexFile: File? = null
    private var pendingFile: File? = null
    private var pendingQueue: List<SongItem> = emptyList()

    private val _completed = MutableStateFlow<List<DownloadedTrack>>(emptyList())
    val completed: StateFlow<List<DownloadedTrack>> = _completed.asStateFlow()

    private val _active = MutableStateFlow<Map<String, ActiveTrackDownload>>(emptyMap())
    val active: StateFlow<Map<String, ActiveTrackDownload>> = _active.asStateFlow()

    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _isSyncingSmart = MutableStateFlow(false)
    val isSyncingSmart: StateFlow<Boolean> = _isSyncingSmart.asStateFlow()

    fun init(context: Context) {
        val ctx = context.applicationContext
        if (appContext != null && indexFile != null) return
        appContext = ctx
        val pDir = File(ctx.filesDir, PRIVATE_DIR).apply { mkdirs() }
        val sDir = File(ctx.cacheDir, STAGE_DIR).apply { mkdirs() }
        val idx = File(ctx.filesDir, INDEX_FILE)
        val pFile = File(ctx.filesDir, PENDING_FILE)
        privateDir = pDir
        stageDir = sDir
        indexFile = idx
        pendingFile = pFile

        scope.launch {
            try {
                // Remove leftover partial files from interrupted sessions
                pDir.listFiles()?.forEach { if (it.name.endsWith(".part")) runCatching { it.delete() } }
                sDir.listFiles()?.forEach { runCatching { it.delete() } }

                val loaded = runCatching {
                    if (idx.exists()) json.decodeFromString<List<DownloadedTrack>>(idx.readText()) else emptyList()
                }.getOrDefault(emptyList())
                val valid = loaded.filter { it.isAvailable(ctx) }
                synchronized(indexLock) {
                    _completed.value = valid.sortedByDescending { it.completedAtMs }
                    if (valid.size != loaded.size) persist(valid)
                }

                val loadedPending = runCatching {
                    if (pFile.exists()) json.decodeFromString<List<SongItem>>(pFile.readText()) else emptyList()
                }.getOrDefault(emptyList())
                val doneIds = valid.map { it.song.id }.toSet()
                val filteredPending = loadedPending.filterNot { it.id in doneIds }.distinctBy { it.id }
                synchronized(pendingLock) {
                    pendingQueue = filteredPending
                    _pendingCount.value = filteredPending.size
                    if (filteredPending.size != loadedPending.size) persistPending(filteredPending)
                }
            } finally {
                if (!initSignal.isCompleted) initSignal.complete(Unit)
            }
        }
    }

    fun getDownloaded(songId: String): DownloadedTrack? {
        val ctx = appContext
        val entry = _completed.value.firstOrNull { it.song.id == songId } ?: return null
        if (!entry.isAvailable(ctx)) {
            pruneMissing()
            return null
        }
        return entry
    }

    fun isDownloaded(songId: String): Boolean = getDownloaded(songId) != null

    fun isDownloading(songId: String): Boolean {
        val cur = _active.value[songId] ?: return false
        return cur.error == null
    }

    fun totalSizeBytes(): Long = _completed.value.sumOf { it.sizeBytes }

    fun pruneMissing() {
        val ctx = appContext ?: return
        scope.launch {
            synchronized(indexLock) {
                val cur = _completed.value
                val valid = cur.filter { it.isAvailable(ctx) }
                if (valid.size != cur.size) {
                    _completed.value = valid
                    persist(valid)
                }
            }
        }
    }

    fun enqueue(
        song: SongItem,
        isAuto: Boolean = false,
        storageModeOverride: DownloadStorageMode? = null,
    ) {
        val ctx = appContext ?: return
        if (song.id.isBlank()) return
        if (isDownloaded(song.id)) return
        if (jobs[song.id]?.isActive == true) return

        val prefs = MusicLibraryStore.loadPrefs()
        if (isAuto && prefs.autoDownloadWifiOnly && !isOnWifi(ctx)) {
            Log.d(TAG, "Deferring auto-download for ${song.id} until Wi-Fi")
            addPendingAuto(ctx, song)
            return
        }

        val targetMode = storageModeOverride ?: DownloadStorageMode.fromId(prefs.downloadStorageMode)
        _active.update {
            it + (
                song.id to ActiveTrackDownload(
                    song = song,
                    statusText = "Queued",
                    isAuto = isAuto,
                    attempt = 1,
                )
                )
        }

        val job = scope.launch {
            try {
                semaphore.withPermit {
                    runDownloadWithRetry(ctx, song, targetMode, isAuto, prefs)
                }
            } catch (_: CancellationException) {
                _active.update { it - song.id }
            } finally {
                activeCalls.remove(song.id)
                jobs.remove(song.id)
            }
        }
        jobs[song.id] = job
    }

    /** Called when user likes a song — auto-downloads now or defers until Wi-Fi returns. */
    fun onSongLiked(song: SongItem) {
        val ctx = appContext ?: return
        val prefs = MusicLibraryStore.loadPrefs()
        if (!prefs.autoDownloadEnabled || !prefs.autoDownloadLiked) return
        if (prefs.autoDownloadWifiOnly && !isOnWifi(ctx)) {
            addPendingAuto(ctx, song)
        } else {
            enqueue(song, isAuto = true)
        }
    }

    /** Called when a song begins playing — auto-downloads now or defers until Wi-Fi returns. */
    fun onSongPlayed(song: SongItem) {
        val ctx = appContext ?: return
        val prefs = MusicLibraryStore.loadPrefs()
        if (!prefs.autoDownloadEnabled || !prefs.autoDownloadPlayed) return
        if (prefs.autoDownloadWifiOnly && !isOnWifi(ctx)) {
            addPendingAuto(ctx, song)
        } else {
            enqueue(song, isAuto = true)
        }
    }

    /** Runs a Smart Downloads sync right away in the background (UI "Sync now" button). */
    fun triggerSmartSyncNow(force: Boolean = true) {
        val ctx = appContext ?: return
        if (_isSyncingSmart.value) return
        scope.launch {
            executeSmartSync(ctx, force = force)
        }
    }

    /**
     * YouTube Music–style Smart Downloads sync:
     * Prioritizes deferred Wi-Fi queue → Liked songs → Recently played, fills up to
     * `autoDownloadMaxCount` (0 = unlimited), never evicts manual downloads.
     */
    suspend fun executeSmartSync(context: Context, force: Boolean = false) {
        val ctx = context.applicationContext
        init(ctx)
        initSignal.await()

        val prefs = MusicLibraryStore.loadPrefs()
        if (!force && !prefs.autoDownloadEnabled) return
        if (!force && prefs.autoDownloadWifiOnly && !isOnWifi(ctx)) {
            SmartDownloadScheduler.enqueueDeferredSync(ctx)
            return
        }
        if (_isSyncingSmart.value) return
        _isSyncingSmart.value = true
        try {
            val doneIds = _completed.value.map { it.song.id }.toSet()
            val pendingSnap = synchronized(pendingLock) { pendingQueue }
            val candidates = buildList {
                addAll(pendingSnap)
                if (prefs.autoDownloadLiked || force) addAll(MusicLibraryStore.loadLiked())
                if (prefs.autoDownloadPlayed || force) addAll(MusicLibraryStore.loadHistory())
            }.filter { it.id.isNotBlank() }.distinctBy { it.id }

            val maxAuto = prefs.autoDownloadMaxCount
            val currentAutoCount = _completed.value.count { it.isAutoDownloaded }
            val slots = if (maxAuto <= 0) candidates.size else (maxAuto - currentAutoCount).coerceAtLeast(0)
            if (slots <= 0 && pendingSnap.isEmpty()) {
                return
            }

            // Pick missing tracks up to the remaining smart budget (still allow explicitly deferred tracks)
            val missing = candidates.filterNot { it.id in doneIds || jobs[it.id]?.isActive == true }
            val targetBatch = if (maxAuto <= 0) missing else missing.take(maxOf(slots, pendingSnap.size).coerceAtMost(maxAuto))
            if (targetBatch.isEmpty()) return

            val mode = DownloadStorageMode.fromId(prefs.downloadStorageMode)
            targetBatch.forEach { song ->
                _active.update { map ->
                    if (map.containsKey(song.id)) map
                    else map + (song.id to ActiveTrackDownload(song = song, statusText = "Queued", isAuto = true))
                }
            }

            coroutineScope {
                targetBatch.map { song ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            runDownloadWithRetry(ctx, song, mode, isAuto = true, prefs = prefs)
                        }
                    }
                }.awaitAll()
            }
        } finally {
            _isSyncingSmart.value = false
        }
    }

    private fun addPendingAuto(ctx: Context, song: SongItem) {
        if (song.id.isBlank() || isDownloaded(song.id)) return
        synchronized(pendingLock) {
            if (pendingQueue.none { it.id == song.id }) {
                pendingQueue = (listOf(song) + pendingQueue).take(100)
                _pendingCount.value = pendingQueue.size
                persistPending(pendingQueue)
            }
        }
        SmartDownloadScheduler.enqueueDeferredSync(ctx)
    }

    private fun removePendingAuto(songId: String) {
        synchronized(pendingLock) {
            val next = pendingQueue.filterNot { it.id == songId }
            if (next.size != pendingQueue.size) {
                pendingQueue = next
                _pendingCount.value = next.size
                persistPending(next)
            }
        }
    }

    fun retry(songId: String) {
        val failed = _active.value[songId] ?: return
        enqueue(failed.song, isAuto = failed.isAuto)
    }

    fun cancel(songId: String) {
        activeCalls.remove(songId)?.let { runCatching { it.cancel() } }
        jobs.remove(songId)?.cancel()
        _active.update { it - songId }
        val safe = sanitizeId(songId)
        stageDir?.listFiles()?.forEach { if (it.name.startsWith(safe)) runCatching { it.delete() } }
        privateDir?.listFiles()?.forEach { if (it.name.startsWith(safe) && it.name.endsWith(".part")) runCatching { it.delete() } }
    }

    fun dismissFailed(songId: String) {
        _active.update { it - songId }
    }

    fun delete(songId: String) {
        cancel(songId)
        val removed = synchronized(indexLock) {
            val found = _completed.value.firstOrNull { it.song.id == songId }
            val next = _completed.value.filterNot { it.song.id == songId }
            _completed.value = next
            persist(next)
            found
        }
        scope.launch {
            val ctx = appContext
            if (removed != null) {
                if (removed.publicUri != null && ctx != null) {
                    deletePublicFile(ctx, removed.publicUri)
                }
                removed.localPath?.let { runCatching { File(it).delete() } }
            }
        }
    }

    fun clearAll() {
        jobs.keys.toList().forEach { cancel(it) }
        val snapshot = synchronized(indexLock) {
            val prev = _completed.value
            _completed.value = emptyList()
            persist(emptyList())
            prev
        }
        synchronized(pendingLock) {
            pendingQueue = emptyList()
            _pendingCount.value = 0
            persistPending(emptyList())
        }
        scope.launch {
            val ctx = appContext
            snapshot.forEach { entry ->
                if (entry.publicUri != null && ctx != null) deletePublicFile(ctx, entry.publicUri)
                entry.localPath?.let { runCatching { File(it).delete() } }
            }
            privateDir?.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private suspend fun runDownloadWithRetry(
        ctx: Context,
        song: SongItem,
        mode: DownloadStorageMode,
        isAuto: Boolean,
        prefs: PlaybackPrefs,
    ) {
        val safeId = sanitizeId(song.id)
        var lastError: String? = null

        for (attempt in 1..MAX_RETRIES) {
            if (jobs[song.id]?.isActive == false) throw CancellationException()
            _active.update { map ->
                val cur = map[song.id] ?: return@update map
                map + (song.id to cur.copy(statusText = if (attempt == 1) "Resolving…" else "Retrying ($attempt/$MAX_RETRIES)…", error = null, attempt = attempt))
            }

            try {
                // For public Device storage (Music/), prefer universal AAC/M4A over Opus/WebM
                // so every Music/Gallery app and car stereo plays the saved file natively.
                val resolved = AudioStreamExtractor.resolveAudio(
                    videoId = song.id,
                    title = song.title,
                    artist = song.artist,
                    durationSec = song.durationSec,
                    preferJioSaavn = prefs.preferJioSaavn,
                    preferOpus = if (mode == DownloadStorageMode.GALLERY) false else prefs.preferHighQualityOpus,
                    skipCache = attempt > 1,
                ) ?: throw IOException("No audio stream available")

                val ext = guessExtension(resolved.mimeType, resolved.url)
                val mime = normalizeAudioMime(resolved.mimeType, ext)
                val sDir = stageDir ?: File(ctx.cacheDir, STAGE_DIR).apply { mkdirs() }
                val stagePart = File(sDir, "$safeId.part")
                stagePart.delete()

                val bytesWritten = downloadStreamToFile(song.id, resolved.url, stagePart)
                if (bytesWritten <= 0L) {
                    stagePart.delete()
                    throw IOException("Empty download")
                }

                val entry = if (mode == DownloadStorageMode.GALLERY) {
                    _active.update { map ->
                        val cur = map[song.id] ?: return@update map
                        map + (song.id to cur.copy(progress = 1f, statusText = "Saving to Music…"))
                    }
                    val fileName = sanitizeFileName(song.title, song.artist, ext)
                    val publicUri = writeToPublicMusic(ctx, stagePart, fileName, mime, song)
                    runCatching { stagePart.delete() }
                    if (publicUri != null) {
                        DownloadedTrack(
                            song = song.copy(durationSec = resolved.durationSec.takeIf { it > 0L } ?: song.durationSec),
                            storageMode = DownloadStorageMode.GALLERY.id,
                            publicUri = publicUri.toString(),
                            mimeType = mime,
                            sourceName = resolved.sourceName,
                            bitrateKbps = resolved.bitrateKbps,
                            sizeBytes = bytesWritten,
                            isAutoDownloaded = isAuto,
                            completedAtMs = System.currentTimeMillis(),
                        )
                    } else {
                        throw IOException("Could not save to Music folder")
                    }
                } else {
                    val pDir = privateDir ?: File(ctx.filesDir, PRIVATE_DIR).apply { mkdirs() }
                    val target = File(pDir, "$safeId.$ext")
                    if (target.exists()) target.delete()
                    if (!stagePart.renameTo(target)) {
                        stagePart.copyTo(target, overwrite = true)
                        stagePart.delete()
                    }
                    DownloadedTrack(
                        song = song.copy(durationSec = resolved.durationSec.takeIf { it > 0L } ?: song.durationSec),
                        storageMode = DownloadStorageMode.IN_APP.id,
                        localPath = target.absolutePath,
                        mimeType = mime,
                        sourceName = resolved.sourceName,
                        bitrateKbps = resolved.bitrateKbps,
                        sizeBytes = bytesWritten,
                        isAutoDownloaded = isAuto,
                        completedAtMs = System.currentTimeMillis(),
                    )
                }

                val toPrune = synchronized(indexLock) {
                    val updated = listOf(entry) + _completed.value.filterNot { it.song.id == song.id }
                    val maxAuto = prefs.autoDownloadMaxCount
                    val autoItems = updated.filter { it.isAutoDownloaded }
                    val excess = if (maxAuto > 0 && autoItems.size > maxAuto) {
                        autoItems.drop(maxAuto)
                    } else emptyList()
                    val excessIds = excess.map { it.song.id }.toSet()
                    val finalList = if (excessIds.isNotEmpty()) updated.filterNot { it.song.id in excessIds } else updated
                    _completed.value = finalList
                    persist(finalList)
                    excess
                }
                toPrune.forEach { old ->
                    if (old.publicUri != null) deletePublicFile(ctx, old.publicUri)
                    old.localPath?.let { runCatching { File(it).delete() } }
                }

                removePendingAuto(song.id)
                _active.update { it - song.id }
                Log.d(TAG, "Downloaded ${song.title} (${entry.storageMode}, ${formatBytes(bytesWritten)}, auto=$isAuto)")
                return
            } catch (c: CancellationException) {
                throw c
            } catch (err: Exception) {
                lastError = err.message ?: "Download failed"
                Log.w(TAG, "Attempt $attempt failed for ${song.id}: $lastError")
                stageDir?.listFiles()?.forEach { if (it.name.startsWith(safeId)) runCatching { it.delete() } }
                if (attempt < MAX_RETRIES) {
                    delay(1_200L * attempt)
                }
            }
        }

        _active.update { map ->
            val cur = map[song.id] ?: return@update map
            map + (song.id to cur.copy(statusText = "Failed", error = lastError ?: "Download failed"))
        }
    }

    private fun downloadStreamToFile(songId: String, url: String, target: File): Long {
        val req = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .build()
        val call = YouTubeMusicClient.mediaHttpClient.newCall(req)
        activeCalls[songId] = call
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body
                val totalLen = body.contentLength().takeIf { it > 0L } ?: 0L
                val buf = ByteArray(64 * 1024)
                var readTotal = 0L
                var lastEmit = 0L

                body.byteStream().use { input ->
                    FileOutputStream(target).use { output ->
                        while (true) {
                            if (jobs[songId]?.isActive == false) throw CancellationException()
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            readTotal += n
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmit >= 160L) {
                                lastEmit = now
                                val p = if (totalLen > 0L) (readTotal.toFloat() / totalLen.toFloat()).coerceIn(0f, 1f) else 0f
                                _active.update { map ->
                                    val cur = map[songId] ?: return@update map
                                    map + (
                                        songId to cur.copy(
                                            progress = p,
                                            downloadedBytes = readTotal,
                                            totalBytes = totalLen,
                                            statusText = "Downloading…",
                                            error = null,
                                        )
                                        )
                                }
                            }
                        }
                        output.flush()
                    }
                }
                return readTotal
            }
        } finally {
            activeCalls.remove(songId)
        }
    }

    private fun writeToPublicMusic(
        context: Context,
        source: File,
        fileName: String,
        mimeType: String,
        song: SongItem,
    ): Uri? {
        val cleanArtist = cleanArtistLabel(song.artist)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, song.title)
                if (cleanArtist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                if (song.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, song.album)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$PUBLIC_SUBDIR")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { input -> input.copyTo(out, 64 * 1024) }
                } ?: throw IOException("Could not open MediaStore stream")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                uri
            } catch (err: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw err
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                PUBLIC_SUBDIR,
            ).apply { mkdirs() }
            var target = File(dir, fileName)
            if (target.exists()) {
                target = File(dir, "${target.nameWithoutExtension}_${System.currentTimeMillis()}.${target.extension}")
            }
            FileInputStream(source).use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output, 64 * 1024) }
            }
            Uri.fromFile(target)
        }
    }

    internal fun publicFileExists(context: Context, uriString: String): Boolean {
        return runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                val path = uri.path ?: return false
                File(path).let { it.exists() && it.length() > 0L }
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.length > 0L || afd.length == -1L
                } ?: false
            }
        }.getOrDefault(false)
    }

    private fun deletePublicFile(context: Context, uriString: String) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        }
    }

    private fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun persist(list: List<DownloadedTrack>) {
        val idx = indexFile ?: return
        runCatching { idx.writeText(json.encodeToString(list)) }
            .onFailure { Log.e(TAG, "Failed saving downloads index", it) }
    }

    private fun persistPending(list: List<SongItem>) {
        val pf = pendingFile ?: return
        runCatching { pf.writeText(json.encodeToString(list)) }
            .onFailure { Log.e(TAG, "Failed saving pending auto-download queue", it) }
    }

    private fun sanitizeId(id: String): String =
        id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "track" }

    internal fun sanitizeFileName(title: String, artist: String, ext: String): String {
        val cleanArtist = cleanArtistLabel(artist)
        val raw = if (cleanArtist.isNotBlank()) "$title - $cleanArtist" else title
        val safe = raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(88)
            .trim()
            .ifBlank { "VISION_track" }
        val cleanExt = ext.trimStart('.').lowercase(Locale.ROOT).ifBlank { "m4a" }
        return "$safe.$cleanExt"
    }

    private fun guessExtension(mime: String, url: String): String = when {
        mime.contains("webm", ignoreCase = true) || mime.contains("opus", ignoreCase = true) -> "opus"
        mime.contains("mpeg", ignoreCase = true) || url.endsWith(".mp3", ignoreCase = true) -> "mp3"
        else -> "m4a"
    }

    private fun normalizeAudioMime(mime: String, ext: String): String = when {
        mime.isNotBlank() && mime.startsWith("audio/") -> mime
        ext == "opus" -> "audio/ogg"
        ext == "mp3" -> "audio/mpeg"
        else -> "audio/mp4"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "—"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb)
        }
    }
}
