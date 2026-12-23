package com.fangzhou.bettertv

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import fi.iki.elonen.NanoHTTPD
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

class Remote(private val ip: String, private val page: String,
             private val command: (String,String) -> Unit) : NanoHTTPD(ip,0) {
    internal val token = UUID.randomUUID().toString()
    @Volatile var state = "{}"
    fun qr(): Bitmap {
        val url = "http://$ip:$listeningPort/#$token"
        val bits = QRCodeWriter().encode(url,BarcodeFormat.QR_CODE,420,420)
        val rgb = IntArray(420*420) { if (bits[it%420,it/420]) -16777216 else -1 }
        return Bitmap.createBitmap(rgb,420,420,Bitmap.Config.ARGB_8888)
    }

    override fun serve(session: IHTTPSession): Response {
        fun reply(status: Response.Status, value: String, mime: String = "application/json") =
            newFixedLengthResponse(status,"$mime; charset=utf-8",value).apply {
                addHeader("Cache-Control","no-store")
                addHeader("X-Frame-Options","DENY")
                addHeader("Referrer-Policy","no-referrer")
            }
        val bad = { reply(Response.Status.FORBIDDEN,"{}") }
        if (session.headers["host"] != "$ip:$listeningPort") return bad()
        if (session.method == Method.GET && session.uri == "/") return reply(Response.Status.OK,page,"text/html")
        if (session.headers["x-tv-key"] != token) return bad()
        if (session.method == Method.GET && session.uri == "/channels") return reply(Response.Status.OK,state)
        if (session.method != Method.POST || session.uri !in listOf("/play","/next","/prev","/like","/import","/subscribe","/epg")) return bad()
        val length = session.headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 0..524288 || session.headers.containsKey("transfer-encoding")) return bad()
        val bytes = ByteArray(length)
        java.io.DataInputStream(session.inputStream).readFully(bytes)
        command(session.uri,String(bytes,Charsets.UTF_8))
        return reply(Response.Status.OK,"{}")
    }

    companion object {
        fun address(): String? = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }
}
