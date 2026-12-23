package com.yakov103.mivu.connection

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred

/** One-shot HTTP/1.1 listener on 127.0.0.1 that receives the sign-in redirect; never logs the URL (it holds the code). */
class LoopbackCallback(private val readMs: Int = 5000) : AutoCloseable {
    private val result = CompletableDeferred<String>()
    private val waiting = AtomicBoolean(false)
    private var server: ServerSocket? = null

    fun start(): String {
        check(server == null) { "already started" }
        val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        server = socket
        val base = "http://127.0.0.1:${socket.localPort}"
        // shortcut: connections are served one at a time (each capped at 5 s in all); fine for a single browser redirect.
        Thread { serve(socket, base) }.apply { isDaemon = true }.start()
        return "$base$PATH"
    }

    suspend fun await(): String {
        check(waiting.compareAndSet(false, true)) { "already waiting" }
        try {
            return result.await()
        } finally {
            waiting.set(false)
        }
    }

    override fun close() {
        server?.close()
        result.cancel()
    }

    private fun serve(socket: ServerSocket, base: String) {
        while (!socket.isClosed) {
            try {
                socket.accept().use { handle(it, base) }
            } catch (_: Exception) {
                // closed listener or a broken client; keep serving until closed
            }
        }
    }

    private fun handle(client: Socket, base: String) {
        val target = readTarget(client)
        val ok = target != null
        // Signed in: send the browser straight back to Mivu (SignInReturnActivity's mivu://connected filter, which also closes the tab); the link is the fallback.
        val body = if (ok) "<a href=\"$RETURN\">Mivu</a>" else "Invalid request." // not shown: only a malformed request gets it
        val head = if (ok) "302 Found\r\nLocation: $RETURN\r\nContent-Type: text/html" else "400 Bad Request\r\nContent-Type: text/plain" // not shown: the HTTP header
        client.getOutputStream().apply {
            write(
                ("HTTP/1.1 $head; charset=utf-8\r\n" +
                    "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray(),
            )
            flush()
        }
        // Drain unread request bytes so closing does not reset the connection and drop the response.
        client.shutdownOutput()
        val deadline = deadline(200)
        try { while (client.readBy(deadline) >= 0) Unit } catch (_: java.io.IOException) {}
        if (target != null) result.complete("$base$target")
    }

    /** Request target if the head is a valid GET of the callback path on this very host, else null. */
    private fun readTarget(client: Socket): String? {
        val head = java.io.ByteArrayOutputStream()
        val deadline = deadline(readMs)
        while (head.size() <= MAX_HEAD) {
            val b = client.readBy(deadline)
            if (b < 0) return null
            head.write(b)
            if (head.size() >= 4 && head.toByteArray().toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) break
        }
        if (head.size() > MAX_HEAD) return null
        val lines = head.toByteArray().toString(Charsets.ISO_8859_1).split("\r\n")
        val hosts = lines.drop(1).filter { it.startsWith("Host:", ignoreCase = true) }.map { it.substringAfter(':').trim() }
        if (hosts != listOf("127.0.0.1:${client.localPort}")) return null // another site's name resolved to this phone
        val parts = lines[0].split(" ")
        if (parts.size != 3 || parts[0] != "GET" || parts[2] != "HTTP/1.1") return null
        val target = parts[1]
        if ('#' in target || target.substringBefore('?') != PATH) return null
        return target
    }

    private fun deadline(ms: Int) = System.nanoTime() + ms * 1_000_000L

    /** One byte, or a timeout at [deadline] however slowly the client drips, so it cannot hold the one listener. */
    private fun Socket.readBy(deadline: Long): Int {
        val left = ((deadline - System.nanoTime()) / 1_000_000).toInt()
        if (left <= 0) throw SocketTimeoutException()
        soTimeout = left
        return getInputStream().read()
    }

    private companion object {
        const val PATH = "/auth/callback"
        const val RETURN = "mivu://connected"
        const val MAX_HEAD = 16384
    }
}
