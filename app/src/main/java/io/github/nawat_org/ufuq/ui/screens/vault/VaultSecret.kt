package io.github.nawat_org.ufuq.ui.screens.vault

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.vault.VaultUnlockMethod
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

@StringRes
fun unlockMethodLabel(method: VaultUnlockMethod): Int = when (method) {
    VaultUnlockMethod.BIOMETRIC -> R.string.vault_method_biometric
    VaultUnlockMethod.PIN -> R.string.vault_method_pin
    VaultUnlockMethod.PASSWORD -> R.string.vault_method_password
}

@StringRes
private fun unlockMethodSummary(method: VaultUnlockMethod): Int = when (method) {
    VaultUnlockMethod.BIOMETRIC -> R.string.vault_method_biometric_summary
    VaultUnlockMethod.PIN -> R.string.vault_method_pin_summary
    VaultUnlockMethod.PASSWORD -> R.string.vault_method_password_summary
}

/**
 * The three unlock methods as radio rows. The biometric one needs a secure lock screen (§6H.3):
 * without one it is disabled and says so.
 */
@Composable
fun UnlockMethodChoice(
    selected: VaultUnlockMethod?,
    deviceSecure: Boolean,
    onSelect: (VaultUnlockMethod) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    Column(modifier.selectableGroup()) {
        VaultUnlockMethod.entries.forEach { method ->
            val enabled = method != VaultUnlockMethod.BIOMETRIC || deviceSecure
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = dimens.minTouchTarget)
                    .clip(MaterialTheme.shapes.medium)
                    .selectable(selected = method == selected, enabled = enabled, role = Role.RadioButton) { onSelect(method) }
                    .padding(horizontal = dimens.spaceS, vertical = dimens.spaceS),
                horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = method == selected, onClick = null, enabled = enabled)
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(unlockMethodLabel(method)),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                    )
                    Text(
                        stringResource(if (enabled) unlockMethodSummary(method) else R.string.vault_needs_screen_lock),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) colors.onSurfaceVariant else colors.error,
                    )
                }
            }
        }
    }
}

/** "Unlock with" as a dialog (Settings → Vault → Unlock method). */
@Composable
fun UnlockMethodDialog(
    current: VaultUnlockMethod?,
    deviceSecure: Boolean,
    onSelect: (VaultUnlockMethod) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vault_method_title)) },
        text = {
            UnlockMethodChoice(current, deviceSecure, onSelect = { method ->
                onDismiss()
                if (method != current || method.usesSecret) onSelect(method)
            })
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A masked PIN or password field with a show/hide button. */
@Composable
fun SecretField(
    method: VaultUnlockMethod,
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    error: String? = null,
    supporting: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
) {
    var visible by remember { mutableStateOf(false) }
    val isPin = method == VaultUnlockMethod.PIN
    OutlinedTextField(
        value = value,
        onValueChange = { text ->
            val cleaned = if (isPin) normalizePinDigits(text).take(VaultUnlockMethod.MAX_PIN_LENGTH) else text
            onValueChange(cleaned)
        },
        label = { Text(stringResource(label)) },
        singleLine = true,
        isError = error != null,
        supportingText = (error ?: supporting)?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPin) KeyboardType.NumberPassword else KeyboardType.Password,
            imeAction = imeAction,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }, onNext = { onDone() }),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.vault_hide_secret else R.string.vault_show_secret))
            }
        },
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * A new PIN or password, typed twice. [onConfirm] gets it only when it is valid and both match.
 * The text lives in Compose state (a String), so it can't be wiped; the caller wipes its bytes.
 */
@Composable
fun NewSecretDialog(method: VaultUnlockMethod, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val dimens = UfuqTheme.dimens
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var showErrors by remember { mutableStateOf(false) }
    val valid = VaultUnlockMethod.isValidSecret(method, first)
    val matches = first == second
    val hint = stringResource(if (method == VaultUnlockMethod.PIN) R.string.vault_pin_hint else R.string.vault_password_hint)
    val mismatch = stringResource(R.string.vault_secret_mismatch)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun submit() {
        if (valid && matches) onConfirm(first) else showErrors = true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (method == VaultUnlockMethod.PIN) R.string.vault_new_pin_title else R.string.vault_new_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
                Text(stringResource(R.string.vault_new_secret_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SecretField(
                    method = method,
                    value = first,
                    onValueChange = { first = it },
                    label = if (method == VaultUnlockMethod.PIN) R.string.vault_field_pin else R.string.vault_field_password,
                    supporting = hint,
                    error = hint.takeIf { showErrors && !valid },
                    imeAction = ImeAction.Next,
                    modifier = Modifier.focusRequester(focus),
                )
                SecretField(
                    method = method,
                    value = second,
                    onValueChange = { second = it },
                    label = R.string.vault_field_confirm,
                    error = mismatch.takeIf { showErrors && valid && !matches },
                    onDone = ::submit,
                )
            }
        },
        confirmButton = { TextButton(onClick = ::submit) { Text(stringResource(R.string.action_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Converts Arabic-Indic and Extended Arabic-Indic digits to ASCII so Arabic keyboards work for PINs. */
internal fun normalizePinDigits(text: String): String = buildString(text.length) {
    for (ch in text) {
        when (ch) {
            in '0'..'9' -> append(ch)
            in '\u0660'..'\u0669' -> append(('0'.code + (ch.code - '\u0660'.code)).toChar())
            in '\u06F0'..'\u06F9' -> append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
        }
    }
}
