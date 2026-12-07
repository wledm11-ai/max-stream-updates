package com.maxstream.tv.qr

import android.os.SystemClock
import com.maxstream.tv.core.Subscription
import fi.iki.elonen.NanoHTTPD
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/** A single-use, local companion form. Never binds 0.0.0.0 and never exposes a catalog. */
class PairingServer(
    val lanAddress: String,
    private val onSubmit: (Subscription) -> Boolean,
) : NanoHTTPD(lanAddress, 0) {
    private val token = randomToken()
    private val csrf = randomToken()
    private val route = "/pair/$token"
    private val busy = AtomicBoolean(false)
    private val consumed = AtomicBoolean(false)
    val expiresAtElapsedMs: Long = SystemClock.elapsedRealtime() + SESSION_TTL_MS

    init {
        val address = InetAddress.getByName(lanAddress)
        require(address is Inet4Address && !address.isAnyLocalAddress &&
            !address.isLoopbackAddress && !address.isLinkLocalAddress && !address.isMulticastAddress)
        require(address.hostAddress == lanAddress)
    }

    val pairingUrl: String
        get() {
            check(listeningPort > 0) { "Pairing server is not listening" }
            return "http://$lanAddress:$listeningPort$route"
        }

    val submissionInProgress: Boolean get() = busy.get()

    /** Only a failed save may reopen this form; a saved subscription must never be submitted twice. */
    fun allowRetry() {
        if (!consumed.get()) busy.set(false)
    }

    fun markConsumed() {
        consumed.set(true)
        busy.set(true)
    }

    override fun serve(session: IHTTPSession): Response {
        val authority = "$lanAddress:$listeningPort"
        val expectedOrigin = "http://$authority"
        if (SystemClock.elapsedRealtime() >= expiresAtElapsedMs) {
            return page(Response.Status.GONE, "انتهت الجلسة", "أنشئ رمز اقتران جديدًا من شاشة التلفاز.")
        }
        // Android browsers may normalize or omit the port in Host for a local form.
        // Keep the numeric LAN address mandatory while accepting that harmless variation.
        if (!hostMatches(session.headers["host"], lanAddress, listeningPort)) {
            return denied()
        }
        if (!constantTimeEqual(session.uri, route) || !session.queryParameterString.isNullOrEmpty()) {
            return page(Response.Status.NOT_FOUND, "الصفحة غير متاحة", "استخدم رمز الاقتران الظاهر على التلفاز.")
        }
        return when (session.method) {
            Method.GET -> when {
                consumed.get() -> page(Response.Status.OK, "تم استلام الطلب", "تابع النتيجة على التلفاز. لا تعِد إرسال البيانات.")
                busy.get() -> page(Response.Status.OK, "جارٍ معالجة الطلب", "تابع التقدم على التلفاز وانتظر قبل المحاولة مجددًا.")
                else -> form()
            }
            Method.POST -> receive(session, expectedOrigin)
            else -> page(Response.Status.METHOD_NOT_ALLOWED, "طلب غير مدعوم", "استخدم نموذج الاقتران فقط.")
                .apply { addHeader("Allow", "GET, POST") }
        }
    }

    private fun receive(session: IHTTPSession, expectedOrigin: String): Response {
        // QR scanners and Android browsers can send Origin: null, omit Origin, or mark
        // the navigation as cross-site. The single-use route token and CSRF field are
        // the meaningful protections here, so accept those browser metadata variants.
        if (consumed.get() || busy.get()) return duplicate()
        if (session.headers.containsKey("transfer-encoding")) {
            return page(Response.Status.BAD_REQUEST, "طلب غير صالح", "أعد فتح صفحة الاقتران وحاول مجددًا.")
        }
        val rawLength = session.headers["content-length"]
        if (rawLength == null || !rawLength.matches(Regex("[0-9]{1,6}"))) {
            return page(Response.Status.LENGTH_REQUIRED, "طلب غير صالح", "أعد فتح صفحة الاقتران وحاول مجددًا.")
        }
        val length = rawLength.toLongOrNull() ?: return denied()
        if (length > MAX_BODY_BYTES) {
            return page(Response.Status.PAYLOAD_TOO_LARGE, "الطلب كبير جدًا", "قلّل طول البيانات وحاول مجددًا.")
        }
        if (length <= 0) return invalidForm()
        val contentType = session.headers["content-type"].orEmpty()
        val parts = contentType.split(';').map { it.trim().lowercase() }
        if (parts.firstOrNull() != "application/x-www-form-urlencoded" ||
            parts.drop(1).any { it != "charset=utf-8" && it != "charset=\"utf-8\"" }) {
            return page(Response.Status.UNSUPPORTED_MEDIA_TYPE, "طلب غير صالح", "أرسل البيانات من نموذج الاقتران فقط.")
        }
        try {
            // NanoHTTPD decodes URL-encoded UTF-8 fields; body size was checked BEFORE parseBody.
            session.parseBody(HashMap<String, String>())
        } catch (_: Exception) {
            // Never echo parser errors, exception messages, raw request bodies or credentials.
            return invalidForm()
        }
        val parameters = session.parameters
        val expectedFields = setOf("csrf", "name", "server", "username", "password")
        if (parameters.keys != expectedFields || parameters.values.any { it.size != 1 }) return invalidForm()
        val suppliedCsrf = parameters["csrf"]?.singleOrNull().orEmpty()
        if (!constantTimeEqual(suppliedCsrf, csrf)) return denied()
        val name = parameters["name"]!!.single().trim()
        val server = parameters["server"]!!.single().trim()
        val username = parameters["username"]!!.single().trim()
        // Password is not trimmed or normalized: whitespace can be part of a valid secret.
        val password = parameters["password"]!!.single()
        if (name.isBlank() || name.length > 80 || server.length > 2048 ||
            username.isBlank() || username.length > 256 || password.isBlank() || password.length > 512 ||
            listOf(name, server, username, password).any { value -> value.any { it.isISOControl() } } ||
            !validServer(server)) return invalidForm()
        if (SystemClock.elapsedRealtime() >= expiresAtElapsedMs) {
            return page(Response.Status.GONE, "انتهت الجلسة", "أنشئ رمز اقتران جديدًا من التلفاز.")
        }
        if (!busy.compareAndSet(false, true)) return duplicate()
        val accepted = try {
            // Non-suspending callback ONLY queues repository work in the ViewModel; no runBlocking here.
            onSubmit(Subscription(name = name, server = server, username = username, password = password))
        } catch (_: Exception) {
            false
        }
        if (!accepted) {
            allowRetry()
            return page(Response.Status.SERVICE_UNAVAILABLE, "الاقتران غير متاح", "ارجع إلى التلفاز وأنشئ جلسة جديدة.")
        }
        // Accepted does not claim that authentication, persistence or catalog refresh succeeded.
        return page(Response.Status.ACCEPTED, "تم استلام الطلب", "جارٍ التحقق والحفظ والتحديث على التلفاز. تابع النتيجة هناك ولا تعِد الإرسال.")
    }

    private fun form(): Response {
        val nonce = randomToken()
        val body = """
            <header><div class="brand">MAX STREAM</div><h1>إضافة اشتراك إلى التلفاز</h1>
            <p>أدخل بيانات اشتراكك. ستظهر نتيجة التحقق والتحديث على شاشة التلفاز.</p></header>
            <aside>الاتصال محلي عبر HTTP غير مشفّر. استخدم شبكة Wi-Fi أو Ethernet خاصة وموثوقة فقط؛ لا تستخدم شبكة عامة، ولا تشارك رابط الاقتران.</aside>
            <form method="post" action="${escapeHtml(route)}" enctype="application/x-www-form-urlencoded" accept-charset="UTF-8" autocomplete="off">
              <input type="hidden" name="csrf" value="${escapeHtml(csrf)}">
              <label for="name">اسم الاشتراك</label><input id="name" name="name" type="text" maxlength="80" placeholder="اشتراكي" required>
              <label for="server">رابط الخادم</label><input id="server" name="server" type="url" dir="ltr" maxlength="2048" placeholder="https://example.com:8080" autocapitalize="none" spellcheck="false" required>
              <label for="username">اسم المستخدم</label><input id="username" name="username" type="text" dir="ltr" maxlength="256" autocapitalize="none" spellcheck="false" required>
              <label for="password">كلمة المرور</label><input id="password" name="password" type="password" dir="ltr" maxlength="512" autocomplete="off" required>
              <button type="submit">إرسال إلى التلفاز</button>
            </form><footer>الرابط صالح لمدة ١٠ دقائق من إنشائه. يُغلق الخادم عند مغادرة شاشة الاقتران. لإضافة رابط M3U استخدم تسجيل الدخول داخل التطبيق.</footer>
        """.trimIndent()
        return html(Response.Status.OK, "اقتران MAX STREAM", body, nonce)
    }

    private fun invalidForm() = page(Response.Status.BAD_REQUEST, "تعذر قبول البيانات", "تحقق من الحقول ورابط خادم HTTP أو HTTPS ثم افتح صفحة الاقتران مجددًا. لم تُعرض أي بيانات حساسة.")
    private fun denied() = page(Response.Status.FORBIDDEN, "الطلب غير مسموح", "استخدم رابط الاقتران مباشرة من شبكة التلفاز الخاصة.")
    private fun duplicate() = page(Response.Status.CONFLICT, "الطلب قيد المعالجة", "تابع شاشة التلفاز. لا تعِد إرسال بيانات الاشتراك.")

    private fun page(status: Response.Status, title: String, message: String): Response {
        val content = "<div class=\"brand\">MAX STREAM</div><h1>${escapeHtml(title)}</h1><p>${escapeHtml(message)}</p>"
        return html(status, title, content, randomToken())
    }

    private fun html(status: Response.Status, title: String, content: String, nonce: String): Response {
        val document = """
            <!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1"><meta name="referrer" content="no-referrer">
            <title>${escapeHtml(title)}</title><style nonce="${escapeHtml(nonce)}">
            *{box-sizing:border-box}body{margin:0;padding:28px 16px;background:#07111c;color:#eef5fc;font-family:system-ui,sans-serif;line-height:1.8}
            main{max-width:520px;margin:0 auto;background:#101e2d;border:1px solid #26384b;border-radius:20px;padding:28px}
            .brand{color:#55d8ef;font-weight:800;letter-spacing:3px;font-size:14px}h1{font-size:25px;line-height:1.5;margin:12px 0}
            p,footer{color:#bdcbd8}aside{padding:14px;background:#282313;color:#f3dfa0;border:1px solid #594b20;border-radius:12px;font-size:14px;margin:20px 0}
            label{display:block;margin:16px 0 6px;font-weight:600}input{width:100%;background:#07111c;border:1px solid #41556a;border-radius:10px;padding:13px;color:#fff;font:inherit;min-height:48px}
            input:focus{outline:2px solid #55d8ef;outline-offset:2px}button{width:100%;margin-top:24px;border:0;border-radius:10px;background:#55d8ef;color:#07111c;padding:14px;font:inherit;font-weight:800;cursor:pointer}
            button:focus{outline:3px solid #fff;outline-offset:3px}footer{font-size:12px;margin-top:22px}main{overflow-wrap:anywhere}
            </style></head><body><main>$content</main></body></html>
        """.trimIndent()
        return newFixedLengthResponse(status, "text/html; charset=utf-8", document).apply {
            addHeader("Cache-Control", "no-store, max-age=0")
            addHeader("Pragma", "no-cache")
            addHeader("Expires", "0")
            addHeader("Content-Security-Policy", "default-src 'none'; style-src 'nonce-$nonce'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'")
            addHeader("Referrer-Policy", "no-referrer")
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("X-Frame-Options", "DENY")
            addHeader("Connection", "close")
        }
    }

    companion object {
        const val SESSION_TTL_MS = 10L * 60L * 1000L
        const val MAX_BODY_BYTES = 16L * 1024L
        private val secureRandom = SecureRandom()

        private fun randomToken(): String = ByteArray(32).also(secureRandom::nextBytes)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

        private fun constantTimeEqual(a: String, b: String): Boolean = MessageDigest.isEqual(
            a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8),
        )

        private fun escapeHtml(value: String): String = buildString(value.length) {
            value.forEach { ch -> append(when (ch) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&#39;"
                else -> ch.toString()
            }) }
        }

        private fun sameOrigin(value: String, origin: String): Boolean = try {
            val uri = URI(value)
            uri.rawUserInfo == null && "${uri.scheme}://${uri.rawAuthority}" == origin
        } catch (_: Exception) { false }

        private fun hostMatches(value: String?, address: String, port: Int): Boolean {
            val host = value?.trim()?.lowercase()?.removeSuffix(".") ?: return false
            val expected = "$address:$port".lowercase()
            return host == expected || host == address.lowercase()
        }

        private fun validServer(value: String): Boolean = try {
            val uri = URI(value)
            uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                (uri.port == -1 || uri.port in 1..65535)
        } catch (_: Exception) { false }
    }
}
