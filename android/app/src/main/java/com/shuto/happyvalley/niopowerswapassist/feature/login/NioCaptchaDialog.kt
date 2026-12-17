package com.shuto.happyvalley.niopowerswapassist.feature.login

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URLEncoder

/**
 * NetEase Yidun mobile captcha, matching the official NIO SDK's WebView bridge.
 * The page is the same H5 endpoint and calls JSInterface.onValidate with the
 * one-time ticket used by the account login API.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NioCaptchaDialog(
    captchaId: String,
    onSolved: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadVersion by remember { mutableStateOf(0) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.White)) {
            key(reloadVersion) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                    WebView(context).apply {
                        setBackgroundColor(android.graphics.Color.WHITE)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.loadsImagesAutomatically = true
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                                android.util.Log.d("NioCaptcha", "console: ${message.message()}")
                                return true
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                super.onPageFinished(view, url)
                                loading = false
                                // The official SDK fires this from onLoad; fall back
                                // to page-finished in case the bridge callback is late.
                                view.postDelayed({
                                    view.evaluateJavascript("javascript:popupCaptcha()", null)
                                }, 350)
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                errorResponse: WebResourceError
                            ) {
                                super.onReceivedError(view, request, errorResponse)
                                if (request.isForMainFrame) {
                                    loading = false
                                    error = "人机验证加载失败：${errorResponse.description}"
                                }
                            }
                        }
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onLoad() {
                                post {
                                    loading = false
                                    evaluateJavascript("javascript:popupCaptcha()", null)
                                }
                            }

                            @JavascriptInterface
                            fun onReady(width: Int, height: Int) {
                                post { loading = false }
                            }

                            @JavascriptInterface
                            fun onValidate(result: String, validate: String, message: String, next: String) {
                                android.util.Log.d("NioCaptcha", "validate result=$result next=$next msg=$message")
                                if (result.equals("true", ignoreCase = true) || (validate.isNotBlank() && next != "true")) {
                                    post { onSolved(validate) }
                                }
                            }

                            @JavascriptInterface
                            fun onError(message: String) {
                                android.util.Log.e("NioCaptcha", "captcha error: $message")
                                post { error = "人机验证失败：$message" }
                            }
                        }, "JSInterface")
                        loadUrl(buildCaptchaUrl(captchaId))
                    }
                    }
                )
            }
            if (loading) {
                Text(
                    "正在加载人机验证…",
                    color = Color.Black,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            error?.let { message ->
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(message, color = Color.Red, textAlign = TextAlign.Center)
                    Text("请关闭后重试，或检查网络连接", color = Color.DarkGray, textAlign = TextAlign.Center)
                }
            }
            if (!loading && error == null) {
                Button(
                    onClick = {
                        loading = true
                        error = null
                        reloadVersion += 1
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                ) {
                    Text("验证码未显示？重新加载")
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "关闭人机验证", tint = Color.Black)
            }
        }
    }
}

private fun buildCaptchaUrl(captchaId: String): String {
    val base = "https://cstaticdun.126.net/api/v2/mobile.v2.13.5.html"
    return buildString {
        append(base)
        append("?captchaId=")
        append(URLEncoder.encode(captchaId, "UTF-8"))
        append("&os=android&osVer=")
        append(URLEncoder.encode(Build.VERSION.RELEASE, "UTF-8"))
        append("&sdkVer=3.4.1&lang=zh-CN")
        append("&popupStyles.width=360")
        append("&defaultFallback=true&errorFallbackCount=3&mobileTimeout=10000")
        append("&apiServer=c.dun.163.com&staticServer=cstaticdun.126.net")
    }
}
