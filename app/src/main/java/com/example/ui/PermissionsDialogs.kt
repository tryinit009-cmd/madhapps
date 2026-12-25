package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.vault.CredentialOrigin
import com.example.webview.CameraChooserMode
import com.example.webview.SitePermissionType

@Composable
fun FileImportChooserDialog(
  cameraMode: CameraChooserMode,
  onTakePhoto: () -> Unit,
  onRecordVideo: () -> Unit,
  onPickFiles: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.FolderOpen,
        contentDescription = stringResource(R.string.file_chooser_title),
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text = stringResource(R.string.file_chooser_title),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (cameraMode == CameraChooserMode.IMAGE_ONLY || cameraMode == CameraChooserMode.IMAGE_OR_VIDEO) {
          ChooserOptionRow(
            icon = Icons.Rounded.CameraAlt,
            label = stringResource(R.string.file_chooser_take_photo),
            testTag = "chooser_take_photo_button",
            onClick = onTakePhoto,
          )
        }
        if (cameraMode == CameraChooserMode.VIDEO_ONLY || cameraMode == CameraChooserMode.IMAGE_OR_VIDEO) {
          ChooserOptionRow(
            icon = Icons.Rounded.Videocam,
            label = stringResource(R.string.file_chooser_record_video),
            testTag = "chooser_record_video_button",
            onClick = onRecordVideo,
          )
        }
        ChooserOptionRow(
          icon = Icons.Rounded.FolderOpen,
          label = stringResource(R.string.file_chooser_pick_files),
          testTag = "chooser_pick_files_button",
          onClick = onPickFiles,
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("chooser_cancel_button"),
      ) {
        Text(text = stringResource(R.string.cancel))
      }
    },
  )
}

@Composable
private fun ChooserOptionRow(
  icon: ImageVector,
  label: String,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 52.dp)
        .testTag(testTag)
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(22.dp),
      )
      Spacer(modifier = Modifier.width(12.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
fun SitePermissionPromptDialog(
  origin: String,
  permissionType: SitePermissionType,
  onAllow: (rememberChoice: Boolean) -> Unit,
  onDeny: (rememberChoice: Boolean) -> Unit,
) {
  var rememberChoice by remember(origin, permissionType) { mutableStateOf(true) }
  val hostLabel = remember(origin) { CredentialOrigin.extractHost(origin) ?: origin }
  val isCamera = permissionType == SitePermissionType.CAMERA

  AlertDialog(
    onDismissRequest = { onDeny(false) },
    icon = {
      Icon(
        imageVector = if (isCamera) Icons.Rounded.CameraAlt else Icons.Rounded.LocationOn,
        contentDescription =
          stringResource(
            if (isCamera) R.string.site_permission_camera_title
            else R.string.site_permission_location_title
          ),
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text =
          stringResource(
            if (isCamera) R.string.site_permission_camera_title
            else R.string.site_permission_location_title
          ),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth()) {
        Text(
          text =
            stringResource(
              if (isCamera) R.string.site_permission_camera_message
              else R.string.site_permission_location_message,
              hostLabel,
            ),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .clickable { rememberChoice = !rememberChoice }
              .testTag("site_permission_remember_row"),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Checkbox(
            checked = rememberChoice,
            onCheckedChange = { rememberChoice = it },
            modifier = Modifier.testTag("site_permission_remember_checkbox"),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.site_permission_remember),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onAllow(rememberChoice) },
        modifier = Modifier.height(48.dp).testTag("site_permission_allow_button"),
      ) {
        Text(text = stringResource(R.string.site_permission_allow))
      }
    },
    dismissButton = {
      TextButton(
        onClick = { onDeny(rememberChoice) },
        modifier = Modifier.height(48.dp).testTag("site_permission_deny_button"),
      ) {
        Text(text = stringResource(R.string.site_permission_deny))
      }
    },
  )
}

@Composable
fun AppPermissionsDialog(
  hasCameraPermission: Boolean,
  hasLocationPermission: Boolean,
  isGpsEnabled: Boolean,
  savedSiteDecisionCount: Int,
  onRequestCamera: () -> Unit,
  onRequestLocation: () -> Unit,
  onOpenGpsSettings: () -> Unit,
  onOpenAppSettings: () -> Unit,
  onResetSavedSites: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.Security,
        contentDescription = stringResource(R.string.permissions_dialog_title),
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text = stringResource(R.string.permissions_dialog_title),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = stringResource(R.string.permissions_dialog_subtitle),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        PermissionStatusCard(
          icon = Icons.Rounded.CameraAlt,
          title = stringResource(R.string.perm_camera_title),
          statusText =
            stringResource(
              if (hasCameraPermission) R.string.perm_status_granted else R.string.perm_status_denied
            ),
          isHealthy = hasCameraPermission,
          actionLabel = if (hasCameraPermission) null else stringResource(R.string.perm_action_allow),
          actionTestTag = "perm_camera_allow_button",
          onAction = onRequestCamera,
        )

        val locationHealthy = hasLocationPermission && isGpsEnabled
        val locationStatus =
          when {
            !hasLocationPermission -> stringResource(R.string.perm_status_denied)
            !isGpsEnabled -> stringResource(R.string.perm_status_gps_off)
            else -> stringResource(R.string.perm_status_granted)
          }
        val locationActionLabel =
          when {
            !hasLocationPermission -> stringResource(R.string.perm_action_allow)
            !isGpsEnabled -> stringResource(R.string.perm_action_open_gps)
            else -> null
          }
        PermissionStatusCard(
          icon = Icons.Rounded.LocationOn,
          title = stringResource(R.string.perm_location_title),
          statusText = locationStatus,
          isHealthy = locationHealthy,
          actionLabel = locationActionLabel,
          actionTestTag = "perm_location_allow_button",
          onAction = {
            if (!hasLocationPermission) onRequestLocation() else onOpenGpsSettings()
          },
        )

        PermissionStatusCard(
          icon = Icons.Rounded.FolderOpen,
          title = stringResource(R.string.perm_files_title),
          statusText = stringResource(R.string.perm_files_status_ready),
          isHealthy = true,
          actionLabel = null,
          actionTestTag = "perm_files_status_card",
          onAction = {},
        )

        if (savedSiteDecisionCount > 0) {
          OutlinedButton(
            onClick = onResetSavedSites,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("perm_reset_sites_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.DeleteOutline,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = stringResource(R.string.perm_reset_sites, savedSiteDecisionCount),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("perm_close_button"),
      ) {
        Text(text = stringResource(R.string.saved_passwords_close))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onOpenAppSettings,
        modifier = Modifier.height(48.dp).testTag("perm_open_settings_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Settings,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = stringResource(R.string.perm_action_settings))
      }
    },
  )
}

@Composable
private fun PermissionStatusCard(
  icon: ImageVector,
  title: String,
  statusText: String,
  isHealthy: Boolean,
  actionLabel: String?,
  actionTestTag: String,
  onAction: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = title,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(22.dp),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = if (isHealthy) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = statusText,
            tint =
              if (isHealthy) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(14.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      if (actionLabel != null) {
        Spacer(modifier = Modifier.width(6.dp))
        TextButton(
          onClick = onAction,
          modifier = Modifier.height(48.dp).testTag(actionTestTag),
        ) {
          Text(text = actionLabel)
        }
      }
    }
  }
}
