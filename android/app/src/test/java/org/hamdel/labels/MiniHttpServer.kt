package org.hamdel.labels

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** A tiny HTTP/1.1 server for tests (one request per connection), standing in for GitHub. */
class MiniHttpServer(private val handler: (Exchange) -> Unit) : AutoCloseable {
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort

    class Exchange(val path: String, val headers: Map<String, String>, val out: OutputStream) {
        private var headSent = false
        fun head(code: Int, headers: Map<String, String> = emptyMap()) {
            val sb = StringBuilder("HTTP/1.1 $code X\r\nConnection: close\r\n")
            headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
            sb.append("\r\n")
            out.write(sb.toString().toByteArray()); headSent = true
        }
        fun send(code: Int, body: ByteArray, headers: Map<String, String> = emptyMap()) {
            head(code, headers + ("Content-Length" to body.size.toString()))
            out.write(body); out.flush()
        }
    }

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val s: Socket = try { socket.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) {
                    s.use { c ->
                        try {
                            val input = BufferedInputStream(c.getInputStream())
                            fun line(): String { val b = StringBuilder(); while (true) { val ch = input.read(); if (ch < 0 || ch == '\n'.code) break; if (ch != '\r'.code) b.append(ch.toChar()) }; return b.toString() }
                            val req = line().split(" ")
                            val headers = mutableMapOf<String, String>()
                            while (true) { val l = line(); if (l.isEmpty()) break; val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim() }
                            handler(Exchange(req.getOrElse(1) { "/" }.substringBefore('?'), headers, c.getOutputStream()))
                            c.getOutputStream().flush()
                        } catch (_: Exception) { }
                    }
                }
            }
        }
    }

    override fun close() { socket.close() }
}
