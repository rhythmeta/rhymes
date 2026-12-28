package org.rhythmeta.rhymes.wahlap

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
            <title>从 NET 导入</title>
            <style>
            :root{color-scheme:light dark;font:16px system-ui,sans-serif;--accent:light-dark(#175cc2,#92bcff)}
            body{margin:0 auto;padding:18vh 8vw 2rem;text-align:center;max-width:26rem}
            b{color:var(--accent);letter-spacing:.04em}h1{font-size:1.5rem;margin:2rem 0 1rem}
            progress{accent-color:var(--accent);width:100%}p{line-height:1.6;opacity:.75}
            a{display:block;background:#175cc2;color:white;text-decoration:none;border-radius:1rem;padding:1rem;margin-top:2rem}
            </style>
            <b>rhymes</b><main><h1>正在导入成绩…</h1>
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
            cancelled -> "已取消导入"
            result == null -> "导入失败"
            else -> "成绩导入完成"
        }
        val detail = when {
            cancelled -> "本次导入已停止，请返回 rhymes 查看。"
            result == null -> "请返回 rhymes 查看详情。"
            else -> "读取 ${result.summary.fetched} 条，更新 ${result.summary.updated} 条，跳过 ${result.summary.skipped} 条"
        }
        send("""
            <style>main{display:none}</style><h1>$title</h1><p>$detail</p>
            <a href="${NetLinks.RETURN_HTTP}">返回 rhymes</a>
            <p>如未自动返回，请点击通知或手动切回应用。</p>
            <script>setTimeout(function(){location.replace('${NetLinks.RETURN_HTTP}')},800)</script>
        """.trimIndent())
        sent.complete(Unit)
    }
}
