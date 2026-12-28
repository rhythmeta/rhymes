package org.rhythmeta.rhymes

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class WahlapImportState(
    val profileId: String? = null,
    val eligible: Boolean = false,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val saving: Boolean = false,
    val cancelled: Boolean = false,
    val page: Int = 0,
    val totalPages: Int = WahlapImportPolicy.PAGE_NAMES.size,
    val result: WahlapImportResult? = null,
    val error: String? = null,
)

/** 授权链接只保留在内存中；切换档案、取消或停止服务时立即失效。 */
class WahlapImportController(
    private val client: WahlapClient,
    private val scope: CoroutineScope,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val apply: suspend (String, WahlapPayload) -> WahlapImportResult,
) {
    private val mutableState = MutableStateFlow(WahlapImportState())
    val state = mutableState.asStateFlow()
    private var authUrl: String? = null
    private var operation: Job? = null
    @kotlin.concurrent.Volatile private var generation = 0

    fun selectProfile(id: String?, server: Server?) {
        val eligible = id != null && WahlapImportPolicy.isEligible(server)
        if (id == state.value.profileId && eligible == state.value.eligible) return
        cancel()
        mutableState.value = WahlapImportState(profileId = id, eligible = eligible)
    }

    fun captureAuthUrl(profileId: String, url: String) {
        val captured = url.trim()
        if (profileId != state.value.profileId || !state.value.eligible || state.value.busy ||
            !WahlapClient.isAuthUrl(captured)) return
        authUrl = captured
        mutableState.update { it.copy(connected = true, error = null, cancelled = false) }
    }

    fun disconnect() {
        cancel()
        mutableState.update { it.copy(page = 0, error = null, result = null, cancelled = false, saving = false) }
    }

    fun cancel() {
        generation++
        operation?.cancel()
        operation = null
        authUrl = null
        mutableState.update {
            it.copy(busy = false, connected = false, saving = false, cancelled = it.cancelled || it.busy)
        }
    }

    /** 获取微信授权链接，供本地抓取服务重定向。网络异常由调用方处理。 */
    suspend fun authorizationUrl(): String = client.authUrl()

    fun importScores() {
        val snapshot = state.value
        val id = snapshot.profileId ?: return
        val captured = authUrl ?: return
        if (snapshot.busy || !snapshot.eligible) return
        val current = ++generation
        mutableState.update {
            it.copy(busy = true, saving = false, cancelled = false, page = 0, result = null, error = null)
        }
        operation = scope.launch {
            try {
                // HTML 解析和成绩匹配是 CPU 密集操作，放到后台线程执行。
                val result = withContext(worker) {
                    val payload = client.scores(captured) { page, total ->
                        if (current == generation) mutableState.update { it.copy(page = page, totalPages = total) }
                    }
                    currentCoroutineContext().ensureActive()
                    if (current == generation) mutableState.update { it.copy(saving = true) }
                    apply(id, payload)
                }
                currentCoroutineContext().ensureActive()
                if (current == generation) mutableState.update { it.copy(result = result) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (current == generation) {
                    mutableState.update { it.copy(error = wahlapErrorMessage((error as? WahlapException)?.code)) }
                }
            } finally {
                if (current == generation) {
                    authUrl = null
                    operation = null
                    mutableState.update { it.copy(busy = false, connected = false, saving = false) }
                }
            }
        }
    }
}

internal fun wahlapErrorMessage(code: String?): String = when (code) {
    "unauthorized" -> "NET 登录已失效，请重新授权。"
    "invalid_auth_url" -> "授权链接不正确，请重新获取授权链接。"
    "invalid_response" -> "NET 返回的数据格式不正确，请稍后重试。"
    "catalog_empty" -> "请先下载静态歌曲数据。"
    "profile_changed" -> "当前档案已更改，请重新导入。"
    "profile_ineligible" -> "需要启用一个 CHUNITHM 国服档案。"
    "save_failed" -> "无法保存成绩，请检查目标档案和设备剩余存储空间后重试。"
    "http_error" -> "连接 NET 服务器失败，请检查网络后重试。"
    else -> "NET 导入失败，请检查网络后重试。"
}
