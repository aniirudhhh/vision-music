package com.visionmusic.app.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class YouTubeAccountProfile(
    val name: String,
    val handle: String = "",
    val avatarUrl: String = "",
)

/**
 * Encrypts optional YouTube Music session cookies on-device using Android Keystore AES-256-GCM.
 * Cookies are strictly scoped to `music.youtube.com` InnerTube requests (Home feed, account menu,
 * optional playback history sync) and are NEVER sent to JioSaavn, LRCLIB, or media CDNs.
 */
object YouTubeMusicCookieStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "vision_music_yt_cookie_key_v1"
    private const val FILE_NAME = "ytm_session.bin"
    private const val PROFILE_PREFS = "vision_music_yt_profile"
    private const val KEY_PROFILE_NAME = "name"
    private const val KEY_PROFILE_HANDLE = "handle"
    private const val KEY_PROFILE_AVATAR = "avatar"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_LEN = 12

    private var file: File? = null
    private var profilePrefs: SharedPreferences? = null

    @Volatile
    private var rawCookies: String = ""

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _accountName = MutableStateFlow<String?>(null)
    val accountName: StateFlow<String?> = _accountName.asStateFlow()

    private val _accountProfile = MutableStateFlow<YouTubeAccountProfile?>(null)
    val accountProfile: StateFlow<YouTubeAccountProfile?> = _accountProfile.asStateFlow()

    fun init(context: Context) {
        val appCtx = context.applicationContext
        val f = File(appCtx.filesDir, FILE_NAME)
        file = f
        profilePrefs = appCtx.getSharedPreferences(PROFILE_PREFS, Context.MODE_PRIVATE)
        val restored = runCatching {
            if (!f.exists()) "" else decrypt(f.readBytes())
        }.getOrDefault("")
        if (hasRequiredAuthCookies(restored)) {
            rawCookies = restored
            _isConnected.value = true
            restoreCachedProfile()
        } else {
            rawCookies = ""
            _isConnected.value = false
            _accountName.value = null
            _accountProfile.value = null
        }
    }

    private fun restoreCachedProfile() {
        val sp = profilePrefs ?: return
        val name = sp.getString(KEY_PROFILE_NAME, null)?.takeIf { it.isNotBlank() } ?: return
        val handle = sp.getString(KEY_PROFILE_HANDLE, "").orEmpty()
        val avatar = sp.getString(KEY_PROFILE_AVATAR, "").orEmpty()
        _accountName.value = name
        _accountProfile.value = YouTubeAccountProfile(name = name, handle = handle, avatarUrl = avatar)
    }

    fun cookieHeader(): String = rawCookies

    fun setAccountName(name: String?) {
        val clean = name?.takeIf { it.isNotBlank() }
        _accountName.value = clean
        if (clean != null) {
            val prev = _accountProfile.value
            setAccountProfile(
                YouTubeAccountProfile(
                    name = clean,
                    handle = prev?.handle.orEmpty(),
                    avatarUrl = prev?.avatarUrl.orEmpty(),
                ),
            )
        }
    }

    fun setAccountProfile(profile: YouTubeAccountProfile?) {
        _accountProfile.value = profile
        _accountName.value = profile?.name?.takeIf { it.isNotBlank() }
        profilePrefs?.edit()?.apply {
            if (profile == null) {
                clear()
            } else {
                putString(KEY_PROFILE_NAME, profile.name)
                putString(KEY_PROFILE_HANDLE, profile.handle)
                putString(KEY_PROFILE_AVATAR, profile.avatarUrl)
            }
            apply()
        }
    }

    fun hasRequiredAuthCookies(cookieString: String?): Boolean {
        if (cookieString.isNullOrBlank()) return false
        val map = parseCookies(cookieString)
        val hasSapisid = !map["SAPISID"].isNullOrBlank() || !map["__Secure-3PAPISID"].isNullOrBlank()
        val hasSid = !map["SID"].isNullOrBlank() ||
            !map["__Secure-1PSID"].isNullOrBlank() ||
            !map["__Secure-3PSID"].isNullOrBlank()
        return hasSapisid && hasSid
    }

    fun saveCookies(cookieString: String): Boolean {
        val cleaned = cookieString.trim()
        if (!hasRequiredAuthCookies(cleaned)) return false
        val f = file ?: return false
        val ok = runCatching {
            f.writeBytes(encrypt(cleaned))
            true
        }.getOrDefault(false)
        if (ok) {
            rawCookies = cleaned
            _isConnected.value = true
            YouTubeMusicClient.onSessionChanged()
        }
        return ok
    }

    fun clearSession() {
        rawCookies = ""
        _isConnected.value = false
        _accountName.value = null
        _accountProfile.value = null
        profilePrefs?.edit()?.clear()?.apply()
        YouTubeMusicClient.onSessionChanged()
        runCatching { file?.delete() }
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
    }

    /** Generates Google's `Authorization: SAPISIDHASH <ts>_<sha1>` header for `music.youtube.com`. */
    fun buildSapisidAuthHeader(origin: String = "https://music.youtube.com"): String? {
        if (rawCookies.isBlank()) return null
        val map = parseCookies(rawCookies)
        val sapisid = map["SAPISID"]
            ?: map["__Secure-3PAPISID"]
            ?: map["__Secure-1PAPISID"]
            ?: return null
        val ts = System.currentTimeMillis() / 1000L
        val payload = "$ts $sapisid $origin"
        val digest = MessageDigest.getInstance("SHA-1").digest(payload.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) append("%02x".format(b))
        }
        return "SAPISIDHASH ${ts}_$hex"
    }

    private fun parseCookies(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        raw.split(';').forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val k = part.substring(0, idx).trim()
                val v = part.substring(idx + 1).trim()
                if (k.isNotEmpty()) out[k] = v
            }
        }
        return out
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encrypt(plainText: String): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val enc = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return ByteArray(iv.size + enc.size).also { out ->
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(enc, 0, out, iv.size, enc.size)
        }
    }

    private fun decrypt(blob: ByteArray): String {
        if (blob.size <= GCM_IV_LEN) return ""
        val iv = blob.copyOfRange(0, GCM_IV_LEN)
        val enc = blob.copyOfRange(GCM_IV_LEN, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(enc), Charsets.UTF_8)
    }
}
