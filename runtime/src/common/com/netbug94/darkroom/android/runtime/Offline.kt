package com.netbug94.darkroom.android.runtime

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * Turns the network off for the screenshot run. Previews that load images from a URL then show the app's
 * error/placeholder state every time, instead of whatever the server returns (and whenever it arrives).
 *
 * Every connection is sent to a closed local port, so it fails at once. OkHttp (Coil, Retrofit) and
 * HttpURLConnection both ask the default [ProxySelector]. Installed once for the whole test JVM, which
 * only runs Darkroom's screenshot tests.
 */
internal object Offline {
    @Volatile private var installed = false

    fun install() {
        if (installed) return
        synchronized(this) {
            if (installed) return
            ProxySelector.setDefault(Nowhere)
            installed = true
        }
    }

    private object Nowhere : ProxySelector() {
        // Port 9 ("discard") is closed on normal machines: connecting fails immediately.
        private val closedPort = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9)))

        override fun select(uri: URI?): List<Proxy> = closedPort

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }
}
