package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppConfig
import com.example.BuildConfig
import com.example.update.ApkDownloadManager
import com.example.update.GitHubReleaseClient
import com.example.update.InstallLaunchResult
import com.example.update.UpdateDialogState
import com.example.update.UpdateDownloadStatus
import com.example.update.UpdateNotificationHelper
import com.example.update.UpdateVersionParser
import com.example.vault.CredentialOrigin
import com.example.vault.LocalCredentialVault
import com.example.vault.PendingCredentialPrompt
import com.example.vault.SavedCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
  val hasLoginForm: Boolean = false,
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
  val completedUpdateVersion: String? = null,
  val savedCredentials: List<SavedCredential> = emptyList(),
  val pendingCredentialPrompt: PendingCredentialPrompt? = null,
  val showSavedCredentialsDialog: Boolean = false,
  val showAutofillPickerDialog: Boolean = false,
  val editingCredential: SavedCredential? = null,
  val showAddEditCredentialDialog: Boolean = false,
  val dismissedAutofillOrigin: String? = null,
) {
  val activePanelState: PanelState
    get() = if (isSplitScreen && activePanel == PanelId.SECONDARY) secondaryPanel else primaryPanel

  val activeNormalizedOrigin: String?
    get() = CredentialOrigin.normalizeHttpsOrigin(activePanelState.lastUrl)

  val matchingActiveCredentials: List<SavedCredential>
    get() {
      val origin = activeNormalizedOrigin ?: return emptyList()
      return savedCredentials.filter { it.origin == origin }
    }

  val showAutofillSuggestion: Boolean
    get() {
      val origin = activeNormalizedOrigin ?: return false
      return activePanelState.hasLoginForm &&
        matchingActiveCredentials.isNotEmpty() &&
        dismissedAutofillOrigin != origin
    }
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
  private val credentialVault = LocalCredentialVault(application.applicationContext)
  private var updatePollJob: Job? = null
  private var isAppInForeground = true
  private var pendingInstallAfterPermission = false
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
    val justUpdated = apkDownloadManager.getJustUpdatedVersion()
    if (justUpdated != null) {
      _uiState.update { it.copy(completedUpdateVersion = justUpdated) }
    }
    loadSavedCredentials()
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
    val newOrigin = CredentialOrigin.normalizeHttpsOrigin(url)
    _uiState.update { state ->
      val updatedPanel =
        (if (panelId == PanelId.PRIMARY) state.primaryPanel else state.secondaryPanel).let { panel ->
          val nextUrl =
            if (!url.isNullOrBlank() && url.startsWith("https://", ignoreCase = true)) url
            else panel.lastUrl
          val originChanged =
            newOrigin != null && newOrigin != CredentialOrigin.normalizeHttpsOrigin(panel.lastUrl)
          panel.copy(
            isLoading = true,
            errorState = null,
            canGoBack = canGoBack,
            canGoForward = canGoForward,
            lastUrl = nextUrl,
            hasLoginForm = if (originChanged) false else panel.hasLoginForm,
          )
        }
      val nextDismissed =
        if (
          panelId == state.activePanel &&
            newOrigin != null &&
            state.dismissedAutofillOrigin != null &&
            state.dismissedAutofillOrigin != newOrigin
        ) {
          null
        } else {
          state.dismissedAutofillOrigin
        }
      if (panelId == PanelId.PRIMARY) {
        state.copy(primaryPanel = updatedPanel, dismissedAutofillOrigin = nextDismissed)
      } else {
        state.copy(secondaryPanel = updatedPanel, dismissedAutofillOrigin = nextDismissed)
      }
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

  fun onLoginFormPresenceChanged(panelId: PanelId, url: String, hasLoginForm: Boolean) {
    updatePanel(panelId) { panel ->
      val nextUrl =
        if (url.startsWith("https://", ignoreCase = true)) url else panel.lastUrl
      panel.copy(lastUrl = nextUrl, hasLoginForm = hasLoginForm)
    }
  }

  fun onCredentialsSubmitted(origin: String, username: String, password: String) {
    viewModelScope.launch {
      val prompt =
        withContext(Dispatchers.IO) {
          credentialVault.buildSavePromptIfNeeded(origin, username, password)
        }
      if (prompt != null) {
        _uiState.update { it.copy(pendingCredentialPrompt = prompt) }
      }
    }
  }

  private fun loadSavedCredentials() {
    viewModelScope.launch {
      val loaded = withContext(Dispatchers.IO) { credentialVault.getAll() }
      _uiState.update { it.copy(savedCredentials = loaded) }
    }
  }

  fun savePendingCredential(label: String, username: String, password: String, onSaved: () -> Unit) {
    val prompt = _uiState.value.pendingCredentialPrompt ?: return
    _uiState.update { it.copy(pendingCredentialPrompt = null) }
    viewModelScope.launch {
      val updated =
        withContext(Dispatchers.IO) {
          credentialVault.saveOrUpdate(
            originRaw = prompt.origin,
            label = label,
            username = username,
            password = password,
            existingId = prompt.existingCredentialId,
          )
        }
      _uiState.update { it.copy(savedCredentials = updated) }
      onSaved()
    }
  }

  fun dismissPendingCredentialPrompt() {
    _uiState.update { it.copy(pendingCredentialPrompt = null) }
  }

  fun openSavedCredentialsDialog() {
    loadSavedCredentials()
    _uiState.update { it.copy(isMenuExpanded = false, showSavedCredentialsDialog = true) }
  }

  fun dismissSavedCredentialsDialog() {
    _uiState.update { it.copy(showSavedCredentialsDialog = false) }
  }

  fun openAddCredentialDialog() {
    _uiState.update {
      it.copy(editingCredential = null, showAddEditCredentialDialog = true)
    }
  }

  fun openEditCredentialDialog(credential: SavedCredential) {
    _uiState.update {
      it.copy(editingCredential = credential, showAddEditCredentialDialog = true)
    }
  }

  fun dismissAddEditCredentialDialog() {
    _uiState.update {
      it.copy(editingCredential = null, showAddEditCredentialDialog = false)
    }
  }

  fun saveCredentialEntry(
    origin: String,
    label: String,
    username: String,
    password: String,
    existingId: String?,
    onSaved: () -> Unit,
  ) {
    _uiState.update {
      it.copy(editingCredential = null, showAddEditCredentialDialog = false)
    }
    viewModelScope.launch {
      val updated =
        withContext(Dispatchers.IO) {
          credentialVault.saveOrUpdate(
            originRaw = origin,
            label = label,
            username = username,
            password = password,
            existingId = existingId,
          )
        }
      _uiState.update { it.copy(savedCredentials = updated) }
      onSaved()
    }
  }

  fun deleteCredential(credential: SavedCredential, onDeleted: () -> Unit) {
    viewModelScope.launch {
      val updated = withContext(Dispatchers.IO) { credentialVault.deleteById(credential.id) }
      _uiState.update { it.copy(savedCredentials = updated) }
      onDeleted()
    }
  }

  fun openAutofillPicker() {
    _uiState.update { it.copy(showAutofillPickerDialog = true) }
  }

  fun dismissAutofillPicker() {
    _uiState.update { it.copy(showAutofillPickerDialog = false) }
  }

  fun dismissAutofillSuggestionForCurrentOrigin() {
    val origin = _uiState.value.activeNormalizedOrigin
    _uiState.update { it.copy(dismissedAutofillOrigin = origin) }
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

  fun onAppForegroundChanged(inForeground: Boolean, onFeedback: ((String) -> Unit)? = null) {
    isAppInForeground = inForeground
    if (!inForeground) return
    val current = _uiState.value.updateDialogState ?: return
    val ready = current.status as? UpdateDownloadStatus.Ready ?: return
    val hasPermission = apkDownloadManager.canRequestPackageInstalls()
    if (ready.needsPermission != !hasPermission) {
      _uiState.update {
        it.copy(updateDialogState = current.copy(status = ready.copy(needsPermission = !hasPermission)))
      }
    }
    if (pendingInstallAfterPermission && hasPermission) {
      pendingInstallAfterPermission = false
      launchInstallerWithFeedback(ready.fileName, ready.downloadId, onFeedback ?: {})
    }
  }

  fun dismissUpdateDialog() {
    _uiState.update { it.copy(updateDialogState = null) }
  }

  fun dismissUpdateCompletedDialog() {
    apkDownloadManager.clearJustUpdatedVersion()
    _uiState.update { it.copy(completedUpdateVersion = null) }
  }

  fun startOrInstallUpdate(onFeedback: (String) -> Unit) {
    val current = _uiState.value.updateDialogState ?: return
    val appContext = getApplication<Application>().applicationContext
    when (val status = current.status) {
      is UpdateDownloadStatus.Ready -> {
        apkDownloadManager.markAutoTriggeredInstall(current.release.tagName)
        launchInstallerWithFeedback(status.fileName, status.downloadId, onFeedback)
      }
      is UpdateDownloadStatus.Preparing,
      is UpdateDownloadStatus.Downloading -> Unit
      UpdateDownloadStatus.Idle,
      is UpdateDownloadStatus.Failed -> {
        updatePollJob?.cancel()
        lastNotifiedPercent = -1
        _uiState.update {
          it.copy(updateDialogState = current.copy(status = UpdateDownloadStatus.Preparing))
        }
        updatePollJob =
          viewModelScope.launch {
            val result =
              apkDownloadManager.downloadApkDirectly(current.release) { progressStatus ->
                _uiState.update { state ->
                  val existing = state.updateDialogState ?: return@update state
                  state.copy(updateDialogState = existing.copy(status = progressStatus))
                }
                if (progressStatus is UpdateDownloadStatus.Downloading && !isAppInForeground) {
                  if (
                    progressStatus.progressPercent != lastNotifiedPercent &&
                      (progressStatus.progressPercent == 0 ||
                        progressStatus.progressPercent - lastNotifiedPercent >= 5)
                  ) {
                    lastNotifiedPercent = progressStatus.progressPercent
                    UpdateNotificationHelper.showDownloading(
                      context = appContext,
                      tagName = current.release.tagName,
                      progressPercent = progressStatus.progressPercent,
                      downloadedBytes = progressStatus.downloadedBytes,
                      totalBytes = progressStatus.totalBytes,
                    )
                  }
                }
              }

            _uiState.update { state ->
              val existing = state.updateDialogState ?: return@update state
              state.copy(updateDialogState = existing.copy(status = result))
            }

            when (result) {
              is UpdateDownloadStatus.Ready -> {
                if (isAppInForeground) {
                  UpdateNotificationHelper.cancel(appContext)
                  if (!apkDownloadManager.hasAutoTriggeredInstall(current.release.tagName)) {
                    apkDownloadManager.markAutoTriggeredInstall(current.release.tagName)
                    launchInstallerWithFeedback(result.fileName, result.downloadId, onFeedback)
                  }
                } else {
                  UpdateNotificationHelper.showReadyToInstall(
                    context = appContext,
                    tagName = current.release.tagName,
                    fileName = result.fileName,
                  )
                }
              }
              is UpdateDownloadStatus.Failed -> {
                if (!isAppInForeground) {
                  UpdateNotificationHelper.showFailed(
                    context = appContext,
                    tagName = current.release.tagName,
                  )
                }
              }
              else -> Unit
            }
          }
      }
    }
  }

  private fun launchInstallerWithFeedback(
    fileName: String,
    downloadId: Long,
    onFeedback: (String) -> Unit,
  ) {
    val appContext = getApplication<Application>().applicationContext
    when (apkDownloadManager.launchDirectInstaller(fileName = fileName, legacyDownloadId = downloadId)) {
      InstallLaunchResult.LAUNCHED -> {
        pendingInstallAfterPermission = false
        onFeedback(appContext.getString(com.example.R.string.update_opening_installer))
      }
      InstallLaunchResult.NEEDS_PERMISSION -> {
        pendingInstallAfterPermission = true
        onFeedback(appContext.getString(com.example.R.string.update_permission_needed))
      }
      InstallLaunchResult.FAILED -> {
        pendingInstallAfterPermission = false
        onFeedback(appContext.getString(com.example.R.string.update_installer_unavailable))
      }
    }
  }

  private fun checkForUpdatesInBackground() {
    viewModelScope.launch {
      delay(1_800L)
      val latest = GitHubReleaseClient.fetchLatestRelease() ?: return@launch
      if (UpdateVersionParser.compareSemver(latest.tagName, BuildConfig.VERSION_NAME) <= 0) {
        return@launch
      }
      val ready = apkDownloadManager.findReadyUpdateForTag(latest.tagName)
      val initialStatus: UpdateDownloadStatus = ready ?: UpdateDownloadStatus.Idle
      _uiState.update {
        it.copy(
          updateDialogState =
            UpdateDialogState(
              release = latest,
              status = initialStatus,
            )
        )
      }
    }
  }

  override fun onCleared() {
    updatePollJob?.cancel()
    super.onCleared()
  }
}
