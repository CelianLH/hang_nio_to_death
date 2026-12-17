package com.shuto.happyvalley.niopowerswapassist.feature.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassChip
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextField
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors

@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onUseEmbedded: () -> Unit = {},
    onSelectMode: (BackendMode) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val haptic = LocalHapticFeedback.current
    androidx.compose.runtime.LaunchedEffect(state.outcome) {
        if (state.outcome != null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    androidx.compose.runtime.LaunchedEffect(state.errorMessage) {
        if (state.errorMessage != null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    val mobileFocus = androidx.compose.runtime.remember { FocusRequester() }
    val codeFocus = androidx.compose.runtime.remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(state.isConfigured) {
        if (state.isConfigured) {
            kotlinx.coroutines.delay(250)
            runCatching { mobileFocus.requestFocus() }
        }
    }
    androidx.compose.runtime.LaunchedEffect(state.challengeId) {
        if (state.challengeId != null) {
            kotlinx.coroutines.delay(150)
            runCatching { codeFocus.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "header") {
            NioCard(cornerRadius = 24.dp, contentPadding = PaddingValues(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DirectionsCar,
                        contentDescription = null,
                        tint = if (state.isConfigured) tokens.blue else tokens.amber,
                        modifier = Modifier.size(30.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = when (state.mode) {
                                BackendMode.EMBEDDED -> "NIO 账号登录"
                                BackendMode.MANUAL -> "手动凭据模式"
                                BackendMode.REMOTE -> if (state.isConfigured) "账号登录" else "服务尚未配置"
                            },
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when (state.mode) {
                                BackendMode.EMBEDDED -> "使用手机号验证码登录"
                                BackendMode.MANUAL -> "无需短信登录"
                                BackendMode.REMOTE -> if (state.isConfigured) "通过自托管服务登录" else "请先完成服务配置"
                            },
                            color = colors.textTertiary,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BackendMode.entries.forEach { mode ->
                        GlassChip(
                            text = mode.title,
                            selected = state.mode == mode,
                            onClick = { onSelectMode(mode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = when (state.mode) {
                        BackendMode.EMBEDDED -> "登录成功后会在本机保存登录状态并读取车辆信息。"
                        BackendMode.MANUAL -> "当前使用手动凭据，不需要短信登录。"
                        BackendMode.REMOTE -> "通过自托管服务发送短信验证码并同步车辆数据。"
                    },
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                if (state.mode == BackendMode.REMOTE && !state.isConfigured) {
                    Spacer(Modifier.height(10.dp))
                    GlassButton(
                        text = "改用本机直连",
                        onClick = onUseEmbedded,
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Primary,
                        height = 44.dp
                    )
                    Spacer(Modifier.height(8.dp))
                    GlassButton(
                        text = "配置自托管服务",
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Secondary,
                        height = 44.dp
                    )
                } else if (state.mode == BackendMode.REMOTE) {
                    Spacer(Modifier.height(10.dp))
                    GlassButton(
                        text = "改用本机直连",
                        onClick = onUseEmbedded,
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Secondary,
                        height = 44.dp
                    )
                }
            }
        }

        if (state.mode == BackendMode.MANUAL) {
            item(key = "manual_mode") {
                NioCard(cornerRadius = 24.dp, contentPadding = PaddingValues(18.dp)) {
                    Text("当前使用手动凭据，无需短信登录。", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("凭据可在设置中修改。", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(12.dp))
                    GlassButton(
                        text = "前往设置",
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Primary,
                        height = 44.dp
                    )
                }
            }
        } else {
        item(key = "step1") {
            NioCard(cornerRadius = 24.dp, contentPadding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepBadge(step = 1, completed = state.challengeId != null || state.outcome != null)
                    Text("输入手机号获取验证码", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (state.challengeId != null) {
                        Text("已发送", color = tokens.green, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .height(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.cardSurfaceSecondary)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("+86", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    GlassTextField(
                        value = state.mobile,
                        onValueChange = viewModel::updateMobile,
                        placeholder = "11 位手机号",
                        leadingIcon = Icons.Outlined.Phone,
                        singleLine = true,
                        enabled = !state.isSendingCode && !state.isSubmitting,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f).focusRequester(mobileFocus)
                    )
                }
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = when {
                        state.isSendingCode -> "正在发送…"
                        state.cooldownSeconds > 0 -> "重新获取（${state.cooldownSeconds}s）"
                        state.challengeId == null -> "获取短信验证码"
                        else -> "重新获取验证码"
                    },
                    onClick = viewModel::sendCode,
                    enabled = state.canSendCode,
                    modifier = Modifier.fillMaxWidth(),
                    tone = if (state.canSendCode) GlassButtonTone.Primary else GlassButtonTone.Secondary,
                    height = 46.dp,
                    leadingIcon = Icons.Outlined.Send
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (state.challengeExpiresInSeconds > 0) {
                        "验证码有效期约 ${(state.challengeExpiresInSeconds / 60).coerceAtLeast(1)} 分钟。"
                    } else {
                        if (state.mode == BackendMode.EMBEDDED) {
                            "登录成功后会加密保存登录信息，用于后续读取车辆状态。"
                        } else {
                            "请先在设置中完成服务配置。"
                        }
                    },
                    color = colors.textTertiary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        item(key = "step2") {
            NioCard(cornerRadius = 24.dp, contentPadding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepBadge(step = 2, completed = state.outcome != null)
                    Text("输入 6 位验证码登录", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(12.dp))
                GlassTextField(
                    value = state.code,
                    onValueChange = viewModel::updateCode,
                    placeholder = "6 位短信验证码",
                    singleLine = true,
                    enabled = state.challengeId != null && !state.isSubmitting,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().focusRequester(codeFocus)
                )
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = if (state.isSubmitting) "正在登录…" else "登录并同步车辆",
                    onClick = viewModel::submit,
                    enabled = state.canSubmit,
                    modifier = Modifier.fillMaxWidth(),
                    tone = if (state.canSubmit) GlassButtonTone.Success else GlassButtonTone.Secondary,
                    height = 50.dp,
                    leadingIcon = Icons.Outlined.VerifiedUser
                )
            }
        }

        }
        state.errorMessage?.let { message ->
            item(key = "error") {
                NioCard(backgroundColor = tokens.red.copy(alpha = 0.10f)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = tokens.red, modifier = Modifier.size(18.dp))
                        Text(message, color = tokens.red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        GlassTextButton(text = "关闭", onClick = viewModel::clearError, color = tokens.red)
                    }
                }
            }
        }

        state.outcome?.let { outcome ->
            item(key = "outcome") {
                LoginOutcomeCard(
                    outcome = outcome,
                    mode = state.mode,
                    configured = state.isConfigured || state.mode != BackendMode.REMOTE,
                    needsBackendLogin = state.needsBackendLogin,
                    onDone = onClose
                )
            }
        }
    }
    }

    if (state.isCaptchaVisible) {
        NioCaptchaDialog(
            captchaId = state.captchaId,
            onSolved = viewModel::onCaptchaSolved,
            onDismiss = { viewModel.dismissCaptcha() }
        )
    }
}

@Composable
private fun StepBadge(step: Int, completed: Boolean) {
    val tokens = LocalNioTokens.current
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (completed) tokens.green else tokens.blue.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        if (completed) {
            Icon(Icons.Outlined.Check, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(13.dp))
        } else {
            Text("$step", color = tokens.blue, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun LoginOutcomeCard(
    outcome: com.shuto.happyvalley.niopowerswapassist.core.network.NioLoginResult,
    mode: BackendMode,
    configured: Boolean,
    needsBackendLogin: Boolean,
    onDone: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val saved = outcome.backendConfigSaved
    val (tint, title, body) = when {
        mode == BackendMode.EMBEDDED -> Triple(
            tokens.green,
            "登录成功",
            "登录信息已保存在本机，可以关闭此页面查看车辆状态。"
        )
        needsBackendLogin -> Triple(
            tokens.amber,
            "登录成功，但尚未读取到车辆信息",
            "请稍后刷新车辆页面，或确认账号下已有可用车辆。"
        )
        saved == false -> Triple(
            tokens.amber,
            "登录成功，但服务未能保存登录状态",
            "请稍后重试，或检查服务状态。"
        )
        else -> Triple(
            tokens.green,
            "登录成功",
            "车辆数据已同步，可以关闭此页面查看车辆状态。"
        )
    }
    NioCard(backgroundColor = tint.copy(alpha = 0.10f), cornerRadius = 22.dp, contentPadding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Check, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = tint, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(body, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                if (!configured) {
                    Text(
                        "服务配置仍不完整，请先完成配置。",
                        color = tokens.amber,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        GlassButton(
            text = "完成",
            onClick = onDone,
            modifier = Modifier.fillMaxWidth(),
            tone = GlassButtonTone.Primary,
            height = 44.dp
        )
    }
}
