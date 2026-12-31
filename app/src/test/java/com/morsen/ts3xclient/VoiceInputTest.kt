package com.morsen.ts3xclient

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class VoiceInputTest {
    @Test fun defaultsToVoiceActivationAndPreservesExplicitPtt() {
        assertEquals(AudioInputMode.ALWAYS_ON, AudioInputMode.fromPreference(null))
        assertEquals(AudioInputMode.ALWAYS_ON, AudioInputMode.fromPreference("unknown"))
        assertEquals(AudioInputMode.PTT, AudioInputMode.fromPreference("PTT"))
        assertEquals(AudioInputMode.ALWAYS_ON, AudioInputMode.fromPreference("ALWAYS_ON"))
    }

    @Test fun activationRequiresSpeechAndClosesAfter420ms() {
        val gate = VoiceActivationGate()
        assertFalse(gate.shouldSend(0.039f, 0.04f, 0L))
        assertTrue(gate.shouldSend(0.04f, 0.04f, 25L))
        assertTrue(gate.shouldSend(0f, 0.04f, 445L))
        assertFalse(gate.shouldSend(0f, 0.04f, 446L))
    }

    @Test fun newSpeechExtendsTheWindowButNewRouteStartsSilent() {
        val gate = VoiceActivationGate()
        assertTrue(gate.shouldSend(0.05f, 0.04f, 0L))
        assertTrue(gate.shouldSend(0.09f, 0.04f, 400L))
        assertTrue(gate.shouldSend(0f, 0.04f, 500L))
        assertFalse(VoiceActivationGate().shouldSend(0f, 0.04f, 500L))
        assertFalse(gate.shouldSend(0f, 0.04f, 821L))
    }

    @Test fun failedMuteAndUnmuteNeverLeaveMicOpen() {
        var muted = false
        for (request in listOf(true, false)) {
            assertThrows(IOException::class.java) {
                updateMicrophoneMute(request, { muted = it }) {
                    assertTrue("Microphone must be silent while awaiting confirmation", muted)
                    throw IOException("offline")
                }
            }
            assertTrue("A failed server update must keep the microphone silent", muted)
        }
    }

    @Test fun onlyConfirmedUnmuteReopensCapture() {
        var muted = true
        var confirmed = false
        updateMicrophoneMute(false, { value ->
            assertTrue(confirmed)
            muted = value
        }) {
            assertTrue(muted)
            confirmed = true
        }
        assertFalse(muted)
    }
}
