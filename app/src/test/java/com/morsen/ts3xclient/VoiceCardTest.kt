package com.morsen.ts3xclient

import org.junit.Assert.*
import org.junit.Test

class VoiceCardTest {
    private val active = AudioStats(
        attached = true, transmitting = false, captureActive = true, captureFailed = false,
        inputMode = AudioInputMode.ALWAYS_ON, inputMuted = false, playbackMuted = false,
        txPackets = 0, rxPackets = 0, micReadyCalls = 0, micProvideCalls = 0,
        activeSpeakers = 0, micLevel = 0f, lastError = "PRIVATE"
    )

    @Test fun handshakeCannotControlAudio() {
        assertTrue(VoiceCard.pending.connecting)
        assertTrue(VoiceCard.pending.actions.isEmpty())
    }

    @Test fun onlyVisibleStateChangesCauseUpdates() {
        val card = VoiceCard.active(active, true)
        assertEquals(listOf(VoiceAction.MUTE, VoiceAction.SILENCE, VoiceAction.LEAVE), card.actions)
        assertEquals(card, VoiceCard.active(active.copy(micLevel = 0.4f, txPackets = 25,
            rxPackets = 250, transmitting = true, activeSpeakers = 2), true))
        assertFalse(card.toString().contains("PRIVATE"))
    }

    @Test fun muteAndPlaybackAreIndependent() {
        val muted = active.copy(inputMuted = true, playbackMuted = true, captureActive = false)
        assertEquals(listOf(VoiceAction.UNMUTE, VoiceAction.LISTEN, VoiceAction.LEAVE),
            VoiceCard.active(muted, true).actions)
        assertEquals(listOf(VoiceAction.LISTEN, VoiceAction.LEAVE), VoiceCard.active(muted, false).actions)
    }

    @Test fun pttReflectsCaptureAndNeverTriggersWhenMuted() {
        val ptt = active.copy(inputMode = AudioInputMode.PTT)
        assertEquals(VoiceAction.RELEASE, VoiceCard.active(ptt, true).actions.first())
        assertEquals(VoiceAction.TALK, VoiceCard.active(ptt.copy(captureActive = false), true).actions.first())
        assertEquals(VoiceAction.UNMUTE, VoiceCard.active(ptt.copy(inputMuted = true), true).actions.first())
        assertEquals("录音失败", VoiceCard.active(ptt.copy(captureFailed = true), true).title)
    }

    @Test fun lostMicrophoneShowsReceiveOnlyOrUnavailable() {
        assertEquals("仅收听", VoiceCard.active(active, false).title)
        assertEquals("录音失败", VoiceCard.active(active.copy(captureFailed = true), true).title)
        assertEquals("麦克风未启动", VoiceCard.active(active.copy(captureActive = false), true).title)
        assertEquals(listOf(VoiceAction.LEAVE), VoiceCard.active(active.copy(attached = false), true).actions)
    }

    @Test fun cardsAlwaysExposeDisconnectAndRespectAndroidActionLimit() {
        for (flags in 0..127) {
            fun flag(bit: Int) = flags and (1 shl bit) != 0
            val actions = VoiceCard.active(active.copy(attached = flag(0), inputMuted = flag(1),
                captureActive = flag(2), playbackMuted = flag(3), captureFailed = flag(4),
                inputMode = if (flag(5)) AudioInputMode.PTT else AudioInputMode.ALWAYS_ON), flag(6)).actions
            assertTrue(actions.size in 1..3)
            assertEquals(VoiceAction.LEAVE, actions.last())
            if (!flag(6) || !flag(0)) assertFalse(actions.any { it.opensMicrophone })
        }
        assertEquals(setOf(VoiceAction.UNMUTE, VoiceAction.TALK),
            VoiceAction.entries.filter { it.opensMicrophone }.toSet())
    }
}
