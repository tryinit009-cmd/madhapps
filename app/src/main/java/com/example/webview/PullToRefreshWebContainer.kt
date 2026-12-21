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
  var onThemeColorDetected: ((colorArgb: Int?) -> Unit)? = null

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
      fun onBlobDownloaded(dataUrl: String, fileName: String, mimeType: String) {
        post { onBlobDataReady?.invoke(dataUrl, fileName, mimeType) }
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
