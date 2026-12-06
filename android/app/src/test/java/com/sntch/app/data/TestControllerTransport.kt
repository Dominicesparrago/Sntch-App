package com.sntch.app.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.net.URLStreamHandlerFactory

/**
 * Test-only HTTP transport for ControllerApi tests. It only intercepts the
 * legacy controller address, leaving production cleartext rules unchanged.
 */
internal object TestControllerTransport {
    data class Request(
        val method: String,
        val path: String,
        val body: String,
        val authorization: String,
    )

    @Volatile
    var responder: ((Request) -> Pair<Int, String>)? = null

    @Synchronized
    fun install() {
        if (installed) return
        URL.setURLStreamHandlerFactory(URLStreamHandlerFactory { protocol ->
            if (protocol != "http") {
                null
            } else {
                object : URLStreamHandler() {
                    override fun openConnection(url: URL): URLConnection {
                        if (url.host != "192.168.4.1") {
                            throw IllegalArgumentException("Unexpected test HTTP host: ${url.host}")
                        }
                        return FakeConnection(url)
                    }
                }
            }
        })
        installed = true
    }

    private var installed = false

    private class FakeConnection(url: URL) : HttpURLConnection(url) {
        private val requestBody = ByteArrayOutputStream()
        private var response: Pair<Int, String>? = null

        override fun connect() {
            if (response != null) return
            val request = Request(
                method = requestMethod,
                path = url.path,
                body = requestBody.toString(Charsets.UTF_8.name()),
                authorization = getRequestProperty("Authorization").orEmpty(),
            )
            response = (responder
                ?: error("Test controller responder was not configured"))(request)
            connected = true
        }

        override fun getOutputStream() = requestBody

        override fun getResponseCode(): Int {
            connect()
            return response!!.first
        }

        override fun getInputStream(): ByteArrayInputStream {
            connect()
            return ByteArrayInputStream(response!!.second.toByteArray(Charsets.UTF_8))
        }

        override fun getErrorStream(): ByteArrayInputStream {
            connect()
            return ByteArrayInputStream(response!!.second.toByteArray(Charsets.UTF_8))
        }

        override fun disconnect() {
            connected = false
        }

        override fun usingProxy() = false
    }
}
