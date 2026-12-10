package com.openai.pixivbatchbookmark

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.Future

internal data class WallpaperEffects(val brightness: Int = 100, val blur: Int = 0, val shade: Int = 0)

internal class StudioSettings(context: Context) {
    private val prefs = context.getSharedPreferences("studio-settings", Context.MODE_PRIVATE)
    var light: Boolean
        get() = prefs.getBoolean("light", false)
        set(value) { prefs.edit().putBoolean("light", value).apply() }
    var dynamic: Boolean
        get() = prefs.getBoolean("dynamic", true)
        set(value) { prefs.edit().putBoolean("dynamic", value).apply() }
    var interval: Int
        get() = prefs.getInt("rotation-minutes", 0)
        set(value) { prefs.edit().putInt("rotation-minutes", value).apply() }
    var effects: WallpaperEffects
        get() = WallpaperEffects(prefs.getInt("brightness", 100), prefs.getInt("blur", 0), prefs.getInt("shade", 0))
        set(value) {
            prefs.edit().putInt("brightness", value.brightness).putInt("blur", value.blur)
                .putInt("shade", value.shade).apply()
        }

    fun intervalLabel(): String = when (interval) {
        15 -> "每 15 分钟"
        60 -> "每小时"
        360 -> "每 6 小时"
        1440 -> "每天"
        else -> "未开启"
    }

    fun rotationSummary(historyCount: Int): String {
        return if (interval <= 0) {
            "状态：已关闭 · 来源：本地壁纸历史（当前 $historyCount 张）"
        } else {
            val readiness = if (historyCount >= 2) "就绪" else "需至少 2 张历史壁纸"
            "状态：已开启（$readiness）· 间隔：${intervalLabel()} · 来源：本地壁纸历史（$historyCount 张）"
        }
    }
}

class WallpaperRotation : JobService() {
    private val worker = Executors.newSingleThreadExecutor()
    private var active: JobParameters? = null
    private var task: Future<*>? = null

    override fun onStartJob(params: JobParameters): Boolean {
        active = params
        task = worker.submit {
            try {
                if (!Thread.currentThread().isInterrupted && StudioSettings(this).interval > 0) {
                    WallpaperLibrary(this).shuffle(savedOnly = true)
                }
            } catch (_: IOException) {
                // The next periodic job can try again.
            } finally {
                mainExecutorCompat {
                    if (active === params) {
                        active = null
                        task = null
                        jobFinished(params, false)
                    }
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (active === params) {
            active = null
            task?.cancel(true)
            task = null
        }
        return false
    }

    override fun onDestroy() {
        active = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun mainExecutorCompat(action: () -> Unit) {
        android.os.Handler(mainLooper).post(action)
    }

    companion object {
        private const val JOB_ID = 3811
        fun schedule(context: Context, minutes: Int): Boolean {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
            if (minutes == 0) {
                scheduler.cancel(JOB_ID)
                return true
            }
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, WallpaperRotation::class.java))
                .setPeriodic(minutes * 60_000L)
                .setPersisted(true)
                .build()
            return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
        }
    }
}
