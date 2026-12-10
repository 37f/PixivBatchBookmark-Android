package com.openai.pixivbatchbookmark

import android.app.Activity
import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.openai.pixivbatchbookmark.ui.GalleryApp
import com.openai.pixivbatchbookmark.ui.GalleryAppState

/**
 * Drop-in Compose host preserving the exact public Java contract of StudioUi so MainActivity.java
 * can adopt Jetpack Compose + Backdrop + Miuix without altering any batch task, RecoveryStore,
 * BatchGate, or WebMessagePort isolation code.
 *
 * Requirement: MainActivity should extend `androidx.activity.ComponentActivity` (or host LifecycleOwner).
 */
internal class GalleryComposeHost(
    activity: Activity,
    batchView: View,
    actions: StudioUi.Actions
) {
    private val state = GalleryAppState()
    val view: View = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            GalleryApp(
                activity = activity,
                state = state,
                batchView = batchView,
                onLogin = actions::login,
                onCheckLogin = actions::checkLogin,
                onCancelCheckLogin = actions::cancelLoginCheck,
                onClearLogin = actions::clearLogin,
                onOpenPixiv = actions::openPixiv,
                onProxy = actions::proxy,
                onImmersionChanged = actions::immersionChanged,
                onThemeChanged = actions::themeChanged
            )
        }
    }

    fun batch() { state.selectedTab = 2 }
    fun settings() { state.selectedTab = 3 }
    fun collection() { state.selectedTab = 1 }
    fun loginStatus(value: CharSequence) { state.loginStatus = value.toString() }
    fun checkingLogin(value: Boolean) { state.checkingLogin = value }
    fun selectedTab(): Int = state.selectedTab
    fun isBatchTab(): Boolean = state.selectedTab == 2
    fun restoreTab(index: Int) { if (index in 0..3) state.selectedTab = index }
    fun keyboard(visible: Boolean) { state.keyboardVisible = visible }
    fun closeGallery() { if (state.selectedTab == 1) state.selectedTab = 0 }
    fun returnFromLogin() { state.collectionReloadSignal++ }
    fun showImmersive(visible: Boolean) { state.homeImmersive = visible }
    fun back(): Boolean {
        if (state.homeImmersive) { state.homeImmersive = false; return true }
        if (state.selectedTab != 0) { state.selectedTab = 0; return true }
        return false
    }
    fun destroy() = Unit
}
