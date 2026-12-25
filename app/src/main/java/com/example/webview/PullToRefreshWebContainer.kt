package com.example.webview

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * WebView ringan dengan default LAYER_TYPE_NONE yang menyediakan JS bridge untuk:
 * 1. Deteksi batas scroll agar pull-to-refresh tidak mengganggu scroll internal / canvas / range.
 * 2. Pengamatan `<meta name="theme-color">` dengan debounce 150ms.
 * 3. Unduhan `blob:https://`.
 */
class AppWebView(context: Context) : WebView(context) {
  @Volatile private var jsAllowsPullToRefresh: Boolean = true
  var onBlobDataReady: ((dataUrl: String, fileName: String, mimeType: String) -> Unit)? = null
  var onBlobDownloadFailed: (() -> Unit)? = null
  var onBlobTooLarge: (() -> Unit)? = null
  var onThemeColorDetected: ((colorArgb: Int?) -> Unit)? = null
  var onCredentialsSubmitted: ((origin: String, username: String, password: String) -> Unit)? = null
  var onLoginFormPresenceChanged: ((url: String, hasLoginForm: Boolean) -> Unit)? = null

  private val scrollBridge =
    object {
      @JavascriptInterface
      fun setCanPullToRefresh(canPull: Boolean) {
        jsAllowsPullToRefresh = canPull
      }

      @JavascriptInterface
      fun onThemeColorChanged(cssColor: String?) {
        val parsed = ThemeColorContrast.parseCssColor(cssColor)
        post { onThemeColorDetected?.invoke(parsed) }
      }

      @JavascriptInterface
      fun onCredentialsSubmitted(username: String?, password: String?) {
        val safeUser = username.orEmpty().trim().take(com.example.vault.LocalCredentialVault.MAX_USERNAME_LENGTH)
        val safePass = password.orEmpty().take(com.example.vault.LocalCredentialVault.MAX_PASSWORD_LENGTH)
        if (safePass.isEmpty()) return
        post {
          // Gunakan URL asli WebView (bukan nilai dari JS) untuk mencegah pemalsuan origin
          val currentOrigin = com.example.vault.CredentialOrigin.normalizeHttpsOrigin(url) ?: return@post
          onCredentialsSubmitted?.invoke(currentOrigin, safeUser, safePass)
        }
      }

      @JavascriptInterface
      fun onLoginFormPresence(hasForm: Boolean) {
        post {
          val currentUrl = url ?: return@post
          onLoginFormPresenceChanged?.invoke(currentUrl, hasForm)
        }
      }

      @JavascriptInterface
      fun onBlobDownloaded(dataUrl: String, fileName: String, mimeType: String) {
        post { onBlobDataReady?.invoke(dataUrl, fileName, mimeType) }
      }

      @JavascriptInterface
      fun onAnchorExport(href: String?, fileName: String?, mimeType: String?) {
        val safeHref = href.orEmpty().trim()
        val safeName = fileName.orEmpty().trim()
        val safeMime = mimeType.orEmpty().trim()
        post {
          when {
            safeHref.startsWith("blob:https://", ignoreCase = true) ->
              downloadHttpsBlob(safeHref, safeName, safeMime.ifBlank { "application/octet-stream" })
            safeHref.startsWith("data:", ignoreCase = true) ->
              onBlobDataReady?.invoke(safeHref, safeName, safeMime)
          }
        }
      }

      @JavascriptInterface
      fun onBlobTooLargeDetected() {
        post { onBlobTooLarge?.invoke() }
      }

      @JavascriptInterface
      fun onBlobFailed() {
        post { onBlobDownloadFailed?.invoke() }
      }
    }

  init {
    addJavascriptInterface(scrollBridge, BRIDGE_NAME)
  }

  fun resetTouchScrollCheck() {
    jsAllowsPullToRefresh = scrollY == 0 && !canScrollVertically(-1)
  }

  fun isAtPageTop(): Boolean {
    return scrollY == 0 && !canScrollVertically(-1) && jsAllowsPullToRefresh
  }

  fun installPageObservers() {
    evaluateJavascript(PAGE_OBSERVERS_JS, null)
  }

  fun refreshThemeColorNow() {
    evaluateJavascript(READ_THEME_COLOR_JS, null)
  }

  fun refreshLoginFormPresence() {
    evaluateJavascript(CHECK_LOGIN_FORM_JS, null)
  }

  fun fillCredentials(
    expectedOrigin: String,
    username: String,
    password: String,
    onResult: (Boolean) -> Unit,
  ) {
    if (!com.example.vault.CredentialOrigin.matchesOrigin(expectedOrigin, url)) {
      onResult(false)
      return
    }
    val quotedUser = org.json.JSONObject.quote(username)
    val quotedPass = org.json.JSONObject.quote(password)
    val js =
      """
      (function() {
        try {
          var userVal = $quotedUser;
          var passVal = $quotedPass;
          function isVisible(el) {
            if (!el || el.disabled || el.readOnly) return false;
            var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
            if (style && (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0')) return false;
            var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
            return !rect || (rect.width > 0 && rect.height > 0);
          }
          function setNativeValue(input, value) {
            var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
            if (setter && setter.set) {
              setter.set.call(input, value);
            } else {
              input.value = value;
            }
            input.dispatchEvent(new Event('input', { bubbles: true }));
            input.dispatchEvent(new Event('change', { bubbles: true }));
          }
          var pwInputs = Array.prototype.slice.call(document.querySelectorAll('input[type="password"]'));
          var pw = pwInputs.filter(isVisible)[0] || pwInputs[0];
          if (!pw) return false;
          var scope = pw.form || document;
          var allInputs = Array.prototype.slice.call(scope.querySelectorAll('input'));
          var pwIdx = allInputs.indexOf(pw);
          var userInput = null;
          for (var i = (pwIdx >= 0 ? pwIdx - 1 : allInputs.length - 1); i >= 0; i--) {
            var cand = allInputs[i];
            var type = (cand.getAttribute('type') || 'text').toLowerCase();
            if ((type === 'email' || type === 'text' || type === 'tel' || type === '') && isVisible(cand)) {
              userInput = cand;
              break;
            }
          }
          if (!userInput && scope !== document) {
            var docInputs = Array.prototype.slice.call(document.querySelectorAll('input'));
            var dIdx = docInputs.indexOf(pw);
            for (var j = (dIdx >= 0 ? dIdx - 1 : docInputs.length - 1); j >= 0; j--) {
              var dc = docInputs[j];
              var dt = (dc.getAttribute('type') || 'text').toLowerCase();
              if ((dt === 'email' || dt === 'text' || dt === 'tel' || dt === '') && isVisible(dc)) {
                userInput = dc;
                break;
              }
            }
          }
          if (userInput && userVal) {
            userInput.focus();
            setNativeValue(userInput, userVal);
          }
          pw.focus();
          setNativeValue(pw, passVal);
          return true;
        } catch (_) {
          return false;
        }
      })();
      """
        .trimIndent()
    evaluateJavascript(js) { result ->
      onResult(result == "true")
    }
  }

  fun downloadHttpsBlob(blobUrl: String, suggestedFileName: String, mimeType: String) {
    if (!blobUrl.startsWith("blob:https://", ignoreCase = true)) {
      onBlobDownloadFailed?.invoke()
      return
    }
    val quotedUrl = org.json.JSONObject.quote(blobUrl)
    val quotedName = org.json.JSONObject.quote(suggestedFileName)
    val quotedMime = org.json.JSONObject.quote(mimeType)
    val js =
      """
      (function() {
        try {
          fetch($quotedUrl)
            .then(function(res) { return res.blob(); })
            .then(function(blob) {
              if (blob.size > 52428800) {
                if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobTooLargeDetected) window.$BRIDGE_NAME.onBlobTooLargeDetected();
                return;
              }
              var reader = new FileReader();
              reader.onloadend = function() {
                if (typeof reader.result === 'string' && window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobDownloaded) {
                  window.$BRIDGE_NAME.onBlobDownloaded(reader.result, $quotedName, blob.type || $quotedMime);
                } else if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) {
                  window.$BRIDGE_NAME.onBlobFailed();
                }
              };
              reader.onerror = function() {
                if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) window.$BRIDGE_NAME.onBlobFailed();
              };
              reader.readAsDataURL(blob);
            })
            .catch(function() {
              if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) window.$BRIDGE_NAME.onBlobFailed();
            });
        } catch (_) {
          if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) window.$BRIDGE_NAME.onBlobFailed();
        }
      })();
      """
        .trimIndent()
    evaluateJavascript(js, null)
  }

  companion object {
    private const val BRIDGE_NAME = "__AppScrollBridge"

    private val READ_THEME_COLOR_JS =
      """
      (function() {
        try {
          if (!window.$BRIDGE_NAME || !window.$BRIDGE_NAME.onThemeColorChanged) return;
          var metas = document.querySelectorAll('meta[name="theme-color"]');
          var chosen = '';
          var isDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches;
          for (var i = 0; i < metas.length; i++) {
            var m = metas[i];
            var media = m.getAttribute('media');
            var content = m.getAttribute('content') || '';
            if (!content) continue;
            if (!media || (window.matchMedia && window.matchMedia(media).matches)) {
              chosen = content;
              if (media) break;
            }
          }
          if (!chosen && isDark) chosen = '';
          window.$BRIDGE_NAME.onThemeColorChanged(chosen);
        } catch (_) {}
      })();
      """
        .trimIndent()

    private val PAGE_OBSERVERS_JS =
      """
      (function() {
        if (!window.__appScrollDetectorInstalled) {
          window.__appScrollDetectorInstalled = true;
          function checkCanPull(target) {
            if ((window.scrollY || window.pageYOffset || 0) > 0) return false;
            if (document.documentElement && document.documentElement.scrollTop > 0) return false;
            if (document.body && document.body.scrollTop > 0) return false;
            var el = target;
            while (el && el !== document && el !== document.documentElement && el !== document.body) {
              if (el.nodeType === 1) {
                var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
                if (style) {
                  if (style.touchAction === 'none' || style.touchAction === 'pan-x') return false;
                  var overflowY = style.overflowY;
                  if ((overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay') &&
                      el.scrollHeight > el.clientHeight && el.scrollTop > 0) {
                    return false;
                  }
                } else if (el.scrollTop > 0) {
                  return false;
                }
                if (el.tagName === 'CANVAS' || (el.tagName === 'INPUT' && el.type === 'range')) {
                  return false;
                }
              }
              el = el.parentElement;
            }
            return true;
          }
          document.addEventListener('touchstart', function(e) {
            try {
              var canPull = checkCanPull(e.target);
              if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.setCanPullToRefresh) {
                window.$BRIDGE_NAME.setCanPullToRefresh(canPull);
              }
            } catch (_) {}
          }, { passive: true, capture: true });
        }

        if (!window.__appThemeColorObserverInstalled) {
          window.__appThemeColorObserverInstalled = true;
          var timer = null;
          var lastSent = null;
          function reportThemeColor() {
            try {
              if (!window.$BRIDGE_NAME || !window.$BRIDGE_NAME.onThemeColorChanged) return;
              var metas = document.querySelectorAll('meta[name="theme-color"]');
              var chosen = '';
              for (var i = 0; i < metas.length; i++) {
                var m = metas[i];
                var media = m.getAttribute('media');
                var content = m.getAttribute('content') || '';
                if (!content) continue;
                if (!media || (window.matchMedia && window.matchMedia(media).matches)) {
                  chosen = content;
                  if (media) break;
                }
              }
              if (chosen !== lastSent) {
                lastSent = chosen;
                window.$BRIDGE_NAME.onThemeColorChanged(chosen);
              }
            } catch (_) {}
          }
          function scheduleReport() {
            if (timer !== null) clearTimeout(timer);
            timer = setTimeout(reportThemeColor, 150);
          }
          reportThemeColor();
          if (window.MutationObserver && document.head) {
            var observer = new MutationObserver(scheduleReport);
            observer.observe(document.head, {
              childList: true,
              subtree: true,
              attributes: true,
              attributeFilter: ['content', 'media', 'name']
            });
          }
          if (window.matchMedia) {
            var mq = window.matchMedia('(prefers-color-scheme: dark)');
            if (mq.addEventListener) mq.addEventListener('change', scheduleReport);
          }
        }

        if (!window.__appCredentialObserverInstalled) {
          window.__appCredentialObserverInstalled = true;
          var lastCaptureKey = '';
          var lastCaptureMs = 0;
          var lastHasLogin = null;
          var loginCheckTimer = null;

          function isVisibleInput(el) {
            if (!el || el.disabled) return false;
            var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
            if (style && (style.display === 'none' || style.visibility === 'hidden')) return false;
            var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
            return !rect || (rect.width > 0 && rect.height > 0);
          }

          function reportLoginPresence() {
            try {
              if (!window.$BRIDGE_NAME || !window.$BRIDGE_NAME.onLoginFormPresence) return;
              var pwNodes = document.querySelectorAll('input[type="password"]');
              var hasVisible = false;
              for (var i = 0; i < pwNodes.length; i++) {
                if (isVisibleInput(pwNodes[i])) {
                  hasVisible = true;
                  break;
                }
              }
              if (hasVisible !== lastHasLogin) {
                lastHasLogin = hasVisible;
                window.$BRIDGE_NAME.onLoginFormPresence(hasVisible);
              }
            } catch (_) {}
          }

          function scheduleLoginCheck() {
            if (loginCheckTimer !== null) clearTimeout(loginCheckTimer);
            loginCheckTimer = setTimeout(reportLoginPresence, 280);
          }

          function findUsernameNear(pwInput, scope) {
            var list = Array.prototype.slice.call((scope || document).querySelectorAll('input'));
            var idx = list.indexOf(pwInput);
            for (var i = (idx >= 0 ? idx - 1 : list.length - 1); i >= 0; i--) {
              var cand = list[i];
              var type = (cand.getAttribute('type') || 'text').toLowerCase();
              if ((type === 'email' || type === 'text' || type === 'tel' || type === '') && isVisibleInput(cand)) {
                return (cand.value || '').trim();
              }
            }
            if (scope && scope !== document) {
              return findUsernameNear(pwInput, document);
            }
            return '';
          }

          function captureFromScope(scope) {
            try {
              if (!window.$BRIDGE_NAME || !window.$BRIDGE_NAME.onCredentialsSubmitted) return;
              var root = scope || document;
              var pwList = Array.prototype.slice.call(root.querySelectorAll('input[type="password"]'));
              var pw = null;
              for (var i = 0; i < pwList.length; i++) {
                if (pwList[i].value && pwList[i].value.length > 0 && isVisibleInput(pwList[i])) {
                  pw = pwList[i];
                  break;
                }
              }
              if (!pw) return;
              var passVal = pw.value;
              var userVal = findUsernameNear(pw, pw.form || root);
              var key = userVal + '\u0000' + passVal;
              var now = Date.now();
              if (key === lastCaptureKey && now - lastCaptureMs < 1500) return;
              lastCaptureKey = key;
              lastCaptureMs = now;
              window.$BRIDGE_NAME.onCredentialsSubmitted(userVal, passVal);
            } catch (_) {}
          }

          document.addEventListener('submit', function(e) {
            captureFromScope(e.target);
          }, true);

          document.addEventListener('keydown', function(e) {
            if (e.key === 'Enter' && e.target && e.target.tagName === 'INPUT' && (e.target.type || '').toLowerCase() === 'password') {
              captureFromScope(e.target.form || document);
            }
          }, true);

          document.addEventListener('click', function(e) {
            try {
              var btn = e.target && e.target.closest ? e.target.closest('button, input[type="submit"]') : null;
              if (!btn) return;
              var btnType = (btn.getAttribute('type') || '').toLowerCase();
              var label = ((btn.innerText || btn.value || '') + ' ' + (btn.getAttribute('aria-label') || '')).toLowerCase();
              if (btnType === 'button' && /(show|hide|toggle|lihat|sembunyi|mata|eye)/.test(label)) {
                return;
              }
              if (btnType === 'submit' || /(login|log in|sign in|masuk|submit|continue|lanjut|kirim|ok)/.test(label)) {
                var scope = btn.form || btn.closest('form') || document;
                captureFromScope(scope);
              }
            } catch (_) {}
          }, true);

          reportLoginPresence();
          if (window.MutationObserver && document.body) {
            var bodyObserver = new MutationObserver(scheduleLoginCheck);
            bodyObserver.observe(document.body, { childList: true, subtree: true });
          }
        }

        if (!window.__appExportObserverInstalled) {
          window.__appExportObserverInstalled = true;
          document.addEventListener('click', function(e) {
            try {
              var anchor = e.target && e.target.closest ? e.target.closest('a[download]') : null;
              if (!anchor) return;
              var href = (anchor.getAttribute('href') || anchor.href || '').trim();
              if (!href) return;
              var lower = href.toLowerCase();
              if (lower.indexOf('blob:https://') === 0 || lower.indexOf('data:') === 0) {
                var dlName = (anchor.getAttribute('download') || '').trim();
                var mimeType = (anchor.getAttribute('type') || '').trim();
                if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onAnchorExport) {
                  e.preventDefault();
                  e.stopPropagation();
                  window.$BRIDGE_NAME.onAnchorExport(href, dlName, mimeType);
                }
              }
            } catch (_) {}
          }, true);
        }
      })();
      """
        .trimIndent()

    private val CHECK_LOGIN_FORM_JS =
      """
      (function() {
        try {
          if (!window.$BRIDGE_NAME || !window.$BRIDGE_NAME.onLoginFormPresence) return;
          var pwNodes = document.querySelectorAll('input[type="password"]');
          var hasVisible = false;
          for (var i = 0; i < pwNodes.length; i++) {
            var el = pwNodes[i];
            if (el.disabled) continue;
            var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
            if (style && (style.display === 'none' || style.visibility === 'hidden')) continue;
            var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
            if (!rect || (rect.width > 0 && rect.height > 0)) {
              hasVisible = true;
              break;
            }
          }
          window.$BRIDGE_NAME.onLoginFormPresence(hasVisible);
        } catch (_) {}
      })();
      """
        .trimIndent()
  }
}

/**
 * Container FrameLayout yang mendeteksi gestur tarik ke bawah hanya saat WebView berada di puncak
 * halaman dan tidak sedang melakukan scroll elemen internal atau gestur horizontal.
 */
@SuppressLint("ViewConstructor")
class PullToRefreshWebContainer(
  context: Context,
  val webView: AppWebView,
  private val onPullChanged: (pullPx: Float, thresholdPx: Float) -> Unit,
  private val onRefreshTriggered: () -> Unit,
) : FrameLayout(context) {

  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
  private val triggerThresholdPx = 88f * resources.displayMetrics.density
  private val maxPullPx = 150f * resources.displayMetrics.density

  var isPullEnabled: Boolean = true
  var isRefreshing: Boolean = false
  var onPanelTouched: (() -> Unit)? = null

  private var startX = 0f
  private var startY = 0f
  private var pullStartY = 0f
  private var currentPullPx = 0f
  private var isDraggingDown = false
  private var gestureBlocked = false

  init {
    addView(
      webView,
      LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
    )
  }

  override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
    if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
      onPanelTouched?.invoke()
    }
    if (!isPullEnabled || isRefreshing) {
      return false
    }

    when (ev.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        startX = ev.x
        startY = ev.y
        pullStartY = ev.y
        isDraggingDown = false
        currentPullPx = 0f
        webView.resetTouchScrollCheck()
        gestureBlocked = webView.scrollY > 0 || webView.canScrollVertically(-1)
      }
      MotionEvent.ACTION_MOVE -> {
        if (gestureBlocked) return false
        if (!webView.isAtPageTop()) {
          gestureBlocked = true
          return false
        }

        val dx = ev.x - startX
        val dy = ev.y - startY

        if (abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
          gestureBlocked = true
          return false
        }
        if (dy < -touchSlop) {
          gestureBlocked = true
          return false
        }
        if (dy > touchSlop && dy > abs(dx) * 1.5f) {
          isDraggingDown = true
          pullStartY = ev.y
          parent?.requestDisallowInterceptTouchEvent(true)
          return true
        }
      }
      MotionEvent.ACTION_UP,
      MotionEvent.ACTION_CANCEL -> {
        isDraggingDown = false
        gestureBlocked = false
      }
    }
    return false
  }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (!isDraggingDown) {
      return super.onTouchEvent(event)
    }

    when (event.actionMasked) {
      MotionEvent.ACTION_MOVE -> {
        val rawDy = (event.y - pullStartY).coerceAtLeast(0f)
        currentPullPx = (rawDy * 0.45f).coerceIn(0f, maxPullPx)
        onPullChanged(currentPullPx, triggerThresholdPx)
        return true
      }
      MotionEvent.ACTION_UP -> {
        val shouldRefresh = currentPullPx >= triggerThresholdPx && !isRefreshing
        isDraggingDown = false
        currentPullPx = 0f
        onPullChanged(0f, triggerThresholdPx)
        if (shouldRefresh) {
          onRefreshTriggered()
        }
        return true
      }
      MotionEvent.ACTION_CANCEL -> {
        isDraggingDown = false
        currentPullPx = 0f
        onPullChanged(0f, triggerThresholdPx)
        return true
      }
    }
    return super.onTouchEvent(event)
  }
}
