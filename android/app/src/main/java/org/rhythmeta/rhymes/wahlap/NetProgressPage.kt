package org.rhythmeta.rhymes.wahlap

import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.rhythmeta.rhymes.WahlapImportState

/** 每次导入只输出一个流式响应，不提供状态接口、凭据或档案标识。 */
internal class NetProgressPage(private val state: StateFlow<WahlapImportState>) {
    private val sent = CompletableDeferred<Unit>()

    suspend fun awaitDelivery() {
        // 关闭的 WebView 不应让服务一直运行。
        withTimeoutOrNull(2500) { sent.await() }
    }

    // 只会从回执服务的线程调用；关闭 socket 会中断这个流。
    fun writeTo(output: OutputStream) {
        fun send(html: String) {
            output.write(html.toByteArray())
            output.flush()
        }
        send("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n" +
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; frame-ancestors 'none'\r\n" +
            "Connection: close\r\n\r\n")
        send("""
            <!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>${appString(R.string.text_import_from_net)}</title>
            <style>
            :root{color-scheme:light dark;font:16px system-ui,sans-serif;--accent:light-dark(#175cc2,#92bcff)}
            body{margin:0 auto;padding:18vh 8vw 2rem;text-align:center;max-width:26rem}
            b{color:var(--accent);letter-spacing:.04em}h1{font-size:1.5rem;margin:2rem 0 1rem}
            progress{accent-color:var(--accent);width:100%}p{line-height:1.6;opacity:.75}
            a{display:block;background:#175cc2;color:white;text-decoration:none;border-radius:1rem;padding:1rem;margin-top:2rem}
            </style>
            <b>rhymes</b><main><h1>${appString(R.string.text_importing_scores)}</h1>
            <progress id="bar"></progress><p id="count" aria-live="polite"></p></main>
        """.trimIndent())
        val done = runBlocking {
            state.first { current ->
                if (current.busy) {
                    send("""<script>document.getElementById("bar").max=${current.totalPages};
                        document.getElementById("bar").value=${current.page};
                        document.getElementById("count").textContent="${current.page} / ${current.totalPages}";</script>""")
                }
                !current.busy && (current.result != null || current.error != null || current.cancelled)
            }
        }
        val result = done.result
        val cancelled = done.cancelled && result == null && done.error == null
        val title = when {
            cancelled -> appString(R.string.text_import_canceled)
            result == null -> appString(R.string.text_import_failed)
            else -> appString(R.string.text_score_import_complete)
        }
        val detail = when {
            cancelled -> appString(R.string.text_import_stopped_return_to_rhymes_to_review)
            result == null -> appString(R.string.text_return_to_rhymes_for_details)
            else -> appString(R.string.text_read_updated_skipped, result.summary.fetched, result.summary.updated, result.summary.skipped)
        }
        send("""
            <style>main{display:none}</style><h1>$title</h1><p>$detail</p>
            <a href="${NetLinks.RETURN_HTTP}">${appString(R.string.text_return_to_rhymes)}</a>
            <p>${appString(R.string.text_if_you_stay_here_tap_the_notification)}</p>
            <script>setTimeout(function(){location.replace('${NetLinks.RETURN_HTTP}')},800)</script>
        """.trimIndent())
        sent.complete(Unit)
    }
}
