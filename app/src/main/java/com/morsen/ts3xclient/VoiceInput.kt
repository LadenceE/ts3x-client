package com.morsen.ts3xclient

/** Each recording route gets a fresh gate. Use the device's monotonic clock. */
internal class VoiceActivationGate {
    private var lastSpeechMs = -1L

    fun shouldSend(level: Float, threshold: Float, nowMs: Long): Boolean {
        if (level >= threshold) lastSpeechMs = nowMs
        return lastSpeechMs >= 0L && nowMs - lastSpeechMs in 0L..420L
    }
}

/** Silence first. Opening the mic requires a successful server update. */
internal inline fun updateMicrophoneMute(
    muted: Boolean,
    setLocal: (Boolean) -> Unit,
    publish: () -> Unit
) {
    if (muted) setLocal(true)
    publish()
    if (!muted) setLocal(false)
}
