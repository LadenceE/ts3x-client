package com.morsen.ts3xclient

import com.github.manevolent.ts3j.identity.LocalIdentity
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ephemeral JVM keys and identities only. Android Keystore still needs on-device testing. */
class SavedCredentialsTest {
    private class ScratchStorage : CredentialStorage {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var encrypted: String? = null
        val legacyData = mutableMapOf<String, String>()
        var rejectWrites = false

        override fun read() = encrypted?.let { CredentialCipher.open(key, "test", it) }
        override fun legacy(key: String) = legacyData[key]
        override fun write(value: String) {
            check(!rejectWrites)
            encrypted = CredentialCipher.seal(key, "test", value)
            legacyData.clear()
        }
    }

    @Test fun credentialRecordsAreRandomizedAndBoundToTheirStore() {
        val db = ScratchStorage()
        db.write("synthetic-data")
        val first = db.encrypted!!
        db.write("synthetic-data")
        assertTrue(first != db.encrypted)
        assertEquals("synthetic-data", db.read())
        assertThrows(java.security.GeneralSecurityException::class.java) {
            CredentialCipher.open(db.key, "another-store", first)
        }
    }

    @Test fun desktopIniImportAndSeparateIdentitiesSurviveRestart() {
        val db = ScratchStorage()
        val identities = IdentityRepository(db)
        val temporary = LocalIdentity.generateNew(1)
        val imported = identities.importIdentity("\uFEFF" + temporary.export())
        val uid = temporary.uid.toBase64()
        assertEquals(uid, imported.clientUid)
        assertFalse(imported.backupAvailable)
        val independent = identities.generateIdentity(1).clientUid
        assertTrue(uid != independent)
        val restarted = IdentityRepository(db)
        assertEquals(setOf(uid, independent), restarted.uids().toSet())
        assertEquals(independent, restarted.defaultUid())
        assertEquals(uid, restarted.forConnection(uid).uid)
        assertEquals(independent, restarted.forConnection("").uid)
        assertEquals(uid, restarted.restore().clientUid)
        assertEquals(independent, restarted.select(independent).clientUid)
        val exported = restarted.export(uid)!!
        assertEquals(uid, LocalIdentity.read(exported.byteInputStream()).uid.toBase64())
        assertFalse(db.encrypted!!.contains(exported))
    }

    @Test fun missingBindingNeverUsesOrCreatesAnotherIdentity() {
        val db = ScratchStorage()
        val identities = IdentityRepository(db)
        assertThrows(IllegalStateException::class.java) { identities.forConnection("lost") }
        assertNull(db.encrypted)
        val first = identities.forConnection("").uid
        assertThrows(IllegalStateException::class.java) { identities.forConnection("lost") }
        assertEquals(first, IdentityRepository(db).forConnection("").uid)
        assertEquals(listOf(first), identities.uids())
    }

    @Test fun invalidIdentityAndUnsavedEditsLeaveTheStoredDataUntouched() {
        val db = ScratchStorage()
        val identities = IdentityRepository(db)
        val current = identities.generateIdentity(1).clientUid
        val before = db.encrypted
        val invalid = "not-an-identity-do-not-echo"
        val error = assertThrows(IllegalStateException::class.java) { identities.importIdentity(invalid) }
        assertFalse(error.message.orEmpty().contains(invalid))
        assertNull(error.cause)
        db.rejectWrites = true
        assertThrows(IllegalStateException::class.java) { identities.generateIdentity(1) }
        assertTrue(before == db.encrypted)
        assertEquals(current, identities.defaultUid())
    }

    @Test fun legacyCurrentAndBackupAreMigratedTogetherWithoutRewritingTheirExports() {
        val db = ScratchStorage()
        val initial = LocalIdentity.generateNew(1)
        val previous = LocalIdentity.generateNew(1)
        val original = initial.export()
        db.legacyData["identity_export"] = original
        db.legacyData["identity_export_backup"] = previous.export()
        db.rejectWrites = true
        assertThrows(IllegalStateException::class.java) { IdentityRepository(db).info() }
        assertEquals(2, db.legacyData.size)
        db.rejectWrites = false
        val identities = IdentityRepository(db)
        assertEquals(initial.uid.toBase64(), identities.defaultUid())
        assertTrue(db.legacyData.isEmpty())
        assertTrue(original == identities.export())
        assertEquals(previous.uid.toBase64(), IdentityRepository(db).restore().clientUid)
    }

    @Test fun savedServersKeepSeparateBindingsPasswordsAndChannels() {
        val db = ScratchStorage()
        val profiles = ServerProfileStore(db)
        val bookmark = SavedServerProfile(id = "a", host = "a.test", password = "synthetic-test-value")
        assertTrue(profiles.upsert(bookmark))
        assertTrue(profiles.upsert(SavedServerProfile(id = "b", host = "b.test")))
        assertTrue(profiles.rememberIdentity("a", "uidA"))
        assertTrue(profiles.rememberChannel("a", 91L))
        assertTrue(profiles.rememberIdentity("b", "uidB"))
        assertTrue(profiles.updateServerName("b", "B"))
        assertTrue(profiles.reorder(listOf("b", "a")))
        val restarted = ServerProfileStore(db)
        assertEquals(listOf("b", "a"), restarted.list().map { it.id })
        assertEquals("uidB", restarted.get("b")!!.identityUid)
        assertNull(restarted.get("b")!!.lastChannelId)
        assertEquals(bookmark.copy(identityUid = "uidA", lastChannelId = 91L), restarted.get("a"))
        assertFalse(db.encrypted!!.contains(bookmark.password))
        assertFalse(bookmark.toString().contains(bookmark.password))
        db.rejectWrites = true
        assertFalse(restarted.delete("b"))
        assertNotNull(restarted.lastError)
        assertEquals(2, ServerProfileStore(db).list().size)
    }

    @Test fun legacyProfilesKeepPasswordAndMonitoringOnMigration() {
        val db = ScratchStorage()
        db.legacyData["profiles_json"] = """
            [{"id":"test","host":"example.test","name":"server","password":"sample",
              "monitorEnabled":true,"monitorChannels":[3,5]}]
        """.trimIndent()
        val profile = ServerProfileStore(db).get("test")!!
        assertTrue(db.legacyData.isEmpty())
        assertEquals("sample", profile.password)
        assertTrue(profile.monitorEnabled)
        assertEquals(setOf(3L, 5L), profile.monitoredChannelIds)
        assertEquals("", profile.identityUid)
        assertEquals(profile, ServerProfileStore(db).get("test"))
    }

    @Test fun unreadableRecordsCannotBeOverwrittenByEmptyListOrAutomaticGeneration() {
        val db = ScratchStorage()
        db.encrypted = "truncated"
        val profiles = ServerProfileStore(db)
        assertTrue(profiles.list().isEmpty())
        assertNotNull(profiles.lastError)
        assertFalse(profiles.upsert(SavedServerProfile(host = "example.test")))
        assertThrows(IllegalStateException::class.java) { IdentityRepository(db).forConnection("") }
        assertEquals("truncated", db.encrypted)
    }
}
