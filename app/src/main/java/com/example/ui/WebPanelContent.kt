package com.example.ui

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppConfig
import com.example.R
import com.example.webview.AppWebView
import com.example.webview.PullToRefreshWebContainer
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.StateFlow

/**
 * Panel WebView independen yang mengisolasi StateFlow berfrekuensi tinggi (progress & pull)
 * ke composable kecil tersendiri sehingga tidak memicu recomposition seluruh layar.
 */
@Composable
fun WebPanelContent(
  panelId: PanelId,
  panelState: PanelState,
  isSplitScreen: Boolean,
  isActivePanel: Boolean,
  isSplashVisible: Boolean,
  progressFlow: StateFlow<Int>,
  pullStateFlow: StateFlow<PullIndicatorState>,
  themeColorFlow: StateFlow<Int?>,
  onPanelActivated: () -> Unit,
  onRetry: () -> Unit,
  onCreateWebView: (Context, String) -> AppWebView,
  onWebViewCreated: (AppWebView) -> Unit,
  onPullChanged: (pullPx: Float, thresholdPx: Float) -> Unit,
  onRefreshTriggered: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    key(panelState.webViewSessionKey) {
      AndroidView(
        factory = { ctx ->
          val initialUrl = panelState.lastUrl.ifBlank { AppConfig.HOME_URL }
          val appWebView = onCreateWebView(ctx, initialUrl)
          val container =
            PullToRefreshWebContainer(
              context = ctx,
              webView = appWebView,
              onPullChanged = onPullChanged,
              onRefreshTriggered = onRefreshTriggered,
            ).apply {
              onPanelTouched = onPanelActivated
            }
          onWebViewCreated(appWebView)
          appWebView.loadUrl(initialUrl)
          container
        },
        update = { container ->
          container.isPullEnabled = panelState.errorState == null && !isSplashVisible
          container.onPanelTouched = onPanelActivated
        },
        modifier =
          Modifier
            .fillMaxSize()
            .testTag(if (panelId == PanelId.PRIMARY) "webview_container" else "webview_container_secondary"),
      )
    }

    if (panelState.errorState != null) {
      WebErrorScreen(
        errorState = panelState.errorState,
        onRetry = onRetry,
        modifier = Modifier.fillMaxSize(),
      )
    }

    PanelProgressBar(
      panelId = panelId,
      isLoading = panelState.isLoading,
      isSplashVisible = isSplashVisible,
      progressFlow = progressFlow,
      themeColorFlow = themeColorFlow,
      modifier = Modifier.align(Alignment.TopCenter),
    )

    PanelPullIndicator(
      pullStateFlow = pullStateFlow,
      themeColorFlow = themeColorFlow,
      modifier = Modifier.align(Alignment.TopCenter),
    )

    if (isSplitScreen && isActivePanel) {
      PanelActiveIndicator(
        themeColorFlow = themeColorFlow,
        modifier = Modifier.align(Alignment.TopCenter),
      )
    }
  }
}

@Composable
private fun PanelProgressBar(
  panelId: PanelId,
  isLoading: Boolean,
  isSplashVisible: Boolean,
  progressFlow: StateFlow<Int>,
  themeColorFlow: StateFlow<Int?>,
  modifier: Modifier = Modifier,
) {
  val progress by progressFlow.collectAsStateWithLifecycle()
  val dynamicArgb by themeColorFlow.collectAsStateWithLifecycle()
  val accentColor =
    if (dynamicArgb != null) Color(dynamicArgb!!) else MaterialTheme.colorScheme.primary

  AnimatedVisibility(
    visible = isLoading && progress in 1..99 && !isSplashVisible,
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = modifier,
  ) {
    LinearProgressIndicator(
      progress = { progress / 100f },
      modifier =
        Modifier
          .fillMaxWidth()
          .height(3.dp)
          .testTag(if (panelId == PanelId.PRIMARY) "web_progress_bar" else "web_progress_bar_secondary"),
      color = accentColor,
      trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    )
  }
}

@Composable
private fun PanelActiveIndicator(
  themeColorFlow: StateFlow<Int?>,
  modifier: Modifier = Modifier,
) {
  val dynamicArgb by themeColorFlow.collectAsStateWithLifecycle()
  val accentColor =
    if (dynamicArgb != null) Color(dynamicArgb!!) else MaterialTheme.colorScheme.primary
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(2.5.dp)
        .background(accentColor.copy(alpha = 0.9f))
        .testTag("active_panel_indicator"),
  )
}

@Composable
private fun PanelPullIndicator(
  pullStateFlow: StateFlow<PullIndicatorState>,
  themeColorFlow: StateFlow<Int?>,
  modifier: Modifier = Modifier,
) {
  val pullState by pullStateFlow.collectAsStateWithLifecycle()
  val dynamicArgb by themeColorFlow.collectAsStateWithLifecycle()
  val accentColor =
    if (dynamicArgb != null) Color(dynamicArgb!!) else MaterialTheme.colorScheme.primary
  val showPullIndicator = pullState.isPullRefreshing || pullState.pullOffsetPx > 6f
  if (!showPullIndicator) return

  val density = LocalDensity.current
  val indicatorYPx =
    if (pullState.isPullRefreshing) with(density) { 18.dp.toPx() }
    else pullState.pullOffsetPx * 0.55f
  val alphaValue =
    if (pullState.isPullRefreshing) 1f else pullState.pullFraction.coerceIn(0.25f, 1f)

  Surface(
    modifier =
      modifier
        .graphicsLayer {
          translationY = indicatorYPx
          alpha = alphaValue
        }
        .size(42.dp),
    shape = CircleShape,
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 6.dp,
    shadowElevation = 6.dp,
  ) {
    Box(contentAlignment = Alignment.Center) {
      if (pullState.isPullRefreshing) {
        CircularProgressIndicator(
          modifier = Modifier.size(20.dp),
          strokeWidth = 2.4.dp,
          color = accentColor,
        )
      } else {
        Icon(
          imageVector = Icons.Rounded.Refresh,
          contentDescription = stringResource(R.string.pull_to_refresh),
          tint = accentColor,
          modifier =
            Modifier
              .size(20.dp)
              .graphicsLayer { rotationZ = pullState.pullFraction * 270f },
        )
      }
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
fun createConfiguredWebView(
  context: Context,
  onUrlIntercepted: (String) -> Boolean,
  onPageStarted: (AppWebView, String?) -> Unit,
  onPageFinished: (AppWebView) -> Unit,
  onHistoryUpdated: (AppWebView) -> Unit,
  onProgress: (Int) -> Unit,
  onThemeColorChanged: (Int?) -> Unit,
  onCredentialsSubmitted: (origin: String, username: String, password: String) -> Unit,
  onLoginFormPresenceChanged: (url: String, hasLoginForm: Boolean) -> Unit,
  onMainFrameError: (isSsl: Boolean, message: String?, failingUrl: String) -> Unit,
  onRendererGone: (AppWebView, didCrash: Boolean) -> Unit,
  onShowFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean,
  onCameraPermissionRequested: (PermissionRequest) -> Unit,
  onGeolocationRequested: (String, GeolocationPermissions.Callback) -> Unit,
  onDownload: (url: String, userAgent: String, contentDisposition: String?, mimeType: String?) -> Unit,
  onShowCustomVideoView: (View, WebChromeClient.CustomViewCallback) -> Unit,
  onHideCustomVideoView: () -> Unit,
): AppWebView {
  val webView = AppWebView(context)
  // Biarkan LAYER_TYPE_NONE (default) untuk menghindari double-buffering & jank scroll

  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
  }

  CookieManager.getInstance().apply {
    setAcceptCookie(true)
    setAcceptThirdPartyCookies(webView, true)
  }

  webView.settings.apply {
    javaScriptEnabled = true
    domStorageEnabled = true
    databaseEnabled = true
    cacheMode = WebSettings.LOAD_DEFAULT
    @Suppress("DEPRECATION")
    setGeolocationEnabled(true)
    loadsImagesAutomatically = true
    useWideViewPort = true
    loadWithOverviewMode = true
    mediaPlaybackRequiresUserGesture = false
    allowFileAccess = false
    allowContentAccess = true
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    setSupportMultipleWindows(true)
    javaScriptCanOpenWindowsAutomatically = true
    builtInZoomControls = true
    displayZoomControls = false
  }

  webView.onThemeColorDetected = onThemeColorChanged
  webView.onCredentialsSubmitted = onCredentialsSubmitted
  webView.onLoginFormPresenceChanged = onLoginFormPresenceChanged

  webView.webViewClient =
    object : WebViewClient() {
      override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return false
        return onUrlIntercepted(url)
      }

      override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onPageStarted(webView, url)
      }

      override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        onPageFinished(webView)
      }

      override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        onHistoryUpdated(webView)
        webView.refreshThemeColorNow()
        webView.refreshLoginFormPresence()
      }

      override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?,
      ) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame == true) {
          onMainFrameError(
            false,
            error?.description?.toString(),
            request.url?.toString().orEmpty(),
          )
        }
      }

      override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?,
      ) {
        // Jangan pernah abaikan error sertifikat SSL
        handler?.cancel()
        onMainFrameError(true, null, error?.url.orEmpty())
      }

      override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
      ): Boolean {
        val didCrash =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            detail?.didCrash() == true
          } else {
            true
          }
        onRendererGone(webView, didCrash)
        return true
      }
    }

  webView.webChromeClient =
    object : WebChromeClient() {
      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        onProgress(newProgress)
      }

      override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?,
      ): Boolean {
        if (filePathCallback == null) return false
        return onShowFileChooser(filePathCallback, fileChooserParams)
      }

      override fun onPermissionRequest(request: PermissionRequest?) {
        if (request == null) return
        webView.post { onCameraPermissionRequested(request) }
      }

      override fun onGeolocationPermissionsShowPrompt(
        origin: String?,
        callback: GeolocationPermissions.Callback?,
      ) {
        if (origin == null || callback == null) {
          callback?.invoke(origin, false, false)
          return
        }
        webView.post { onGeolocationRequested(origin, callback) }
      }

      override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?,
      ): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val tempWebView = WebView(context)
        tempWebView.webViewClient =
          object : WebViewClient() {
            private var handled = false

            private fun handleTargetUrl(popupView: WebView?, targetUrl: String?): Boolean {
              if (handled || targetUrl.isNullOrBlank() || targetUrl == "about:blank") {
                return false
              }
              handled = true
              val intercepted = onUrlIntercepted(targetUrl)
              if (!intercepted) {
                webView.loadUrl(targetUrl)
              }
              popupView?.post { popupView.destroy() }
              return true
            }

            override fun shouldOverrideUrlLoading(
              popupView: WebView?,
              request: WebResourceRequest?,
            ): Boolean = handleTargetUrl(popupView, request?.url?.toString())

            override fun onPageStarted(popupView: WebView?, url: String?, favicon: Bitmap?) {
              if (handleTargetUrl(popupView, url)) {
                popupView?.stopLoading()
              }
            }
          }
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
      }

      override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view != null && callback != null) {
          onShowCustomVideoView(view, callback)
        }
      }

      override fun onHideCustomView() {
        onHideCustomVideoView()
      }
    }

  webView.onBlobDataReady = { dataUrl, fileName, mimeType ->
    val savedName = saveDataUriToDownloads(context, dataUrl, mimeType, fileName)
    if (savedName != null) {
      Toast.makeText(
          context,
          context.getString(R.string.downloading_file, savedName),
          Toast.LENGTH_SHORT,
        )
        .show()
    } else {
      Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT)
        .show()
    }
  }
  webView.onBlobDownloadFailed = {
    Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
  }

  webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
    onDownload(url, userAgent, contentDisposition, mimeType)
  }

  return webView
}

fun extractAcceptedMimeTypes(acceptTypes: Array<String>?): Array<String> {
  if (acceptTypes.isNullOrEmpty()) return arrayOf("*/*")
  val mimeMap = MimeTypeMap.getSingleton()
  val resolved =
    acceptTypes
      .flatMap { it.split(",") }
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .mapNotNull { entry ->
        when {
          entry == "*/*" -> "*/*"
          entry.contains("/") -> entry
          entry.startsWith(".") ->
            mimeMap.getMimeTypeFromExtension(entry.removePrefix(".").lowercase())
          else -> mimeMap.getMimeTypeFromExtension(entry.lowercase())
        }
      }
      .distinct()
  return if (resolved.isEmpty()) arrayOf("*/*") else resolved.toTypedArray()
}

fun handleDownloadRequest(
  context: Context,
  webView: AppWebView?,
  url: String,
  userAgent: String,
  contentDisposition: String?,
  mimeType: String?,
  showToast: (String) -> Unit,
) {
  if (url.startsWith("blob:https://", ignoreCase = true)) {
    val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
    webView?.downloadHttpsBlob(url, guessed, mimeType ?: "application/octet-stream")
    return
  }

  if (url.startsWith("data:", ignoreCase = true)) {
    val savedName = saveDataUriToDownloads(context, url, mimeType)
    if (savedName != null) {
      showToast(context.getString(R.string.downloading_file, savedName))
    } else {
      showToast(context.getString(R.string.download_failed))
    }
    return
  }

  if (!url.startsWith("https://", ignoreCase = true)) {
    showToast(context.getString(R.string.error_https_only))
    return
  }

  val fileName =
    com.example.webview.WebSecurityPolicy.enqueueHttpsDownload(
      context = context,
      url = url,
      userAgent = userAgent,
      contentDisposition = contentDisposition,
      mimeType = mimeType,
    )
  if (fileName != null) {
    showToast(context.getString(R.string.downloading_file, fileName))
  } else {
    showToast(context.getString(R.string.download_failed))
  }
}

private fun saveDataUriToDownloads(
  context: Context,
  dataUri: String,
  fallbackMimeType: String?,
  preferredFileName: String? = null,
): String? {
  return try {
    val commaIndex = dataUri.indexOf(',')
    if (commaIndex == -1) return null
    val header = dataUri.substring(5, commaIndex)
    val payload = dataUri.substring(commaIndex + 1)
    val isBase64 = header.contains(";base64", ignoreCase = true)
    val mimeType =
      header.substringBefore(';').ifBlank { fallbackMimeType ?: "application/octet-stream" }
    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
    val sanitizedPreferred =
      preferredFileName
        ?.trim()
        ?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        ?.takeIf { it.isNotBlank() && it != "downloadfile.bin" }
    val fileName = sanitizedPreferred ?: "download_${System.currentTimeMillis()}.$ext"
    val bytes =
      if (isBase64) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val values =
        ContentValues().apply {
          put(MediaStore.Downloads.DISPLAY_NAME, fileName)
          put(MediaStore.Downloads.MIME_TYPE, mimeType)
          put(MediaStore.Downloads.IS_PENDING, 1)
        }
      val resolver = context.contentResolver
      val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
      resolver.openOutputStream(itemUri)?.use { it.write(bytes) }
      values.clear()
      values.put(MediaStore.Downloads.IS_PENDING, 0)
      resolver.update(itemUri, values, null, null)
    } else {
      @Suppress("DEPRECATION")
      val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
      dir.mkdirs()
      FileOutputStream(File(dir, fileName)).use { it.write(bytes) }
    }
    fileName
  } catch (_: Exception) {
    null
  }
}
