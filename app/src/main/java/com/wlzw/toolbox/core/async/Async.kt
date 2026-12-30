package com.wlzw.toolbox.core.async

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 极简线程切换：阻塞任务统一走后台线程池，结果回主线程。
 * 工具内部用 @Volatile 标志 + onToolStop() 自行终止轮询，禁止依赖全局状态。
 */
object Async {

    private val pool: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "wlzw-io").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    fun io(work: () -> Unit) {
        pool.execute(work)
    }

    fun <T> compute(work: () -> T, done: (T) -> Unit) {
        pool.execute {
            val result = work()
            main.post { done(result) }
        }
    }

    fun ui(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
