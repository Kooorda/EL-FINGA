package com.example.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.BuildConfig
import android.view.View

const val GAME_URL =
  "https://ais-pre-deeevp7u3a3wcf7plgmucd-1028342685093.europe-west2.run.app/index.html"

private const val GAME_HOST =
  "ais-pre-deeevp7u3a3wcf7plgmucd-1028342685093.europe-west2.run.app"

private const val BACKGROUND_COLOR_HEX = 0xFF0F1219.toInt()

private val IN_APP_HTTPS_SUFFIXES =
  listOf(
    GAME_HOST,
    ".run.app",
    ".google.com",
    ".googleusercontent.com",
    ".googleapis.com",
    ".gstatic.com",
  )

fun isDeviceOnline(context: Context): Boolean {
  val manager =
    context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
  val activeNetwork = manager.activeNetwork ?: return false
  val capabilities = manager.getNetworkCapabilities(activeNetwork) ?: return false
  return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private fun isAllowedInAppHttpsHost(host: String): Boolean {
  val lower = host.lowercase()
  return IN_APP_HTTPS_SUFFIXES.any { suffix ->
    if (suffix.startsWith(".")) lower.endsWith(suffix) || lower == suffix.removePrefix(".")
    else lower == suffix
  }
}

private fun isSessionRedirectUrl(url: String?): Boolean {
  if (url.isNullOrBlank()) return false
  val lower = url.lowercase()
  return lower.contains("cookie") ||
    lower.contains("cookie-check") ||
    lower.contains("accounts.google.com") ||
    lower.contains("/auth") ||
    lower.contains("/login") ||
    lower.contains("/signin") ||
    lower.contains("session")
}

@SuppressLint("SetJavaScriptEnabled")
fun configureGameWebView(
  webView: WebView,
  onProgressChanged: (Int) -> Unit,
  onPageStarted: (isSessionCheck: Boolean) -> Unit,
  onPageFinished: (url: String?) -> Unit,
  onError: (GameError) -> Unit,
  onRendererGone: () -> Unit,
  onShowCustomView: (View, WebChromeClient.CustomViewCallback) -> Unit,
  onHideCustomView: () -> Unit,
) {
  webView.setBackgroundColor(BACKGROUND_COLOR_HEX)
  webView.overScrollMode = View.OVER_SCROLL_NEVER
  webView.isVerticalScrollBarEnabled = false
  webView.isHorizontalScrollBarEnabled = false
  webView.isFocusable = true
  webView.isFocusableInTouchMode = true

  val cookieManager = CookieManager.getInstance()
  cookieManager.setAcceptCookie(true)
  cookieManager.setAcceptThirdPartyCookies(webView, true)

  with(webView.settings) {
    javaScriptEnabled = true
    domStorageEnabled = true
    javaScriptCanOpenWindowsAutomatically = false
    setSupportMultipleWindows(false)
    mediaPlaybackRequiresUserGesture = false
    useWideViewPort = true
    loadWithOverviewMode = true
    setSupportZoom(false)
    builtInZoomControls = false
    displayZoomControls = false
    allowFileAccess = false
    allowContentAccess = false
    cacheMode = WebSettings.LOAD_DEFAULT
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    textZoom = 100
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      safeBrowsingEnabled = true
    }
  }

  webView.webViewClient =
    object : WebViewClient() {
      override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
      ): Boolean {
        val uri = request.url ?: return true
        val scheme = uri.scheme?.lowercase().orEmpty()
        // Never allow cleartext or local/script schemes inside the game WebView.
        if (scheme != "https") {
          return true
        }
        val host = uri.host.orEmpty()
        if (isAllowedInAppHttpsHost(host) || !request.hasGesture()) {
          // Keep game navigations and automatic HTTPS cookie-check redirects inside WebView.
          return false
        }
        openExternally(view.context, uri)
        return true
      }

      override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onPageStarted(isSessionRedirectUrl(url) && url?.endsWith("/index.html") != true)
      }

      override fun onPageFinished(view: WebView, url: String?) {
        super.onPageFinished(view, url)
        CookieManager.getInstance().flush()
        onPageFinished(url)
      }

      override fun onReceivedSslError(
        view: WebView,
        handler: SslErrorHandler,
        error: SslError,
      ) {
        // Strictly enforce SSL validation; never bypass certificate errors.
        handler.cancel()
        onError(GameError.SslError)
      }

      override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError,
      ) {
        super.onReceivedError(view, request, error)
        if (!request.isForMainFrame) return
        val errorCode = error.errorCode
        if (errorCode == ERROR_BAD_URL || errorCode == ERROR_UNSUPPORTED_SCHEME) {
          onError(GameError.Generic)
        } else if (!isDeviceOnline(view.context)) {
          onError(GameError.Offline)
        } else {
          onError(GameError.Generic)
        }
      }

      override fun onReceivedHttpError(
        view: WebView,
        request: WebResourceRequest,
        errorResponse: WebResourceResponse,
      ) {
        super.onReceivedHttpError(view, request, errorResponse)
        if (!request.isForMainFrame) return
        val statusCode = errorResponse.statusCode
        if (statusCode >= 400) {
          onError(GameError.HttpError(statusCode))
        }
      }

      override fun onRenderProcessGone(
        view: WebView,
        detail: RenderProcessGoneDetail,
      ): Boolean {
        // Recover gracefully on low-RAM devices (e.g., Redmi A1+) without crashing the app.
        onRendererGone()
        return true
      }
    }

  webView.webChromeClient =
    object : WebChromeClient() {
      override fun onProgressChanged(view: WebView, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        onProgressChanged(newProgress.coerceIn(0, 100))
      }

      override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        onShowCustomView(view, callback)
      }

      override fun onHideCustomView() {
        onHideCustomView()
      }

      override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
        return !BuildConfig.DEBUG
      }
    }
}

private fun openExternally(context: Context, uri: Uri) {
  val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  try {
    context.startActivity(intent)
  } catch (_: ActivityNotFoundException) {
    // No browser installed; safely ignore.
  }
}
