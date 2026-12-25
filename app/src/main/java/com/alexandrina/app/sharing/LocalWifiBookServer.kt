package com.alexandrina.app.sharing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * Lightweight temporary local Wi-Fi HTTP server bound only while the QR Transfer Dialog is open.
 * Serves an editorial Ex Libris download page so another phone on the same Wi-Fi network can scan
 * the QR code and grab the `.alexbook` package, original file, or Ex Libris postcard PNG directly.
 */
class LocalWifiBookServer(private val bundle: SharedBookBundle) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private val token: String = buildToken()

    var shareUrl: String? = null
        private set

    fun start(): String? {
        if (shareUrl != null) return shareUrl
        val ip = findLocalIpv4() ?: return null
        return runCatching {
            val ss = ServerSocket(0)
            serverSocket = ss
            val url = "http://$ip:${ss.localPort}/$token"
            shareUrl = url
            scope.launch {
                while (isActive && !ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }
            url
        }.getOrNull()
    }

    fun close() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        shareUrl = null
        scope.cancel()
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 10_000
                val reader = s.getInputStream().bufferedReader(Charsets.US_ASCII)
                val requestLine = reader.readLine() ?: return
                val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?').orEmpty()
                // Drain remaining headers quickly
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }

                val out = BufferedOutputStream(s.getOutputStream())
                when (path) {
                    "/$token", "/$token/" -> serveHtmlPage(out)
                    "/$token/alexbook" -> serveFile(out, bundle.alexBookFile, "application/octet-stream")
                    "/$token/original" -> serveFile(out, bundle.originalBookFile, "application/octet-stream")
                    "/$token/postcard.png" -> serveFile(out, bundle.postcardFile, "image/png")
                    else -> {
                        val body = "No encontrado".toByteArray(Charsets.UTF_8)
                        out.write(
                            ("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
                        )
                        out.write(body)
                        out.flush()
                    }
                }
            }
        }
    }

    private fun serveHtmlPage(out: BufferedOutputStream) {
        val m = bundle.manifest
        val d = bundle.newDedication
        val html = """
            <!doctype html>
            <html lang="es">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>${esc(m.title)} — Ex Libris Alexandrina</title>
              <style>
                body{margin:0;padding:24px;background:#FAF9F6;color:#1F1B18;font-family:Georgia,serif;display:flex;justify-content:center}
                .card{max-width:440px;width:100%;border:2px solid #9F1239;border-radius:16px;padding:26px;background:#fff;box-shadow:0 8px 24px rgba(159,18,57,.08);text-align:center}
                .tag{font-family:system-ui,sans-serif;font-size:11px;letter-spacing:.18em;color:#9F1239;font-weight:700;margin-bottom:10px}
                h1{font-size:24px;margin:8px 0 4px}
                .author{color:#655A54;font-style:italic;margin-bottom:18px}
                .ded{background:#F3E4E8;border-radius:12px;padding:16px;margin:16px 0;font-style:italic}
                .ded b{display:block;font-style:normal;font-family:system-ui,sans-serif;color:#9F1239;font-size:12px;margin-bottom:6px}
                a.btn{display:block;margin:10px 0;padding:14px;border-radius:999px;text-decoration:none;font-family:system-ui,sans-serif;font-weight:600;font-size:14px}
                .primary{background:#9F1239;color:#FAF9F6}
                .secondary{border:1px solid #9F1239;color:#9F1239;background:#FAF9F6}
                .muted{font-family:system-ui,sans-serif;font-size:12px;color:#655A54;margin-top:16px}
              </style>
            </head>
            <body>
              <div class="card">
                <div class="tag">EX LIBRIS · ALEXANDRINA</div>
                <h1>${esc(m.title)}</h1>
                <div class="author">${esc(m.author)}</div>
                <div class="ded">
                  <b>De ${esc(d.senderAlias)} para ${esc(d.recipientAlias)}</b>
                  «${esc(d.message)}»
                </div>
                <a class="btn primary" href="/$token/alexbook">Descargar paquete Alexandrina (.alexbook)</a>
                <a class="btn secondary" href="/$token/original">Descargar archivo original (${esc(m.bookFormat)})</a>
                <a class="btn secondary" href="/$token/postcard.png">Guardar postal Ex Libris (PNG)</a>
                <div class="muted">Transferencia directa en tu red Wi-Fi local.</div>
              </div>
            </body>
            </html>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${html.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
        )
        out.write(html)
        out.flush()
    }

    private fun serveFile(out: BufferedOutputStream, file: File, contentType: String) {
        if (!file.exists()) return
        val safeName = file.name.replace("\"", "")
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\n" +
                "Content-Disposition: attachment; filename=\"$safeName\"\r\n" +
                "Content-Length: ${file.length()}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
        )
        file.inputStream().use { it.copyTo(out) }
        out.flush()
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    companion object {
        private fun buildToken(): String {
            val bytes = ByteArray(4).also { SecureRandom().nextBytes(it) }
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun findLocalIpv4(): String? {
            return runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
                while (ifaces.hasMoreElements()) {
                    val ni = ifaces.nextElement()
                    if (!ni.isUp || ni.isLoopback) continue
                    val addrs = ni.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && addr.isSiteLocalAddress && !addr.isLoopbackAddress) {
                            return@runCatching addr.hostAddress
                        }
                    }
                }
                null
            }.getOrNull()
        }
    }
}
