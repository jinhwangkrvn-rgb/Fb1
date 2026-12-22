package com.example.isolation

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

enum class TempMailProvider(
    val label: String,
    val baseUrl: String,
    val domain: String,
    val cookieOrigins: List<String>
) {
    VOOKMAIL(
        label = "VookMail",
        baseUrl = IsolatedTempMailClient.VOOKMAIL_URL,
        domain = IsolatedTempMailClient.VOOKMAIL_DOMAIN,
        cookieOrigins = listOf(
            "https://www.vookmail.com",
            "https://vookmail.com",
            "http://www.vookmail.com"
        )
    )
}

data class TempMailboxSession(
    val address: String,
    val inboxUrl: String = IsolatedTempMailClient.VOOKMAIL_URL,
    val provider: TempMailProvider = TempMailProvider.VOOKMAIL,
    val isLiveVerified: Boolean = false
)

data class TempMailMessage(
    val id: String,
    val from: String,
    val subject: String,
    val preview: String,
    val body: String,
    val extractedOtp: String?
)

object IsolatedTempMailClient {

    const val VOOKMAIL_URL = "https://www.vookmail.com/"
    const val VOOKMAIL_DOMAIN = "vookmail.com"

    private val ALLOWED_MAIL_HOSTS = listOf(
        VOOKMAIL_DOMAIN
    )

    private val BLOCKED_AD_TRACKER_HOSTS = listOf(
        "googlesyndication.com",
        "doubleclick.net",
        "googleadservices.com",
        "adservice.google.",
        "googletagmanager.com",
        "google-analytics.com",
        "analytics.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "criteo.com",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "propellerads.com",
        "yandex.ru",
        "mc.yandex.",
        "scorecardresearch.com",
        "quantserve.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "amazon-adsystem.com",
        "connect.facebook.net"
    )

    fun shouldBlockAdOrHeavyThirdPartyResource(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val lower = raw.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val host = runCatching { java.net.URI(raw).host?.lowercase(Locale.US).orEmpty() }.getOrDefault("")
        if (ALLOWED_MAIL_HOSTS.any { allowed -> host == allowed || host.endsWith(".$allowed") }) {
            return false
        }
        return BLOCKED_AD_TRACKER_HOSTS.any { blocked -> host.contains(blocked) || lower.contains(blocked) }
    }

    fun buildEmptyBlockedResourceResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private val EMAIL_REGEX = Regex(
        "[a-zA-Z0-9._+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,24}",
        RegexOption.IGNORE_CASE
    )
    private val IGNORED_EMAIL_LOCAL_PARTS = setOf(
        "support", "contact", "admin", "info", "help", "hello",
        "privacy", "abuse", "noreply", "no-reply", "example", "sales", "security"
    )
    private val IGNORED_EMAIL_TLDS = setOf("png", "jpg", "jpeg", "gif", "svg", "webp", "css", "js")

    fun pickRandomProvider(previousProvider: TempMailProvider? = null): TempMailProvider {
        val all = TempMailProvider.entries
        if (all.size <= 1) return all.first()
        val candidates = if (previousProvider != null) {
            all.filter { it != previousProvider }.ifEmpty { all }
        } else {
            all
        }
        return candidates.random()
    }

    fun createMailbox(
        preferredLocalPart: String,
        provider: TempMailProvider = TempMailProvider.VOOKMAIL
    ): TempMailboxSession {
        val cleanLocal = preferredLocalPart.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9._]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .ifBlank { "user_${(1000..9999).random()}" }

        val address = "${cleanLocal}_${(1000..9999).random()}@${provider.domain}"
        return TempMailboxSession(
            address = address,
            inboxUrl = provider.baseUrl,
            provider = provider
        )
    }

    fun createRandomMailbox(
        preferredLocalPart: String,
        previousProvider: TempMailProvider? = null
    ): TempMailboxSession {
        val chosen = pickRandomProvider(previousProvider)
        return createMailbox(preferredLocalPart = preferredLocalPart, provider = chosen)
    }

    fun extractVookMailAddress(text: String): String? {
        return Regex("[a-zA-Z0-9._+-]+@vookmail\\.com", RegexOption.IGNORE_CASE)
            .find(text)
            ?.value
            ?.lowercase(Locale.US)
    }

    fun extractMailboxEmailAddress(text: String): String? {
        return EMAIL_REGEX.findAll(text)
            .map { it.value.lowercase(Locale.US) }
            .firstOrNull { email ->
                val local = email.substringBefore("@")
                val domain = email.substringAfter("@")
                val tld = domain.substringAfterLast(".")
                local !in IGNORED_EMAIL_LOCAL_PARTS &&
                    tld !in IGNORED_EMAIL_TLDS &&
                    domain != "example.com" &&
                    !email.endsWith("@facebook.com") &&
                    !email.startsWith("vookmail@")
            }
    }

    fun parseExtractVookMailResult(rawJsResult: String): Pair<String, String> {
        val trimmed = rawJsResult.trim()
        if (trimmed.isEmpty() || trimmed == "null") return "" to ""
        val obj = try {
            if (trimmed.startsWith("{")) {
                JSONObject(trimmed)
            } else {
                val decoded = JSONObject("{\"v\":$trimmed}").optString("v")
                if (decoded.isNotBlank()) JSONObject(decoded) else null
            }
        } catch (_: Exception) {
            null
        }
        val rawEmail = obj?.optString("email").orEmpty()
        val text = obj?.optString("text").orEmpty()
        val validEmail = extractMailboxEmailAddress(rawEmail)
            ?: extractMailboxEmailAddress(text).orEmpty()
        return validEmail to text
    }

    fun extractOtpFromText(text: String): String? {
        val fbPrefixMatch = Regex("FB-(\\d{5,8})", RegexOption.IGNORE_CASE).find(text)
        if (fbPrefixMatch != null) return fbPrefixMatch.groupValues[1]

        val textWithoutEmails = EMAIL_REGEX.replace(text, " ")

        val contextMatch = Regex(
            "(?:code|otp|confirmation|mã|verify|xác nhận)[^\\d]{0,24}(\\d{5,8})",
            RegexOption.IGNORE_CASE
        ).find(textWithoutEmails)
        if (contextMatch != null) return contextMatch.groupValues[1]

        return Regex("\\b(\\d{5,6})\\b").findAll(textWithoutEmails)
            .map { it.groupValues[1] }
            .firstOrNull { candidate ->
                val yr = candidate.toIntOrNull()
                yr == null || yr !in 1990..2035
            }
    }

    fun buildInspectAndOpenInboxOtpJs(): String = """
        (function(){
            try {
                function readTextWithFrames(){
                    var combined = (document.body && document.body.innerText) ? document.body.innerText : '';
                    try {
                        var frames = document.querySelectorAll('iframe');
                        for(var f = 0; f < frames.length; f++){
                            try {
                                var fDoc = frames[f].contentDocument || (frames[f].contentWindow && frames[f].contentWindow.document);
                                if(fDoc && fDoc.body){
                                    var fTxt = fDoc.body.innerText || fDoc.body.textContent || '';
                                    if(fTxt) combined += '\n' + fTxt;
                                }
                            } catch(_fe){}
                        }
                    } catch(_fAll){}
                    return combined;
                }
                function isElVisible(el){
                    if(!el || !el.getBoundingClientRect) return false;
                    var r = el.getBoundingClientRect();
                    if(r.width <= 0 || r.height <= 0) return false;
                    var st = window.getComputedStyle ? window.getComputedStyle(el) : null;
                    if(st && (st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0')) return false;
                    if(el.disabled || (el.getAttribute && el.getAttribute('aria-disabled') === 'true')) return false;
                    return true;
                }
                function elLabel(el){
                    return ((el.innerText || el.textContent || el.value || (el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('title'))) || '') + '').replace(/\s+/g, ' ').trim();
                }
                function triggerClick(el){
                    try { if(el.scrollIntoView) el.scrollIntoView({ behavior: 'auto', block: 'center' }); } catch(_s){}
                    try {
                        ['pointerdown', 'mousedown', 'pointerup', 'mouseup'].forEach(function(evt){
                            el.dispatchEvent(new MouseEvent(evt, { bubbles: true, cancelable: true, view: window }));
                        });
                    } catch(_m){}
                    try { el.click(); } catch(_c){}
                }
                var txt = readTextWithFrames();
                var hasFbOtp = /FB-\d{5,8}/i.test(txt) || /(?:confirmation\s*code|verification\s*code|security\s*code|mã\s*xác\s*nhận)[^\d]{0,32}\d{5,8}/i.test(txt);
                var clickedRow = false;
                var clickedLabel = '';
                if(!hasFbOtp){
                    var openMailExclude = /\b(inbox|new|create|copy|delete|remove|trash|refresh|reload|back|login|log\s*in|sign\s*in|sign\s*up|register|upgrade|pricing|api|home|domains?|hộp\s*thư|tạo\s*mới|sao\s*chép|xóa|làm\s*mới|quay\s*lại)\b/i;
                    var openMailStrong = /\b(open\s*(?:e-?mail|mail|message)|read\s*(?:e-?mail|mail|message)|view\s*(?:e-?mail|mail|message)|mở\s*(?:mail|thư)|đọc\s*(?:mail|thư)|xem\s*(?:mail|thư))\b/i;
                    var openMailShort = /^(open|read|view|mở|đọc|xem)$/i;
                    var fbHintRegex = /facebook|fb-|confirmation|confirm your|mã xác nhận|meta/i;
                    var openControls = Array.from(document.querySelectorAll('button, a, [role="button"], [role="link"], input[type="button"], input[type="submit"], span[tabindex], div[tabindex], label')).filter(function(el){
                        if(!isElVisible(el)) return false;
                        var t = elLabel(el);
                        if(t.length === 0 || t.length > 60) return false;
                        if(openMailExclude.test(t)) return false;
                        return openMailStrong.test(t) || openMailShort.test(t);
                    });
                    var preferredOpen = openControls.find(function(el){
                        var row = el.closest && el.closest('tr, li, article, section, [class*="mail" i], [class*="message" i], [class*="inbox" i], [class*="item" i], [class*="card" i], div');
                        var rowTxt = row ? ((row.innerText || row.textContent || '') + '') : '';
                        return rowTxt.length <= 420 && fbHintRegex.test(rowTxt);
                    }) || openControls.find(function(el){
                        return openMailStrong.test(elLabel(el));
                    }) || openControls.find(function(el){
                        var row = el.closest && el.closest('tr, li, article, section, [class*="mail" i], [class*="message" i], [class*="inbox" i], [class*="item" i], [class*="card" i]');
                        var rowTxt = row ? ((row.innerText || row.textContent || '') + '') : '';
                        return rowTxt.length > 10 && !/empty|no messages|chưa có thư/i.test(rowTxt);
                    }) || openControls[0];
                    if(preferredOpen){
                        clickedLabel = elLabel(preferredOpen);
                        triggerClick(preferredOpen);
                        clickedRow = true;
                    }
                    if(!clickedRow){
                        var candidates = Array.from(document.querySelectorAll('a, tr, li, button, div[role="button"], span[role="button"], div[onclick], [class*="mail" i], [class*="message" i], [class*="inbox" i]'));
                        for(var i = 0; i < candidates.length; i++){
                            var el = candidates[i];
                            if(!isElVisible(el)) continue;
                            if(el.children && el.children.length > 10) continue;
                            var t = elLabel(el);
                            if(t.length >= 6 && t.length <= 240 && fbHintRegex.test(t) && !/vookmail/i.test(t)){
                                var innerOpen = el.querySelector && Array.from(el.querySelectorAll('button, a, [role="button"]')).find(function(ch){
                                    var ct = elLabel(ch);
                                    return isElVisible(ch) && !openMailExclude.test(ct) && (openMailStrong.test(ct) || openMailShort.test(ct));
                                });
                                var clickTarget = innerOpen || el;
                                clickedLabel = elLabel(clickTarget);
                                triggerClick(clickTarget);
                                clickedRow = true;
                                break;
                            }
                        }
                    }
                }
                return JSON.stringify({ text: txt, clickedRow: clickedRow, clickedLabel: clickedLabel });
            } catch(e) {
                return JSON.stringify({ text: '', clickedRow: false, clickedLabel: '' });
            }
        })();
    """.trimIndent()

    fun buildSoftRefreshInboxJs(): String = """
        (function(){
            try {
                var btns = Array.from(document.querySelectorAll('button, a, [role="button"], [title]'));
                for(var i = 0; i < btns.length; i++){
                    var b = btns[i];
                    var t = ((b.innerText || b.textContent || b.getAttribute('aria-label') || b.getAttribute('title') || '') + '').trim().toLowerCase();
                    if(/^(refresh|reload|check|sync|update|làm mới|tải lại)$/i.test(t) || t.indexOf('refresh') >= 0 || t.indexOf('check mail') >= 0){
                        b.click();
                        return true;
                    }
                }
            } catch(e){}
            return false;
        })();
    """.trimIndent()

    fun parseInspectInboxOtpResult(rawJsResult: String): Pair<String, Boolean> {
        val trimmed = rawJsResult.trim()
        if (trimmed.isEmpty() || trimmed == "null") return "" to false
        val obj = try {
            if (trimmed.startsWith("{")) {
                JSONObject(trimmed)
            } else {
                val decoded = JSONObject("{\"v\":$trimmed}").optString("v")
                if (decoded.isNotBlank()) JSONObject(decoded) else null
            }
        } catch (_: Exception) {
            null
        }
        return obj?.optString("text").orEmpty() to (obj?.optBoolean("clickedRow", false) ?: false)
    }

    fun clearTempMailCookies(provider: TempMailProvider? = null) {
        runCatching {
            val cm = CookieManager.getInstance()
            val providers = if (provider != null) listOf(provider) else TempMailProvider.entries
            providers.forEach { target ->
                target.cookieOrigins.forEach { origin ->
                    val rawCookie = cm.getCookie(origin).orEmpty()
                    rawCookie.split(";").map { it.trim() }.filter { it.contains("=") }.forEach { pair ->
                        val name = pair.substringBefore("=").trim()
                        if (name.isNotBlank()) {
                            cm.setCookie(origin, "$name=; Max-Age=0; path=/; domain=.${target.domain}")
                            cm.setCookie(origin, "$name=; Max-Age=0; path=/; domain=www.${target.domain}")
                            cm.setCookie(origin, "$name=; Max-Age=0; path=/")
                        }
                    }
                }
            }
            cm.flush()
        }
    }

    fun clearVookMailCookies() {
        clearTempMailCookies(null)
    }

    fun buildResetVookMailSessionJs(provider: TempMailProvider = TempMailProvider.VOOKMAIL): String = """
        (function(){
            try { localStorage.clear(); } catch(e){}
            try { sessionStorage.clear(); } catch(e){}
            try {
                document.cookie.split(';').forEach(function(c){
                    var name = c.split('=')[0].trim();
                    if(name){
                        document.cookie = name + '=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
                        document.cookie = name + '=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/; domain=.vookmail.com';
                    }
                });
            } catch(e){}
            try {
                var btns = Array.from(document.querySelectorAll('button, a, [role="button"]'));
                for(var i = 0; i < btns.length; i++){
                    var b = btns[i];
                    var t = ((b.innerText || b.textContent || b.getAttribute('aria-label') || '') + '').trim().toLowerCase();
                    if(/^(new|new mail|new inbox|add inbox|change|random|delete|create|generate|tạo mới|đổi mail|ngẫu nhiên)$/i.test(t) || t.indexOf('new email') !== -1 || t.indexOf('random') !== -1 || t.indexOf('new inbox') !== -1){
                        b.click();
                        return 'CLICKED_' + t;
                    }
                }
            } catch(e){}
            return 'CLEARED_${provider.name}';
        })();
    """.trimIndent()

    fun buildExtractTempMailJs(): String = """
        (function(){
            try {
                var txt = (document.body && document.body.innerText) ? document.body.innerText : '';
                try {
                    var frames = document.querySelectorAll('iframe');
                    for(var f = 0; f < frames.length; f++){
                        try {
                            var fDoc = frames[f].contentDocument || (frames[f].contentWindow && frames[f].contentWindow.document);
                            if(fDoc && fDoc.body){
                                var fTxt = fDoc.body.innerText || fDoc.body.textContent || '';
                                if(fTxt) txt += '\n' + fTxt;
                            }
                        } catch(_fe){}
                    }
                } catch(_fAll){}
                var rx = /[a-zA-Z0-9._+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,24}/gi;
                var badLocals = {support:1,contact:1,admin:1,info:1,help:1,hello:1,privacy:1,abuse:1,noreply:1,'no-reply':1,example:1,sales:1,security:1};
                var badTlds = {png:1,jpg:1,jpeg:1,gif:1,svg:1,webp:1,css:1,js:1};
                function pickValid(str){
                    if(!str) return '';
                    var ms = (str + '').match(rx);
                    if(!ms) return '';
                    for(var k = 0; k < ms.length; k++){
                        var em = ms[k].toLowerCase();
                        var parts = em.split('@');
                        if(parts.length !== 2) continue;
                        var local = parts[0], dom = parts[1];
                        var tld = dom.split('.').pop();
                        if(badLocals[local] || badTlds[tld]) continue;
                        if(dom === 'example.com' || dom === 'facebook.com') continue;
                        if(em === 'vookmail@vookmail.com') continue;
                        return em;
                    }
                    return '';
                }
                var foundEmail = '';
                var inputs = Array.from(document.querySelectorAll('input, textarea'));
                for(var i = 0; i < inputs.length; i++){
                    if(inputs[i].closest && inputs[i].closest('[class*="inbox" i], [class*="message" i], [class*="mail-list" i], [class*="email-list" i], table, tbody, tr')) continue;
                    var cand = pickValid(inputs[i].value || inputs[i].getAttribute('value') || '');
                    if(cand){ foundEmail = cand; break; }
                }
                if(!foundEmail){
                    var hinted = Array.from(document.querySelectorAll('[data-clipboard-text],[id*="mail"],[class*="mail"],[id*="email"],[class*="email"],[id*="addr"],[class*="addr"],code,strong,span,p,div,a,button'));
                    for(var j = 0; j < hinted.length; j++){
                        var el = hinted[j];
                        if(el.closest && el.closest('[class*="inbox" i], [class*="message" i], [class*="mail-list" i], [class*="email-list" i], table, tbody, tr')) continue;
                        if(el.children && el.children.length > 4) continue;
                        var rawVal = (el.getAttribute && el.getAttribute('data-clipboard-text')) || el.value || el.innerText || el.textContent || el.getAttribute('aria-label') || el.getAttribute('title') || '';
                        if(rawVal.length > 140) continue;
                        var cand2 = pickValid(rawVal);
                        if(cand2){ foundEmail = cand2; break; }
                    }
                }
                if(!foundEmail){
                    var topSlice = txt.slice(0, 500);
                    foundEmail = pickValid(topSlice) || pickValid(txt);
                }
                return JSON.stringify({ email: foundEmail, text: txt });
            } catch(e) {
                return JSON.stringify({ email: '', text: '' });
            }
        })();
    """.trimIndent()

    fun buildExtractVookMailJs(): String = buildExtractTempMailJs()

    fun buildTrySetVookMailUsernameJs(desiredLocalPart: String): String {
        val qLocal = JSONObject.quote(desiredLocalPart)
        return """
            (function(){
                try {
                    var inp = document.querySelector('input[type="text"], input[name*="mail"], input[name*="user"], input[placeholder*="email"]');
                    if(inp){
                        inp.focus();
                        inp.value = $qLocal;
                        inp.dispatchEvent(new Event('input', {bubbles:true}));
                        inp.dispatchEvent(new Event('change', {bubbles:true}));
                        return true;
                    }
                } catch(e) {}
                return false;
            })();
        """.trimIndent()
    }

    suspend fun syncLiveMailboxFromWebView(
        webView: WebView,
        provider: TempMailProvider = TempMailProvider.VOOKMAIL,
        @Suppress("UNUSED_PARAMETER") preferredLocalPart: String = "",
        @Suppress("UNUSED_PARAMETER") ensureOpenMail: Boolean = true,
        timeoutMs: Long = 5_000L
    ): TempMailboxSession? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(timeoutMs) {
            try {
                if (webView.tag == WebViewStabilityHelper.DESTROYED_WEBVIEW_TAG) return@withTimeoutOrNull null
                val raw = withTimeoutOrNull(2_000L) {
                    suspendCancellableCoroutine<String> { cont ->
                        try {
                            webView.evaluateJavascript(buildExtractTempMailJs()) { res ->
                                if (cont.isActive) cont.resume(res.orEmpty())
                            }
                        } catch (_: Throwable) {
                            if (cont.isActive) cont.resume("")
                        }
                    }
                }.orEmpty()
                val (email, _) = parseExtractVookMailResult(raw)
                if (email.isNotBlank()) {
                    runCatching { CookieManager.getInstance().flush() }
                    TempMailboxSession(
                        address = email,
                        inboxUrl = provider.baseUrl,
                        provider = provider,
                        isLiveVerified = true
                    )
                } else null
            } catch (_: Throwable) {
                null
            }
        }
    }

    suspend fun resetAndAwaitLiveMailboxOnWebView(
        webView: WebView,
        preferredLocalPart: String,
        resetExistingSession: Boolean,
        previousEmail: String = "",
        provider: TempMailProvider = TempMailProvider.VOOKMAIL,
        timeoutMs: Long = 16_000L
    ): TempMailboxSession {
        val fallback = createMailbox(preferredLocalPart, provider)
        val targetUrl = provider.baseUrl
        val liveEmail = withContext(Dispatchers.Main) {
            withTimeoutOrNull(timeoutMs) {
                try {
                    val curUrl = webView.url.orEmpty()
                    val switchingHost = curUrl.isBlank() ||
                        !curUrl.contains(provider.domain, ignoreCase = true)
                    if (resetExistingSession || switchingHost) {
                        clearTempMailCookies(provider)
                        if (!switchingHost) {
                            suspendCancellableCoroutine<String> { cont ->
                                webView.evaluateJavascript(buildResetVookMailSessionJs(provider)) { res ->
                                    if (cont.isActive) cont.resume(res.orEmpty())
                                }
                            }
                            delay(450L)
                        }
                        webView.loadUrl(targetUrl)
                        delay(1300L)
                    }

                    var attempts = 0
                    while (attempts < 28) {
                        val raw = withTimeoutOrNull(2_500L) {
                            suspendCancellableCoroutine<String> { cont ->
                                try {
                                    webView.evaluateJavascript(buildExtractTempMailJs()) { result ->
                                        if (cont.isActive) cont.resume(result.orEmpty())
                                    }
                                } catch (_: Throwable) {
                                    if (cont.isActive) cont.resume("")
                                }
                            }
                        }.orEmpty()
                        val (parsedEmail, _) = parseExtractVookMailResult(raw)
                        if (parsedEmail.isNotBlank()) {
                            val isDifferent = previousEmail.isBlank() || !parsedEmail.equals(previousEmail, ignoreCase = true)
                            if (isDifferent || attempts >= 12) {
                                return@withTimeoutOrNull parsedEmail
                            }
                        }
                        attempts++
                        delay(450L)
                    }
                    null
                } catch (_: Throwable) {
                    null
                }
            }
        }

        return if (!liveEmail.isNullOrBlank()) {
            runCatching { CookieManager.getInstance().flush() }
            TempMailboxSession(
                address = liveEmail,
                inboxUrl = targetUrl,
                provider = provider,
                isLiveVerified = true
            )
        } else {
            fallback
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun initializeLiveNewVookMailSession(
        context: Context,
        preferredLocalPart: String,
        resetExistingSession: Boolean = true,
        provider: TempMailProvider = TempMailProvider.VOOKMAIL,
        timeoutMs: Long = 16_000L
    ): TempMailboxSession {
        val fallback = createMailbox(preferredLocalPart, provider)
        val targetUrl = provider.baseUrl
        val liveEmail = withContext(Dispatchers.Main) {
            withTimeoutOrNull(timeoutMs) {
                var webView: WebView? = null
                try {
                    if (resetExistingSession) {
                        clearTempMailCookies(provider)
                    }
                    var pageReady = false
                    var rendererGone = false
                    var didResetStorage = !resetExistingSession

                    val wv = WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(360, 640)
                        WebViewStabilityHelper.applySafeWebViewLayer(
                            webView = this,
                            isOffscreenOrHidden = true
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                        }
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            loadsImagesAutomatically = false
                            blockNetworkImage = true
                            javaScriptCanOpenWindowsAutomatically = false
                            setSupportMultipleWindows(false)
                            cacheMode = WebSettings.LOAD_DEFAULT
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString()
                                return if (shouldBlockAdOrHeavyThirdPartyResource(reqUrl)) {
                                    buildEmptyBlockedResourceResponse()
                                } else {
                                    super.shouldInterceptRequest(view, request)
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (rendererGone || view?.tag == WebViewStabilityHelper.DESTROYED_WEBVIEW_TAG) return
                                if (!didResetStorage) {
                                    didResetStorage = true
                                    view?.evaluateJavascript(
                                        "(function(){try{localStorage.clear();sessionStorage.clear();}catch(e){} return true;})();"
                                    ) {
                                        if (!rendererGone && view.tag != WebViewStabilityHelper.DESTROYED_WEBVIEW_TAG) view.loadUrl(targetUrl)
                                    }
                                    return
                                }
                                pageReady = true
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                rendererGone = true
                                WebViewStabilityHelper.safeDestroyWebView(view)
                                if (webView === view) webView = null
                                return true
                            }
                        }
                        loadUrl(targetUrl)
                    }
                    webView = wv

                    var postLoadAttempts = 0
                    while (postLoadAttempts < 28 && !rendererGone) {
                        if (pageReady && wv.tag != WebViewStabilityHelper.DESTROYED_WEBVIEW_TAG) {
                            val raw = withTimeoutOrNull(2_500L) {
                                suspendCancellableCoroutine<String> { cont ->
                                    try {
                                        wv.evaluateJavascript(buildExtractTempMailJs()) { result ->
                                            if (cont.isActive) cont.resume(result.orEmpty())
                                        }
                                    } catch (_: Throwable) {
                                        if (cont.isActive) cont.resume("")
                                    }
                                }
                            }.orEmpty()
                            val (parsedEmail, _) = parseExtractVookMailResult(raw)
                            if (parsedEmail.isNotBlank()) {
                                return@withTimeoutOrNull parsedEmail
                            }
                            postLoadAttempts++
                            delay(420L)
                        } else {
                            delay(420L)
                        }
                    }
                    null
                } catch (_: Throwable) {
                    null
                } finally {
                    WebViewStabilityHelper.safeDestroyWebView(webView)
                }
            }
        }

        return if (!liveEmail.isNullOrBlank()) {
            runCatching { CookieManager.getInstance().flush() }
            TempMailboxSession(
                address = liveEmail,
                inboxUrl = targetUrl,
                provider = provider,
                isLiveVerified = true
            )
        } else {
            fallback
        }
    }
}
