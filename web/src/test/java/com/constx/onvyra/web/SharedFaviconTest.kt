package com.constx.onvyra.web

import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

class SharedFaviconTest {
    @Test fun embeddedServerServesExactBytesAndHeadWithoutOpeningTheDrawable() {
        // Different from the classpath favicon to detect the SPA/static route winning.
        val bytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0, -1, 0x57, 0x50)
        val opens = AtomicInteger()
        val server = startWebServer(port = 0, host = "127.0.0.1") {
            routing {
                sharedFaviconRoute(bytes.size.toLong()) {
                    opens.incrementAndGet()
                    bytes.inputStream()
                }
            }
        }.start(wait = false)
        try {
            val port = runBlocking { server.engine.resolvedConnectors().single().port }
            val url = URL("http://127.0.0.1:$port/favicon.webp")
            for (method in listOf("HEAD", "GET")) {
                val conn = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
                try {
                    conn.requestMethod = method
                    conn.readTimeout = 5000
                    assertEquals(200, conn.responseCode)
                    assertEquals("image/webp", conn.contentType)
                    assertEquals(bytes.size, conn.contentLength)
                    val body = conn.inputStream.use { it.readBytes() }
                    assertArrayEquals(if (method == "HEAD") byteArrayOf() else bytes, body)
                    assertEquals(if (method == "HEAD") 0 else 1, opens.get())
                } finally {
                    conn.disconnect()
                }
            }
        } finally {
            server.stop(0, 3000)
        }
    }
}
