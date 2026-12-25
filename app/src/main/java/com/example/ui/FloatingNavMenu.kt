package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.webview.ThemeColorContrast

/**
 * Tombol mengambang bundar tanpa outline/border yang dapat digeser bebas ke seluruh tepi layar.
 * Warna latar mengikuti `<meta name="theme-color">` halaman aktif dengan kontras ikon WCAG,
 * menggunakan `graphicsLayer` untuk animasi GPU yang halus.
 */
@Composable
fun FloatingNavOverlay(
  isExpanded: Boolean,
  isSplitScreen: Boolean,
  canGoBack: Boolean,
  canGoForward: Boolean,
  dynamicAccentArgb: Int?,
  onToggleMenu: () -> Unit,
  onCloseMenu: () -> Unit,
  onBack: () -> Unit,
  onForward: () -> Unit,
  onHome: () -> Unit,
  onRefresh: () -> Unit,
  onToggleSplitScreen: () -> Unit,
  onOpenSavedPasswords: () -> Unit,
  onOpenPermissions: () -> Unit,
  onExit: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val fallbackPrimary = MaterialTheme.colorScheme.primary
  val targetBgColor = remember(dynamicAccentArgb, fallbackPrimary) {
    if (dynamicAccentArgb != null) Color(dynamicAccentArgb) else fallbackPrimary
  }
  val targetIconColor = remember(targetBgColor) {
    Color(ThemeColorContrast.bestForegroundArgb(targetBgColor.toArgb()))
  }
  val buttonColor by animateColorAsState(
    targetValue = targetBgColor,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "FloatingButtonColor",
  )
  val iconColor by animateColorAsState(
    targetValue = targetIconColor,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "FloatingButtonIconColor",
  )

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val buttonSizeDp = 48.dp
    val marginDp = 14.dp
    val menuWidthDp = 216.dp
    val estimatedMenuHeightDp = 414.dp
    val gapDp = 10.dp

    val buttonSizePx = with(density) { buttonSizeDp.toPx() }
    val marginPx = with(density) { marginDp.toPx() }
    val menuWidthPx = with(density) { menuWidthDp.toPx() }
    val menuHeightPx = with(density) { estimatedMenuHeightDp.toPx() }
    val gapPx = with(density) { gapDp.toPx() }

    val maxWidthPx = constraints.maxWidth.toFloat()
    val maxHeightPx = constraints.maxHeight.toFloat()

    val minX = marginPx
    val minY = marginPx
    val maxX = (maxWidthPx - buttonSizePx - marginPx).coerceAtLeast(minX)
    val maxY = (maxHeightPx - buttonSizePx - marginPx).coerceAtLeast(minY)

    var initialized by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(maxX) }
    var offsetY by remember {
      mutableFloatStateOf((maxY - with(density) { 12.dp.toPx() }).coerceIn(minY, maxY))
    }

    LaunchedEffect(maxX, maxY) {
      if (!initialized && maxWidthPx > 0f && maxHeightPx > 0f) {
        offsetX = maxX
        offsetY = (maxY - with(density) { 12.dp.toPx() }).coerceIn(minY, maxY)
        initialized = true
      } else {
        offsetX = offsetX.coerceIn(minX, maxX)
        offsetY = offsetY.coerceIn(minY, maxY)
      }
    }

    if (isExpanded) {
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .clickable(
              interactionSource = remember { MutableInteractionSource() },
              indication = null,
              onClick = onCloseMenu,
            )
      )
    }

    val isRightHalf = offsetX + buttonSizePx / 2f > maxWidthPx / 2f
    val isBottomHalf = offsetY + buttonSizePx / 2f > maxHeightPx / 2f

    val menuMaxX = (maxWidthPx - menuWidthPx - marginPx).coerceAtLeast(marginPx)
    val menuMaxY = (maxHeightPx - menuHeightPx - marginPx).coerceAtLeast(marginPx)

    val menuX =
      if (isRightHalf) {
        (offsetX + buttonSizePx - menuWidthPx).coerceIn(marginPx, menuMaxX)
      } else {
        offsetX.coerceIn(marginPx, menuMaxX)
      }

    val menuY =
      if (isBottomHalf) {
        (offsetY - menuHeightPx - gapPx).coerceIn(marginPx, menuMaxY)
      } else {
        (offsetY + buttonSizePx + gapPx).coerceIn(marginPx, menuMaxY)
      }

    val transformOrigin =
      TransformOrigin(
        pivotFractionX = if (isRightHalf) 0.9f else 0.1f,
        pivotFractionY = if (isBottomHalf) 1f else 0f,
      )

    AnimatedVisibility(
      visible = isExpanded,
      enter =
        fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
          scaleIn(
            initialScale = 0.86f,
            transformOrigin = transformOrigin,
            animationSpec =
              spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
              ),
          ),
      exit =
        fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
          scaleOut(targetScale = 0.86f, transformOrigin = transformOrigin),
      modifier =
        Modifier.graphicsLayer {
          translationX = menuX
          translationY = menuY
        },
    ) {
      Surface(
        modifier = Modifier.width(menuWidthDp).testTag("floating_nav_menu"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
      ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
          FloatingMenuActionRow(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            label = stringResource(R.string.nav_back),
            enabled = canGoBack,
            testTag = "menu_back_button",
            onClick = {
              onCloseMenu()
              onBack()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.AutoMirrored.Rounded.ArrowForward,
            label = stringResource(R.string.nav_forward),
            enabled = canGoForward,
            testTag = "menu_forward_button",
            onClick = {
              onCloseMenu()
              onForward()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.Rounded.Home,
            label = stringResource(R.string.nav_home),
            enabled = true,
            testTag = "menu_home_button",
            onClick = {
              onCloseMenu()
              onHome()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.Rounded.Refresh,
            label = stringResource(R.string.nav_refresh),
            enabled = true,
            testTag = "menu_refresh_button",
            onClick = {
              onCloseMenu()
              onRefresh()
            },
          )
          FloatingMenuActionRow(
            icon = if (isSplitScreen) Icons.Rounded.CloseFullscreen else Icons.Rounded.Splitscreen,
            label =
              stringResource(
                if (isSplitScreen) R.string.nav_split_close else R.string.nav_split_open
              ),
            enabled = true,
            tint = if (isSplitScreen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            testTag = "menu_split_button",
            onClick = {
              onCloseMenu()
              onToggleSplitScreen()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.Rounded.Key,
            label = stringResource(R.string.nav_saved_passwords),
            enabled = true,
            testTag = "menu_saved_passwords_button",
            onClick = {
              onCloseMenu()
              onOpenSavedPasswords()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.Rounded.Security,
            label = stringResource(R.string.nav_permissions),
            enabled = true,
            testTag = "menu_permissions_button",
            onClick = {
              onCloseMenu()
              onOpenPermissions()
            },
          )
          HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
          )
          FloatingMenuActionRow(
            icon = Icons.AutoMirrored.Rounded.ExitToApp,
            label = stringResource(R.string.nav_exit),
            enabled = true,
            tint = MaterialTheme.colorScheme.error,
            testTag = "menu_exit_button",
            onClick = {
              onCloseMenu()
              onExit()
            },
          )
        }
      }
    }

    val iconRotation by
      animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "FloatingMenuIconRotation",
      )

    // Tombol bundar tanpa garis tepi/outline
    Surface(
      onClick = onToggleMenu,
      modifier =
        Modifier
          .graphicsLayer {
            translationX = offsetX
            translationY = offsetY
          }
          .minimumInteractiveComponentSize()
          .size(buttonSizeDp)
          .testTag("floating_nav_button")
          .pointerInput(minX, minY, maxX, maxY) {
            detectDragGestures { change, dragAmount ->
              change.consume()
              offsetX = (offsetX + dragAmount.x).coerceIn(minX, maxX)
              offsetY = (offsetY + dragAmount.y).coerceIn(minY, maxY)
            }
          },
      shape = CircleShape,
      color = buttonColor,
      contentColor = iconColor,
      shadowElevation = 8.dp,
      tonalElevation = 0.dp,
      border = null,
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = if (isExpanded) Icons.Rounded.Close else Icons.Rounded.Apps,
          contentDescription =
            stringResource(if (isExpanded) R.string.menu_close else R.string.menu_open),
          modifier =
            Modifier
              .size(22.dp)
              .graphicsLayer { rotationZ = iconRotation },
        )
      }
    }
  }
}

@Composable
private fun FloatingMenuActionRow(
  icon: ImageVector,
  label: String,
  enabled: Boolean,
  testTag: String,
  onClick: () -> Unit,
  tint: Color = MaterialTheme.colorScheme.onSurface,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag(testTag)
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 10.dp)
        .alpha(if (enabled) 1f else 0.36f),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.Start,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = label,
      tint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(20.dp),
    )
    Spacer(modifier = Modifier.width(12.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      color = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
