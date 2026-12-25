package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.AppConfig
import com.example.R
import com.example.vault.CredentialOrigin
import com.example.webview.AppWebView
import com.example.webview.BackAction
import com.example.webview.BackPressController
import com.example.webview.CameraChooserMode
import com.example.webview.ExportNotificationHelper
import com.example.webview.ExportSaveResult
import com.example.webview.FileAndMediaHelper
import com.example.webview.NavigationDecision
import com.example.webview.SitePermissionStore
import com.example.webview.SitePermissionType
import com.example.webview.WebSecurityPolicy
import java.io.File
import kotlinx.coroutines.launch

private enum class CaptureLaunchKind {
  IMAGE,
  VIDEO,
}

private data class PendingFileChooserState(
  val mimeTypes: Array<String>,
  val allowMultiple: Boolean,
  val cameraMode: CameraChooserMode,
)

private data class PendingSitePermissionPrompt(
  val origin: String,
  val type: SitePermissionType,
  val cameraRequest: PermissionRequest? = null,
  val geoCallback: GeolocationPermissions.Callback? = null,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebAppScreen(
  viewModel: WebAppViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val activity = context as? Activity
  val lifecycleOwner = LocalLifecycleOwner.current

  val backPressController = remember { BackPressController() }
  var activeToast by remember { mutableStateOf<Toast?>(null) }

  fun showToast(message: String) {
    activeToast?.cancel()
    activeToast = Toast.makeText(context, message, Toast.LENGTH_SHORT).also { it.show() }
  }

  var primaryWebView by remember { mutableStateOf<AppWebView?>(null) }
  var secondaryWebView by remember { mutableStateOf<AppWebView?>(null) }
  var lastRendererAutoRecoverPrimaryMs by remember { mutableLongStateOf(0L) }
  var lastRendererAutoRecoverSecondaryMs by remember { mutableLongStateOf(0L) }

  fun webViewFor(panelId: PanelId): AppWebView? =
    if (panelId == PanelId.PRIMARY) primaryWebView else secondaryWebView

  fun setWebViewFor(panelId: PanelId, wv: AppWebView?) {
    if (panelId == PanelId.PRIMARY) primaryWebView = wv else secondaryWebView = wv
  }

  // Fullscreen HTML5 video view state
  var customVideoView by remember { mutableStateOf<View?>(null) }
  var customVideoCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

  val coroutineScope = rememberCoroutineScope()
  val sitePermissionStore = remember { SitePermissionStore(context.applicationContext) }

  // Live permission status state for the "Izin Akses" dialog
  var showPermissionsDialog by remember { mutableStateOf(false) }
  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    )
  }
  var hasLocationPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    )
  }
  var isGpsEnabled by remember {
    mutableStateOf(FileAndMediaHelper.isDeviceLocationEnabled(context))
  }
  var savedSiteDecisionCount by remember {
    mutableIntStateOf(sitePermissionStore.countSavedDecisions())
  }

  fun refreshPermissionStatuses() {
    hasCameraPermission =
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    hasLocationPermission =
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    isGpsEnabled = FileAndMediaHelper.isDeviceLocationEnabled(context)
    savedSiteDecisionCount = sitePermissionStore.countSavedDecisions()
  }

  // File import / export / camera capture callback state
  var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
  var pendingFileChooser by remember { mutableStateOf<PendingFileChooserState?>(null) }
  var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
  var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
  var pendingCaptureKind by remember { mutableStateOf<CaptureLaunchKind?>(null) }

  fun cancelPendingFileCallback() {
    pendingFileCallback?.onReceiveValue(null)
    pendingFileCallback = null
    pendingFileChooser = null
  }

  fun clearTempCaptureFile(deleteFile: Boolean) {
    if (deleteFile) {
      runCatching { pendingCaptureFile?.delete() }
    }
    pendingCaptureFile = null
    pendingCaptureUri = null
  }

  val singleFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
      pendingFileCallback = null
    }

  val multiFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      pendingFileCallback?.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
      pendingFileCallback = null
    }

  val createDocumentLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
      pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
      pendingFileCallback = null
    }

  val takePictureLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
      val capturedUri = pendingCaptureUri
      clearTempCaptureFile(deleteFile = !success)
      pendingFileCallback?.onReceiveValue(
        if (success && capturedUri != null) arrayOf(capturedUri) else null
      )
      pendingFileCallback = null
    }

  val captureVideoLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
      val capturedUri = pendingCaptureUri
      clearTempCaptureFile(deleteFile = !success)
      pendingFileCallback?.onReceiveValue(
        if (success && capturedUri != null) arrayOf(capturedUri) else null
      )
      pendingFileCallback = null
    }

  fun launchFilePicker(mimeTypes: Array<String>, allowMultiple: Boolean) {
    try {
      if (allowMultiple) {
        multiFileLauncher.launch(mimeTypes)
      } else {
        singleFileLauncher.launch(mimeTypes)
      }
    } catch (_: ActivityNotFoundException) {
      cancelPendingFileCallback()
      showToast(context.getString(R.string.file_picker_unavailable))
    } catch (_: Exception) {
      cancelPendingFileCallback()
      showToast(context.getString(R.string.file_picker_unavailable))
    }
  }

  fun launchCameraCaptureNow(kind: CaptureLaunchKind) {
    val isVideo = kind == CaptureLaunchKind.VIDEO
    val created = FileAndMediaHelper.createTempCameraCaptureFile(context, isVideo)
    if (created == null) {
      cancelPendingFileCallback()
      showToast(context.getString(R.string.permission_camera_unavailable))
      return
    }
    pendingCaptureFile = created.first
    pendingCaptureUri = created.second
    try {
      if (isVideo) {
        captureVideoLauncher.launch(created.second)
      } else {
        takePictureLauncher.launch(created.second)
      }
    } catch (_: ActivityNotFoundException) {
      clearTempCaptureFile(deleteFile = true)
      cancelPendingFileCallback()
      showToast(context.getString(R.string.permission_camera_unavailable))
    } catch (_: Exception) {
      clearTempCaptureFile(deleteFile = true)
      cancelPendingFileCallback()
      showToast(context.getString(R.string.permission_camera_unavailable))
    }
  }

  // Camera & Location runtime permission state + per-origin consent dialog for linked HTTPS apps
  var pendingCameraRequest by remember { mutableStateOf<PermissionRequest?>(null) }
  var pendingGeoOrigin by remember { mutableStateOf<String?>(null) }
  var pendingGeoCallback by remember { mutableStateOf<GeolocationPermissions.Callback?>(null) }
  var pendingSitePermission by remember { mutableStateOf<PendingSitePermissionPrompt?>(null) }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      refreshPermissionStatuses()
      val captureKind = pendingCaptureKind
      pendingCaptureKind = null
      if (captureKind != null) {
        if (granted) {
          launchCameraCaptureNow(captureKind)
        } else {
          cancelPendingFileCallback()
          showToast(context.getString(R.string.permission_camera_denied))
        }
        return@rememberLauncherForActivityResult
      }

      val request = pendingCameraRequest
      pendingCameraRequest = null
      if (request != null) {
        if (granted) {
          request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
        } else {
          request.deny()
          showToast(context.getString(R.string.permission_camera_denied))
        }
      } else if (!granted) {
        showToast(context.getString(R.string.permission_camera_denied))
      }
    }

  val locationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      refreshPermissionStatuses()
      val origin = pendingGeoOrigin
      val callback = pendingGeoCallback
      pendingGeoOrigin = null
      pendingGeoCallback = null
      val granted =
        result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
          result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
      if (origin != null && callback != null) {
        callback.invoke(origin, granted, false)
        if (!granted) {
          showToast(context.getString(R.string.permission_location_denied))
        } else if (!FileAndMediaHelper.isDeviceLocationEnabled(context)) {
          showToast(context.getString(R.string.permission_gps_disabled))
        }
      } else {
        if (!granted) {
          showToast(context.getString(R.string.permission_location_denied))
        } else if (!FileAndMediaHelper.isDeviceLocationEnabled(context)) {
          showToast(context.getString(R.string.permission_gps_disabled))
        }
      }
    }

  fun startCameraCaptureFlow(kind: CaptureLaunchKind) {
    val granted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    if (granted) {
      launchCameraCaptureNow(kind)
    } else {
      pendingCaptureKind = kind
      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }

  fun grantOrRequestWebCamera(request: PermissionRequest) {
    val granted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    if (granted) {
      request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
    } else {
      pendingCameraRequest?.deny()
      pendingCameraRequest = request
      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }

  fun grantOrRequestWebLocation(origin: String, callback: GeolocationPermissions.Callback) {
    val hasFine =
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    val hasCoarse =
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    if (hasFine || hasCoarse) {
      callback.invoke(origin, true, false)
      if (!FileAndMediaHelper.isDeviceLocationEnabled(context)) {
        showToast(context.getString(R.string.permission_gps_disabled))
      }
    } else {
      pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
      pendingGeoOrigin = origin
      pendingGeoCallback = callback
      locationPermissionLauncher.launch(
        arrayOf(
          Manifest.permission.ACCESS_COARSE_LOCATION,
          Manifest.permission.ACCESS_FINE_LOCATION,
        )
      )
    }
  }

  fun dismissPendingSitePermission(denyAndForget: Boolean) {
    val prompt = pendingSitePermission ?: return
    pendingSitePermission = null
    if (denyAndForget) {
      sitePermissionStore.rememberDecision(prompt.origin, prompt.type, false)
      savedSiteDecisionCount = sitePermissionStore.countSavedDecisions()
    }
    prompt.cameraRequest?.deny()
    prompt.geoCallback?.invoke(prompt.origin, false, false)
  }

  fun handleAsyncExport(dataUrl: String, fileName: String, mimeType: String) {
    coroutineScope.launch {
      when (
        val result =
          FileAndMediaHelper.saveExportedDataToDownloads(
            context = context,
            dataUri = dataUrl,
            fallbackMimeType = mimeType,
            preferredFileName = fileName,
          )
      ) {
        is ExportSaveResult.Saved -> {
          ExportNotificationHelper.showExportSaved(context, result)
          showToast(context.getString(R.string.file_export_saved, result.fileName))
        }
        ExportSaveResult.TooLarge -> {
          showToast(context.getString(R.string.file_export_too_large))
        }
        ExportSaveResult.Failed -> {
          showToast(context.getString(R.string.download_failed))
        }
      }
    }
  }

  fun destroyWebView(wv: AppWebView?) {
    if (wv == null) return
    wv.stopLoading()
    (wv.parent as? ViewGroup)?.removeView(wv)
    wv.destroy()
  }

  // Hancurkan WebView sekunder segera saat Split Screen ditutup untuk menghemat RAM
  LaunchedEffect(uiState.isSplitScreen) {
    if (!uiState.isSplitScreen && secondaryWebView != null) {
      destroyWebView(secondaryWebView)
      secondaryWebView = null
    }
  }

  // Sinkronisasi lifecycle WebView; flush cookie HANYA pada ON_PAUSE
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> {
          refreshPermissionStatuses()
          viewModel.onAppForegroundChanged(true, ::showToast)
          primaryWebView?.onResume()
          secondaryWebView?.onResume()
        }
        Lifecycle.Event.ON_PAUSE -> {
          viewModel.onAppForegroundChanged(false)
          primaryWebView?.onPause()
          secondaryWebView?.onPause()
          CookieManager.getInstance().flush()
        }
        Lifecycle.Event.ON_DESTROY -> {
          cancelPendingFileCallback()
          clearTempCaptureFile(deleteFile = true)
          pendingCameraRequest?.deny()
          pendingCameraRequest = null
          pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
          pendingGeoCallback = null
          dismissPendingSitePermission(denyAndForget = false)
          destroyWebView(primaryWebView)
          primaryWebView = null
          destroyWebView(secondaryWebView)
          secondaryWebView = null
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  // Prioritas tombol Back: keluar fullscreen video -> tutup dialog -> goBack() -> ketuk 2x keluar
  BackHandler {
    if (customVideoView != null) {
      customVideoCallback?.onCustomViewHidden()
      customVideoView = null
      customVideoCallback = null
      return@BackHandler
    }

    if (pendingFileChooser != null) {
      cancelPendingFileCallback()
      return@BackHandler
    }

    if (pendingSitePermission != null) {
      dismissPendingSitePermission(denyAndForget = false)
      return@BackHandler
    }

    if (showPermissionsDialog) {
      showPermissionsDialog = false
      return@BackHandler
    }

    if (uiState.showAddEditCredentialDialog) {
      viewModel.dismissAddEditCredentialDialog()
      return@BackHandler
    }

    if (uiState.showAutofillPickerDialog) {
      viewModel.dismissAutofillPicker()
      return@BackHandler
    }

    if (uiState.showSavedCredentialsDialog) {
      viewModel.dismissSavedCredentialsDialog()
      return@BackHandler
    }

    if (uiState.pendingCredentialPrompt != null) {
      viewModel.dismissPendingCredentialPrompt()
      return@BackHandler
    }

    if (uiState.completedUpdateVersion != null) {
      viewModel.dismissUpdateCompletedDialog()
      return@BackHandler
    }

    if (uiState.updateDialogState != null) {
      viewModel.dismissUpdateDialog()
      return@BackHandler
    }

    if (uiState.showExitDialog) {
      viewModel.dismissExitDialog()
      return@BackHandler
    }

    val activeWv = webViewFor(uiState.activePanel) ?: primaryWebView
    val canGoBack = activeWv?.canGoBack() == true
    when (backPressController.onBackPressed(canGoBack)) {
      BackAction.GoBack -> {
        viewModel.closeMenu()
        activeWv?.goBack()
      }
      BackAction.ShowExitPrompt -> {
        showToast(context.getString(R.string.press_back_again_to_exit))
      }
      BackAction.ExitApp -> {
        activeToast?.cancel()
        activity?.finish()
      }
    }
  }

  fun reloadPanel(panelId: PanelId) {
    val panelState = if (panelId == PanelId.PRIMARY) uiState.primaryPanel else uiState.secondaryPanel
    val wv = webViewFor(panelId)
    if (wv == null || panelState.errorState?.requiresWebViewRecreate == true) {
      viewModel.recreateWebViewSession(panelId)
      return
    }
    viewModel.onRetryRequested(panelId)
    val current = wv.url
    if (current.isNullOrBlank() || current == "about:blank") {
      wv.loadUrl(panelState.lastUrl.ifBlank { AppConfig.HOME_URL })
    } else {
      wv.reload()
    }
  }

  fun loadHome(panelId: PanelId) {
    val panelState = if (panelId == PanelId.PRIMARY) uiState.primaryPanel else uiState.secondaryPanel
    val wv = webViewFor(panelId)
    if (wv == null || panelState.errorState?.requiresWebViewRecreate == true) {
      viewModel.recreateWebViewSession(panelId)
      return
    }
    viewModel.onRetryRequested(panelId)
    wv.loadUrl(AppConfig.HOME_URL)
  }

  fun copyToClipboard(text: String, isSensitive: Boolean) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("MADHAPPS", text)
    if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      clip.description.extras =
        PersistableBundle().apply {
          putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
    showToast(context.getString(R.string.password_copied_toast))
  }

  fun fillCredentialInActivePanel(credential: com.example.vault.SavedCredential) {
    val activeWv = webViewFor(uiState.activePanel) ?: primaryWebView
    if (activeWv == null) {
      showToast(context.getString(R.string.password_fill_failed_toast))
      return
    }
    activeWv.fillCredentials(
      expectedOrigin = credential.origin,
      username = credential.username,
      password = credential.password,
    ) { filled ->
      if (filled) {
        viewModel.dismissAutofillSuggestionForCurrentOrigin()
        showToast(context.getString(R.string.password_filled_toast))
      } else {
        showToast(context.getString(R.string.password_fill_failed_toast))
      }
    }
  }

  fun openSavedOriginInActivePanel(originUrl: String) {
    val panelId = uiState.activePanel
    val wv = webViewFor(panelId) ?: primaryWebView
    viewModel.dismissSavedCredentialsDialog()
    if (wv != null && originUrl.startsWith("https://", ignoreCase = true)) {
      viewModel.onRetryRequested(panelId)
      wv.loadUrl(originUrl)
    }
  }

  fun buildWebViewForPanel(ctx: Context, panelId: PanelId): AppWebView {
    return createConfiguredWebView(
      context = ctx,
      onUrlIntercepted = { url ->
        when (WebSecurityPolicy.classifyUrl(url)) {
          NavigationDecision.ALLOW_IN_WEBVIEW -> false
          NavigationDecision.OPEN_EXTERNAL_APP -> {
            if (!WebSecurityPolicy.openExternalUri(ctx, url)) {
              showToast(ctx.getString(R.string.external_app_unavailable))
            }
            true
          }
          NavigationDecision.BLOCK_NON_HTTPS -> {
            showToast(ctx.getString(R.string.error_https_only))
            true
          }
        }
      },
      onPageStarted = { wv, url ->
        viewModel.onPageStarted(panelId, url, wv.canGoBack(), wv.canGoForward())
      },
      onPageFinished = { wv ->
        val panelState =
          if (panelId == PanelId.PRIMARY) viewModel.uiState.value.primaryPanel
          else viewModel.uiState.value.secondaryPanel
        if (panelState.errorState == null) {
          wv.installPageObservers()
        }
        viewModel.onPageFinished(panelId, wv.canGoBack(), wv.canGoForward())
      },
      onHistoryUpdated = { wv ->
        viewModel.onNavigationHistoryChanged(panelId, wv.canGoBack(), wv.canGoForward())
      },
      onProgress = { progress -> viewModel.onProgressChanged(panelId, progress) },
      onThemeColorChanged = { argb -> viewModel.onThemeColorChanged(panelId, argb) },
      onCredentialsSubmitted = { origin, username, password ->
        viewModel.onCredentialsSubmitted(origin, username, password)
      },
      onLoginFormPresenceChanged = { pageUrl, hasLoginForm ->
        viewModel.onLoginFormPresenceChanged(panelId, pageUrl, hasLoginForm)
      },
      onMainFrameError = { isSsl, msg, failingUrl ->
        viewModel.onErrorReceived(panelId, isSsl, msg, failingUrl)
      },
      onRendererGone = { crashedWv, didCrash ->
        destroyWebView(crashedWv)
        if (webViewFor(panelId) === crashedWv) {
          setWebViewFor(panelId, null)
        }
        val now = SystemClock.elapsedRealtime()
        val lastRecover =
          if (panelId == PanelId.PRIMARY) lastRendererAutoRecoverPrimaryMs
          else lastRendererAutoRecoverSecondaryMs
        if (!didCrash && now - lastRecover > 10_000L) {
          if (panelId == PanelId.PRIMARY) lastRendererAutoRecoverPrimaryMs = now
          else lastRendererAutoRecoverSecondaryMs = now
          viewModel.recreateWebViewSession(panelId)
        } else {
          val fallbackUrl =
            if (panelId == PanelId.PRIMARY) viewModel.uiState.value.primaryPanel.lastUrl
            else viewModel.uiState.value.secondaryPanel.lastUrl
          viewModel.onRendererCrashed(
            panelId = panelId,
            message = ctx.getString(R.string.error_renderer_crashed),
            failingUrl = fallbackUrl,
          )
        }
      },
      onShowFileChooser = { callback, params ->
        cancelPendingFileCallback()
        pendingFileCallback = callback
        val mode = params?.mode ?: WebChromeClient.FileChooserParams.MODE_OPEN
        if (mode == WebChromeClient.FileChooserParams.MODE_SAVE) {
          val hint =
            FileAndMediaHelper.sanitizeExportFileName(
              rawName = params?.filenameHint,
              mimeType = params?.acceptTypes?.firstOrNull(),
            )
          try {
            createDocumentLauncher.launch(hint)
          } catch (_: ActivityNotFoundException) {
            cancelPendingFileCallback()
            showToast(ctx.getString(R.string.file_picker_unavailable))
          }
          true
        } else {
          val mimeTypes = FileAndMediaHelper.extractAcceptedMimeTypes(params?.acceptTypes)
          val allowMultiple = mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
          val isCapture = params?.isCaptureEnabled == true
          val cameraMode = FileAndMediaHelper.shouldOfferCameraOption(params?.acceptTypes, isCapture)
          when {
            isCapture && cameraMode == CameraChooserMode.VIDEO_ONLY -> {
              startCameraCaptureFlow(CaptureLaunchKind.VIDEO)
            }
            isCapture && cameraMode == CameraChooserMode.IMAGE_ONLY -> {
              startCameraCaptureFlow(CaptureLaunchKind.IMAGE)
            }
            cameraMode != CameraChooserMode.NONE -> {
              pendingFileChooser =
                PendingFileChooserState(
                  mimeTypes = mimeTypes,
                  allowMultiple = allowMultiple,
                  cameraMode = cameraMode,
                )
            }
            else -> {
              launchFilePicker(mimeTypes, allowMultiple)
            }
          }
          true
        }
      },
      onCameraPermissionRequested = { request ->
        val origin = request.origin?.toString()
        val wantsCamera =
          request.resources?.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) == true
        val normalizedOrigin = CredentialOrigin.normalizeHttpsOrigin(origin)
        if (normalizedOrigin == null || !wantsCamera) {
          request.deny()
        } else if (WebSecurityPolicy.isHomeDomain(normalizedOrigin)) {
          grantOrRequestWebCamera(request)
        } else {
          when (sitePermissionStore.getDecision(normalizedOrigin, SitePermissionType.CAMERA)) {
            true -> grantOrRequestWebCamera(request)
            false -> {
              request.deny()
              showToast(ctx.getString(R.string.permission_camera_denied))
            }
            null -> {
              dismissPendingSitePermission(denyAndForget = false)
              pendingSitePermission =
                PendingSitePermissionPrompt(
                  origin = normalizedOrigin,
                  type = SitePermissionType.CAMERA,
                  cameraRequest = request,
                )
            }
          }
        }
      },
      onPermissionRequestCanceled = { canceled ->
        if (pendingCameraRequest == canceled) {
          pendingCameraRequest = null
        }
        if (pendingSitePermission?.cameraRequest == canceled) {
          pendingSitePermission = null
        }
      },
      onGeolocationRequested = { origin, callback ->
        val normalizedOrigin = CredentialOrigin.normalizeHttpsOrigin(origin)
        if (normalizedOrigin == null) {
          callback.invoke(origin, false, false)
        } else if (WebSecurityPolicy.isHomeDomain(normalizedOrigin)) {
          grantOrRequestWebLocation(origin, callback)
        } else {
          when (sitePermissionStore.getDecision(normalizedOrigin, SitePermissionType.LOCATION)) {
            true -> grantOrRequestWebLocation(origin, callback)
            false -> {
              callback.invoke(origin, false, false)
              showToast(ctx.getString(R.string.permission_location_denied))
            }
            null -> {
              dismissPendingSitePermission(denyAndForget = false)
              pendingSitePermission =
                PendingSitePermissionPrompt(
                  origin = normalizedOrigin,
                  type = SitePermissionType.LOCATION,
                  geoCallback = callback,
                )
            }
          }
        }
      },
      onDownload = { url, ua, disposition, mimeType ->
        handleDownloadRequest(
          context = ctx,
          webView = webViewFor(panelId),
          url = url,
          userAgent = ua,
          contentDisposition = disposition,
          mimeType = mimeType,
          onDataExportReady = ::handleAsyncExport,
          showToast = ::showToast,
        )
      },
      onDataExportReady = ::handleAsyncExport,
      onExportTooLarge = { showToast(ctx.getString(R.string.file_export_too_large)) },
      onExportFailed = { showToast(ctx.getString(R.string.download_failed)) },
      onShowCustomVideoView = { view, callback ->
        customVideoCallback?.onCustomViewHidden()
        customVideoView = view
        customVideoCallback = callback
      },
      onHideCustomVideoView = {
        customVideoView = null
        customVideoCallback = null
      },
    )
  }

  val latestUiState by rememberUpdatedState(uiState)

  // Pertahankan WebView utama tetap hidup saat toggle Split Screen & rotasi layar
  val primaryPanelSlot = remember {
    movableContentOf {
      val state = latestUiState
      WebPanelContent(
        panelId = PanelId.PRIMARY,
        panelState = state.primaryPanel,
        isSplitScreen = state.isSplitScreen,
        isActivePanel = state.activePanel == PanelId.PRIMARY,
        isSplashVisible = state.isSplashVisible,
        progressFlow = viewModel.progressFlow(PanelId.PRIMARY),
        pullStateFlow = viewModel.pullStateFlow(PanelId.PRIMARY),
        themeColorFlow = viewModel.themeColorFlow(PanelId.PRIMARY),
        onPanelActivated = { viewModel.setActivePanel(PanelId.PRIMARY) },
        onRetry = { reloadPanel(PanelId.PRIMARY) },
        onCreateWebView = { ctx, _ -> buildWebViewForPanel(ctx, PanelId.PRIMARY) },
        onWebViewCreated = { wv -> primaryWebView = wv },
        onPullChanged = { pullPx, thresholdPx ->
          viewModel.onPullOffsetChanged(PanelId.PRIMARY, pullPx, thresholdPx)
        },
        onRefreshTriggered = {
          viewModel.onPullRefreshTriggered(PanelId.PRIMARY)
          reloadPanel(PanelId.PRIMARY)
        },
      )
    }
  }

  val staticInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
  val imeTargetInsets = WindowInsets.imeAnimationTarget.exclude(staticInsets)

  val activeThemeColor by
    viewModel.themeColorFlow(uiState.activePanel).collectAsStateWithLifecycle()

  Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    // Orientasi Split Screen diukur DI LUAR inset keyboard agar keyboard tidak membalik tata letak
    BoxWithConstraints(
      modifier = Modifier.fillMaxSize().windowInsetsPadding(staticInsets),
    ) {
      val useHorizontalSplit = maxWidth >= maxHeight
      val density = LocalDensity.current
      val totalAxisPx =
        with(density) { (if (useHorizontalSplit) maxWidth else maxHeight).toPx() }
          .coerceAtLeast(1f)

      Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(imeTargetInsets)) {
        if (!uiState.isSplitScreen) {
          Box(modifier = Modifier.fillMaxSize()) { primaryPanelSlot() }
        } else if (useHorizontalSplit) {
          Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxHeight().weight(uiState.splitRatio)) {
              primaryPanelSlot()
            }
            SplitDividerHandle(
              isHorizontalSplit = true,
              onDragDeltaPx = { deltaPx ->
                viewModel.updateSplitRatio(uiState.splitRatio + deltaPx / totalAxisPx)
              },
            )
            Box(modifier = Modifier.fillMaxHeight().weight(1f - uiState.splitRatio)) {
              WebPanelContent(
                panelId = PanelId.SECONDARY,
                panelState = uiState.secondaryPanel,
                isSplitScreen = true,
                isActivePanel = uiState.activePanel == PanelId.SECONDARY,
                isSplashVisible = uiState.isSplashVisible,
                progressFlow = viewModel.progressFlow(PanelId.SECONDARY),
                pullStateFlow = viewModel.pullStateFlow(PanelId.SECONDARY),
                themeColorFlow = viewModel.themeColorFlow(PanelId.SECONDARY),
                onPanelActivated = { viewModel.setActivePanel(PanelId.SECONDARY) },
                onRetry = { reloadPanel(PanelId.SECONDARY) },
                onCreateWebView = { ctx, _ -> buildWebViewForPanel(ctx, PanelId.SECONDARY) },
                onWebViewCreated = { wv -> secondaryWebView = wv },
                onPullChanged = { pullPx, thresholdPx ->
                  viewModel.onPullOffsetChanged(PanelId.SECONDARY, pullPx, thresholdPx)
                },
                onRefreshTriggered = {
                  viewModel.onPullRefreshTriggered(PanelId.SECONDARY)
                  reloadPanel(PanelId.SECONDARY)
                },
              )
            }
          }
        } else {
          Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxWidth().weight(uiState.splitRatio)) {
              primaryPanelSlot()
            }
            SplitDividerHandle(
              isHorizontalSplit = false,
              onDragDeltaPx = { deltaPx ->
                viewModel.updateSplitRatio(uiState.splitRatio + deltaPx / totalAxisPx)
              },
            )
            Box(modifier = Modifier.fillMaxWidth().weight(1f - uiState.splitRatio)) {
              WebPanelContent(
                panelId = PanelId.SECONDARY,
                panelState = uiState.secondaryPanel,
                isSplitScreen = true,
                isActivePanel = uiState.activePanel == PanelId.SECONDARY,
                isSplashVisible = uiState.isSplashVisible,
                progressFlow = viewModel.progressFlow(PanelId.SECONDARY),
                pullStateFlow = viewModel.pullStateFlow(PanelId.SECONDARY),
                themeColorFlow = viewModel.themeColorFlow(PanelId.SECONDARY),
                onPanelActivated = { viewModel.setActivePanel(PanelId.SECONDARY) },
                onRetry = { reloadPanel(PanelId.SECONDARY) },
                onCreateWebView = { ctx, _ -> buildWebViewForPanel(ctx, PanelId.SECONDARY) },
                onWebViewCreated = { wv -> secondaryWebView = wv },
                onPullChanged = { pullPx, thresholdPx ->
                  viewModel.onPullOffsetChanged(PanelId.SECONDARY, pullPx, thresholdPx)
                },
                onRefreshTriggered = {
                  viewModel.onPullRefreshTriggered(PanelId.SECONDARY)
                  reloadPanel(PanelId.SECONDARY)
                },
              )
            }
          }
        }

        // Saran Isi Login otomatis (1x ketuk) saat halaman memiliki form password & akun tersimpan
        if (!uiState.isSplashVisible && customVideoView == null) {
          val matching = uiState.matchingActiveCredentials
          AutofillSuggestionBanner(
            visible = uiState.showAutofillSuggestion,
            matchingCount = matching.size,
            onClickFill = {
              if (matching.size == 1) {
                fillCredentialInActivePanel(matching.first())
              } else {
                viewModel.openAutofillPicker()
              }
            },
            onDismiss = { viewModel.dismissAutofillSuggestionForCurrentOrigin() },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
          )
        }

        // Floating Button (tanpa outline) + menu cepat adaptif
        if (!uiState.isSplashVisible && customVideoView == null) {
          val activeState = uiState.activePanelState
          FloatingNavOverlay(
            isExpanded = uiState.isMenuExpanded,
            isSplitScreen = uiState.isSplitScreen,
            canGoBack = activeState.canGoBack,
            canGoForward = activeState.canGoForward,
            dynamicAccentArgb = activeThemeColor,
            onToggleMenu = { viewModel.toggleMenu() },
            onCloseMenu = { viewModel.closeMenu() },
            onBack = {
              val wv = webViewFor(uiState.activePanel)
              if (wv != null && wv.canGoBack()) wv.goBack()
            },
            onForward = {
              val wv = webViewFor(uiState.activePanel)
              if (wv != null && wv.canGoForward()) wv.goForward()
            },
            onHome = { loadHome(uiState.activePanel) },
            onRefresh = { reloadPanel(uiState.activePanel) },
            onToggleSplitScreen = { viewModel.toggleSplitScreen() },
            onOpenSavedPasswords = { viewModel.openSavedCredentialsDialog() },
            onOpenPermissions = {
              refreshPermissionStatuses()
              showPermissionsDialog = true
            },
            onExit = { viewModel.requestExitDialog() },
          )
        }
      }

      // Fullscreen Video Overlay
      customVideoView?.let { videoView ->
        AndroidView(
          factory = { ctx ->
            FrameLayout(ctx).apply {
              setBackgroundColor(android.graphics.Color.BLACK)
              (videoView.parent as? ViewGroup)?.removeView(videoView)
              addView(
                videoView,
                FrameLayout.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.MATCH_PARENT,
                ),
              )
            }
          },
          modifier = Modifier.fillMaxSize().background(Color.Black),
        )
      }

      if (uiState.showExitDialog) {
        ExitConfirmationDialog(
          onConfirmExit = {
            viewModel.dismissExitDialog()
            activity?.finish()
          },
          onDismiss = { viewModel.dismissExitDialog() },
        )
      }

      if (!uiState.isSplashVisible) {
        val completedVersion = uiState.completedUpdateVersion
        if (completedVersion != null) {
          UpdateCompletedDialog(
            versionLabel = completedVersion,
            onDismiss = { viewModel.dismissUpdateCompletedDialog() },
          )
        } else {
          uiState.updateDialogState?.let { updateState ->
            UpdateAvailableDialog(
              updateState = updateState,
              onPrimaryAction = { viewModel.startOrInstallUpdate(::showToast) },
              onDismiss = { viewModel.dismissUpdateDialog() },
            )
          }
        }

        uiState.pendingCredentialPrompt?.let { prompt ->
          SavePasswordDialog(
            prompt = prompt,
            onSave = { label, user, pass ->
              viewModel.savePendingCredential(label, user, pass) {
                showToast(context.getString(R.string.password_saved_toast))
              }
            },
            onDismiss = { viewModel.dismissPendingCredentialPrompt() },
          )
        }

        if (uiState.showAutofillPickerDialog) {
          AutofillPickerDialog(
            credentials = uiState.matchingActiveCredentials,
            onSelect = { selected ->
              viewModel.dismissAutofillPicker()
              fillCredentialInActivePanel(selected)
            },
            onDismiss = { viewModel.dismissAutofillPicker() },
          )
        }

        if (uiState.showSavedCredentialsDialog) {
          SavedCredentialsDialog(
            credentials = uiState.savedCredentials,
            activeUrl = uiState.activePanelState.lastUrl,
            onAddNew = { viewModel.openAddCredentialDialog() },
            onEdit = { item -> viewModel.openEditCredentialDialog(item) },
            onDelete = { item ->
              viewModel.deleteCredential(item) {
                showToast(context.getString(R.string.password_deleted_toast))
              }
            },
            onFill = { item ->
              viewModel.dismissSavedCredentialsDialog()
              fillCredentialInActivePanel(item)
            },
            onOpenOrigin = { origin -> openSavedOriginInActivePanel(origin) },
            onCopyText = { text, isSensitive ->
              copyToClipboard(text, isSensitive = isSensitive)
            },
            onDismiss = { viewModel.dismissSavedCredentialsDialog() },
          )
        }

        if (uiState.showAddEditCredentialDialog) {
          AddEditCredentialDialog(
            initialOrigin = uiState.activeNormalizedOrigin ?: AppConfig.HOME_URL,
            editing = uiState.editingCredential,
            onSave = { origin, label, user, pass, existingId ->
              viewModel.saveCredentialEntry(origin, label, user, pass, existingId) {
                showToast(context.getString(R.string.password_saved_toast))
              }
            },
            onDismiss = { viewModel.dismissAddEditCredentialDialog() },
          )
        }

        pendingFileChooser?.let { chooser ->
          FileImportChooserDialog(
            cameraMode = chooser.cameraMode,
            onTakePhoto = {
              pendingFileChooser = null
              startCameraCaptureFlow(CaptureLaunchKind.IMAGE)
            },
            onRecordVideo = {
              pendingFileChooser = null
              startCameraCaptureFlow(CaptureLaunchKind.VIDEO)
            },
            onPickFiles = {
              pendingFileChooser = null
              launchFilePicker(chooser.mimeTypes, chooser.allowMultiple)
            },
            onDismiss = { cancelPendingFileCallback() },
          )
        }

        pendingSitePermission?.let { prompt ->
          SitePermissionPromptDialog(
            origin = prompt.origin,
            permissionType = prompt.type,
            onAllow = { rememberChoice ->
              pendingSitePermission = null
              if (rememberChoice) {
                sitePermissionStore.rememberDecision(prompt.origin, prompt.type, true)
                savedSiteDecisionCount = sitePermissionStore.countSavedDecisions()
              }
              if (prompt.cameraRequest != null) {
                grantOrRequestWebCamera(prompt.cameraRequest)
              } else if (prompt.geoCallback != null) {
                grantOrRequestWebLocation(prompt.origin, prompt.geoCallback)
              }
            },
            onDeny = { rememberChoice ->
              dismissPendingSitePermission(denyAndForget = rememberChoice)
            },
          )
        }

        if (showPermissionsDialog) {
          AppPermissionsDialog(
            hasCameraPermission = hasCameraPermission,
            hasLocationPermission = hasLocationPermission,
            isGpsEnabled = isGpsEnabled,
            savedSiteDecisionCount = savedSiteDecisionCount,
            onRequestCamera = {
              cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            },
            onRequestLocation = {
              locationPermissionLauncher.launch(
                arrayOf(
                  Manifest.permission.ACCESS_COARSE_LOCATION,
                  Manifest.permission.ACCESS_FINE_LOCATION,
                )
              )
            },
            onOpenGpsSettings = {
              FileAndMediaHelper.openLocationSettings(context)
            },
            onOpenAppSettings = {
              FileAndMediaHelper.openAppPermissionSettings(context)
            },
            onResetSavedSites = {
              sitePermissionStore.clearAll()
              savedSiteDecisionCount = 0
              showToast(context.getString(R.string.perm_sites_cleared_toast))
            },
            onDismiss = { showPermissionsDialog = false },
          )
        }
      }
    }

    // Splash Screen edge-to-edge
    SplashScreenOverlay(visible = uiState.isSplashVisible)
  }
}

@Composable
private fun SplitDividerHandle(
  isHorizontalSplit: Boolean,
  onDragDeltaPx: (Float) -> Unit,
) {
  val description = stringResource(R.string.split_divider_description)
  Box(
    modifier =
      (if (isHorizontalSplit) Modifier.fillMaxHeight().width(16.dp)
      else Modifier.fillMaxWidth().height(16.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
        .semantics { contentDescription = description }
        .testTag("split_divider")
        .pointerInput(isHorizontalSplit) {
          detectDragGestures { change, dragAmount ->
            change.consume()
            onDragDeltaPx(if (isHorizontalSplit) dragAmount.x else dragAmount.y)
          }
        },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        Modifier
          .clip(CircleShape)
          .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))
          .size(
            width = if (isHorizontalSplit) 4.dp else 44.dp,
            height = if (isHorizontalSplit) 44.dp else 4.dp,
          ),
    )
  }
}
