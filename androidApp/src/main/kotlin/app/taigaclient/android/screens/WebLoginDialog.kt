package app.taigaclient.android.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.taigaclient.api.WebLoginFlow
import app.taigaclient.feature.LoginStore
import app.taigaclient.feature.WebLoginRequest
import kotlinx.coroutines.delay

/**
 * Full-screen in-app browser for SSO. Every navigation — including server redirects — goes
 * through [LoginStore.onWebNavigation]; the redirect back to Taiga with the one-time code is
 * cancelled here and exchanged natively. While the Taiga front-end itself is showing, its
 * session storage is polled so sign-in methods the app doesn't know also complete.
 *
 * A WebView (not Custom Tabs) is required: the providers redirect to the *server's* web address,
 * which only an embedded browser can intercept.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebLoginDialog(request: WebLoginRequest, store: LoginStore) {
    var progress by remember { mutableStateOf(0f) }
    var currentUrl by remember { mutableStateOf(request.url) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    // Single-page front-ends log in without a page load; poll their session while they show.
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        while (true) {
            delay(1_500)
            val url = view.url ?: continue
            if (store.shouldReadWebStorage(url)) view.evaluateJavascript(WebLoginFlow.STORAGE_SCRIPT) { store.onWebStorage(it) }
        }
    }

    Dialog(onDismissRequest = store::cancelWebLogin, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(request.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val secure = currentUrl.startsWith("https://")
                            Text(
                                currentUrl.substringAfter("://").substringBefore('/'),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (secure) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    navigationIcon = { IconButton(onClick = store::cancelWebLogin) { Icon(Icons.Filled.Close, "Cancel sign-in") } },
                    actions = {
                        Icon(
                            if (currentUrl.startsWith("https://")) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            if (currentUrl.startsWith("https://")) "Secure connection" else "Unencrypted connection",
                            Modifier.padding(end = 16.dp),
                        )
                    },
                )
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (progress < 1f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        // Start from a clean slate so a previous account's session can't leak into this one.
                        CookieManager.getInstance().removeAllCookies(null)
                        WebStorage.getInstance().deleteAllData()
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    if (!request.isForMainFrame) return false
                                    return store.onWebNavigation(request.url.toString())
                                }

                                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                    currentUrl = url
                                    // Belt and braces for navigations that bypass shouldOverrideUrlLoading.
                                    if (store.onWebNavigation(url)) view.stopLoading()
                                }

                                override fun onPageFinished(view: WebView, url: String) {
                                    progress = 1f
                                    if (store.shouldReadWebStorage(url)) view.evaluateJavascript(WebLoginFlow.STORAGE_SCRIPT) { store.onWebStorage(it) }
                                }
                            }
                            webChromeClient = object : android.webkit.WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    progress = newProgress / 100f
                                }
                            }
                            loadUrl(request.url)
                            webView = this
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}
