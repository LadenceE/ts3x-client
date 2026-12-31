package com.morsen.ts3xclient

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.morsen.ts3xclient.protocol.TeamSpeakForegroundSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

open class VoiceSessionService : Service() {
    companion object {
        internal const val START = "com.morsen.ts3xclient.voice.START"
        private const val CHANNEL_ID = "ts3x_connected_voice"
        private const val NOTIFICATION_ID = 4720
        private const val LOCK_TIMEOUT = 5 * 60_000L

        // Called by the visible Activity, never by a worker or an automatic reconnect.
        fun start(context: Context) {
            if (!VoiceSession.connecting && !VoiceSession.connected) return
            runCatching {
                ContextCompat.startForegroundService(context,
                    Intent(context, VoiceSessionService::class.java).setAction(START))
            }.onFailure {
                ConnectionDiagnostics.event("service.start.failed", it.javaClass.simpleName)
                Toast.makeText(context, "后台语音启动失败，请返回应用重试并检查后台运行权限。", Toast.LENGTH_LONG).show()
            }
        }
    }

    internal open val session: VoiceControls get() = VoiceSession
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val commands = Mutex()
    private lateinit var manager: NotificationManager
    private var lastStartId = 0
    private var generation = 0L
    private var promoted = false
    private var microphone = false
    private var since = 0L
    private var displayed: VoiceCard? = null
    private var updater: Job? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var renewAt = 0L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        ConnectionDiagnostics.initialize(applicationContext)
        ConnectionDiagnostics.event("service.created")
        manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "语音通话",
            NotificationManager.IMPORTANCE_LOW).apply {
            description = "在通知栏和锁屏查看通话状态、控制声音或断开连接"
            setShowBadge(false)
        })
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) = changed()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed()
            private fun changed() {
                scope.launch { if (promoted) updateWifiLock() }
            }
        }
        runCatching {
            connectivity.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        }.onFailure { ConnectionDiagnostics.event("network.callback.failed", it.javaClass.simpleName) }
    }

    private fun updateWifiLock() {
        runCatching {
            val wifi = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            if (wifi && wifiLock?.isHeld != true) {
                val system = applicationContext.getSystemService(WifiManager::class.java)
                @Suppress("DEPRECATION")
                val lock = wifiLock ?: system.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "TS3XClient:VoiceWifi").apply { setReferenceCounted(false) }.also { wifiLock = it }
                lock.acquire()
            } else if (!wifi && wifiLock?.isHeld == true) wifiLock?.release()
        }.onFailure { ConnectionDiagnostics.event("power.wifilock.failed", it.javaClass.simpleName) }
    }

    // The timeout also bounds CPU use if the main thread stalls before teardown.
    private fun maintainLocks() {
        val now = SystemClock.elapsedRealtime()
        if (now < renewAt) return
        renewAt = now + LOCK_TIMEOUT - 60_000L
        runCatching {
            val lock = cpuWakeLock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TS3XClient:VoiceSession")
                .apply { setReferenceCounted(false) }.also { cpuWakeLock = it }
            lock.acquire(LOCK_TIMEOUT)
        }.onFailure {
            renewAt = now + 30_000L
            ConnectionDiagnostics.event("power.wakelock.failed", it.javaClass.simpleName)
        }
        updateWifiLock()
        ConnectionDiagnostics.event("power.locks.acquired",
            "cpu=${cpuWakeLock?.isHeld == true} wifi=${wifiLock?.isHeld == true}")
    }

    private fun releaseLocks() {
        renewAt = 0L
        runCatching { if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        ConnectionDiagnostics.event("power.locks.released",
            "cpu=${cpuWakeLock?.isHeld == true} wifi=${wifiLock?.isHeld == true}")
    }

    private fun notification(card: VoiceCard) = voiceNotification(card, since) { action ->
        // Intent extras do not participate in PendingIntent identity. Use a unique URI.
        val intent = Intent(this, javaClass).setAction(action.name)
            .setData(Uri.fromParts("tewi-voice", generation.toString(), null))
        PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    private fun promote() = TeamSpeakForegroundSession.start(object : TeamSpeakForegroundSession.Host {
        override fun hasMicrophonePermission() = hasMic()

        override fun startForeground(microphone: Boolean) {
            val card = VoiceCard.pending
            if (Build.VERSION.SDK_INT >= 29) {
                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                if (microphone && Build.VERSION.SDK_INT >= 30) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                this@VoiceSessionService.startForeground(NOTIFICATION_ID, notification(card), types)
            } else this@VoiceSessionService.startForeground(NOTIFICATION_ID, notification(card))
            displayed = card
        }

        override fun stopCapture() = session.allowCapture(false)
    })

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == START) {
            val newSession = !promoted || generation != session.generation
            if (newSession) {
                generation = session.generation
                since = 0
                displayed = null
            }
            // Promote even if a very fast login failure already arrived, then stop promptly.
            // Notification actions never renegotiate while-in-use permissions in the background.
            if (newSession || hasMic() != microphone) {
                try {
                    microphone = promote()
                    promoted = true
                    ConnectionDiagnostics.event("service.foreground", "microphone=$microphone")
                } catch (error: Exception) {
                    ConnectionDiagnostics.event("service.foreground.failed", error.javaClass.simpleName)
                    Toast.makeText(this, "无法启动后台语音，麦克风已暂停。请返回应用检查权限。",
                        Toast.LENGTH_LONG).show()
                    finishSession()
                    return START_NOT_STICKY
                }
            }
            if (session.connecting || session.connected) {
                session.allowCapture(microphone)
                if (microphone) scope.launch(Dispatchers.IO) { session.resumeAfterPromotion() }
                // Restore a dismissed notification on the next explicit visit.
                if (!newSession) displayed = null
            }
            refresh()
            if (promoted && updater?.isActive != true) {
                updater = scope.launch {
                    while (isActive && promoted) {
                        delay(600)
                        refresh()
                    }
                }
            }
        } else if (!promoted) {
            stopSelfResult(startId)
        } else if (intent?.data?.schemeSpecificPart == generation.toString()) {
            val command = VoiceAction.entries.firstOrNull { it.name == intent.action }
            if (command?.opensMicrophone == true && getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                Toast.makeText(this, "请先解锁手机再开麦", Toast.LENGTH_SHORT).show()
            } else if (command != null) dispatch(command, generation)
        }
        // A killed process has lost its socket. Never silently reopen the microphone.
        return START_NOT_STICKY
    }

    private fun activeCard() = VoiceCard.active(session.stats(), microphone)

    private fun dispatch(command: VoiceAction, id: Long) {
        scope.launch {
            commands.withLock {
                if (!promoted || generation != id || session.generation != id || session.connecting ||
                    !session.connected || command !in activeCard().actions) return@withLock
                runCatching { withContext(Dispatchers.IO) { session.perform(command, id) } }
                    .onFailure { ConnectionDiagnostics.event("service.command.failed", it.javaClass.simpleName) }
                if (isActive && generation == id) refresh()
            }
        }
    }

    private fun refresh() {
        if (!promoted) return
        if (generation != session.generation) {
            if (!session.connected && !session.connecting) finishSession()
            return
        }
        val card = when {
            session.connecting -> VoiceCard.pending
            session.connected -> {
                if (since == 0L) since = System.currentTimeMillis()
                activeCard()
            }
            else -> return finishSession()
        }
        maintainLocks()
        if (displayed == card) return
        runCatching {
            manager.notify(NOTIFICATION_ID, notification(card))
            displayed = card
        }.onFailure { ConnectionDiagnostics.event("service.notify.failed", it.javaClass.simpleName) }
    }

    private fun finishSession() {
        updater?.cancel()
        promoted = false
        releaseLocks()
        session.allowCapture(false)
        if (session === VoiceSession && !session.connecting && !session.connected) {
            FullFunctionRuntime.active = false
            if (since != 0L) LowFunctionMonitorWorker.sync(applicationContext)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStartId)
    }

    override fun onDestroy() {
        scope.cancel()
        if (promoted) {
            if (generation == session.generation) session.allowCapture(false)
            releaseLocks()
        }
        networkCallback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        ConnectionDiagnostics.event("service.destroyed", "connected=${session.connected}")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
