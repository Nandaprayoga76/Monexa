/**
 * Layar Sambutan & formulir bertab Masuk | Daftar (Lagoon V2 · Spec v1.2, tanpa Lupa kata sandi).
 */
package com.cashflow.app.ui.screens.login

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.data.remote.dto.StateDto
import com.cashflow.app.data.remote.dto.UserDto
import com.cashflow.app.ui.components.AppWaveLogo
import com.cashflow.app.ui.components.LagoonAuthHeader
import com.cashflow.app.ui.components.LagoonNoticeBanner
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.components.LagoonWelcomeIllustration
import com.cashflow.app.ui.theme.LagoonColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    onAuthenticated: (user: UserDto, initialState: StateDto?) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.authenticated) {
        val auth = uiState.authenticated ?: return@LaunchedEffect
        onAuthenticated(auth.user, auth.initialState)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .navigationBarsPadding()
            .imePadding()
    ) {
        when (uiState.mode) {
            AuthMode.WELCOME -> WelcomeContent(
                uiState = uiState,
                onOpenLogin = viewModel::openLoginForm,
                onOpenRegister = viewModel::openRegisterForm,
                onOpenDemoSheet = viewModel::openDemoSheet,
                onOpenResetConfirm = viewModel::openResetConfirmDialog
            )
            AuthMode.LOGIN_FORM, AuthMode.REGISTER_FORM -> AuthFormContent(
                uiState = uiState,
                onBackClick = viewModel::backToWelcome,
                onSelectLoginTab = viewModel::openLoginForm,
                onSelectRegisterTab = viewModel::openRegisterForm,
                onUsernameChange = viewModel::onUsernameChange,
                onPasswordChange = viewModel::onPasswordChange,
                onConfirmPasswordChange = viewModel::onConfirmPasswordChange,
                onTogglePassword = viewModel::togglePasswordVisibility,
                onToggleConfirmPassword = viewModel::toggleConfirmPasswordVisibility,
                onSubmitLogin = viewModel::login,
                onSubmitRegister = viewModel::register,
                onOpenDemoSheet = viewModel::openDemoSheet,
                onOpenResetConfirm = viewModel::openResetConfirmDialog
            )
        }

        if (uiState.showDemoSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = viewModel::dismissDemoSheet,
                sheetState = sheetState,
                containerColor = LagoonColors.ElevatedSurface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = 22.dp, bottom = 28.dp)
                ) {
                    Text(
                        text = stringResource(R.string.auth_demo_sheet_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = LagoonColors.Ink
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.demo_badge_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Muted
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    DemoAccountRow(
                        title = stringResource(R.string.auth_demo_f01_label),
                        onClick = { viewModel.loginAsDemo(AppConfig.DEMO_F01_USERNAME) }
                    )
                    HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                    DemoAccountRow(
                        title = stringResource(R.string.auth_demo_b_label),
                        onClick = { viewModel.loginAsDemo(AppConfig.DEMO_B_USERNAME) }
                    )
                    HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(16.dp))
                    LagoonSecondaryButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = viewModel::dismissDemoSheet
                    )
                }
            }
        }

        if (uiState.showResetConfirmDialog) {
            AlertDialog(
                onDismissRequest = viewModel::dismissResetConfirmDialog,
                containerColor = LagoonColors.ElevatedSurface,
                title = {
                    Text(
                        text = stringResource(R.string.action_reset_f01),
                        style = MaterialTheme.typography.titleMedium,
                        color = LagoonColors.Ink
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.dialog_reset_f01_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LagoonColors.Ink
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::resetDemoF01FromAuth) {
                        Text(
                            text = stringResource(R.string.action_confirm_reset),
                            color = LagoonColors.Primary,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissResetConfirmDialog) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            color = LagoonColors.Muted,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun WelcomeContent(
    uiState: LoginUiState,
    onOpenLogin: () -> Unit,
    onOpenRegister: () -> Unit,
    onOpenDemoSheet: () -> Unit,
    onOpenResetConfirm: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        LagoonWelcomeIllustration(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppWaveLogo(color = LagoonColors.Primary, width = 40.dp)
                Text(
                    text = AppConfig.APP_NAME,
                    style = MaterialTheme.typography.headlineLarge,
                    color = LagoonColors.Ink
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.welcome_headline),
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink
            )

            uiState.sessionExpiredMessage?.let { message ->
                Spacer(modifier = Modifier.height(14.dp))
                LagoonNoticeBanner(text = "! $message", isDanger = true)
            }

            uiState.errorMessage?.let { message ->
                Spacer(modifier = Modifier.height(14.dp))
                AuthErrorBanner(message = message)
            }

            Spacer(modifier = Modifier.height(20.dp))
            LagoonNoticeBanner(
                text = stringResource(R.string.auth_privacy_notice, AppConfig.APP_NAME)
            )

            Spacer(modifier = Modifier.height(22.dp))
            LagoonPrimaryButton(
                text = stringResource(R.string.action_login),
                onClick = { if (!uiState.isLoading) onOpenLogin() }
            )

            Spacer(modifier = Modifier.height(10.dp))
            LagoonSecondaryButton(
                text = stringResource(R.string.action_register),
                onClick = { if (!uiState.isLoading) onOpenRegister() }
            )

            Spacer(modifier = Modifier.height(10.dp))
            LagoonSecondaryButton(
                text = if (uiState.isLoading) {
                    stringResource(R.string.auth_loading)
                } else {
                    stringResource(R.string.action_try_demo)
                },
                onClick = { if (!uiState.isLoading) onOpenDemoSheet() }
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        enabled = !uiState.isLoading,
                        role = Role.Button,
                        onClick = onOpenResetConfirm
                    ),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    tint = LagoonColors.LinkText,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_reset_f01),
                    style = MaterialTheme.typography.labelLarge,
                    color = LagoonColors.LinkText
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AuthFormContent(
    uiState: LoginUiState,
    onBackClick: () -> Unit,
    onSelectLoginTab: () -> Unit,
    onSelectRegisterTab: () -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    onTogglePassword: () -> Unit,
    onToggleConfirmPassword: () -> Unit,
    onSubmitLogin: () -> Unit,
    onSubmitRegister: () -> Unit,
    onOpenDemoSheet: () -> Unit,
    onOpenResetConfirm: () -> Unit
) {
    val isRegister = uiState.mode == AuthMode.REGISTER_FORM
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = LagoonColors.Primary,
        unfocusedBorderColor = LagoonColors.ComposerBorder,
        focusedContainerColor = LagoonColors.CardWhite,
        unfocusedContainerColor = LagoonColors.CardWhite,
        focusedTextColor = LagoonColors.Ink,
        unfocusedTextColor = LagoonColors.Ink,
        errorBorderColor = LagoonColors.DangerText
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        LagoonAuthHeader(
            appName = AppConfig.APP_NAME,
            onBackClick = onBackClick
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            AuthModeSwitcher(
                isRegister = isRegister,
                onSelectLogin = onSelectLoginTab,
                onSelectRegister = onSelectRegisterTab
            )

            uiState.sessionExpiredMessage?.let { message ->
                Spacer(modifier = Modifier.height(12.dp))
                LagoonNoticeBanner(text = "! $message", isDanger = true)
            }

            uiState.errorMessage?.let { message ->
                Spacer(modifier = Modifier.height(12.dp))
                AuthErrorBanner(message = message)
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.auth_username_label),
                style = MaterialTheme.typography.labelLarge,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = uiState.username,
                onValueChange = onUsernameChange,
                placeholder = { Text(stringResource(R.string.auth_username_hint)) },
                singleLine = true,
                enabled = !uiState.isLoading,
                isError = uiState.usernameError != null,
                supportingText = uiState.usernameError?.let { err ->
                    { Text(err, color = LagoonColors.DangerText) }
                },
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.auth_password_label),
                style = MaterialTheme.typography.labelLarge,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = uiState.password,
                onValueChange = onPasswordChange,
                placeholder = { Text(stringResource(R.string.auth_password_hint)) },
                singleLine = true,
                enabled = !uiState.isLoading,
                isError = uiState.passwordError != null,
                supportingText = uiState.passwordError?.let { err ->
                    { Text(err, color = LagoonColors.DangerText) }
                },
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                visualTransformation = if (uiState.isPasswordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(
                        onClick = onTogglePassword,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.isPasswordVisible) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = if (uiState.isPasswordVisible) {
                                stringResource(R.string.auth_hide_password)
                            } else {
                                stringResource(R.string.auth_show_password)
                            },
                            tint = LagoonColors.Muted
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    imeAction = if (isRegister) ImeAction.Next else ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (!isRegister) onSubmitLogin() }
                ),
                modifier = Modifier.fillMaxWidth()
            )

            if (isRegister) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.auth_confirm_password_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = LagoonColors.Ink
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = uiState.confirmPassword,
                    onValueChange = onConfirmPasswordChange,
                    placeholder = { Text(stringResource(R.string.auth_confirm_password_hint)) },
                    singleLine = true,
                    enabled = !uiState.isLoading,
                    isError = uiState.confirmPasswordError != null,
                    supportingText = uiState.confirmPasswordError?.let { err ->
                        { Text(err, color = LagoonColors.DangerText) }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    visualTransformation = if (uiState.isConfirmPasswordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = onToggleConfirmPassword,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (uiState.isConfirmPasswordVisible) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = if (uiState.isConfirmPasswordVisible) {
                                    stringResource(R.string.auth_hide_password)
                                } else {
                                    stringResource(R.string.auth_show_password)
                                },
                                tint = LagoonColors.Muted
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSubmitRegister() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            LagoonNoticeBanner(
                text = stringResource(R.string.auth_privacy_notice, AppConfig.APP_NAME)
            )

            Spacer(modifier = Modifier.height(20.dp))
            LagoonPrimaryButton(
                text = when {
                    uiState.isLoading -> stringResource(R.string.auth_loading)
                    isRegister -> stringResource(R.string.action_create_account)
                    else -> stringResource(R.string.action_login)
                },
                onClick = {
                    if (!uiState.isLoading) {
                        if (isRegister) onSubmitRegister() else onSubmitLogin()
                    }
                },
                leadingContent = if (uiState.isLoading) {
                    {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    null
                }
            )

            Spacer(modifier = Modifier.height(12.dp))
            LagoonSecondaryButton(
                text = stringResource(R.string.action_try_demo),
                onClick = { if (!uiState.isLoading) onOpenDemoSheet() }
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        enabled = !uiState.isLoading,
                        role = Role.Button,
                        onClick = onOpenResetConfirm
                    ),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    tint = LagoonColors.LinkText,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_reset_f01),
                    style = MaterialTheme.typography.labelLarge,
                    color = LagoonColors.LinkText
                )
            }
        }
    }
}

@Composable
private fun AuthModeSwitcher(
    isRegister: Boolean,
    onSelectLogin: () -> Unit,
    onSelectRegister: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(LagoonColors.ChipSurface)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AuthSwitchTab(
            label = stringResource(R.string.action_login),
            selected = !isRegister,
            onClick = onSelectLogin,
            modifier = Modifier.weight(1f)
        )
        AuthSwitchTab(
            label = stringResource(R.string.action_register),
            selected = isRegister,
            onClick = onSelectRegister,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AuthSwitchTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) LagoonColors.CardWhite else Color.Transparent)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) LagoonColors.Ink else LagoonColors.Muted
        )
    }
}

@Composable
private fun AuthErrorBanner(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(LagoonColors.DangerSurface)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = LagoonColors.DangerText,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = LagoonColors.DangerText
        )
    }
}

@Composable
private fun DemoAccountRow(
    title: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.PersonOutline,
            contentDescription = null,
            tint = LagoonColors.Primary,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = LagoonColors.Ink,
            modifier = Modifier.weight(1f)
        )
    }
}
