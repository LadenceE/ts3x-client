package com.morsen.ts3xclient

import com.github.manevolent.ts3j.protocol.socket.client.HandshakeRejectedException
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import org.junit.Assert.*
import org.junit.Test

class ConnectionFailureTest {
    @Test fun explicitServerRefusalsSurviveReflectionAndDiscardUntrustedText() {
        mapOf(
            "invalid server password" to ConnectionIssue.PASSWORD,
            "could not validate client identity" to ConnectionIssue.IDENTITY,
            "client version is too old" to ConnectionIssue.VERSION,
            "server maxclients reached" to ConnectionIssue.FULL,
            "you are banned" to ConnectionIssue.BANNED,
            "nickname is already in use" to ConnectionIssue.NICKNAME,
            "client is flooding" to ConnectionIssue.THROTTLED,
            "insufficient client permissions" to ConnectionIssue.PERMISSION,
            "unrecognized" to ConnectionIssue.REJECTED
        ).forEach { (message, expected) ->
            val error = HandshakeRejectedException("$message sentinel")
            val issue = connectionIssue(InvocationTargetException(error))
            assertEquals(expected, issue)
            assertFalse(error.toString().contains("sentinel"))
            assertFalse(issue.advice.contains("sentinel"))
            assertTrue(issue.title.isNotBlank() && issue.advice.isNotBlank())
        }
    }

    @Test fun transportErrorsNeverInferAPasswordOrIdentityRefusalFromText() {
        assertEquals(ConnectionIssue.ADDRESS, connectionIssue(UnknownHostException("invalid server password")))
        assertEquals(ConnectionIssue.TIMEOUT, connectionIssue(TimeoutException("invalid client identity")))
        assertEquals(ConnectionIssue.TIMEOUT, connectionIssue(IOException(SocketTimeoutException())))
        assertEquals(ConnectionIssue.UNREACHABLE, connectionIssue(InvocationTargetException(NoRouteToHostException())))
        assertEquals(ConnectionIssue.INTERRUPTED, connectionIssue(IOException("closed")))
        assertEquals(ConnectionIssue.UNKNOWN, connectionIssue(IllegalStateException("sentinel")))
    }

    @Test fun unavailableSelectedIdentityIsDistinctFromLockedStorageAndServerRejection() {
        val missing = IllegalStateException(
            "Saved identity unavailable. Import it again or choose another identity for this server."
        )
        assertEquals(ConnectionIssue.MISSING_IDENTITY, connectionIssue(InvocationTargetException(missing)))
        assertEquals(ConnectionIssue.IDENTITY_STORE, connectionIssue(IllegalStateException(
            "Cannot read saved identities. Check device storage and unlock the device."
        )))
        val failure = assertThrows(ConnectionFailure::class.java) {
            readingConnectionIdentity { throw IOException("sentinel") }
        }
        assertEquals(ConnectionIssue.IDENTITY_STORE, connectionIssue(failure))
        assertFalse(failure.toString().contains("sentinel"))
        assertNull(failure.cause)
    }
}
