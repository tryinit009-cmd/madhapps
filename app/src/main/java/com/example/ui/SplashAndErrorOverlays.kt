package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.update.ApkDownloadManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.SplashAccentMint
import com.example.ui.theme.SplashGlowCyan
import com.example.ui.theme.SplashGlowEmerald
import com.example.ui.theme.SplashGradientBottom
import com.example.ui.theme.SplashGradientMid
import com.example.ui.theme.SplashGradientTop
import com.example.update.UpdateDialogState
import com.example.update.UpdateDownloadStatus

@Composable
fun SplashScreenOverlay(
  visible: Boolean,
  modifier: Modifier = Modifier,
) {
  val logoScale = remember { Animatable(0.92f) }
  LaunchedEffect(visible) {
    if (visible) {
      logoScale.animateTo(
        targetValue = 1f,
        animationSpec =
          spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
          ),
      )
    }
  }

  AnimatedVisibility(
    visible = visible,
    enter = fadeIn(tween(150)),
    exit = fadeOut(tween(350)),
    modifier = modifier,
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .background(
            brush =
              Brush.linearGradient(
                colors = listOf(SplashGradientTop, SplashGradientMid, SplashGradientBottom),
              )
          )
          .drawBehind {
            val w = size.width
            val h = size.height
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors = listOf(SplashGlowEmerald.copy(alpha = 0.24f), Color.Transparent),
                  center = Offset(w * 0.18f, h * 0.22f),
                  radius = w * 0.72f,
                ),
              center = Offset(w * 0.18f, h * 0.22f),
              radius = w * 0.72f,
            )
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors = listOf(SplashGlowCyan.copy(alpha = 0.22f), Color.Transparent),
                  center = Offset(w * 0.85f, h * 0.78f),
                  radius = w * 0.78f,
                ),
              center = Offset(w * 0.85f, h * 0.78f),
              radius = w * 0.78f,
            )
          }
          .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
          .padding(horizontal = 32.dp, vertical = 24.dp)
          .testTag("splash_overlay"),
    ) {
      Column(
        modifier = Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Surface(
          shape = RoundedCornerShape(32.dp),
          color = Color.White.copy(alpha = 0.12f),
          shadowElevation = 0.dp,
          modifier =
            Modifier
              .graphicsLayer {
                scaleX = logoScale.value
                scaleY = logoScale.value
              }
              .padding(6.dp),
        ) {
          Image(
            painter = painterResource(id = R.drawable.img_madhapps_logo),
            contentDescription = stringResource(R.string.app_name),
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(220.dp).padding(8.dp).testTag("splash_logo"),
          )
        }
        Spacer(modifier = Modifier.height(16.dp))
        LinearProgressIndicator(
          modifier = Modifier.width(148.dp).height(4.dp).clip(CircleShape),
          color = SplashAccentMint,
          trackColor = Color.White.copy(alpha = 0.18f),
          strokeCap = StrokeCap.Round,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
          text = stringResource(R.string.loading_app),
          style = MaterialTheme.typography.bodyMedium,
          color = SplashAccentMint.copy(alpha = 0.92f),
          textAlign = TextAlign.Center,
        )
      }

      Text(
        text = stringResource(R.string.splash_domain),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.65f),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
      )
    }
  }
}

@Composable
fun WebErrorScreen(
  errorState: WebErrorState,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background,
  ) {
    Box(
      modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        if (errorState.isSslError) {
          Surface(
            modifier = Modifier.size(96.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.errorContainer,
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.GppBad,
                contentDescription = stringResource(R.string.error_ssl_title),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp),
              )
            }
          }
        } else {
          Image(
            painter = painterResource(id = R.drawable.img_offline_signal),
            contentDescription = stringResource(R.string.error_title),
            contentScale = ContentScale.Crop,
            modifier =
              Modifier
                .fillMaxWidth(0.76f)
                .height(176.dp)
                .clip(RoundedCornerShape(24.dp)),
          )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
          text =
            stringResource(
              if (errorState.isSslError) R.string.error_ssl_title else R.string.error_title
            ),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onBackground,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
          text =
            when {
              errorState.isSslError -> stringResource(R.string.error_ssl_message)
              !errorState.message.isNullOrBlank() -> errorState.message
              else -> stringResource(R.string.error_default_message)
            },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )

        if (errorState.failingUrl.isNotBlank()) {
          Spacer(modifier = Modifier.height(14.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
          ) {
            Text(
              text = errorState.failingUrl,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
          }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Button(
          onClick = onRetry,
          modifier = Modifier.height(48.dp).testTag("retry_button"),
          shape = RoundedCornerShape(14.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.size(8.dp))
          Text(
            text = stringResource(R.string.retry),
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }
    }
  }
}

@Composable
fun ExitConfirmationDialog(
  onConfirmExit: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(R.string.exit_dialog_title),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Text(
        text = stringResource(R.string.exit_dialog_message),
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirmExit,
        modifier = Modifier.height(48.dp).testTag("exit_confirm_button"),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
      ) {
        Text(text = stringResource(R.string.exit_confirm))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("exit_cancel_button"),
      ) {
        Text(text = stringResource(R.string.cancel))
      }
    },
  )
}

@Composable
fun UpdateAvailableDialog(
  updateState: UpdateDialogState,
  onPrimaryAction: () -> Unit,
  onDismiss: () -> Unit,
) {
  val status = updateState.status
  val isBusy = status is UpdateDownloadStatus.Preparing || status is UpdateDownloadStatus.Downloading
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector =
          when (status) {
            is UpdateDownloadStatus.Ready -> Icons.Rounded.DownloadDone
            is UpdateDownloadStatus.Failed -> Icons.Rounded.ErrorOutline
            else -> Icons.Rounded.SystemUpdate
          },
        contentDescription = stringResource(R.string.update_title, updateState.release.tagName),
        tint =
          if (status is UpdateDownloadStatus.Failed) MaterialTheme.colorScheme.error
          else MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text = stringResource(R.string.update_title, updateState.release.tagName),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth()) {
        Text(
          text = stringResource(R.string.update_message_clean, updateState.release.tagName),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (status) {
          UpdateDownloadStatus.Preparing -> {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(12.dp)) {
                Text(
                  text = stringResource(R.string.update_preparing),
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                  modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                  color = MaterialTheme.colorScheme.primary,
                  trackColor = MaterialTheme.colorScheme.surfaceVariant,
                  strokeCap = StrokeCap.Round,
                )
              }
            }
          }
          is UpdateDownloadStatus.Downloading -> {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(12.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = stringResource(R.string.update_downloading),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                  )
                  Text(
                    text = stringResource(R.string.update_progress_percent, status.progressPercent),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (status.totalBytes > 0L) {
                  LinearProgressIndicator(
                    progress = { (status.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                  )
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(
                    text =
                      "${ApkDownloadManager.formatBytes(status.downloadedBytes)} / ${ApkDownloadManager.formatBytes(status.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                  )
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(
                    text = ApkDownloadManager.formatBytes(status.downloadedBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
          is UpdateDownloadStatus.Ready -> {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text =
                  stringResource(
                    if (status.needsPermission) R.string.update_permission_needed
                    else R.string.update_ready
                  ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(12.dp),
              )
            }
          }
          is UpdateDownloadStatus.Failed -> {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
              text = stringResource(R.string.update_failed),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.error,
            )
          }
          UpdateDownloadStatus.Idle -> Unit
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onPrimaryAction,
        enabled = !isBusy,
        modifier =
          Modifier
            .height(48.dp)
            .testTag(
              when (status) {
                is UpdateDownloadStatus.Ready -> "update_install_button"
                else -> "update_action_button"
              }
            ),
      ) {
        Text(
          text =
            when (status) {
              UpdateDownloadStatus.Preparing -> stringResource(R.string.update_action_preparing)
              is UpdateDownloadStatus.Downloading ->
                stringResource(R.string.update_action_downloading, status.progressPercent)
              is UpdateDownloadStatus.Ready ->
                stringResource(
                  if (status.needsPermission) R.string.update_action_grant_install
                  else R.string.update_action_install
                )
              else -> stringResource(R.string.update_action_update)
            }
        )
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("update_later_button"),
      ) {
        Text(text = stringResource(R.string.update_later))
      }
    },
  )
}

@Composable
fun UpdateCompletedDialog(
  versionLabel: String,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.CheckCircle,
        contentDescription = stringResource(R.string.update_completed_title),
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp),
      )
    },
    title = {
      Text(
        text = stringResource(R.string.update_completed_title),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
      )
    },
    text = {
      Text(
        text = stringResource(R.string.update_completed_message, versionLabel),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("update_completed_ok_button"),
      ) {
        Text(text = stringResource(R.string.update_completed_ok))
      }
    },
  )
}
