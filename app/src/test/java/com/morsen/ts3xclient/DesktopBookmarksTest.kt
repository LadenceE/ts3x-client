package com.morsen.ts3xclient

import java.io.IOException
import java.io.InputStream
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopBookmarksTest {
    private fun parse(text: String) = DesktopBookmarks.parse(text).getOrThrow()

    @Test fun utf8FileParsesTs3LinksTabsAndPortsInFirstOccurrenceOrder() {
        val text = "\uFEFF朋友 1\tVOICE.Example.org.\r\n" +
            "ts3server://voice.example.org/?port=9987\r\n" +
            "另一个\tTS3SERVER://voice.example.org?port=10000\n" +
            "192.0.2.18:5000\n[2001:db8::1]:9090\nts3server://[2001:0db8:0:0::1]?port=9090\n" +
            "ts3server://localhost:9988/\n::1\n"
        val batch = DesktopBookmarks.read(text.byteInputStream()).getOrThrow()
        assertEquals(2, batch.duplicateCount)
        assertTrue(batch.invalidLines.isEmpty())
        assertEquals(listOf("voice.example.org", "voice.example.org", "192.0.2.18",
            "2001:db8::1", "localhost", "::1"), batch.entries.map { it.host })
        assertEquals(listOf(9987, 10000, 5000, 9090, 9988, 9987), batch.entries.map { it.port })
        assertEquals("朋友 1", batch.entries[0].name)
        assertEquals("另一个", batch.entries[1].name)
        assertEquals("", batch.entries[2].name)
    }

    @Test fun syntaxErrorsCarryOnlyOriginalLineNumbers() {
        val batch = parse("\nvoice.example.org\n\nnot-a-domain\nbad...host\nexample.org:0\n")
        assertEquals(1, batch.entries.size)
        assertEquals(listOf(4, 5, 6), batch.invalidLines)
        for (text in listOf(
            "", " \n\n", "opaquePersonalToken", "sample string", "abc:def", ":::",
            "null:9987", "192.0.2.256", "192.00.2.1", "12345", "1.2.3", "-bad.test",
            "bad-.test", "bad_host.test", "a.example:65536", "[::1]:", "user.example/path",
            "https://voice.example", "ts3server://voice.example:1000?port=1001",
            "ts3server://host.test?port=", "ts3server://voice.example/?port=0",
            "a".repeat(65) + "\tvoice.example", "non\u0000display\tvoice.example"
        )) {
            val result = DesktopBookmarks.parse(text)
            assertTrue(result.isFailure)
            if (text.isNotBlank()) assertFalse(result.exceptionOrNull()!!.message!!.contains(text))
        }
    }

    @Test fun anyCredentialOrExtraLinkParameterRejectsTheWholeBatch() {
        for (line in listOf(
            "[Identity]", "identity=\"rejected\"", "-----BEGIN PRIVATE KEY-----",
            "password: rejected", "voice.test\tother.test\trejected", "serverpassword=rejected",
            "ts3server://user:rejected@voice.example", "ts3server://user%40name@voice.example",
            "ts3server://voice.example?password=rejected", "ts3server://voice.example?nickname=rejected",
            "ts3server://voice.example?port=9987&channel=rejected", "ts3server://voice.example#rejected",
            "ts3server://voice.example?port=9987?port=8888", "A".repeat(64)
        )) {
            val text = "valid.example\n" + line
            assertTrue(DesktopBookmarks.containsSecrets(text))
            val failure = DesktopBookmarks.parse(text).exceptionOrNull()
            assertNotNull(failure)
            assertFalse(failure!!.message!!.contains(line))
            assertNull(failure.cause)
        }
        assertFalse(DesktopBookmarks.containsSecrets("ts3server://voice.example?po"))
    }

    @Test fun inputLimitsApplyToUtf8BytesAndNonemptyRowsBeforeDeduplication() {
        val line = "voice.example"
        val limit = DesktopBookmarks.MAX_BYTES
        val valid = line + "\n" + " ".repeat(limit - line.length - 1)
        assertTrue(DesktopBookmarks.read(valid.byteInputStream()).isSuccess)
        assertTrue(DesktopBookmarks.parse(valid.dropLast(1) + "中").isFailure)
        val oversized = ("a".repeat(limit + 5)).byteInputStream()
        assertTrue(DesktopBookmarks.read(oversized).isFailure)
        assertEquals(4, oversized.available())
        assertTrue(DesktopBookmarks.read(byteArrayOf(0xC0.toByte(), 0xFF.toByte()).inputStream()).isFailure)
        val maxRows = "$line\n".repeat(DesktopBookmarks.MAX_ENTRIES)
        assertEquals(DesktopBookmarks.MAX_ENTRIES - 1, parse(maxRows).duplicateCount)
        assertTrue(DesktopBookmarks.parse(maxRows + line).isFailure)
        val failed = DesktopBookmarks.read(object : InputStream() {
            override fun read(): Int = throw IOException("sensitive input")
        })
        assertTrue(failed.isFailure)
        assertFalse(failed.exceptionOrNull()!!.message!!.contains("sensitive input"))
    }

    private class Storage : CredentialStorage {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var encrypted: String? = null
        var oldData: String? = null
        var writes = 0
        var rejectWrites = false

        override fun read() = encrypted?.let { CredentialCipher.open(key, "test", it) }
        override fun legacy(key: String) = oldData
        override fun write(value: String) {
            writes++
            if (rejectWrites) throw IOException("sensitive storage detail")
            encrypted = CredentialCipher.seal(key, "test", value)
            oldData = null
        }
    }

    @Test fun previewMatchesOneWriteAndRepeatingTheImportIsANoOp() {
        val storage = Storage()
        val store = ServerProfileStore(storage)
        val old = SavedServerProfile(
            name = "保持名称", serverName = "Server", host = "OLD.TEST",
            password = "synthetic", lastChannelId = 21L, monitorEnabled = true,
            monitoredChannelIds = setOf(4, 5)
        )
        assertTrue(store.upsert(old))
        val batch = parse("改名\told.test\n新地址\tnew.test\nnew.test:9987\nnew.test:9001")
        assertEquals(BookmarkPreview(2, 1, 1), DesktopBookmarks.preview(batch, store.list()))
        assertEquals(BookmarkImportResult(2, 0, 1), store.importBookmarks(batch, "phone").getOrThrow())
        assertEquals(2, storage.writes)
        val restarted = ServerProfileStore(storage)
        val saved = restarted.list()
        assertEquals(old, saved.first())
        assertEquals(listOf(9987, 9001), saved.drop(1).map { it.port })
        assertTrue(saved.drop(1).all { it.identityUid == "phone" && it.password.isEmpty() && !it.monitorEnabled })
        assertEquals(BookmarkImportResult(0, 0, 3), restarted.importBookmarks(batch, "other").getOrThrow())
        assertEquals(saved, store.list())
        assertEquals(2, storage.writes)
        assertEquals(BookmarkImportResult(0, 1, 2), store.importBookmarks(batch, "other", true).getOrThrow())
        assertEquals(old.copy(identityUid = "other"), store.get(old.id))
        assertEquals(saved.drop(1), store.list().drop(1))
        assertEquals(3, storage.writes)
        assertFalse(storage.encrypted!!.contains(old.password))
    }

    @Test fun explicitBindingNeverOverwritesExistingOrAmbiguousMatchesEvenAfterPreview() {
        val store = ServerProfileStore(Storage())
        val batch = parse("one.test\ntwo.test\nthree.test")
        assertEquals(BookmarkPreview(3, 0, 0), DesktopBookmarks.preview(batch, store.list()))
        val original = listOf(
            SavedServerProfile(host = "ONE.test", identityUid = "prior"),
            SavedServerProfile(host = "two.test"),
            SavedServerProfile(host = "two.test."),
            SavedServerProfile(host = "three.test")
        )
        original.forEach { assertTrue(store.upsert(it)) }
        assertEquals(BookmarkPreview(0, 1, 3), DesktopBookmarks.preview(batch, store.list()))
        assertEquals(BookmarkImportResult(0, 0, 3), store.importBookmarks(batch, "", true).getOrThrow())
        assertEquals(original, store.list())
        assertEquals(BookmarkImportResult(0, 1, 2), store.importBookmarks(batch, "new", true).getOrThrow())
        assertEquals(original.take(3) + original.last().copy(identityUid = "new"), store.list())
    }

    @Test fun storageFailureKeepsOriginalRecordsAndReportsNoPartialSuccess() {
        val storage = Storage()
        val store = ServerProfileStore(storage)
        val original = SavedServerProfile(host = "one.test")
        assertTrue(store.upsert(original))
        val before = storage.encrypted
        storage.rejectWrites = true
        val result = store.importBookmarks(parse("one.test\ntwo.test"), "new", true)
        assertTrue(result.isFailure)
        assertFalse(result.exceptionOrNull()!!.message!!.contains("sensitive"))
        assertTrue(before == storage.encrypted)
        assertEquals(listOf(original), ServerProfileStore(storage).list())
        storage.encrypted = "corrupt"
        assertTrue(store.importBookmarks(parse("three.test"), "new").isFailure)
        assertEquals(2, storage.writes)
    }

    @Test fun legacyMigrationAndInsertUseOneEncryptedCommit() {
        val storage = Storage().apply { oldData = """[{"id":"old","host":"old.test","password":"synthetic"}]""" }
        val store = ServerProfileStore(storage)
        assertEquals(BookmarkImportResult(1, 1, 0),
            store.importBookmarks(parse("old.test\nnew.test"), "new", true).getOrThrow())
        assertEquals(1, storage.writes)
        assertNull(storage.oldData)
        assertEquals("synthetic", store.get("old")!!.password)
        assertEquals(2, store.list().size)
    }
}
