package com.visionmusic.app.player.automix

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Manages optional on-demand downloadable ONNX weights for AutoMix:
 * - **Beat This!** (`beat_this_final0_q8.onnx`, ~22.1 MB, MIT) — beat & downbeat tracking.
 * - **open-unmix vocals** (`vocals_umxhq_int8.onnx`, ~8.6 MB, MIT) — vocal presence mask.
 *
 * Never bundled in the APK and never downloaded automatically without explicit user action.
 * Verified by exact byte length and SHA-256 before atomic move into place.
 */
object AutoMixModels {
    private const val TAG = "VisionAutoMixModels"
    private const val DIR_NAME = "automix_models"

    private const val OWN_MODELS_BASE =
        "https://github.com/aniirudhhh/vision-music/releases/download/models-v1/"

    data class ModelSpec(
        val fileName: String,
        val displayName: String,
        val bytes: Long,
        val sha256: String,
        val urls: List<String>,
    )

    val BEAT = ModelSpec(
        fileName = "beat_this_final0_q8.onnx",
        displayName = "Beat & downbeat model",
        bytes = 23_138_816L,
        sha256 = "7801f9c1adfd5ff193f37ececa3320bf1fda1ddee2bf7de341cea4c25ffd0acd",
        urls = listOf(
            "${OWN_MODELS_BASE}beat_this_final0_q8.onnx",
            "https://github.com/TeamBitChord/BitChord/releases/latest/download/model_beat_this_final0_q8.onnx",
        ),
    )

    val VOCALS = ModelSpec(
        fileName = "vocals_umxhq_int8.onnx",
        displayName = "Vocal presence model",
        bytes = 9_054_206L,
        sha256 = "a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb",
        urls = listOf(
            "${OWN_MODELS_BASE}vocals_umxhq_int8.onnx",
            "https://github.com/TeamBitChord/BitChord/releases/latest/download/model_vocals_umxhq_int8.onnx",
        ),
    )

    val ALL: List<ModelSpec> = listOf(BEAT, VOCALS)
    val totalBytes: Long = ALL.sumOf { it.bytes }

    sealed interface State {
        data object Missing : State
        data class Downloading(
            val progress: Float,
            val activeLabel: String,
            val bytesRead: Long,
            val totalBytes: Long,
        ) : State
        data class Ready(val totalBytes: Long) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Missing)
    val state: StateFlow<State> = _state.asStateFlow()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    @Volatile private var appContext: Context? = null
    @Volatile private var modelsDir: File? = null
    @Volatile private var activeJob: Job? = null

    fun init(context: Context) {
        synchronized(lock) {
            if (modelsDir != null) return
            appContext = context.applicationContext
            modelsDir = File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }
        }
        refreshStateFromDisk()
    }

    fun isReady(spec: ModelSpec): Boolean = fileFor(spec)?.length() == spec.bytes

    fun isAnyReady(): Boolean = ALL.any(::isReady)

    fun areAllReady(): Boolean = ALL.all(::isReady)

    fun pathIfReady(spec: ModelSpec): String? {
        val file = fileFor(spec) ?: return null
        return if (file.length() == spec.bytes && file.canRead()) file.absolutePath else null
    }

    fun bytesOnDisk(): Long = ALL.filter(::isReady).sumOf { it.bytes }

    private fun fileFor(spec: ModelSpec): File? = modelsDir?.let { File(it, spec.fileName) }

    private fun refreshStateFromDisk() {
        _state.value = if (areAllReady()) {
            State.Ready(bytesOnDisk())
        } else {
            State.Missing
        }
    }

    private fun isOnUnmeteredNetwork(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    fun download(wifiOnly: Boolean, onReadyChanged: (() -> Unit)? = null) {
        val ctx = appContext ?: return
        synchronized(lock) {
            if (activeJob?.isActive == true) return
            val missing = ALL.filterNot(::isReady)
            if (missing.isEmpty()) {
                _state.value = State.Ready(bytesOnDisk())
                return
            }
            if (wifiOnly && !isOnUnmeteredNetwork(ctx)) {
                _state.value = State.Failed("Connect to Wi-Fi or turn off Wi-Fi only")
                return
            }

            val total = missing.sumOf { it.bytes }.coerceAtLeast(1L)
            _state.value = State.Downloading(
                progress = 0f,
                activeLabel = missing.first().displayName,
                bytesRead = 0L,
                totalBytes = total,
            )

            activeJob = scope.launch {
                var completedBytes = 0L
                try {
                    for (spec in missing) {
                        fetchAndVerify(spec) { read ->
                            val overall = (completedBytes + read).coerceAtMost(total)
                            _state.value = State.Downloading(
                                progress = (overall.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                activeLabel = spec.displayName,
                                bytesRead = overall,
                                totalBytes = total,
                            )
                        }
                        completedBytes += spec.bytes
                    }
                    _state.value = State.Ready(bytesOnDisk())
                    TrackMixAnalyzer.clearCache()
                    onReadyChanged?.invoke()
                    Log.i(TAG, "AutoMix ONNX models downloaded and verified")
                } catch (_: CancellationException) {
                    cleanupPartFiles()
                    refreshStateFromDisk()
                    Log.i(TAG, "AutoMix ONNX model download cancelled")
                } catch (e: Exception) {
                    cleanupPartFiles()
                    Log.w(TAG, "AutoMix ONNX model download failed: ${e.message}", e)
                    _state.value = State.Failed(
                        e.message?.take(80)?.takeIf { it.isNotBlank() } ?: "Download failed — check connection",
                    )
                } finally {
                    synchronized(lock) { activeJob = null }
                }
            }
        }
    }

    fun cancelDownload() {
        val job = synchronized(lock) { activeJob }
        job?.cancel()
    }

    fun deleteAll(onDeleted: (() -> Unit)? = null): Boolean {
        synchronized(lock) {
            if (activeJob?.isActive == true) return false
            OnnxBeatTracker.release()
            OnnxVocalTracker.release()
            for (spec in ALL) {
                fileFor(spec)?.let { file ->
                    file.delete()
                    File(file.parentFile, "${spec.fileName}.part").delete()
                }
            }
            TrackMixAnalyzer.clearCache()
            _state.value = State.Missing
        }
        onDeleted?.invoke()
        Log.i(TAG, "AutoMix ONNX models deleted")
        return true
    }

    private fun cleanupPartFiles() {
        for (spec in ALL) {
            fileFor(spec)?.let { file ->
                File(file.parentFile, "${spec.fileName}.part").delete()
            }
        }
    }

    private suspend fun fetchAndVerify(spec: ModelSpec, onProgress: (Long) -> Unit) {
        val target = fileFor(spec) ?: throw IOException("Storage unavailable")
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "${spec.fileName}.part")
        var lastError: IOException? = null

        for (url in spec.urls) {
            if (part.exists()) part.delete()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "VISION-Music/Android")
                .build()

            try {
                httpClient.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} from mirror")
                    }
                    val body = response.body
                    val digest = MessageDigest.getInstance("SHA-256")
                    var readTotal = 0L
                    var lastReport = 0L

                    body.byteStream().use { input ->
                        part.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                readTotal += n
                                if (readTotal > spec.bytes) {
                                    throw IOException("Unexpected file size for ${spec.fileName}")
                                }
                                if (readTotal - lastReport >= 192 * 1024) {
                                    lastReport = readTotal
                                    onProgress(readTotal)
                                }
                            }
                        }
                    }

                    val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
                    if (readTotal != spec.bytes || !shaHex.equals(spec.sha256, ignoreCase = true)) {
                        part.delete()
                        throw IOException("Checksum mismatch for ${spec.displayName}")
                    }
                }

                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.delete()
                    throw IOException("Could not save ${spec.displayName}")
                }
                onProgress(spec.bytes)
                return
            } catch (e: CancellationException) {
                part.delete()
                throw e
            } catch (e: IOException) {
                part.delete()
                lastError = e
                Log.w(TAG, "Model mirror failed ($url): ${e.message}")
            }
        }
        throw lastError ?: IOException("Download failed for ${spec.displayName}")
    }

    fun formatMb(bytes: Long): String = "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
