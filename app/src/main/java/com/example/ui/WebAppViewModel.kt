package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppConfig
import com.example.BuildConfig
import com.example.update.ApkDownloadManager
import com.example.update.GitHubReleaseClient
import com.example.update.UpdateDialogState
import com.example.update.UpdateDownloadStatus
import com.example.update.UpdateNotificationHelper
import com.example.update.UpdateVersionParser
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PanelId {
  PRIMARY,
  SECONDARY,
}

data class WebErrorState(
  val isSslError: Boolean,
  val message: String?,
  val failingUrl: String,
  val requiresWebViewRecreate: Boolean = false,
)

data class PullIndicatorState(
  val isPullRefreshing: Boolean = false,
  val pullOffsetPx: Float = 0f,
  val pullThresholdPx: Float = 1f,
) {
  val pullFraction: Float
    get() = (pullOffsetPx / pullThresholdPx.coerceAtLeast(1f)).coerceIn(0f, 1.3f)
}

data class PanelState(
  val isLoading: Boolean = true,
  val canGoBack: Boolean = false,
  val canGoForward: Boolean = false,
  val errorState: WebErrorState? = null,
  val webViewSessionKey: Int = 0,
  val lastUrl: String = AppConfig.HOME_URL,
)

data class WebUiState(
  val isSplashVisible: Boolean = true,
  val isSplitScreen: Boolean = false,
  val activePanel: PanelId = PanelId.PRIMARY,
  val splitRatio: Float = 0.5f,
  val primaryPanel: PanelState = PanelState(),
  val secondaryPanel: PanelState = PanelState(),
  val isMenuExpanded: Boolean = false,
  val showExitDialog: Boolean = false,
  val updateDialogState: UpdateDialogState? = null,
) {
  val activePanelState: PanelState
    get() = if (isSplitScreen && activePanel == PanelId.SECONDARY) secondaryPanel else primaryPanel
}

class WebAppViewModel(application: Application) : AndroidViewModel(application) {
  private val _uiState = MutableStateFlow(WebUiState())
  val uiState: StateFlow<WebUiState> = _uiState.asStateFlow()

  // Flow berfrekuensi tinggi dipisah per panel agar tidak memicu recomposition seluruh layar
  private val _primaryProgress = MutableStateFlow(0)
  val primaryProgress: StateFlow<Int> = _primaryProgress.asStateFlow()

  private val _secondaryProgress = MutableStateFlow(0)
  val secondaryProgress: StateFlow<Int> = _secondaryProgress.asStateFlow()

  private val _primaryPullState = MutableStateFlow(PullIndicatorState())
  val primaryPullState: StateFlow<PullIndicatorState> = _primaryPullState.asStateFlow()

  private val _secondaryPullState = MutableStateFlow(PullIndicatorState())
  val secondaryPullState: StateFlow<PullIndicatorState> = _secondaryPullState.asStateFlow()

  private val _primaryThemeColor = MutableStateFlow<Int?>(null)
  val primaryThemeColor: StateFlow<Int?> = _primaryThemeColor.asStateFlow()

  private val _secondaryThemeColor = MutableStateFlow<Int?>(null)
  val secondaryThemeColor: StateFlow<Int?> = _secondaryThemeColor.asStateFlow()

  private val apkDownloadManager = ApkDownloadManager(application.applicationContext)
  private var updatePollJob: Job? = null
  private var isAppInForeground = true
  private var lastNotifiedPercent = -1
  private var minSplashElapsed = false
  private var firstLoadSettled = false

  init {
    viewModelScope.launch {
      delay(AppConfig.SPLASH_MIN_DURATION_MS)
      minSplashElapsed = true
      tryDismissSplash()
    }
    viewModelScope.launch {
      delay(AppConfig.SPLASH_MAX_DURATION_MS)
      firstLoadSettled = true
      tryDismissSplash()
    }
    checkForUpdatesInBackground()
  }

  fun progressFlow(panelId: PanelId): StateFlow<Int> =
    if (panelId == PanelId.PRIMARY) primaryProgress else secondaryProgress

  fun pullStateFlow(panelId: PanelId): StateFlow<PullIndicatorState> =
    if (panelId == PanelId.PRIMARY) primaryPullState else secondaryPullState

  fun themeColorFlow(panelId: PanelId): StateFlow<Int?> =
    if (panelId == PanelId.PRIMARY) primaryThemeColor else secondaryThemeColor

  private fun progressMutable(panelId: PanelId) =
    if (panelId == PanelId.PRIMARY) _primaryProgress else _secondaryProgress

  private fun pullMutable(panelId: PanelId) =
    if (panelId == PanelId.PRIMARY) _primaryPullState else _secondaryPullState

  private fun themeColorMutable(panelId: PanelId) =
    if (panelId == PanelId.PRIMARY) _primaryThemeColor else _secondaryThemeColor

  private fun tryDismissSplash() {
    if (minSplashElapsed && firstLoadSettled) {
      _uiState.update { it.copy(isSplashVisible = false) }
    }
  }

  private fun updatePanel(panelId: PanelId, transform: (PanelState) -> PanelState) {
    _uiState.update { state ->
      if (panelId == PanelId.PRIMARY) {
        state.copy(primaryPanel = transform(state.primaryPanel))
      } else {
        state.copy(secondaryPanel = transform(state.secondaryPanel))
      }
    }
  }

  fun setActivePanel(panelId: PanelId) {
    if (panelId == PanelId.SECONDARY && !_uiState.value.isSplitScreen) return
    if (_uiState.value.activePanel != panelId) {
      _uiState.update { it.copy(activePanel = panelId) }
    }
  }

  fun toggleSplitScreen() {
    _uiState.update { state ->
      if (state.isSplitScreen) {
        _secondaryProgress.value = 0
        _secondaryPullState.value = PullIndicatorState()
        _secondaryThemeColor.value = null
        state.copy(
          isSplitScreen = false,
          activePanel = PanelId.PRIMARY,
          isMenuExpanded = false,
        )
      } else {
        val nextKey = state.secondaryPanel.webViewSessionKey + 1
        _secondaryProgress.value = 10
        _secondaryPullState.value = PullIndicatorState()
        _secondaryThemeColor.value = null
        state.copy(
          isSplitScreen = true,
          activePanel = PanelId.SECONDARY,
          isMenuExpanded = false,
          secondaryPanel =
            PanelState(
              isLoading = true,
              webViewSessionKey = nextKey,
              lastUrl = AppConfig.HOME_URL,
            ),
        )
      }
    }
  }

  fun updateSplitRatio(newRatio: Float) {
    val clamped = newRatio.coerceIn(0.25f, 0.75f)
    _uiState.update { it.copy(splitRatio = clamped) }
  }

  fun onThemeColorChanged(panelId: PanelId, argb: Int?) {
    themeColorMutable(panelId).value = argb
  }

  fun onPageStarted(panelId: PanelId, url: String?, canGoBack: Boolean, canGoForward: Boolean) {
    updatePanel(panelId) { panel ->
      val nextUrl =
        if (!url.isNullOrBlank() && url.startsWith("https://", ignoreCase = true)) url
        else panel.lastUrl
      panel.copy(
        isLoading = true,
        errorState = null,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
        lastUrl = nextUrl,
      )
    }
  }

  fun onProgressChanged(panelId: PanelId, newProgress: Int) {
    val clamped = newProgress.coerceIn(0, 100)
    progressMutable(panelId).value = clamped
    val finished = clamped >= 100
    if (finished) {
      if (panelId == PanelId.PRIMARY) {
        firstLoadSettled = true
      }
      pullMutable(panelId).update { it.copy(isPullRefreshing = false) }
    }
    updatePanel(panelId) { it.copy(isLoading = !finished) }
    if (finished && panelId == PanelId.PRIMARY) {
      tryDismissSplash()
    }
  }

  fun onPageFinished(panelId: PanelId, canGoBack: Boolean, canGoForward: Boolean) {
    if (panelId == PanelId.PRIMARY) {
      firstLoadSettled = true
    }
    progressMutable(panelId).value = 100
    pullMutable(panelId).update { it.copy(isPullRefreshing = false) }
    updatePanel(panelId) {
      it.copy(
        isLoading = false,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
      )
    }
    if (panelId == PanelId.PRIMARY) {
      tryDismissSplash()
    }
  }

  fun onNavigationHistoryChanged(panelId: PanelId, canGoBack: Boolean, canGoForward: Boolean) {
    updatePanel(panelId) {
      it.copy(
        canGoBack = canGoBack,
        canGoForward = canGoForward,
      )
    }
  }

  fun onErrorReceived(panelId: PanelId, isSslError: Boolean, message: String?, failingUrl: String) {
    if (panelId == PanelId.PRIMARY) {
      firstLoadSettled = true
    }
    pullMutable(panelId).update { it.copy(isPullRefreshing = false) }
    updatePanel(panelId) {
      it.copy(
        isLoading = false,
        errorState =
          WebErrorState(
            isSslError = isSslError,
            message = message,
            failingUrl = failingUrl,
          ),
      )
    }
    if (panelId == PanelId.PRIMARY) {
      tryDismissSplash()
    }
  }

  fun onRendererCrashed(panelId: PanelId, message: String, failingUrl: String) {
    if (panelId == PanelId.PRIMARY) {
      firstLoadSettled = true
    }
    pullMutable(panelId).update { it.copy(isPullRefreshing = false) }
    updatePanel(panelId) {
      it.copy(
        isLoading = false,
        canGoBack = false,
        canGoForward = false,
        errorState =
          WebErrorState(
            isSslError = false,
            message = message,
            failingUrl = failingUrl,
            requiresWebViewRecreate = true,
          ),
      )
    }
    if (panelId == PanelId.PRIMARY) {
      tryDismissSplash()
    }
  }

  fun recreateWebViewSession(panelId: PanelId) {
    progressMutable(panelId).value = 10
    pullMutable(panelId).value = PullIndicatorState()
    updatePanel(panelId) {
      it.copy(
        webViewSessionKey = it.webViewSessionKey + 1,
        errorState = null,
        isLoading = true,
        canGoBack = false,
        canGoForward = false,
      )
    }
  }

  fun onRetryRequested(panelId: PanelId) {
    progressMutable(panelId).value = 10
    updatePanel(panelId) {
      it.copy(
        errorState = null,
        isLoading = true,
      )
    }
  }

  fun onPullOffsetChanged(panelId: PanelId, pullPx: Float, thresholdPx: Float) {
    pullMutable(panelId).update {
      it.copy(
        pullOffsetPx = pullPx,
        pullThresholdPx = thresholdPx,
      )
    }
  }

  fun onPullRefreshTriggered(panelId: PanelId) {
    pullMutable(panelId).update {
      it.copy(
        isPullRefreshing = true,
        pullOffsetPx = 0f,
      )
    }
    updatePanel(panelId) { it.copy(errorState = null) }
  }

  fun toggleMenu() {
    _uiState.update { it.copy(isMenuExpanded = !it.isMenuExpanded) }
  }

  fun closeMenu() {
    _uiState.update { it.copy(isMenuExpanded = false) }
  }

  fun requestExitDialog() {
    _uiState.update { it.copy(isMenuExpanded = false, showExitDialog = true) }
  }

  fun dismissExitDialog() {
    _uiState.update { it.copy(showExitDialog = false) }
  }

  fun onAppForegroundChanged(inForeground: Boolean) {
    isAppInForeground = inForeground
  }

  fun minimizeUpdateDialog() {
    _uiState.update { state ->
      val current = state.updateDialogState ?: return@update state
      state.copy(updateDialogState = current.copy(isDialogVisible = false))
    }
  }

  fun expandUpdateDialog() {
    _uiState.update { state ->
      val current = state.updateDialogState ?: return@update state
      state.copy(updateDialogState = current.copy(isDialogVisible = true))
    }
  }

  fun dismissUpdateDialog() {
    val status = _uiState.value.updateDialogState?.status
    if (status is UpdateDownloadStatus.Downloading) {
      // Tetap simpan banner kecil agar pengguna tidak kehilangan progres unduhan
      minimizeUpdateDialog()
    } else {
      _uiState.update { it.copy(updateDialogState = null) }
    }
  }

  fun dismissUpdateBanner() {
    _uiState.update { it.copy(updateDialogState = null) }
  }

  fun refreshUpdateNotificationIfNeeded() {
    val current = _uiState.value.updateDialogState ?: return
    val appContext = getApplication<Application>().applicationContext
    when (val status = current.status) {
      is UpdateDownloadStatus.Downloading -> {
        UpdateNotificationHelper.showDownloading(
          context = appContext,
          tagName = current.release.tagName,
          progressPercent = status.progressPercent,
          downloadedBytes = status.downloadedBytes,
          totalBytes = status.totalBytes,
        )
      }
      is UpdateDownloadStatus.Ready -> {
        UpdateNotificationHelper.showReadyToInstall(
          context = appContext,
          tagName = current.release.tagName,
          releaseNotes = current.release.notes,
          downloadId = status.downloadId,
          fallbackReleaseUrl = current.release.htmlUrl,
        )
      }
      is UpdateDownloadStatus.Failed -> {
        UpdateNotificationHelper.showFailed(
          context = appContext,
          tagName = current.release.tagName,
          fallbackReleaseUrl = current.release.htmlUrl,
        )
      }
      UpdateDownloadStatus.Idle -> Unit
    }
  }

  fun retryUpdateDownload() {
    val current = _uiState.value.updateDialogState ?: return
    val downloadId = apkDownloadManager.getOrEnqueueDownload(current.release, forceRestart = true)
    lastNotifiedPercent = -1
    if (downloadId != null) {
      _uiState.update {
        it.copy(
          updateDialogState =
            current.copy(
              status = UpdateDownloadStatus.Downloading(0, 0L, -1L),
              isDialogVisible = true,
            )
        )
      }
      startPollingUpdateDownload(downloadId)
    } else {
      _uiState.update {
        it.copy(updateDialogState = current.copy(status = UpdateDownloadStatus.Failed))
      }
      UpdateNotificationHelper.showFailed(
        context = getApplication<Application>().applicationContext,
        tagName = current.release.tagName,
        fallbackReleaseUrl = current.release.htmlUrl,
      )
    }
  }

  fun installReadyUpdate() {
    val current = _uiState.value.updateDialogState ?: return
    val ready = current.status as? UpdateDownloadStatus.Ready ?: return
    apkDownloadManager.markAutoTriggeredInstall(current.release.tagName)
    apkDownloadManager.openInstallerOrFallback(ready.downloadId, current.release.htmlUrl)
  }

  fun openUpdateReleaseInBrowser() {
    val current = _uiState.value.updateDialogState ?: return
    apkDownloadManager.openInstallerOrFallback(-1L, current.release.htmlUrl)
  }

  private fun checkForUpdatesInBackground() {
    viewModelScope.launch {
      delay(1_800L)
      val latest = GitHubReleaseClient.fetchLatestRelease() ?: return@launch
      if (UpdateVersionParser.compareSemver(latest.tagName, BuildConfig.VERSION_NAME) <= 0) {
        return@launch
      }
      val appContext = getApplication<Application>().applicationContext
      val downloadId = apkDownloadManager.getOrEnqueueDownload(latest)
      val initialStatus =
        if (downloadId != null) {
          apkDownloadManager.queryDownloadStatus(downloadId)
        } else {
          UpdateDownloadStatus.Failed
        }
      _uiState.update {
        it.copy(
          updateDialogState =
            UpdateDialogState(
              release = latest,
              status = initialStatus,
              isDialogVisible = true,
            )
        )
      }
      when (initialStatus) {
        is UpdateDownloadStatus.Downloading -> {
          lastNotifiedPercent = initialStatus.progressPercent
          UpdateNotificationHelper.showDownloading(
            context = appContext,
            tagName = latest.tagName,
            progressPercent = initialStatus.progressPercent,
            downloadedBytes = initialStatus.downloadedBytes,
            totalBytes = initialStatus.totalBytes,
          )
          startPollingUpdateDownload(downloadId!!)
        }
        is UpdateDownloadStatus.Ready -> {
          UpdateNotificationHelper.showReadyToInstall(
            context = appContext,
            tagName = latest.tagName,
            releaseNotes = latest.notes,
            downloadId = initialStatus.downloadId,
            fallbackReleaseUrl = latest.htmlUrl,
          )
          if (isAppInForeground && !apkDownloadManager.hasAutoTriggeredInstall(latest.tagName)) {
            apkDownloadManager.markAutoTriggeredInstall(latest.tagName)
            apkDownloadManager.openInstallerOrFallback(initialStatus.downloadId, latest.htmlUrl)
          }
        }
        is UpdateDownloadStatus.Failed -> {
          UpdateNotificationHelper.showFailed(
            context = appContext,
            tagName = latest.tagName,
            fallbackReleaseUrl = latest.htmlUrl,
          )
        }
        UpdateDownloadStatus.Idle -> Unit
      }
    }
  }

  private fun startPollingUpdateDownload(downloadId: Long) {
    updatePollJob?.cancel()
    updatePollJob =
      viewModelScope.launch {
        val appContext = getApplication<Application>().applicationContext
        while (true) {
          val status = apkDownloadManager.queryDownloadStatus(downloadId)
          val release = _uiState.value.updateDialogState?.release
          _uiState.update { state ->
            val current = state.updateDialogState ?: return@update state
            state.copy(updateDialogState = current.copy(status = status))
          }
          if (release != null) {
            when (status) {
              is UpdateDownloadStatus.Downloading -> {
                if (
                  status.progressPercent != lastNotifiedPercent &&
                    (status.progressPercent == 0 ||
                      status.progressPercent - lastNotifiedPercent >= 2)
                ) {
                  lastNotifiedPercent = status.progressPercent
                  UpdateNotificationHelper.showDownloading(
                    context = appContext,
                    tagName = release.tagName,
                    progressPercent = status.progressPercent,
                    downloadedBytes = status.downloadedBytes,
                    totalBytes = status.totalBytes,
                  )
                }
              }
              is UpdateDownloadStatus.Ready -> {
                UpdateNotificationHelper.showReadyToInstall(
                  context = appContext,
                  tagName = release.tagName,
                  releaseNotes = release.notes,
                  downloadId = status.downloadId,
                  fallbackReleaseUrl = release.htmlUrl,
                )
                if (
                  isAppInForeground &&
                    !apkDownloadManager.hasAutoTriggeredInstall(release.tagName)
                ) {
                  apkDownloadManager.markAutoTriggeredInstall(release.tagName)
                  apkDownloadManager.openInstallerOrFallback(status.downloadId, release.htmlUrl)
                }
              }
              is UpdateDownloadStatus.Failed -> {
                UpdateNotificationHelper.showFailed(
                  context = appContext,
                  tagName = release.tagName,
                  fallbackReleaseUrl = release.htmlUrl,
                )
              }
              UpdateDownloadStatus.Idle -> Unit
            }
          }
          if (status is UpdateDownloadStatus.Ready || status is UpdateDownloadStatus.Failed) {
            break
          }
          delay(450L)
        }
      }
  }

  override fun onCleared() {
    updatePollJob?.cancel()
    super.onCleared()
  }
}
