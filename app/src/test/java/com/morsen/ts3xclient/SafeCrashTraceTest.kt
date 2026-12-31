package com.morsen.ts3xclient

import org.junit.Assert.*
import org.junit.Test

class SafeCrashTraceTest {
    @Test fun excludesExceptionMessagesAndRetainsStackLocations() {
        val inner = IllegalArgumentException("identity=pretend-private-value")
        val error = IllegalStateException("server_password=pretend-secret", inner)
        val report = safeCrashTrace(error)
        assertTrue(report.contains("IllegalArgumentException"))
        assertTrue(report.contains("IllegalStateException"))
        assertTrue(report.contains("SafeCrashTraceTest"))
        assertFalse(report.contains("pretend"))
        assertFalse(report.contains("identity="))
    }
}
