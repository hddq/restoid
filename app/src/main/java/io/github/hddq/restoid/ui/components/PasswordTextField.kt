@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.github.hddq.restoid.R

@Composable
fun PasswordTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    showVisibilityToggle: Boolean = true
) {
    var visible by remember { mutableStateOf(false) }
    // Plain remember: rememberTextFieldState would write the secret into the saved-instance Bundle.
    // The caller owns the value, so nothing is lost on recreation.
    val state = remember { TextFieldState(initialText = value) }
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }
            .collect { text ->
                if (text != currentValue) {
                    currentOnValueChange(text)
                }
            }
    }
    LaunchedEffect(value) {
        if (state.text.toString() != value) {
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }

    PasswordTextField(
        state = state,
        label = label,
        modifier = modifier,
        enabled = enabled,
        isError = isError,
        supportingText = supportingText,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        showVisibilityToggle = showVisibilityToggle
    )
}

@Composable
fun PasswordTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    showVisibilityToggle: Boolean = true
) {
    var visible by remember { mutableStateOf(false) }

    val keyboardAction = when (keyboardOptions.imeAction) {
        ImeAction.Done -> keyboardActions.onDone
        ImeAction.Go -> keyboardActions.onGo
        ImeAction.Next -> keyboardActions.onNext
        ImeAction.Previous -> keyboardActions.onPrevious
        ImeAction.Search -> keyboardActions.onSearch
        ImeAction.Send -> keyboardActions.onSend
        else -> null
    }

    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        textObfuscationMode = if (showVisibilityToggle && visible) {
            TextObfuscationMode.Visible
        } else {
            TextObfuscationMode.Hidden
        },
        trailingIcon = if (showVisibilityToggle) {
            {
                IconButton(onClick = { visible = !visible }, enabled = enabled, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(if (visible) R.string.cd_hide_password else R.string.cd_show_password)
                    )
                }
            }
        } else {
            null
        },
        isError = isError,
        supportingText = supportingText,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = keyboardAction?.let { action ->
            KeyboardActionHandler { performDefaultAction ->
                val scope = object : KeyboardActionScope {
                    override fun defaultKeyboardAction(imeAction: ImeAction) {
                        performDefaultAction()
                    }
                }
                scope.action()
            }
        },
        modifier = modifier,
        enabled = enabled
    )
}
