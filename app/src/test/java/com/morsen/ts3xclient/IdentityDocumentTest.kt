package com.morsen.ts3xclient

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class IdentityDocumentTest {
    @Test fun stripsDesktopBomAndRejectsEmptyDocuments() {
        val document = "[Identity]\r\nidentity=fixture"
        assertEquals(document, readIdentityDocument("\uFEFF$document\r\n".byteInputStream()))
        assertThrows(IllegalArgumentException::class.java) { readIdentityDocument("  ".byteInputStream()) }
    }

    @Test fun enforcesBoundEvenWhenDocumentMetadataIsWrong() {
        val data = ByteArray(IDENTITY_LIMIT + 1) { 65 }
        assertEquals(IDENTITY_LIMIT, readIdentityDocument(ByteArrayInputStream(data, 0, IDENTITY_LIMIT)).length)
        assertThrows(IllegalArgumentException::class.java) { readIdentityDocument(data.inputStream()) }
    }

    @Test fun keepLastChannelOnlyForSameEndpointAndIdentity() {
        val saved = SavedServerProfile(host = "voice.test", identityUid = "one", lastChannelId = 41L)
        assertEquals(41L, rememberedChannelForEdit(saved, "VOICE.test", 9987, "one"))
        assertNull(rememberedChannelForEdit(saved, "other.test", 9987, "one"))
        assertNull(rememberedChannelForEdit(saved, "voice.test", 9999, "one"))
        assertNull(rememberedChannelForEdit(saved, "voice.test", 9987, "two"))
        assertNull(rememberedChannelForEdit(null, "voice.test", 9987, "one"))
    }
}
