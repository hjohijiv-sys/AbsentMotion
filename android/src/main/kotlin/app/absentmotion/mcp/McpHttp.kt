package app.absentmotion.mcp

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.Executors

class McpHttp(port: Int, secret: String, private val answer: (String) -> String?) {
    private val path = "/mcp/$secret".toByteArray()
    private val server = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newFixedThreadPool(4)

    fun start() {
        Thread({
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: continue
                runCatching { pool.execute { runCatching { socket.use(::handle) } } }
            }
        }, "mcp-http").start()
    }

    fun stop() {
        runCatching { server.close() }
        pool.shutdownNow()
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 30_000
        val input = BufferedInputStream(socket.getInputStream())
        val request = line(input).split(' ')
        if (request.size < 2) return
        val headers = HashMap<String, String>()
        while (true) {
            val header = line(input)
            if (header.isEmpty()) break
            if (headers.size >= 100) return respond(socket, "431 Too Many Headers")
            headers[header.substringBefore(':').trim().lowercase()] = header.substringAfter(':', "").trim()
        }
        if (!MessageDigest.isEqual(request[1].substringBefore('?').toByteArray(), path)) return respond(socket, "404 Not Found")
        if (request[0] != "POST") return respond(socket, "405 Method Not Allowed")
        if (headers["expect"].equals("100-continue", true)) socket.getOutputStream().write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray())
        val body = body(input, headers) ?: return respond(socket, "413 Content Too Large")
        val reply = answer(String(body, Charsets.UTF_8))
        if (reply == null) respond(socket, "202 Accepted") else respond(socket, "200 OK", reply.toByteArray(Charsets.UTF_8))
    }

    private fun body(input: InputStream, headers: Map<String, String>): ByteArray? {
        val out = ByteArrayOutputStream()
        if (headers["transfer-encoding"].equals("chunked", true)) {
            while (true) {
                val size = line(input).substringBefore(';').trim().toIntOrNull(16) ?: return null
                if (size == 0) break
                if (size < 0 || size > LIMIT - out.size()) return null
                out.write(exactly(input, size) ?: return null)
                line(input)
            }
            return out.toByteArray()
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        return if (length in 0..LIMIT) exactly(input, length) else null
    }

    private fun exactly(input: InputStream, length: Int): ByteArray? {
        val bytes = ByteArray(length)
        var done = 0
        while (done < length) {
            val read = input.read(bytes, done, length - done)
            if (read < 0) return null
            done += read
        }
        return bytes
    }

    private fun line(input: InputStream): String {
        val out = StringBuilder()
        while (out.length < 8192) {
            val b = input.read()
            if (b < 0 || b == '\n'.code) break
            if (b != '\r'.code) out.append(b.toChar())
        }
        return out.toString()
    }

    private fun respond(socket: Socket, status: String, body: ByteArray = ByteArray(0)) {
        val out = socket.getOutputStream()
        out.write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body)
        out.flush()
    }

    private companion object {
        const val LIMIT = 4 shl 20
    }
}
