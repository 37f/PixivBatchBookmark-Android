package com.openai.pixivbatchbookmark

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar

/**
 * Isolated official Pixiv WebView container for login and browsing.
 * Provides unified outer chrome, domain trust badge, loading progress, error retry, and completion feedback.
 */
internal class PixivAccountPage(
    activity: Activity,
    private val design: StudioDesign,
    private val onClose: Runnable
) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val web = WebView(activity)
    private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    private val address = design.text("accounts.pixiv.net", 12, "muted")
    private val title = design.text("登录 Pixiv", 20, "heading")
    private val error = design.page()
    private val message = design.text("", 14, "muted")
    private var start = ""
    private var alive = true
    private var failed = false

    init {
        design.apply(view, "page")
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(design.dp(18), design.dp(10), design.dp(16), design.dp(10))
        }
        design.apply(bar, "topbar-glass")
        val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        design.add(labels, title)
        design.add(labels, address, 3)
        bar.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(design.button("完成", true) { onClose.run() }, LinearLayout.LayoutParams(-2, -2))
        view.addView(bar, LinearLayout.LayoutParams(-1, -2))

        design.apply(progress, "progress")
        view.addView(progress, LinearLayout.LayoutParams(-1, design.dp(3)))

        val divider = View(activity)
        design.apply(divider, "line")
        view.addView(divider, LinearLayout.LayoutParams(-1, design.dp(1)))

        val errorCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(design.dp(18), design.dp(18), design.dp(18), design.dp(18))
        }
        design.apply(errorCard, "surface")
        design.add(errorCard, design.text("Pixiv 页面加载失败", 22, "heading"))
        design.add(errorCard, message, 10)
        val retryRow = LinearLayout(activity)
        design.split(
            retryRow,
            design.button("重试", true) { open(start) },
            design.button("返回应用") { onClose.run() }
        )
        design.add(errorCard, retryRow, 16)
        design.add(error, errorCard, 20)
        error.visibility = View.GONE
        view.addView(error, LinearLayout.LayoutParams(-1, 0, 1f))
        view.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        configure()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (!alive || failed) return
                progress.progress = newProgress
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.INVISIBLE
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return request.isForMainFrame && !trusted(request.url)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                val uri = Uri.parse(url)
                if (trusted(uri)) address.text = "官方网页 · ${uri.host}"
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fail("请检查网络或 VPN 后重试。")
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame) fail("Pixiv 暂时无法打开（HTTP ${errorResponse.statusCode}）。")
            }
        }
    }

    fun open(url: String) {
        if (!trusted(Uri.parse(url))) return
        start = url
        failed = false
        error.visibility = View.GONE
        web.visibility = View.VISIBLE
        progress.progress = 0
        progress.visibility = View.VISIBLE
        title.text = if (Uri.parse(url).host == "accounts.pixiv.net") "登录 Pixiv" else "Pixiv 官方网页"
        address.text = "官方网页 · ${Uri.parse(url).host}"
        web.loadUrl(url)
    }

    fun back(): Boolean {
        if (!failed && web.canGoBack()) {
            web.goBack()
            return true
        }
        return false
    }

    fun destroy() {
        alive = false
        view.removeView(web)
        web.stopLoading()
        web.clearHistory()
        web.clearCache(true)
        web.destroy()
    }

    private fun fail(detail: String) {
        if (!alive) return
        failed = true
        message.text = detail
        progress.visibility = View.INVISIBLE
        web.visibility = View.GONE
        error.visibility = View.VISIBLE
    }

    private fun trusted(uri: Uri): Boolean =
        uri.scheme == "https" && uri.encodedAuthority in setOf("accounts.pixiv.net", "www.pixiv.net", "pixiv.net")
}
