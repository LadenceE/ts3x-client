package com.morsen.ts3xclient

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** A configuration change must not lose the result of a blocking UDP handshake. */
internal class VoiceLogin : ViewModel() {
    class Attempt(
        val profile: SavedServerProfile,
        val backend: Ts3jBackend,
        val valid: AtomicBoolean,
        val result: Deferred<Result<Unit>>
    )

    var pending: Attempt? = null
        private set

    fun start(context: Context, profile: SavedServerProfile, backend: Ts3jBackend): Attempt {
        check(pending == null)
        val valid = AtomicBoolean(true)
        val generation = VoiceSession.begin(context)
        val result = viewModelScope.async(Dispatchers.IO) {
            LowFunctionMonitorWorker.awaitIdle()
            ensureActive()
            backend.connect(
                host = profile.host, port = profile.port, nickname = backend.savedNickname(),
                password = profile.password, persistNickname = false,
                identityUid = profile.identityUid, login = valid
            )
        }
        result.invokeOnCompletion { VoiceSession.settled(generation) }
        return Attempt(profile, backend, valid, result).also { pending = it }
    }

    fun consume(attempt: Attempt) {
        if (pending === attempt) pending = null
    }

    override fun onCleared() {
        // The owner was finished, not rotated. Never leave an unclaimed live microphone.
        val attempt = pending ?: return
        attempt.valid.set(false)
        CoroutineScope(Dispatchers.IO).launch {
            attempt.result.join()
            attempt.backend.discardLogin(attempt.valid)
            FullFunctionRuntime.active = attempt.backend.connected
        }
    }
}
