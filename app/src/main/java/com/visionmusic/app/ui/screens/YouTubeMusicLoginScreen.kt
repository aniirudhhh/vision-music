package com.visionmusic.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.atomic.AtomicBoolean
import com.visionmusic.app.data.YouTubeMusicCookieStore
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.visionPalette

/**
 * Optional secure WebView login screen for YouTube Music.
 * Cookies are captured ONLY after required Google session cookies exist, encrypted with
 * Android Keystore AES-256-GCM, and sent strictly to `music.youtube.com`.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeMusicLoginScreen(
    onConnected: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    var progress by remember { mutableIntStateOf(0) }
    var captured by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Sign in to sync your personalized feed") }

    val captureOnce = remember { AtomicBoolean(false) }

    BackHandler(onBack = onClose)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderDefault, CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MusicIcons.Close, contentDescription = "Close", tint = palette.textPrimary, modifier = Modifier.size(19.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Connect YouTube Music",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = RobotoCondensed,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = palette.textPrimary,
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted,
                    maxLines = 1,
                )
            }
            if (captured) {
                CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
        }

        // Security advisory strip
        Text(
            text = "Encrypted on-device (AES-256-GCM). Sent only to music.youtube.com. Optional — use a secondary account if you prefer.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceCard)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                color = palette.accent,
                trackColor = palette.surfaceCard,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)

                    fun checkCookies() {
                        if (captureOnce.get()) return
                        val musicCookies = cm.getCookie("https://music.youtube.com").orEmpty()
                        val ytCookies = cm.getCookie("https://www.youtube.com").orEmpty()
                        val combined = if (YouTubeMusicCookieStore.hasRequiredAuthCookies(musicCookies)) {
                            musicCookies
                        } else if (YouTubeMusicCookieStore.hasRequiredAuthCookies(ytCookies)) {
                            ytCookies
                        } else {
                            ""
                        }
                        if (combined.isNotBlank() && captureOnce.compareAndSet(false, true)) {
                            if (YouTubeMusicCookieStore.saveCookies(combined)) {
                                captured = true
                                statusText = "Connected — loading your feed…"
                                onConnected()
                            } else {
                                captureOnce.set(false)
                            }
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                            if (newProgress >= 85) checkCookies()
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            checkCookies()
                        }
                    }
                    loadUrl("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F")
                }
            },
            onRelease = { webView ->
                webView.stopLoading()
                webView.webChromeClient = null
                webView.removeAllViews()
                webView.destroy()
            },
        )
    }
}
