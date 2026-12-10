package com.openai.pixivbatchbookmark

internal object StudioUi {
    interface Actions {
        fun login()
        fun checkLogin()
        fun cancelLoginCheck()
        fun clearLogin()
        fun openPixiv()
        fun proxy()
        fun immersionChanged(value: Boolean)
        fun themeChanged(isDark: Boolean, artColorArgb: Int)
    }
}
