package com.shuto.happyvalley.niopowerswapassist

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.activity.enableEdgeToEdge
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityBridge
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityPlayerHolder
import com.shuto.happyvalley.niopowerswapassist.feature.navigation.NioAssistRoot
import com.unity3d.player.UnityPlayerActivity

class MainActivity : UnityPlayerActivity() {
    @Volatile private var garageMode = false

    fun setGarageMode(enabled: Boolean) {
        garageMode = enabled
        requestedOrientation = if (enabled) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (enabled) hideSystemBars() else showSystemBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        UnityBridge.resetUnityRuntimeState()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        showSystemBars()
        UnityPlayerHolder.player = mUnityPlayer
        UnityPlayerHolder.entered = false
        requestHighestRefreshRate()
        requestNotificationPermissionIfNeeded()
        val appContainer = (application as NioAssistApplication).container
        val root = FrameLayout(this)
        mUnityPlayer?.let { unity ->
            (unity.parent as? ViewGroup)?.removeView(unity)
            root.addView(unity, FrameLayout.LayoutParams(1, 1))
        }
        val composeView = ComposeView(this)
        root.addView(composeView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)
        setViewTreeOwner(composeView, "androidx.lifecycle.ViewTreeLifecycleOwner", "androidx.lifecycle.LifecycleOwner")
        setViewTreeOwner(composeView, "androidx.lifecycle.ViewTreeViewModelStoreOwner", "androidx.lifecycle.ViewModelStoreOwner")
        setViewTreeOwner(composeView, "androidx.savedstate.ViewTreeSavedStateRegistryOwner", "androidx.savedstate.SavedStateRegistryOwner")
        setViewTreeOwner(composeView, "androidx.activity.ViewTreeOnBackPressedDispatcherOwner", "androidx.activity.OnBackPressedDispatcherOwner")
        composeView.setContent {
            NioAssistRoot(container = appContainer)
        }
    }

    private fun setViewTreeOwner(view: View, helperClass: String, ownerInterface: String) {
        runCatching {
            val iface = Class.forName(ownerInterface)
            Class.forName(helperClass)
                .getMethod("set", View::class.java, iface)
                .invoke(null, view, this)
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        mUnityPlayer?.onResume()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            if (garageMode) hideSystemBars() else showSystemBars()
        }
    }

    // UnityPlayerActivity forwards onKeyDown/onKeyUp straight to Unity, so the
    // Android back key never reaches ComponentActivity's BackHandler. Intercept
    // it here and route it through the normal OnBackPressedDispatcher first.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showSystemBars() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
        controller.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_POST_NOTIFICATIONS
        )
    }

    private fun requestHighestRefreshRate() {
        val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return
        val currentMode = activeDisplay.mode ?: return
        val bestMode = activeDisplay.supportedModes
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxByOrNull { it.refreshRate }
            ?: currentMode
        window.attributes = window.attributes.apply {
            preferredDisplayModeId = bestMode.modeId
            preferredRefreshRate = bestMode.refreshRate
        }
    }

    companion object {
        private const val REQUEST_POST_NOTIFICATIONS = 4101
    }
}
