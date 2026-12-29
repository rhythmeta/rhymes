package org.rhythmeta.rhymes.wahlap

import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.rhythmeta.rhymes.MainActivity
import org.rhythmeta.rhymes.WahlapImportState

/** 管理一次用户主动发起的 NET 会话，包括 WebView 结果页投递。 */
object WahlapCapture {
    internal const val TAG = "WahlapCapture"

    private const val HOOKING_TIMEOUT_MS = 10L * 60L * 1000L
    private const val RETURN_WAIT_MS = 60_000L
    private const val RETURN_CHANNEL = "net_return"
    private const val RETURN_NOTIFICATION_ID = 4381

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    enum class Phase { Off, Starting, VpnActive }
    private val current = MutableStateFlow(Phase.Off)
    val phase = current.asStateFlow()
    private var lifetime: Job? = null

    // 以下状态由 lock 保护。
    private var desiredRunning = false
    private var hookServer: HookServer? = null
    private var receiptServer: HookRedirectServer? = null

    /** 每次启动/停止递增，用来忽略过期服务的回调。 */
    @Volatile private var generation = 0L
    private var authUrlSupplier: (() -> String)? = null
    private var onAuthCaptured: ((String) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null
    private var sessionState: StateFlow<WahlapImportState>? = null
    private var appContext: Context? = null
    @Volatile private var returnRequest: CompletableDeferred<Unit>? = null
    @Volatile private var appForeground = false
    @Volatile private var lastReturnRequestMs = 0L

    /** 当前授权尝试的保留时间；0 表示空闲。 */
    @Volatile private var hookingSinceMs: Long = 0L

    init {
        CaptureEvents.setListener(object : CaptureEvents.Listener {
            override fun isDesiredRunning(): Boolean = this@WahlapCapture.isDesiredRunning()
            override fun tryBeginHooking(): Boolean = this@WahlapCapture.tryBeginHooking()
            override fun clearHooking() = this@WahlapCapture.clearHooking()
            override fun supplyAuthUrl(): String =
                currentAuthUrlSupplier()?.invoke()
                    ?: throw IllegalStateException("WahlapCapture not started")
            override fun onError(message: String) = notifyError(message)
            override fun onVpnEstablished(generation: Long) =
                this@WahlapCapture.onVpnEstablished(generation)
            override fun onVpnStopped(generation: Long, errorMessage: String?) =
                this@WahlapCapture.onVpnStopped(generation, errorMessage)
            override fun onReturnRequested() = this@WahlapCapture.onReturnRequested()
        })
        InterceptHandler.setListener { url -> onAuthUrlCaptured(url) }
    }

    /** 尚未授权 VPN 时返回系统授权 Intent；返回 null 时可直接调用 [start]。 */
    fun prepareIntent(context: Context): Intent? = VpnService.prepare(context)

    /** 在主线程调用。授权链接供应回调会在工作线程执行。 */
    fun start(
        context: Context,
        state: StateFlow<WahlapImportState>,
        authUrlSupplier: () -> String,
        onAuthCaptured: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (desiredRunning) return
            generation++
            this.authUrlSupplier = authUrlSupplier
            this.onAuthCaptured = onAuthCaptured
            this.onError = onError
            this.sessionState = state
            this.appContext = appContext
            this.lastReturnRequestMs = 0L
            val returned = CompletableDeferred<Unit>()
            this.returnRequest = returned
            val progress = NetProgressPage(state)
            current.value = Phase.Starting
            try {
                startServersLocked(progress)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start local servers", e)
                desiredRunning = false
                current.value = Phase.Off
                stopServersLocked()
                clearHooking()
                this.sessionState = null
                this.appContext = null
                this.returnRequest = null
                notifyErrorLocked(appString(R.string.text_cannot_start_local_service_try_again))
                return
            }
            desiredRunning = true
            try {
                val intent = Intent(appContext, WahlapVpnService::class.java)
                    .putExtra(WahlapVpnService.EXTRA_GENERATION, generation)
                appContext.startService(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start VPN service", e)
                desiredRunning = false
                current.value = Phase.Off
                stopServersLocked()
                clearHooking()
                this.sessionState = null
                this.appContext = null
                this.returnRequest = null
                notifyErrorLocked(appString(R.string.text_cannot_start_local_service_try_again))
                return
            }
            val session = generation
            lifetime = CoroutineScope(Dispatchers.Main).launch {
                val finished = withTimeoutOrNull(HOOKING_TIMEOUT_MS) {
                    state.first { !it.busy && (it.result != null || it.error != null || it.cancelled) }
                    progress.awaitDelivery()
                    // 等微信加载本地返回页；若一直没返回，短暂保留本地服务后收尾。
                    withTimeoutOrNull(RETURN_WAIT_MS) { returned.await() }
                    delay(700)
                    true
                }
                if (session != generation) return@launch
                if (finished == null) onError(appString(R.string.text_import_timed_out_restart_the_service))
                else stop(appContext)
            }
        }
    }

    /** 停止 VPN、两个本地服务并清除授权保留状态。 */
    fun stop(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            desiredRunning = false
            generation++
            current.value = Phase.Off
            stopServersLocked()
            clearHooking()
            authUrlSupplier = null
            onAuthCaptured = null
            onError = null
            sessionState = null
            this.appContext = null
            returnRequest = null
        }
        if (WahlapVpnService.isAlive()) {
            val disconnect = Intent(appContext, WahlapVpnService::class.java)
                .setAction(WahlapVpnService.ACTION_DISCONNECT)
            try {
                appContext.startService(disconnect)
            } catch (e: Exception) {
                // 后台启动受限时退回 stopService，同样会销毁服务并关闭 TUN。
                Log.w(TAG, "Disconnect intent rejected, using stopService", e)
                appContext.stopService(Intent(appContext, WahlapVpnService::class.java))
            }
        }
    }

    /**
     * 清除进行中的授权尝试，使授权链接可再次打开。截获授权链接、停止服务以及
     * 10 分钟超时都会自动清除；用户想重试被放弃的尝试时可手动调用。
     */
    fun clearHooking() {
        hookingSinceMs = 0L
    }

    // ---- 与 VPN 服务/本地服务的内部协调 ----

    internal fun isDesiredRunning(): Boolean = synchronized(lock) { desiredRunning }

    internal fun onVpnEstablished(gen: Long) {
        synchronized(lock) {
            if (desiredRunning && gen == generation) current.value = Phase.VpnActive
        }
    }

    /**
     * VPN 在没有先调用 [stop] 的情况下退出（被系统撤销、建立失败、循环异常）。
     * 停止本地服务；如果仍在等待抓取，则报告 [errorMessage]。
     */
    internal fun onVpnStopped(gen: Long, errorMessage: String?) {
        synchronized(lock) {
            if (gen != generation) return
            val wasDesired = desiredRunning
            desiredRunning = false
            current.value = Phase.Off
            stopServersLocked()
            clearHooking()
            if (wasDesired) {
                notifyErrorLocked(errorMessage ?: appString(R.string.text_cannot_start_local_service_try_again))
            }
            authUrlSupplier = null
            onAuthCaptured = null
            onError = null
            sessionState = null
            this.appContext = null
            returnRequest = null
        }
    }

    internal fun setAppForeground(foreground: Boolean) {
        appForeground = foreground
    }

    /**
     * 微信会拦截自定义 scheme。返回页先走本地 HTTP 路由，这里尝试直接拉起主界面；
     * 若系统拦截后台启动，再发一条高优先级通知，用户点击即可回到导入结果。
     */
    internal fun onReturnRequested() {
        val now = System.currentTimeMillis()
        if (now - lastReturnRequestMs < 1_200L) return
        returnRequest?.complete(Unit)
        val context: Context
        val state: WahlapImportState?
        synchronized(lock) {
            if (!desiredRunning || current.value == Phase.Off) return
            context = appContext ?: return
            state = sessionState?.value
        }
        lastReturnRequestMs = now
        mainHandler.post {
            if (appForeground) return@post
            try {
                val open = Intent(Intent.ACTION_VIEW, Uri.parse(NetLinks.RETURN_URI), context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP)
                context.startActivity(open)
            } catch (_: Exception) {
            }
            mainHandler.postDelayed({
                if (!appForeground) postReturnNotification(context, state)
            }, 700)
        }
    }

    private fun postReturnNotification(context: Context, state: WahlapImportState?) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(RETURN_CHANNEL, appString(R.string.text_return_from_net_import), NotificationManager.IMPORTANCE_HIGH).apply {
                description = appString(R.string.text_return_to_rhymes_from_wechat_to_view)
            },
        )
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(NetLinks.RETURN_URI), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, RETURN_NOTIFICATION_ID, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when {
            state?.result != null -> appString(R.string.text_score_import_complete)
            state?.cancelled == true -> appString(R.string.text_import_canceled)
            else -> appString(R.string.text_net_import_finished)
        }
        val text = if (state?.result != null) appString(R.string.text_tap_to_return_to_rhymes_for_import) else appString(R.string.text_tap_to_view_details_in_rhymes)
        val notification = Notification.Builder(context, RETURN_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        try {
            manager.notify(RETURN_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    /** 原子地保留唯一一次进行中的授权尝试。 */
    internal fun tryBeginHooking(): Boolean {
        synchronized(lock) {
            if (current.value != Phase.VpnActive) return false
            val session = sessionState?.value
            if (session != null && (session.busy || session.saving || session.connected ||
                    session.cancelled || session.result != null || session.error != null)) return false
            val since = hookingSinceMs
            val now = System.currentTimeMillis()
            if (since != 0L && now - since <= HOOKING_TIMEOUT_MS) return false
            hookingSinceMs = now
            return true
        }
    }

    internal fun currentAuthUrlSupplier(): (() -> String)? =
        synchronized(lock) { authUrlSupplier }

    /** 从 TCP 代理线程调用；绝不记录 URL（其中包含 token）。 */
    internal fun onAuthUrlCaptured(url: String) {
        clearHooking()
        val callback = synchronized(lock) { onAuthCaptured }
        if (callback != null) {
            mainHandler.post {
                try {
                    if (synchronized(lock) { desiredRunning && callback === onAuthCaptured }) callback(url)
                } catch (e: Exception) {
                    notifyError(appString(R.string.text_net_import_failed_check_your_connection_and))
                }
            }
        }
    }

    internal fun notifyError(message: String) {
        synchronized(lock) { notifyErrorLocked(message) }
    }

    private fun notifyErrorLocked(message: String) {
        val callback = onError ?: return
        val session = generation
        mainHandler.post {
            if (generation != session) return@post
            try {
                callback(message)
            } catch (e: Exception) {
                Log.e(TAG, "onError callback threw", e)
            }
        }
    }

    private fun startServersLocked(progress: NetProgressPage) {
        if (hookServer == null) {
            hookServer = HookServer()
            hookServer?.start()
        }
        if (receiptServer == null) {
            receiptServer = HookRedirectServer(progress)
            receiptServer?.start()
        }
    }

    private fun stopServersLocked() {
        lifetime?.cancel()
        lifetime = null
        try {
            hookServer?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Hook server stop failed", e)
        }
        hookServer = null
        try {
            receiptServer?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Receipt server stop failed", e)
        }
        receiptServer = null
    }

}
