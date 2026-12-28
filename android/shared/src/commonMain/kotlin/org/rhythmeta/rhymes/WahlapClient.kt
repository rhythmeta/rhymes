package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.*
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 华立国服 NET 会话客户端。
 *
 * 本地 VPN 捕获微信 OAuth 回调后，用回调里的授权码换取会话 Cookie，再读取六个
 * 难度页的 HTML。重定向和 Cookie 都由客户端手动处理：下发给微信的授权链接需要把
 * redirect_uri 降级为明文 HTTP，才能被本地抓取服务截获；中间每个 Set-Cookie 都
 * 必须保留，才能完成会话交换。回调地址和 Cookie 只留在内存中。
 */
class WahlapClient internal constructor(private val client: HttpClient) {
    constructor() : this(HttpClient {
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = 30_000 }
    })

    // domain -> (name -> value)；以点开头的域名表示父域 Cookie。
    private val cookies = mutableMapOf<String, MutableMap<String, String>>()
    private val session = Mutex()

    /** 最终微信授权链接；回调地址已降级为 HTTP 以便本地抓取。 */
    suspend fun authUrl(): String = session.withLock {
        cookies.clear()
        val (url, _) = getFollowing(AUTHORIZE_URL)
        url.replaceFirst("redirect_uri=https", "redirect_uri=http")
            .replaceFirst("redirect_uri=https%3A", "redirect_uri=http%3A")
    }

    suspend fun scores(authUrl: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): WahlapPayload = session.withLock {
        if (!isAuthUrl(authUrl)) throw WahlapException("invalid_auth_url")
        // 不要清空 Cookie：authUrl() 过程中从 tgk 会话拿到的 Cookie 必须用于回调交换，
        // 否则服务器会返回 404。回调本身按设计走 HTTP，但换取会话的请求必须走 HTTPS。
        var landing: String? = null
        var lastError: WahlapException? = null
        for (attempt in 0..2) {
            try {
                landing = getFollowing(authUrl.replaceFirst("http://", "https://")).second
                break
            } catch (error: WahlapException) {
                lastError = error
                if (error.code != "http_error" || attempt == 2) throw error
                kotlinx.coroutines.delay(4_000)
            }
        }
        val landingBody = landing ?: throw (lastError ?: WahlapException("http_error"))
        assertNotErrorPage(landingBody)
        val token = cookieValue("_t")?.takeIf(String::isNotBlank)
            ?: throw WahlapException("unauthorized")
        val pages = mutableMapOf<String, String>()
        for ((index, page) in PAGES.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (page.sendPath != null) {
                postForm(BASE_URL + page.sendPath, mapOf("genre" to "99", "token" to token))
            }
            val (_, body) = getFollowing(BASE_URL + page.path)
            assertNotErrorPage(body)
            pages[page.name] = body
            onProgress(index + 1, PAGES.size)
        }
        WahlapImportPolicy.decode(pages)
    }

    private data class Page(val name: String, val sendPath: String?, val path: String)
    private data class Response(val status: Int, val body: String, val location: String?)

    /** 手动跟随重定向，收集每一跳的 Cookie。返回最终 URL 和响应体。 */
    private suspend fun getFollowing(start: String): Pair<String, String> {
        var url = start
        repeat(MAX_REDIRECTS + 1) { hop ->
            currentCoroutineContext().ensureActive()
            val response = request(HttpMethod.Get, url)
            val location = response.location
            if (response.status in REDIRECT_STATUSES && location != null) {
                if (hop == MAX_REDIRECTS) throw WahlapException("http_error")
                url = resolve(url, location)
                if (!isAllowedHost(url)) throw WahlapException("http_error")
                return@repeat
            }
            when (response.status) {
                in 200..299 -> return url to response.body
                401, 403 -> throw WahlapException("unauthorized")
                else -> throw WahlapException("http_error")
            }
        }
        throw WahlapException("http_error")
    }

    private suspend fun postForm(url: String, form: Map<String, String>) {
        currentCoroutineContext().ensureActive()
        val response = request(HttpMethod.Post, url, form)
        when (response.status) {
            // 选择类别后服务器会重定向到列表页，之后显式再拉取。
            in 200..399 -> Unit
            401, 403 -> throw WahlapException("unauthorized")
            else -> throw WahlapException("http_error")
        }
    }

    private suspend fun request(method: HttpMethod, url: String, form: Map<String, String>? = null): Response {
        val response = try {
            client.request(url) {
                this.method = method
                expectSuccess = false
                header(HttpHeaders.UserAgent, USER_AGENT)
                header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
                if (form == null) {
                    header(HttpHeaders.Accept,
                        "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
                    header("Upgrade-Insecure-Requests", "1")
                    header("Sec-Fetch-Site", "none")
                    header("Sec-Fetch-Mode", "navigate")
                    header("Sec-Fetch-User", "?1")
                    header("Sec-Fetch-Dest", "document")
                }
                cookieHeader(url)?.let { header(HttpHeaders.Cookie, it) }
                if (form != null) {
                    setBody(FormDataContent(Parameters.build {
                        form.forEach { (key, value) -> append(key, value) }
                    }))
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw WahlapException("http_error")
        }
        storeCookies(url, response.headers.getAll(HttpHeaders.SetCookie).orEmpty())
        val body = try {
            response.bodyAsText()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw WahlapException("http_error")
        }
        return Response(response.status.value, body, response.headers[HttpHeaders.Location])
    }

    private fun cookieHeader(url: String): String? {
        val host = hostOf(url) ?: return null
        val jar = mutableMapOf<String, String>()
        if (host == "wahlap.com" || host.endsWith(".wahlap.com")) {
            jar += cookies[".wahlap.com"].orEmpty()
            jar += cookies["wahlap.com"].orEmpty()
        }
        jar += cookies[host].orEmpty()
        if (jar.isEmpty()) return null
        return jar.entries.joinToString("; ") { (name, value) -> "$name=$value" }
    }

    private fun storeCookies(url: String, headers: List<String>) {
        val host = hostOf(url) ?: return
        for (header in headers) {
            val parts = header.split(';')
            val pair = parts.firstOrNull()?.trim().orEmpty()
            val separator = pair.indexOf('=')
            if (separator <= 0) continue
            val name = pair.substring(0, separator).trim()
            val value = pair.substring(separator + 1).trim()
            if (name.isEmpty()) continue
            val domain = parts.drop(1).firstNotNullOfOrNull { attribute ->
                val trimmed = attribute.trim()
                if (trimmed.startsWith("domain=", true)) trimmed.substring(7).trim().lowercase() else null
            }?.takeIf(String::isNotEmpty) ?: host
            // 响应只能为自己的主机或父域设置 Cookie。
            val bare = domain.removePrefix(".")
            if (host != bare && !host.endsWith(".$bare")) continue
            val jar = cookies.getOrPut(domain) { mutableMapOf() }
            if (value.isEmpty()) jar.remove(name) else jar[name] = value
        }
    }

    private fun cookieValue(name: String): String? {
        for (domain in listOf("chunithm.wahlap.com", ".wahlap.com", "wahlap.com")) {
            cookies[domain]?.get(name)?.let { return it }
        }
        return cookies.entries
            .filter { (domain, _) -> domain.endsWith(".wahlap.com") }
            .firstNotNullOfOrNull { (_, jar) -> jar[name] }
    }

    private fun assertNotErrorPage(body: String) {
        // 会话过期或不匹配时，服务器会以 200 返回错误码页面。
        if (errorPage.containsMatchIn(body)) throw WahlapException("unauthorized")
    }

    private fun resolve(base: String, location: String): String = when {
        location.startsWith("http://", true) || location.startsWith("https://", true) -> location
        location.startsWith("//") -> base.substringBefore(':') + ":" + location
        location.startsWith("/") -> originOf(base) + location
        location.startsWith("?") -> base.substringBefore('?') + location
        else -> {
            val path = runCatching { Url(base).encodedPath }.getOrDefault("/")
            originOf(base) + path.substringBeforeLast('/', "") + "/" + location
        }
    }

    private fun originOf(url: String): String {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return url
        val port = parsed.specifiedPort.takeIf { it > 0 }?.let { ":$it" }.orEmpty()
        return "${parsed.protocol.name}://${parsed.host}$port"
    }

    private fun isAllowedHost(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host == "wahlap.com" || host.endsWith(".wahlap.com") || host == "open.weixin.qq.com"
    }

    private fun hostOf(url: String): String? =
        runCatching { Url(url).host.lowercase() }.getOrNull()?.takeIf(String::isNotEmpty)

    companion object {
        const val AUTHORIZE_URL = "https://tgk-wcaime.wahlap.com/wc_auth/oauth/authorize/chunithm"
        const val BASE_URL = "https://chunithm.wahlap.com/mobile/"

        private const val MAX_REDIRECTS = 10
        private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        private val errorPage = Regex("""错误码[:：]\s*[0-9]+""")
        // 微信 Windows 内置浏览器 UA；华立页面按这个客户端返回。
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 6.1; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/81.0.4044.138 Safari/537.36 NetType/WIFI MicroMessenger/7.0.20.1781" +
                "(0x6700143B) WindowsWechat(0x6307001e)"
        private val PAGES = listOf(
            Page("basic", "record/musicGenre/sendBasic", "record/musicGenre/basic"),
            Page("advanced", "record/musicGenre/sendAdvanced", "record/musicGenre/advanced"),
            Page("expert", "record/musicGenre/sendExpert", "record/musicGenre/expert"),
            Page("master", "record/musicGenre/sendMaster", "record/musicGenre/master"),
            Page("ultima", "record/musicGenre/sendUltima", "record/musicGenre/ultima"),
            Page("worldsEnd", null, "record/worldsEndList/"),
        )

        /** 一个在 Wahlap 授权域名上截获的 CHUNITHM OAuth 回调。 */
        fun isAuthUrl(value: String): Boolean {
            val trimmed = value.trim()
            if (trimmed.isEmpty() || trimmed.length > 16_384 || trimmed.any(Char::isWhitespace)) return false
            val url = runCatching { Url(trimmed) }.getOrNull() ?: return false
            if (url.protocol != URLProtocol.HTTP && url.protocol != URLProtocol.HTTPS) return false
            if (!url.host.equals("tgk-wcaime.wahlap.com", true)) return false
            val path = url.encodedPath
            return path == "/wc_auth/oauth/callback/chunithm" ||
                path.startsWith("/wc_auth/oauth/callback/chunithm/")
        }
    }
}
