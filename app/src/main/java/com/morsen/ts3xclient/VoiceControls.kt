package com.morsen.ts3xclient

import android.content.Context
import java.util.concurrent.atomic.AtomicLong

internal interface VoiceControls {
    val generation: Long
    val connecting: Boolean
    val connected: Boolean
    fun stats(): AudioStats
    fun allowCapture(allowed: Boolean)
    fun resumeAfterPromotion() {}
    fun perform(action: VoiceAction, generation: Long)
}

/** A single process-owned audio bridge survives Activity recreation and screen off. */
internal object VoiceSession : VoiceControls {
    @Volatile private var instance: Ts3jBackend? = null
    @Synchronized fun backend(context: Context): Ts3jBackend =
        instance ?: Ts3jBackend(context.applicationContext).also { instance = it }

    private val nextId = AtomicLong(System.nanoTime())
    @Volatile override var generation = 0L
        private set
    @Volatile override var connecting = false
        private set
    override val connected get() = instance?.connected == true
    override fun stats() = checkNotNull(instance).audioStats()

    // Called on the main thread, before the asynchronous handshake is dispatched.
    @Synchronized fun begin(context: Context): Long {
        allowCapture(false)
        generation = nextId.incrementAndGet()
        connecting = true
        VoiceSessionService.start(context)
        return generation
    }

    @Synchronized fun settled(id: Long) {
        if (generation == id) connecting = false
    }

    @Volatile var capturePermitted = false
        private set

    override fun allowCapture(allowed: Boolean) {
        capturePermitted = allowed
        instance?.allowVoiceCapture(allowed)
    }

    override fun resumeAfterPromotion() {
        instance?.resumeAfterPromotion()
    }

    override fun perform(action: VoiceAction, generation: Long) {
        val backend = instance ?: return
        // connect/disconnect share this lock. A queued command must not cross a reconnect.
        synchronized(backend) {
            if (this.generation != generation || !backend.connected || connecting) return
            when (action) {
                VoiceAction.MUTE -> backend.setInputMuted(true)
                VoiceAction.UNMUTE -> backend.setInputMuted(false)
                VoiceAction.SILENCE -> backend.setPlaybackMuted(true)
                VoiceAction.LISTEN -> backend.setPlaybackMuted(false)
                VoiceAction.TALK -> if (backend.audioInputMode() == AudioInputMode.PTT &&
                    !backend.isInputMuted() && !backend.audioStats().captureActive) backend.startPushToTalk()
                VoiceAction.RELEASE -> backend.stopPushToTalk()
                VoiceAction.LEAVE -> {
                    FullFunctionRuntime.pauseMonitoringAfterDisconnect()
                    backend.disconnect()
                }
            }
            Unit
        }
    }
}
