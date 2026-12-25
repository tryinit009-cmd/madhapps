package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.vault.CredentialOrigin
import com.example.vault.PendingCredentialPrompt
import com.example.vault.SavedCredential

@Composable
fun SavePasswordDialog(
  prompt: PendingCredentialPrompt,
  onSave: (label: String, username: String, password: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var label by remember(prompt) { mutableStateOf(prompt.existingLabel) }
  var username by remember(prompt) { mutableStateOf(prompt.username) }
  var password by remember(prompt) { mutableStateOf(prompt.password) }
  var showPassword by remember(prompt) { mutableStateOf(false) }

  val isUpdate = prompt.existingCredentialId != null
  val hostLabel = remember(prompt.origin) {
    CredentialOrigin.extractHost(prompt.origin) ?: prompt.origin
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.Key,
        contentDescription =
          stringResource(
            if (isUpdate) R.string.update_password_title else R.string.save_password_title
          ),
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text =
          stringResource(
            if (isUpdate) R.string.update_password_title else R.string.save_password_title
          ),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        ) {
          Text(
            text = hostLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          )
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
          value = label,
          onValueChange = { label = it },
          label = { Text(stringResource(R.string.field_app_label)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("save_password_label_input"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
          value = username,
          onValueChange = { username = it },
          label = { Text(stringResource(R.string.field_username)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("save_password_username_input"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text(stringResource(R.string.field_password)) },
          singleLine = true,
          visualTransformation =
            if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
              Icon(
                imageVector =
                  if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription =
                  stringResource(if (showPassword) R.string.password_hide else R.string.password_show),
              )
            }
          },
          modifier = Modifier.fillMaxWidth().testTag("save_password_secret_input"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.save_password_hint_local),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(label, username, password) },
        enabled = password.isNotEmpty(),
        modifier = Modifier.height(48.dp).testTag("save_password_confirm_button"),
      ) {
        Text(
          text =
            stringResource(
              if (isUpdate) R.string.update_password_action else R.string.save_password_action
            )
        )
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("save_password_later_button"),
      ) {
        Text(text = stringResource(R.string.update_later))
      }
    },
  )
}

@Composable
fun AutofillSuggestionBanner(
  visible: Boolean,
  matchingCount: Int,
  onClickFill: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = visible && matchingCount > 0,
    enter = fadeIn() + slideInVertically { it / 2 },
    exit = fadeOut() + slideOutVertically { it / 2 },
    modifier = modifier,
  ) {
    Surface(
      shape = CircleShape,
      color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
      tonalElevation = 8.dp,
      shadowElevation = 8.dp,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
      modifier = Modifier.testTag("autofill_suggestion_banner"),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 12.dp, end = 2.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier =
            Modifier
              .heightIn(min = 48.dp)
              .clickable(onClick = onClickFill)
              .padding(end = 8.dp)
              .testTag("autofill_suggestion_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Key,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text =
              if (matchingCount == 1) {
                stringResource(R.string.autofill_chip_single)
              } else {
                stringResource(R.string.autofill_chip_multi, matchingCount)
              },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("autofill_dismiss_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.autofill_dismiss),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

@Composable
fun AutofillPickerDialog(
  credentials: List<SavedCredential>,
  onSelect: (SavedCredential) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.Key,
        contentDescription = stringResource(R.string.autofill_picker_title),
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text = stringResource(R.string.autofill_picker_title),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(credentials, key = { it.id }) { item ->
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier =
              Modifier
                .fillMaxWidth()
                .clickable { onSelect(item) }
                .testTag("autofill_account_item"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.displayLabel,
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (item.username.isNotBlank()) {
                  Text(
                    text = item.username,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp),
      ) {
        Text(text = stringResource(R.string.cancel))
      }
    },
  )
}

@Composable
fun SavedCredentialsDialog(
  credentials: List<SavedCredential>,
  activeUrl: String,
  onAddNew: () -> Unit,
  onEdit: (SavedCredential) -> Unit,
  onDelete: (SavedCredential) -> Unit,
  onFill: (SavedCredential) -> Unit,
  onOpenOrigin: (String) -> Unit,
  onCopyText: (text: String, isSensitive: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val revealedIds = remember { mutableStateMapOf<String, Boolean>() }

  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.Key,
        contentDescription = stringResource(R.string.saved_passwords_title),
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text = stringResource(R.string.saved_passwords_title),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth()) {
        if (credentials.isEmpty()) {
          Text(
            text = stringResource(R.string.saved_passwords_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            items(credentials, key = { it.id }) { item ->
              val matchesActiveOrigin = CredentialOrigin.matchesOrigin(item.origin, activeUrl)
              val isRevealed = revealedIds[item.id] == true
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth().testTag("saved_credential_card"),
              ) {
                Column(modifier = Modifier.padding(12.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = item.displayLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        text = item.host,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                    if (matchesActiveOrigin) {
                      Button(
                        onClick = { onFill(item) },
                        modifier = Modifier.height(48.dp).testTag("credential_fill_button"),
                      ) {
                        Text(text = stringResource(R.string.saved_passwords_fill))
                      }
                    } else {
                      OutlinedButton(
                        onClick = { onOpenOrigin(item.origin) },
                        modifier = Modifier.height(48.dp).testTag("credential_open_button"),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.OpenInNew,
                          contentDescription = null,
                          modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.saved_passwords_open))
                      }
                    }
                  }
                  Spacer(modifier = Modifier.height(6.dp))
                  if (item.username.isNotBlank()) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Text(
                        text = item.username,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                      )
                      IconButton(onClick = { onCopyText(item.username, false) }) {
                        Icon(
                          imageVector = Icons.Rounded.ContentCopy,
                          contentDescription = stringResource(R.string.saved_passwords_copy_user),
                          modifier = Modifier.size(18.dp),
                        )
                      }
                    }
                  }
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = if (isRevealed) item.password else "••••••••",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { revealedIds[item.id] = !isRevealed }) {
                      Icon(
                        imageVector =
                          if (isRevealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription =
                          stringResource(
                            if (isRevealed) R.string.password_hide else R.string.password_show
                          ),
                        modifier = Modifier.size(18.dp),
                      )
                    }
                    IconButton(onClick = { onCopyText(item.password, true) }) {
                      Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.saved_passwords_copy_pass),
                        modifier = Modifier.size(18.dp),
                      )
                    }
                  }
                  HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                  )
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                  ) {
                    TextButton(
                      onClick = { onEdit(item) },
                      modifier = Modifier.height(48.dp),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(text = stringResource(R.string.saved_passwords_edit))
                    }
                    TextButton(
                      onClick = { onDelete(item) },
                      modifier = Modifier.height(48.dp),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        text = stringResource(R.string.saved_passwords_delete),
                        color = MaterialTheme.colorScheme.error,
                      )
                    }
                  }
                }
              }
            }
          }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.save_password_hint_local),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = onAddNew,
        modifier = Modifier.height(48.dp).testTag("saved_passwords_add_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Add,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = stringResource(R.string.saved_passwords_add))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("saved_passwords_close_button"),
      ) {
        Text(text = stringResource(R.string.saved_passwords_close))
      }
    },
  )
}

@Composable
fun AddEditCredentialDialog(
  initialOrigin: String,
  editing: SavedCredential?,
  onSave: (origin: String, label: String, username: String, password: String, existingId: String?) -> Unit,
  onDismiss: () -> Unit,
) {
  var originText by remember(editing, initialOrigin) {
    mutableStateOf(editing?.origin ?: initialOrigin)
  }
  var label by remember(editing) { mutableStateOf(editing?.label.orEmpty()) }
  var username by remember(editing) { mutableStateOf(editing?.username.orEmpty()) }
  var password by remember(editing) { mutableStateOf(editing?.password.orEmpty()) }
  var showPassword by remember(editing) { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  val errHttps = stringResource(R.string.saved_passwords_error_https)
  val errEmptyPass = stringResource(R.string.saved_passwords_error_empty_pass)

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text =
          stringResource(
            if (editing == null) R.string.saved_passwords_add else R.string.saved_passwords_edit
          ),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
          value = originText,
          onValueChange = {
            originText = it
            errorText = null
          },
          label = { Text(stringResource(R.string.field_app_url)) },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
          modifier = Modifier.fillMaxWidth().testTag("credential_origin_input"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
          value = label,
          onValueChange = { label = it },
          label = { Text(stringResource(R.string.field_app_label)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("credential_label_input"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
          value = username,
          onValueChange = { username = it },
          label = { Text(stringResource(R.string.field_username)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("credential_username_input"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
          value = password,
          onValueChange = {
            password = it
            errorText = null
          },
          label = { Text(stringResource(R.string.field_password)) },
          singleLine = true,
          visualTransformation =
            if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
              Icon(
                imageVector =
                  if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription =
                  stringResource(if (showPassword) R.string.password_hide else R.string.password_show),
              )
            }
          },
          modifier = Modifier.fillMaxWidth().testTag("credential_password_input"),
        )
        if (errorText != null) {
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = errorText.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val normalized = CredentialOrigin.normalizeHttpsOrigin(originText)
          when {
            normalized == null -> errorText = errHttps
            password.isEmpty() -> errorText = errEmptyPass
            else -> onSave(normalized, label, username, password, editing?.id)
          }
        },
        modifier = Modifier.height(48.dp).testTag("credential_save_button"),
      ) {
        Text(text = stringResource(R.string.save_password_action))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("credential_cancel_button"),
      ) {
        Text(text = stringResource(R.string.cancel))
      }
    },
  )
}
