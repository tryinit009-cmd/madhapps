package com.example.webview

import kotlin.math.pow

/**
 * Parsing nilai CSS `<meta name="theme-color">` dan perhitungan warna ikon kontras WCAG.
 */
object ThemeColorContrast {
  private const val ARGB_WHITE = 0xFFFFFFFF.toInt()
  private const val ARGB_DARK = 0xFF101820.toInt()

  private val hexRegex = Regex("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
  private val rgbRegex =
    Regex(
      "^rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})(?:\\s*,\\s*([0-9.]+))?\\s*\\)$",
      RegexOption.IGNORE_CASE,
    )

  /** Mengembalikan warna ARGB solid (alpha 255) jika string valid dan cukup opaque, atau null. */
  fun parseCssColor(raw: String?): Int? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null

    hexRegex.matchEntire(trimmed)?.let { match ->
      val hex = match.groupValues[1]
      return when (hex.length) {
        3 -> {
          val r = hex[0].toString().repeat(2).toInt(16)
          val g = hex[1].toString().repeat(2).toInt(16)
          val b = hex[2].toString().repeat(2).toInt(16)
          packArgb(255, r, g, b)
        }
        6 -> {
          val rgb = hex.toInt(16)
          (0xFF shl 24) or rgb
        }
        8 -> {
          val r = hex.substring(0, 2).toInt(16)
          val g = hex.substring(2, 4).toInt(16)
          val b = hex.substring(4, 6).toInt(16)
          val a = hex.substring(6, 8).toInt(16)
          if (a < 180) return null
          packArgb(255, r, g, b)
        }
        else -> null
      }
    }

    rgbRegex.matchEntire(trimmed)?.let { match ->
      val r = match.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
      val g = match.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
      val b = match.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
      val alphaStr = match.groupValues[4]
      if (alphaStr.isNotEmpty()) {
        val alpha = alphaStr.toFloatOrNull() ?: return null
        if (alpha < 0.7f) return null
      }
      return packArgb(255, r, g, b)
    }

    return null
  }

  /**
   * Menghitung warna ikon/teks (putih atau gelap) dengan rasio kontras WCAG tertinggi terhadap
   * warna latar belakang [backgroundArgb].
   */
  fun bestForegroundArgb(backgroundArgb: Int): Int {
    val bgLum = relativeLuminance(backgroundArgb)
    val whiteRatio = contrastRatio(bgLum, relativeLuminance(ARGB_WHITE))
    val darkRatio = contrastRatio(bgLum, relativeLuminance(ARGB_DARK))
    return if (whiteRatio >= darkRatio) ARGB_WHITE else ARGB_DARK
  }

  fun contrastRatio(l1: Double, l2: Double): Double {
    val lighter = maxOf(l1, l2)
    val darker = minOf(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
  }

  fun relativeLuminance(argb: Int): Double {
    val r = channelToLinear((argb shr 16) and 0xFF)
    val g = channelToLinear((argb shr 8) and 0xFF)
    val b = channelToLinear(argb and 0xFF)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
  }

  private fun channelToLinear(channel: Int): Double {
    val s = channel / 255.0
    return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
  }

  private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int {
    return ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
  }
}
