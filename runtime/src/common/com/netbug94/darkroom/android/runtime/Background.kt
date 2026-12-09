package com.netbug94.darkroom.android.runtime

/**
 * Whether the app has work running on background threads (coroutines on Dispatchers.IO/Default, executors,
 * image and animation loaders, a failing network call). That work finishes in real time, which differs on every
 * run; [ViewSettle] waits for it at each step of the UI clock, so the screen reaches the same state every run.
 *
 * A thread counts as busy when it's running (not parked, sleeping or waiting), apart from the JVM's and Gradle's
 * own threads and threads blocked in a network or file read.
 */
internal object Background {
    private val jvmThreads = setOf(
        "Reference Handler", "Finalizer", "Signal Dispatcher", "Common-Cleaner", "Notification Thread",
        "Attach Listener", "Service Thread", "Monitor Deflation Thread", "Java2D Disposer", "process reaper",
    )
    private val jvmPrefixes = listOf("C1 ", "C2 ", "GC ", "G1 ", "/127.0.0.1", "Test worker")
    private val blockingIo = listOf("sun.nio.ch.", "java.net.", "sun.net.", "java.io.", "sun.nio.fs.")

    fun busy(): Boolean {
        val ui = Thread.currentThread()
        return Thread.getAllStackTraces().any { (thread, frames) ->
            thread !== ui && thread.state == Thread.State.RUNNABLE && !ignored(thread, frames)
        }
    }

    private fun ignored(thread: Thread, frames: Array<StackTraceElement>): Boolean {
        if (thread.name in jvmThreads || jvmPrefixes.any { thread.name.startsWith(it) }) return true
        val top = frames.firstOrNull() ?: return true
        return top.isNativeMethod && blockingIo.any { top.className.startsWith(it) }
    }
}
