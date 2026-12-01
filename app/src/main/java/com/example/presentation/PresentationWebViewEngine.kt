package com.example.presentation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class LoadedWebDeckInfo(
    val slideCount: Int,
    val widthPx: Float,
    val heightPx: Float,
    val chartCount: Int,
    val embeddedFontCount: Int,
    val unsupportedNotes: List<String>
)

data class RenderedWebSlide(
    val bitmap: Bitmap,
    val missingFonts: List<String>,
    val nodeWarnings: List<String>
)

/**
 * Offline, CSP-hardened Android WebView engine running bundled `@aiden0z/pptx-renderer@1.4.0`
 * strictly from `assets/pptx_renderer/`.
 *
 * Security & offline guarantees:
 * - Zero internet/CDN calls: `shouldInterceptRequest` blocks all non-local hosts with 403.
 * - File/content URI access in WebSettings disabled; active presentation streams only via
 *   single-use token URL `/deck/<token>.bin` verified against the active session URI.
 * - Exposes only minimal status callbacks (`onEngineReady`, `onDocumentLoaded`, `onDocumentError`,
 *   `onSlideReady`, `onSlideError`) with zero file/system APIs.
 */
class PresentationWebViewEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var hostContainerRef: WeakReference<FrameLayout>? = null

    @Volatile
    private var engineReadyDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var activeDeckToken: String? = null

    @Volatile
    private var activeDeckUri: Uri? = null

    private val pendingDocLoads = ConcurrentHashMap<String, CompletableDeferred<Result<LoadedWebDeckInfo>>>()
    private val pendingSlideRenders = ConcurrentHashMap<String, CompletableDeferred<Result<Pair<List<String>, List<String>>>>>()

    fun isAvailable(): Boolean {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WebView.getCurrentWebViewPackage() != null
            } else {
                true
            }
        }.getOrDefault(false)
    }

    fun attachHostContainer(container: FrameLayout) {
        hostContainerRef = WeakReference(container)
        val existing = webView ?: return
        if (existing.parent !== container) {
            (existing.parent as? ViewGroup)?.removeView(existing)
            container.addView(
                existing,
                FrameLayout.LayoutParams(
                    existing.measuredWidth.coerceAtLeast(DEFAULT_STAGE_WIDTH),
                    existing.measuredHeight.coerceAtLeast(DEFAULT_STAGE_HEIGHT)
                )
            )
        }
    }

    fun detachHostContainer(container: FrameLayout) {
        val existing = webView
        if (existing != null && existing.parent === container) {
            container.removeView(existing)
        }
        if (hostContainerRef?.get() === container) {
            hostContainerRef = null
        }
    }

    suspend fun openDeck(uri: Uri): LoadedWebDeckInfo = mutex.withLock {
        val wv = ensureInitializedOnMain()
        val token = UUID.randomUUID().toString()
        activeDeckToken = token
        activeDeckUri = uri

        val deferred = CompletableDeferred<Result<LoadedWebDeckInfo>>()
        pendingDocLoads[token] = deferred

        val deckUrl = "https://$ASSET_HOST/deck/$token.bin"
        withContext(Dispatchers.Main) {
            wv.evaluateJavascript(
                "window.__sillonPptx && window.__sillonPptx.loadDeck(${JSONObject.quote(deckUrl)}, ${JSONObject.quote(token)});",
                null
            )
        }

        return try {
            withTimeout(OPEN_TIMEOUT_MS) { deferred.await() }.getOrThrow()
        } finally {
            pendingDocLoads.remove(token)
        }
    }

    suspend fun renderSlide(
        uri: Uri,
        slideIndex: Int,
        widthPx: Int,
        heightPx: Int
    ): RenderedWebSlide = mutex.withLock {
        val wv = ensureInitializedOnMain()
        val targetW = widthPx.coerceIn(64, 1920)
        val targetH = heightPx.coerceIn(64, 1920)

        var token = activeDeckToken
        if (token == null || activeDeckUri != uri) {
            token = UUID.randomUUID().toString()
            activeDeckToken = token
            activeDeckUri = uri
            val loadDeferred = CompletableDeferred<Result<LoadedWebDeckInfo>>()
            pendingDocLoads[token] = loadDeferred
            val deckUrl = "https://$ASSET_HOST/deck/$token.bin"
            withContext(Dispatchers.Main) {
                wv.evaluateJavascript(
                    "window.__sillonPptx && window.__sillonPptx.loadDeck(${JSONObject.quote(deckUrl)}, ${JSONObject.quote(token)});",
                    null
                )
            }
            try {
                withTimeout(OPEN_TIMEOUT_MS) { loadDeferred.await() }.getOrThrow()
            } finally {
                pendingDocLoads.remove(token)
            }
        }

        val requestId = UUID.randomUUID().toString()
        val slideDeferred = CompletableDeferred<Result<Pair<List<String>, List<String>>>>()
        pendingSlideRenders[requestId] = slideDeferred

        withContext(Dispatchers.Main) {
            val lp = wv.layoutParams ?: FrameLayout.LayoutParams(targetW, targetH)
            if (lp.width != targetW || lp.height != targetH) {
                lp.width = targetW
                lp.height = targetH
                wv.layoutParams = lp
            }
            wv.measure(
                View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(targetH, View.MeasureSpec.EXACTLY)
            )
            wv.layout(0, 0, targetW, targetH)

            wv.evaluateJavascript(
                "window.__sillonPptx && window.__sillonPptx.renderSlide(${JSONObject.quote(token)}, $slideIndex, ${JSONObject.quote(requestId)});",
                null
            )
        }

        val (missingFonts, nodeWarnings) = try {
            withTimeout(RENDER_TIMEOUT_MS) { slideDeferred.await() }.getOrThrow()
        } finally {
            pendingSlideRenders.remove(requestId)
        }

        val bitmap = withContext(Dispatchers.Main) {
            wv.measure(
                View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(targetH, View.MeasureSpec.EXACTLY)
            )
            wv.layout(0, 0, targetW, targetH)
            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                wv.draw(canvas)
            }
        }

        RenderedWebSlide(
            bitmap = bitmap,
            missingFonts = missingFonts,
            nodeWarnings = nodeWarnings
        )
    }

    suspend fun releaseDeck(uri: Uri) = mutex.withLock {
        if (activeDeckUri == uri) {
            activeDeckToken = null
            activeDeckUri = null
            val wv = webView ?: return@withLock
            withContext(Dispatchers.Main) {
                wv.evaluateJavascript("window.__sillonPptx && window.__sillonPptx.disposeSession();", null)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureInitializedOnMain(): WebView {
        val current = webView
        val existingReady = engineReadyDeferred
        if (current != null && existingReady != null && existingReady.isCompleted) {
            return current
        }

        val readySignal = withContext(Dispatchers.Main) {
            if (webView == null) {
                runCatching { WebView.enableSlowWholeDocumentDraw() }
                val deferred = CompletableDeferred<Unit>()
                engineReadyDeferred = deferred

                val wv = WebView(appContext).apply {
                    isFocusable = false
                    isClickable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    setInitialScale(100)
                    setBackgroundColor(android.graphics.Color.BLACK)

                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.databaseEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    @Suppress("DEPRECATION")
                    settings.allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    settings.allowUniversalAccessFromFileURLs = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.setSupportZoom(false)
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE

                    addJavascriptInterface(BridgeCallbacks(), "SillonBridge")
                    webViewClient = OfflineAssetWebViewClient()
                }

                hostContainerRef?.get()?.let { container ->
                    container.addView(
                        wv,
                        FrameLayout.LayoutParams(DEFAULT_STAGE_WIDTH, DEFAULT_STAGE_HEIGHT)
                    )
                }
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(DEFAULT_STAGE_WIDTH, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(DEFAULT_STAGE_HEIGHT, View.MeasureSpec.EXACTLY)
                )
                wv.layout(0, 0, DEFAULT_STAGE_WIDTH, DEFAULT_STAGE_HEIGHT)
                webView = wv
                wv.loadUrl("https://$ASSET_HOST/assets/pptx_renderer/viewer.html")
            }
            engineReadyDeferred!!
        }

        withTimeout(INIT_TIMEOUT_MS) { readySignal.await() }
        return webView ?: error("WebView engine failed to initialize")
    }

    private inner class OfflineAssetWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            return true
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse {
            val url = request?.url ?: return blockedResponse()
            if (!url.scheme.equals("https", ignoreCase = true) ||
                !url.host.equals(ASSET_HOST, ignoreCase = true)
            ) {
                return blockedResponse()
            }

            val path = url.path.orEmpty()
            return when {
                path.startsWith("/assets/pptx_renderer/") -> serveBundledAsset(path)
                path.startsWith("/deck/") -> serveActiveDeckStream(path)
                else -> blockedResponse()
            }
        }

        private fun serveBundledAsset(path: String): WebResourceResponse {
            val relName = path.removePrefix("/assets/pptx_renderer/")
            if (relName !in ALLOWED_ASSETS) return blockedResponse()
            val mime = when {
                relName.endsWith(".html") -> "text/html"
                relName.endsWith(".js") -> "application/javascript"
                else -> "application/octet-stream"
            }
            val stream = runCatching {
                appContext.assets.open("pptx_renderer/$relName")
            }.getOrNull() ?: return blockedResponse()

            return WebResourceResponse(
                mime,
                "UTF-8",
                200,
                "OK",
                mapOf("Cache-Control" to "no-store"),
                stream
            )
        }

        private fun serveActiveDeckStream(path: String): WebResourceResponse {
            val reqToken = path.removePrefix("/deck/").removeSuffix(".bin")
            val currentToken = activeDeckToken
            val uri = activeDeckUri
            if (reqToken.isBlank() || reqToken != currentToken || uri == null) {
                return blockedResponse()
            }
            val stream = runCatching {
                if (uri.scheme == "file") {
                    FileInputStream(File(uri.path ?: return blockedResponse()))
                } else {
                    appContext.contentResolver.openInputStream(uri)
                }
            }.getOrNull() ?: return blockedResponse()

            return WebResourceResponse(
                "application/octet-stream",
                null,
                200,
                "OK",
                mapOf("Cache-Control" to "no-store"),
                stream
            )
        }

        private fun blockedResponse(): WebResourceResponse {
            return WebResourceResponse(
                "text/plain",
                "UTF-8",
                403,
                "Blocked",
                emptyMap(),
                ByteArrayInputStream(ByteArray(0))
            )
        }
    }

    private inner class BridgeCallbacks {
        @JavascriptInterface
        fun onEngineReady() {
            engineReadyDeferred?.complete(Unit)
        }

        @JavascriptInterface
        fun onDocumentLoaded(deckToken: String, payloadJson: String) {
            val deferred = pendingDocLoads[deckToken] ?: return
            runCatching {
                val obj = JSONObject(payloadJson)
                val notesArr = obj.optJSONArray("unsupportedNotes")
                val notes = buildList {
                    if (notesArr != null) {
                        for (i in 0 until notesArr.length()) {
                            notesArr.optString(i)?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                LoadedWebDeckInfo(
                    slideCount = obj.optInt("slideCount", 0),
                    widthPx = obj.optDouble("widthPx", 960.0).toFloat(),
                    heightPx = obj.optDouble("heightPx", 540.0).toFloat(),
                    chartCount = obj.optInt("chartCount", 0),
                    embeddedFontCount = obj.optInt("embeddedFontCount", 0),
                    unsupportedNotes = notes
                )
            }.onSuccess {
                deferred.complete(Result.success(it))
            }.onFailure {
                deferred.complete(Result.failure(it))
            }
        }

        @JavascriptInterface
        fun onDocumentError(deckToken: String, message: String) {
            pendingDocLoads[deckToken]?.complete(
                Result.failure(IllegalStateException(message.ifBlank { "Unable to parse PPTX." }))
            )
        }

        @JavascriptInterface
        fun onSlideReady(requestId: String, payloadJson: String) {
            val deferred = pendingSlideRenders[requestId] ?: return
            runCatching {
                val obj = JSONObject(payloadJson)
                val missingArr = obj.optJSONArray("missingFonts")
                val errArr = obj.optJSONArray("nodeErrors")
                val missing = buildList {
                    if (missingArr != null) {
                        for (i in 0 until missingArr.length()) {
                            missingArr.optString(i)?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val warnings = buildList {
                    if (errArr != null) {
                        for (i in 0 until errArr.length()) {
                            errArr.optString(i)?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                missing to warnings
            }.onSuccess {
                deferred.complete(Result.success(it))
            }.onFailure {
                deferred.complete(Result.failure(it))
            }
        }

        @JavascriptInterface
        fun onSlideError(requestId: String, message: String) {
            pendingSlideRenders[requestId]?.complete(
                Result.failure(IllegalStateException(message.ifBlank { "Unable to render slide." }))
            )
        }
    }

    companion object {
        private const val ASSET_HOST = "appassets.androidplatform.net"
        private val ALLOWED_ASSETS = setOf(
            "viewer.html",
            "renderer-bridge.js",
            "aiden0z-pptx-renderer.browser.es.js"
        )
        private const val DEFAULT_STAGE_WIDTH = 1280
        private const val DEFAULT_STAGE_HEIGHT = 720
        private const val INIT_TIMEOUT_MS = 10_000L
        private const val OPEN_TIMEOUT_MS = 25_000L
        private const val RENDER_TIMEOUT_MS = 15_000L
    }
}
