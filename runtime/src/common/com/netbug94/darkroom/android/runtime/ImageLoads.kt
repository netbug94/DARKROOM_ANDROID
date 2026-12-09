package com.netbug94.darkroom.android.runtime

import android.content.Context
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.util.concurrent.atomic.AtomicInteger

/**
 * Knows when images are still loading, so the screenshot waits for them.
 *
 * Coil 3 loads images on background threads, so without this an image may land before or after the
 * screenshot. Darkroom puts its own Coil singleton in place (no memory/disk cache, so every preview loads
 * the same way) with a listener that counts requests in flight. Darkroom always adds Coil to the test
 * classpath, so this compiles in apps that don't use it (then nothing is ever in flight).
 */
internal object ImageLoads {
    private val inFlight = AtomicInteger()

    val busy: Boolean get() = inFlight.get() > 0

    fun install(context: Context) {
        inFlight.set(0)
        val loader = ImageLoader.Builder(context)
            .memoryCache(null)
            .diskCache(null)
            .eventListener(Counter)
            .build()
        SingletonImageLoader.setUnsafe(loader)
    }

    private object Counter : EventListener() {
        override fun onStart(request: ImageRequest) {
            inFlight.incrementAndGet()
        }

        override fun onSuccess(request: ImageRequest, result: SuccessResult) = done()

        override fun onError(request: ImageRequest, result: ErrorResult) = done()

        override fun onCancel(request: ImageRequest) = done()

        private fun done() {
            inFlight.updateAndGet { (it - 1).coerceAtLeast(0) }
        }
    }
}
