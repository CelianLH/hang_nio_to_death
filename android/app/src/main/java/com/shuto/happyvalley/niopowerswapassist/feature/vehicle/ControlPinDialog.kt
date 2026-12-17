package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextField
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors

/**
 * Global vehicle-control PIN prompt. The PIN is validated by the official
 * verify_pin endpoint before it is saved, and this screen never sends a
 * vehicle command itself.
 */
@Composable
fun ControlPinDialog(
    validating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = LocalGlassColors.current
    var pin by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }

    GlassDialog(
        onDismissRequest = { if (!validating) onDismiss() },
        title = "车控 PIN",
        subtitle = "仅校验 PIN，不会向车辆发送任何指令",
        confirmText = if (validating) "校验中…" else "校验并继续",
        onConfirm = { if (!validating) onConfirm(pin) },
        dismissText = if (validating) null else "取消",
        onDismiss = onDismiss
    ) {
        Text(
            text = "请输入官方 NIO App 设置的车控 PIN。校验成功后才会加密保存在本机，之后无需重复输入。",
            color = colors.textTertiary,
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(12.dp))
        GlassTextField(
            value = pin,
            onValueChange = { value ->
                if (!validating) pin = value.filter { it.isDigit() }.take(8)
            },
            label = "车控 PIN",
            placeholder = "4–8 位数字",
            leadingIcon = Icons.Outlined.Lock,
            enabled = !validating,
            visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            trailingIcon = {
                GlassTextButton(
                    text = if (showPin) "隐藏" else "显示",
                    onClick = { if (!validating) showPin = !showPin }
                )
            }
        )
        if (!errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = errorMessage,
                color = colors.red,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
