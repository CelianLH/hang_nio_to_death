package com.shuto.happyvalley.niopowerswapassist.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Single in-app toast scheduler. Every new message replaces the previous one
 * and restarts the 3 second hide timer; it never queues or extends by stacking.
 * It is rendered as an app view, not android.widget.Toast, so it cannot appear
 * outside the app's own window.
 */
object InAppToast {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var hideJob: Job? = null

    fun show(text: String) {
        if (text.isBlank()) return
        hideJob?.cancel()
        _message.value = text
        hideJob = scope.launch {
            delay(3_000L)
            _message.value = null
        }
    }

    fun dismiss() {
        hideJob?.cancel()
        hideJob = null
        _message.value = null
    }
}

@Composable
fun InAppToastHost(modifier: Modifier = Modifier) {
    val message by InAppToast.message.collectAsStateWithLifecycle()
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = message != null,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 }
        ) {
            val colors = LocalGlassColors.current
            Box(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = 92.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.cardSurfaceSecondary)
                    .border(1.dp, colors.cardStroke, RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Text(
                    text = message.orEmpty(),
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2
                )
            }
        }
    }
}
