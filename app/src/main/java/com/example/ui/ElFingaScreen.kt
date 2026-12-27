package com.example.ui

import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R

private const val EXIT_CONFIRM_WINDOW_MS = 2_000L

@Composable
fun ElFingaScreen(
  onExitApp: () -> Unit,
  onRestoreImmersive: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  var uiState by remember {
    mutableStateOf(
      if (isDeviceOnline(context)) {
        GameUiState(isLoading = true, progress = 5, error = null)
      } else {
        GameUiState(isLoading = false, progress = 0, error = GameError.Offline)
      }
    )
  }
  val pressBackAgainText = stringResource(R.string.action_press_back_again)
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var webViewInstanceKey by remember { mutableIntStateOf(0) }
  var customView by remember { mutableStateOf<View?>(null) }
  var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
  var lastBackPressMs by remember { mutableLongStateOf(0L) }
  var hasMainFrameError by remember { mutableStateOf(uiState.error != null) }

  fun destroyWebView(view: WebView?) {
    if (view == null) return
    try {
      view.stopLoading()
      view.webChromeClient = null
      (view.parent as? ViewGroup)?.removeView(view)
      view.destroy()
    } catch (_: Throwable) {
      // Safeguard against vendor WebView teardown edge cases on low-end devices.
    }
  }

  fun retryLoad() {
    if (!isDeviceOnline(context)) {
      hasMainFrameError = true
      uiState = GameUiState(isLoading = false, progress = 0, error = GameError.Offline)
      return
    }
    hasMainFrameError = false
    uiState = GameUiState(isLoading = true, progress = 5, error = null)
    val current = webViewRef
    if (current == null) {
      webViewInstanceKey += 1
    } else {
      current.loadUrl(GAME_URL)
    }
  }

  // Handle back navigation: exit fullscreen view -> WebView history -> double-back exit.
  BackHandler {
    val activeCustomView = customView
    if (activeCustomView != null) {
      customViewCallback?.onCustomViewHidden()
      customView = null
      customViewCallback = null
      onRestoreImmersive()
      return@BackHandler
    }
    val wv = webViewRef
    if (wv != null && wv.canGoBack() && uiState.error == null) {
      wv.goBack()
      return@BackHandler
    }
    val now = System.currentTimeMillis()
    if (now - lastBackPressMs <= EXIT_CONFIRM_WINDOW_MS) {
      onExitApp()
    } else {
      lastBackPressMs = now
      Toast.makeText(
          context,
          pressBackAgainText,
          Toast.LENGTH_SHORT,
        )
        .show()
    }
  }

  // Safely pause/resume WebView and timers with Android lifecycle.
  DisposableEffect(lifecycleOwner, webViewRef) {
    val observer = LifecycleEventObserver { _, event ->
      val wv = webViewRef ?: return@LifecycleEventObserver
      when (event) {
        Lifecycle.Event.ON_PAUSE -> {
          wv.onPause()
          wv.pauseTimers()
          CookieManager.getInstance().flush()
        }
        Lifecycle.Event.ON_RESUME -> {
          wv.onResume()
          wv.resumeTimers()
          onRestoreImmersive()
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    if (uiState.error != GameError.RendererGone) {
      androidx.compose.runtime.key(webViewInstanceKey) {
        AndroidView(
          modifier = Modifier.fillMaxSize().testTag("game_webview"),
          factory = { ctx ->
            WebView(ctx).also { wv ->
              wv.layoutParams =
                FrameLayout.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.MATCH_PARENT,
                )
              configureGameWebView(
                webView = wv,
                onProgressChanged = { progress ->
                  if (!hasMainFrameError) {
                    val stillLoading = progress < 100
                    uiState = uiState.copy(progress = progress, isLoading = stillLoading)
                  }
                },
                onPageStarted = { isSessionCheck ->
                  if (!hasMainFrameError) {
                    uiState =
                      uiState.copy(
                        isLoading = true,
                        isCheckingSession = isSessionCheck,
                        error = null,
                      )
                  }
                },
                onPageFinished = { url ->
                  if (!hasMainFrameError && url != "about:blank") {
                    uiState =
                      uiState.copy(
                        isLoading = false,
                        isCheckingSession = false,
                        progress = 100,
                      )
                  }
                },
                onError = { error ->
                  hasMainFrameError = true
                  uiState = GameUiState(isLoading = false, progress = 0, error = error)
                },
                onRendererGone = {
                  hasMainFrameError = true
                  destroyWebView(wv)
                  webViewRef = null
                  uiState =
                    GameUiState(isLoading = false, progress = 0, error = GameError.RendererGone)
                },
                onShowCustomView = { view, callback ->
                  customViewCallback?.onCustomViewHidden()
                  customView = view
                  customViewCallback = callback
                },
                onHideCustomView = {
                  customView = null
                  customViewCallback = null
                  onRestoreImmersive()
                },
              )
              webViewRef = wv
              if (isDeviceOnline(ctx)) {
                hasMainFrameError = false
                wv.loadUrl(GAME_URL)
              } else {
                hasMainFrameError = true
                uiState = GameUiState(isLoading = false, progress = 0, error = GameError.Offline)
              }
            }
          },
          onRelease = { view ->
            if (webViewRef === view) {
              webViewRef = null
              destroyWebView(view)
            }
          },
        )
      }
    }

    // HTML5 fullscreen video/canvas custom view container if triggered by WebChromeClient.
    customView?.let { activeView ->
      AndroidView(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        factory = { ctx ->
          FrameLayout(ctx).apply {
            (activeView.parent as? ViewGroup)?.removeView(activeView)
            addView(
              activeView,
              FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              ),
            )
          }
        },
        onRelease = { container -> container.removeAllViews() },
      )
    }

    // Lightweight loading overlay with subtle radial backdrop glow.
    AnimatedVisibility(
      visible = uiState.isLoading && uiState.error == null,
      enter = fadeIn(animationSpec = tween(150)),
      exit = fadeOut(animationSpec = tween(250)),
    ) {
      LoadingOverlay(
        progress = uiState.progress,
        isCheckingSession = uiState.isCheckingSession,
      )
    }

    // Error & retry overlay when loading fails, offline, SSL cancelled, or renderer reclaimed.
    AnimatedVisibility(
      visible = uiState.error != null,
      enter = fadeIn(animationSpec = tween(180)),
      exit = fadeOut(animationSpec = tween(150)),
    ) {
      uiState.error?.let { error ->
        ErrorOverlay(error = error, onRetry = ::retryLoad)
      }
    }
  }
}

@Composable
private fun LoadingOverlay(progress: Int, isCheckingSession: Boolean) {
  val bgColor = MaterialTheme.colorScheme.background
  val glowColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(bgColor)
        .drawBehind {
          drawRect(
            brush =
              Brush.radialGradient(
                colors = listOf(glowColor, Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 0.42f),
                radius = size.maxDimension * 0.42f,
              )
          )
        }
        .safeDrawingPadding()
        .testTag("loading_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.padding(24.dp),
    ) {
      Image(
        painter = painterResource(id = R.drawable.ic_elfinga_foreground),
        contentDescription = stringResource(R.string.cd_game_emblem),
        modifier = Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)),
      )
      Spacer(modifier = Modifier.height(14.dp))
      Text(
        text = stringResource(R.string.loading_title),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 3.sp,
        color = MaterialTheme.colorScheme.onBackground,
      )
      Spacer(modifier = Modifier.height(16.dp))
      LinearProgressIndicator(
        progress = { (progress.coerceIn(5, 100)) / 100f },
        modifier = Modifier.width(220.dp).height(6.dp).clip(RoundedCornerShape(50)),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        strokeCap = StrokeCap.Round,
      )
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text =
          stringResource(
            if (isCheckingSession) R.string.loading_checking else R.string.loading_subtitle
          ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun ErrorOverlay(error: GameError, onRetry: () -> Unit) {
  val title =
    when (error) {
      GameError.Offline -> stringResource(R.string.error_title_offline)
      GameError.SslError -> stringResource(R.string.error_title_ssl)
      is GameError.HttpError -> stringResource(R.string.error_title_server)
      GameError.RendererGone -> stringResource(R.string.error_title_renderer)
      GameError.Generic -> stringResource(R.string.error_title_generic)
    }
  val message =
    when (error) {
      GameError.Offline -> stringResource(R.string.error_message_offline)
      GameError.SslError -> stringResource(R.string.error_message_ssl)
      is GameError.HttpError -> stringResource(R.string.error_message_server, error.statusCode)
      GameError.RendererGone -> stringResource(R.string.error_message_renderer)
      GameError.Generic -> stringResource(R.string.error_message_generic)
    }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .safeDrawingPadding()
        .padding(24.dp)
        .testTag("error_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 4.dp,
      modifier = Modifier.widthIn(max = 440.dp),
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Warning,
          contentDescription = stringResource(R.string.cd_error_icon),
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(36.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
          text = title,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = message,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
          onClick = onRetry,
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
          modifier = Modifier.heightIn(min = 48.dp).testTag("retry_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = stringResource(R.string.cd_retry_icon),
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.action_retry),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
          )
        }
      }
    }
  }
}
