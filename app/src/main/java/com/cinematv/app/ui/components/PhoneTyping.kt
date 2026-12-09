package com.cinematv.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui
// (imported: written out in full, the build can't find classes that only exist as .java files)
import io.nayuki.qrcodegen.QrCode
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What the phone is for: typing a search, or signing in. */
enum class PhoneKind { SEARCH, SIGN_IN }

/** What arrives from the phone (on the TV's main thread). */
sealed interface PhoneEvent {
    /** The page was opened on a phone. */
    object Opened : PhoneEvent
    /** The search as typed so far. */
    class Text(val text: String) : PhoneEvent
    /** "Search" pressed on the phone. */
    object Done : PhoneEvent
    /** The sign-in sent from the phone; [reply] says how it went (shown on the phone). */
    class SignIn(val user: String, val pass: String, val reply: (ok: Boolean, message: String?) -> Unit) : PhoneEvent
}

/** A page's wish to be typed into from a phone (drawn by [OverlayHost]). */
class PhoneRequest(
    val kind: PhoneKind,
    val onEvent: (PhoneEvent) -> Unit,
    /** where the highlight goes back to when it closes */
    val returnTo: FocusRequester? = null,
)

/** Typing on a phone: the request on screen, if any. */
object PhoneTyping {
    var request by mutableStateOf<PhoneRequest?>(null)
    /** A line the page that asked can show under the code ("Signing in…", what went wrong). */
    var status by mutableStateOf<String?>(null)

    fun open(r: PhoneRequest) { status = null; request = r }

    fun close() {
        val r = request ?: return
        request = null
        status = null
        r.returnTo?.let { f -> runCatching { f.requestFocus() } }
    }
}

/**
 * The TV answering on the home network while the phone dialog shows: a small web page (the address in
 * the QR code, with a random part nothing else knows) where what's typed arrives here as it's typed.
 * Nothing else is answered, and it stops when the dialog closes. Nothing leaves the home network.
 */
class PhoneLink(private val kind: PhoneKind, private val listener: (PhoneEvent) -> Unit) {
    private val token = buildString {
        val r = java.security.SecureRandom()
        repeat(10) { append(TOKEN_CHARS[r.nextInt(TOKEN_CHARS.length)]) }
    }
    @Volatile private var server: ServerSocket? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Starts answering; the page's address, or null when the TV isn't on a home network. */
    fun start(): String? {
        val ip = lanAddress() ?: return null
        val s = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(0)) } }.getOrNull() ?: return null
        server = s
        Thread({ serve(s) }, "phone-link").apply { isDaemon = true }.start()
        return "http://$ip:${s.localPort}/$token"
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
    }

    private fun serve(s: ServerSocket) {
        while (!s.isClosed) {
            val c = runCatching { s.accept() }.getOrNull() ?: break
            Thread({ runCatching { handle(c) }; runCatching { c.close() } }, "phone-link-c").apply { isDaemon = true }.start()
        }
    }

    private fun post(e: PhoneEvent) { main.post { if (server != null) listener(e) } }

    private fun handle(c: Socket) {
        c.soTimeout = 15_000
        val input = c.getInputStream().buffered()
        val request = readLine(input) ?: return
        var length = 0
        while (true) {
            val h = readLine(input) ?: return
            if (h.isEmpty()) break
            if (h.startsWith("Content-Length:", ignoreCase = true)) length = h.substringAfter(':').trim().toIntOrNull()?.coerceIn(0, 16_000) ?: 0
        }
        val body = ByteArray(length)
        var read = 0
        while (read < length) { val n = input.read(body, read, length - read); if (n < 0) break; read += n }
        val method = request.substringBefore(' ')
        val path = request.substringAfter(' ').substringBefore(' ').substringBefore('?')
        val out = c.getOutputStream()
        when {
            method == "GET" && path == "/$token" -> {
                post(PhoneEvent.Opened)
                respond(out, 200, "text/html; charset=utf-8", page().toByteArray(Charsets.UTF_8))
            }
            method == "POST" && path == "/$token/text" -> {
                post(PhoneEvent.Text(String(body, Charsets.UTF_8).replace('\n', ' ').take(120)))
                respond(out, 204, null, ByteArray(0))
            }
            method == "POST" && path == "/$token/done" -> {
                post(PhoneEvent.Done)
                respond(out, 204, null, ByteArray(0))
            }
            method == "POST" && path == "/$token/signin" && kind == PhoneKind.SIGN_IN -> {
                val form = String(body, Charsets.UTF_8).split('&').filter { '=' in it }.associate { kv ->
                    URLDecoder.decode(kv.substringBefore('='), "UTF-8") to URLDecoder.decode(kv.substringAfter('='), "UTF-8")
                }
                // the phone waits for the answer (shown on it)
                val done = CountDownLatch(1)
                var result = false to (null as String?)
                post(PhoneEvent.SignIn(form["u"].orEmpty().trim(), form["p"].orEmpty()) { ok, msg -> result = ok to msg; done.countDown() })
                done.await(40, TimeUnit.SECONDS)
                val json = "{\"ok\":${result.first},\"msg\":\"" + (result.second ?: "").replace("\\", "\\\\").replace("\"", "\\\"") + "\"}"
                respond(out, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
            }
            else -> respond(out, 404, "text/plain", "Not found".toByteArray())
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 8_000) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
        }
        return null
    }

    private fun respond(out: OutputStream, code: Int, type: String?, body: ByteArray) {
        val reason = when (code) { 200 -> "OK"; 204 -> "No Content"; else -> "Not Found" }
        val head = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            if (type != null) append("Content-Type: $type\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\nConnection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    /** The page shown on the phone, in the app's language and colours. */
    private fun page(): String {
        val ar = Strings.arabic
        fun h(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
        // (inside the page's script, between single quotes)
        fun js(s: String) = s.replace("\\", "\\\\").replace("'", "\\'").replace("<", "\\u003c")
        val title = h(t(if (kind == PhoneKind.SEARCH) "Search on the TV" else "Sign in on the TV"))
        val form = if (kind == PhoneKind.SEARCH) """
<p>${h(t("What you type shows on the TV as you type."))}</p>
<form id="f"><input id="q" type="search" autocomplete="off" autocapitalize="off" autofocus placeholder="${h(t("Name of a movie or series"))}">
<button>${h(t("Search"))}</button></form>
<div class="s" id="s"></div>
<script>
const b=location.pathname,q=document.getElementById('q'),s=document.getElementById('s');let tm=null,last=null;
function send(p,v){return fetch(b+p,{method:'POST',body:v,headers:{'Content-Type':'text/plain;charset=utf-8'}}).then(()=>{s.textContent=''}).catch(()=>{s.textContent='${js(t("The TV can't be reached. Is the phone on the same Wi-Fi?"))}'})}
q.addEventListener('input',()=>{clearTimeout(tm);tm=setTimeout(()=>{if(q.value!==last){last=q.value;send('/text',q.value)}},120)});
document.getElementById('f').addEventListener('submit',e=>{e.preventDefault();clearTimeout(tm);last=q.value;send('/text',q.value).then(()=>send('/done','')).then(()=>{s.textContent='${js(t("Sent to the TV"))}'})});
</script>""" else """
<p>${h(t("Your Shabakaty account, as on the website."))}</p>
<form id="f"><input id="u" autocomplete="username" autocapitalize="off" autofocus placeholder="${h(t("Username"))}">
<input id="p" type="password" autocomplete="current-password" placeholder="${h(t("Password"))}">
<button id="go">${h(t("Sign in"))}</button></form>
<div class="s" id="s"></div>
<script>
const b=location.pathname,s=document.getElementById('s'),go=document.getElementById('go');
document.getElementById('f').addEventListener('submit',e=>{e.preventDefault();go.disabled=true;s.textContent='${js(t("Signing in…"))}';
const d=new URLSearchParams();d.set('u',document.getElementById('u').value);d.set('p',document.getElementById('p').value);
fetch(b+'/signin',{method:'POST',body:d}).then(r=>r.json()).then(j=>{go.disabled=false;s.textContent=j.ok?'${js(t("Signed in. You can close this page."))}':(j.msg||'${js(t("Couldn't sign in"))}')})
.catch(()=>{go.disabled=false;s.textContent='${js(t("The TV can't be reached. Is the phone on the same Wi-Fi?"))}'})});
</script>"""
        return """<!doctype html><html lang="${if (ar) "ar" else "en"}" dir="${if (ar) "rtl" else "ltr"}"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Cinemana TV</title><style>
:root{color-scheme:dark}body{margin:0;font-family:system-ui,-apple-system,"Segoe UI",Roboto,"Noto Sans Arabic",sans-serif;background:#0B0B0F;color:#F2F2F5}
main{max-width:520px;margin:0 auto;padding:28px 20px}h1{font-size:22px;margin:0 0 6px}p{color:#A0A0AB;margin:0 0 20px;font-size:15px}
input{display:block;width:100%;box-sizing:border-box;font-size:19px;padding:14px 16px;border-radius:12px;border:1px solid #2A2A35;background:#16161D;color:#fff;outline:none;margin-bottom:12px}
input:focus{border-color:#E50914}button{width:100%;font-size:18px;padding:14px;border:0;border-radius:12px;background:#E50914;color:#fff;font-weight:600}
button:disabled{opacity:.6}.s{margin-top:14px;font-size:15px;color:#A0A0AB;min-height:22px}
</style></head><body><main><h1>$title</h1>$form</main></body></html>"""
    }

    /** The TV's address on the home network (Wi-Fi or cable first; a home address before any other). */
    private fun lanAddress(): String? = runCatching {
        val all = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { n -> if (n.name.startsWith("wlan") || n.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        (all.firstOrNull { it.isSiteLocalAddress } ?: all.firstOrNull())?.hostAddress
    }.getOrNull()

    private companion object {
        const val TOKEN_CHARS = "abcdefghjkmnpqrstuvwxyz23456789"
    }
}

/** A QR code drawn black on white, with the quiet margin phones need to read it. */
@Composable
fun QrCodeImage(text: String, modifier: Modifier = Modifier) {
    val qr = remember(text) { runCatching { QrCode.encodeText(text, QrCode.Ecc.MEDIUM) }.getOrNull() }
    Canvas(modifier.background(Color.White, Ui.ShapeM)) {
        val code = qr ?: return@Canvas
        val n = code.size
        val cell = size.minDimension / (n + 6)          // three modules of margin on every side
        val start = (size.minDimension - cell * n) / 2
        for (y in 0 until n) for (x in 0 until n) {
            if (code.getModule(x, y)) drawRect(Color.Black, Offset(start + x * cell, start + y * cell), Size(cell + 0.6f, cell + 0.6f))
        }
    }
}

/**
 * The phone dialog: a QR code to scan (the phone on the same Wi-Fi as the TV), its address in words,
 * and how it's going. Back or Close closes it (and the TV stops answering).
 */
@Composable
fun PhoneTypingDialog(r: PhoneRequest) {
    val onEvent by rememberUpdatedState(r.onEvent)
    var connected by remember(r) { mutableStateOf(false) }
    val link = remember(r) {
        PhoneLink(r.kind) { e ->
            if (e is PhoneEvent.Opened) connected = true
            onEvent(e)
        }
    }
    val address = remember(link) { link.start() }
    DisposableEffect(link) { onDispose { link.stop() } }
    androidx.activity.compose.BackHandler { PhoneTyping.close() }
    AppDialog(
        title = t(if (r.kind == PhoneKind.SEARCH) "Type on your phone" else "Sign in on your phone"),
        subtitle = if (address == null) t("Connect the TV to your home network (Wi-Fi or cable) first")
            else t("Scan the code with the phone's camera. The phone must be on the same Wi-Fi as the TV."),
        actions = listOf(DialogAction(t("Close"), Icons.Default.Close) { PhoneTyping.close() }),
        body = if (address == null) null else ({
            QrCodeImage(address, Modifier.size(220.dp))
            Spacer(Modifier.height(10.dp))
            // (the address kept left to right in Arabic)
            Text(t("Or open") + " \u2066" + address.removePrefix("http://") + "\u2069", style = MaterialTheme.typography.bodyMedium, color = C.TextDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                PhoneTyping.status ?: if (connected) t("Phone connected: type on it") else t("Waiting for your phone…"),
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
        }),
    )
}
