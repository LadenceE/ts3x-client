package com.morsen.ts3xclient

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.widget.TextView
import java.util.concurrent.atomic.AtomicInteger

/** Only this debug source set supplies a session without a transport or microphone. */
private object SimulatedVoice : VoiceControls {
    private data class State(
        val id: Long = 0L,
        val connecting: Boolean = false,
        val connected: Boolean = false,
        val mode: AudioInputMode = AudioInputMode.ALWAYS_ON,
        val muted: Boolean = false,
        val silent: Boolean = false,
        val talking: Boolean = false,
        val allowed: Boolean = false
    )

    @Volatile private var state = State()
    override val generation get() = state.id
    override val connecting get() = state.connecting
    override val connected get() = state.connected

    @Synchronized fun begin() { state = State(id = state.id + 1, connecting = true) }
    @Synchronized fun ready() { state = state.copy(connecting = false, connected = true) }
    @Synchronized fun ptt() { state = state.copy(mode = AudioInputMode.PTT) }

    @Synchronized override fun allowCapture(allowed: Boolean) {
        state = state.copy(allowed = allowed, talking = state.talking && allowed)
    }

    @Synchronized override fun perform(action: VoiceAction, generation: Long) {
        if (generation != state.id || !state.connected) return
        state = when (action) {
            VoiceAction.MUTE -> state.copy(muted = true, talking = false)
            VoiceAction.UNMUTE -> state.copy(muted = false)
            VoiceAction.SILENCE -> state.copy(silent = true)
            VoiceAction.LISTEN -> state.copy(silent = false)
            VoiceAction.TALK -> state.copy(talking = state.allowed && !state.muted)
            VoiceAction.RELEASE -> state.copy(talking = false)
            VoiceAction.LEAVE -> State(id = state.id)
        }
    }

    override fun stats(): AudioStats {
        val s = state
        val capturing = s.connected && s.allowed && !s.muted &&
            (s.mode == AudioInputMode.ALWAYS_ON || s.talking)
        return AudioStats(
            attached = s.connected, transmitting = s.talking, captureActive = capturing,
            captureFailed = false, inputMode = s.mode, inputMuted = s.muted,
            playbackMuted = s.silent, txPackets = 0, rxPackets = 0, micReadyCalls = 0,
            micProvideCalls = 0, activeSpeakers = 0, micLevel = 0f, lastError = null
        )
    }
}

class ProbeService : VoiceSessionService() {
    internal override val session: VoiceControls get() = SimulatedVoice

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        commands.incrementAndGet()
        return result
    }

    override fun onDestroy() {
        super.onDestroy()
        destroyed.incrementAndGet()
    }

    companion object {
        val commands = AtomicInteger()
        val destroyed = AtomicInteger()
    }
}

class ProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            gravity = Gravity.CENTER
            setText(R.string.probe_description)
        })
    }

    fun startProbe() {
        startForegroundService(Intent(this, ProbeService::class.java).setAction(VoiceSessionService.START))
    }
}

/**
 * adb shell am instrument -w -e holdMs 5000 local.tewi.ts3voice.beta/com.morsen.ts3xclient.ProbeInstrumentation
 * The optional hold runs in the second session, after all required foreground starts.
 */
class ProbeInstrumentation : Instrumentation() {
    private var holdMs = 0L
    private var phase = "launch"
    private lateinit var manager: NotificationManager
    private lateinit var activity: ProbeActivity

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        holdMs = arguments?.getString("holdMs")?.toLongOrNull()?.coerceIn(0L, 1_800_000L) ?: 0L
        start()
    }

    override fun onStart() {
        val report = Bundle()
        val outcome = runCatching {
            check(BuildConfig.DEBUG && targetContext.packageName == "local.tewi.ts3voice.beta")
            phase = "permissions"
            manager = checkNotNull(targetContext.getSystemService(NotificationManager::class.java))
            check(manager.areNotificationsEnabled())
            check(targetContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            phase = "activity"
            activity = startActivitySync(Intent(targetContext, ProbeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ProbeActivity
            runProbe()
        }
        runOnMainSync {
            if (::activity.isInitialized) {
                activity.stopService(Intent(activity, ProbeService::class.java))
                activity.finishAndRemoveTask()
            }
        }
        report.putString("result", if (outcome.isSuccess) "PASS" else "FAIL")
        report.putString("phase", phase)
        report.putLong("holdMs", holdMs)
        report.putInt("commands", ProbeService.commands.get())
        report.putInt("destroyed", ProbeService.destroyed.get())
        outcome.exceptionOrNull()?.let { report.putString("error", it.javaClass.simpleName) }
        finish(if (outcome.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
    }

    private fun runProbe() {
        connect()
        send(VoiceAction.MUTE)
        expect("muted", VoiceAction.UNMUTE) { it.inputMuted && !it.captureActive }
        send(VoiceAction.UNMUTE)
        expect("unmuted") { !it.inputMuted && it.captureActive }
        send(VoiceAction.SILENCE)
        expect("silent", output = VoiceAction.LISTEN) { it.playbackMuted }
        send(VoiceAction.LISTEN)
        expect("listening") { !it.playbackMuted }
        SimulatedVoice.ptt()
        expect("ptt idle", VoiceAction.TALK) { !it.captureActive }
        send(VoiceAction.TALK)
        expect("ptt active", VoiceAction.RELEASE) { it.captureActive && it.transmitting }
        send(VoiceAction.RELEASE)
        expect("ptt released", VoiceAction.TALK) { !it.captureActive && !it.transmitting }
        val oldLeave = pending(VoiceAction.LEAVE)
        disconnect()

        connect()
        phase = "stale disconnect"
        val current = SimulatedVoice.generation
        val commands = ProbeService.commands.get()
        try {
            oldLeave.send()
            await { ProbeService.commands.get() > commands }
        } catch (_: PendingIntent.CanceledException) {
            // Explicit revocation is also safe.
        }
        SystemClock.sleep(600)
        check(SimulatedVoice.connected && SimulatedVoice.generation == current)
        expect("stale disconnect ignored") { it.captureActive }
        if (holdMs > 0) {
            phase = "background hold"
            sendStatus(1, Bundle().apply { putString("phase", phase); putLong("holdMs", holdMs) })
            val until = SystemClock.elapsedRealtime() + holdMs
            while (SystemClock.elapsedRealtime() < until) {
                check(SimulatedVoice.connected && SimulatedVoice.generation == current)
                check(notification() != null && SimulatedVoice.stats().captureActive)
                SystemClock.sleep(250)
            }
        }
        disconnect()
        phase = "two simulated sessions complete"
    }

    private fun connect() {
        phase = "connecting"
        SimulatedVoice.begin()
        runOnMainSync { activity.startProbe() }
        await {
            val n = notification()
            n != null && n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0 &&
                n.actions.isNullOrEmpty() && SimulatedVoice.connecting
        }
        SimulatedVoice.ready()
        runOnMainSync { activity.startProbe() }
        expect("connected") { it.captureActive }
    }

    private fun disconnect() {
        val previous = ProbeService.destroyed.get()
        send(VoiceAction.LEAVE)
        phase = "notification removal"
        await { !SimulatedVoice.connected && notification() == null && ProbeService.destroyed.get() > previous }
    }

    private fun notification(): Notification? =
        manager.activeNotifications.firstOrNull { it.id == 4720 }?.notification

    private fun expect(
        step: String,
        input: VoiceAction = VoiceAction.MUTE,
        output: VoiceAction = VoiceAction.SILENCE,
        state: (AudioStats) -> Boolean
    ) {
        phase = step
        val labels = setOf(input.label, output.label, VoiceAction.LEAVE.label)
        await {
            val actions = notification()?.actions.orEmpty()
            SimulatedVoice.connected && state(SimulatedVoice.stats()) &&
                actions.size == labels.size && actions.map { it.title.toString() }.toSet() == labels
        }
    }

    private fun pending(action: VoiceAction): PendingIntent =
        checkNotNull(notification()?.actions?.single { it.title.toString() == action.label }?.actionIntent)

    private fun send(action: VoiceAction) {
        phase = "send " + action.label
        SystemClock.sleep(300) // Allow the system notification updates to settle.
        pending(action).send()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15_000L
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(100)
        }
    }
}
