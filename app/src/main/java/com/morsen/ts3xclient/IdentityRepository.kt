package com.morsen.ts3xclient

import android.content.Context
import com.github.manevolent.ts3j.identity.LocalIdentity
import java.io.StringWriter
import java.util.Properties

/** The default and previous selections point to saved identities, never to copies. */
internal class IdentityRepository(private val storage: CredentialStorage) {
    constructor(context: Context) : this(
        EncryptedPreferences(context, "ts3j_identity", LEGACY_CURRENT, LEGACY_BACKUP)
    )

    class Entry(val identity: LocalIdentity, val exported: String) {
        val uid: String = identity.uid.toBase64()
        fun info(hasBackup: Boolean) = IdentityInfo(
            saved = true,
            clientUid = uid,
            publicKey = identity.publicKeyString,
            securityLevel = identity.securityLevel,
            backupAvailable = hasBackup
        )
    }

    private class Book(
        var selected: String = "",
        var previous: String = "",
        val exports: MutableMap<String, String> = linkedMapOf()
    ) {
        fun get(uid: String): Entry {
            val exported = exports[uid] ?: error(MISSING)
            return sanitized(READ_FAILED) {
                Entry(parse(exported), exported).also { check(it.uid == uid) }
            }
        }

        fun select(entry: Entry) {
            if (selected != entry.uid) previous = selected
            exports[entry.uid] = entry.exported
            selected = entry.uid
        }

        fun encode(): String {
            val output = StringWriter()
            Properties().apply {
                setProperty("selected", selected)
                setProperty("previous", previous)
                exports.forEach { (uid, exported) -> setProperty("identity.$uid", exported) }
            }.store(output, null)
            return output.toString()
        }
    }

    private fun load(): Book {
        val stored = sanitized(READ_FAILED) { storage.read() }
        if (stored != null) return sanitized(READ_FAILED) {
            val data = Properties().apply { load(stored.reader()) }
            Book(
                selected = data.getProperty("selected").orEmpty(),
                previous = data.getProperty("previous").orEmpty()
            ).apply {
                data.stringPropertyNames().filter { it.startsWith("identity.") }.sorted().forEach {
                    exports[it.removePrefix("identity.")] = data.getProperty(it)
                }
                check(selected.isNotBlank() && selected in exports)
                check(previous.isEmpty() || previous in exports)
            }
        }

        // Migrate both upstream values in one commit, retaining their exact exports
        // because chat histories in v0.12.0 are keyed by the exported text.
        val migrated = sanitized(READ_FAILED) {
            val book = Book()
            for (key in listOf(LEGACY_BACKUP, LEGACY_CURRENT)) {
                val value = storage.legacy(key) ?: continue
                book.select(Entry(parse(value), value))
            }
            book
        }
        if (migrated.selected.isNotEmpty()) save(migrated)
        return migrated
    }

    private fun save(book: Book) = sanitized(WRITE_FAILED) { storage.write(book.encode()) }

    fun uids(): List<String> = synchronized(lock) { load().exports.keys.toList() }

    fun defaultUid(): String = synchronized(lock) { load().selected }

    fun export(uid: String = ""): String? = synchronized(lock) {
        val book = load()
        val requested = uid.ifEmpty { book.selected }
        if (requested.isEmpty()) null else book.get(requested).exported
    }

    fun info(uid: String = ""): IdentityInfo = synchronized(lock) {
        val book = load()
        val requested = uid.ifEmpty { book.selected }
        if (requested.isEmpty()) IdentityInfo(saved = false)
        else book.get(requested).info(book.previous.isNotEmpty())
    }

    /** An explicit binding must never be replaced by a fresh or default identity. */
    fun forConnection(uid: String): Entry = synchronized(lock) {
        val book = load()
        val requested = uid.ifEmpty { book.selected }
        if (requested.isNotEmpty()) return@synchronized book.get(requested)
        val first = generate(10)
        book.select(first)
        save(book)
        first
    }

    fun select(uid: String): IdentityInfo = synchronized(lock) {
        val book = load()
        changeDefault(book, book.get(uid))
    }

    fun restore(): IdentityInfo = synchronized(lock) {
        val book = load()
        check(book.previous.isNotEmpty()) { "No identity backup is available" }
        changeDefault(book, book.get(book.previous))
    }

    fun importIdentity(text: String): IdentityInfo {
        val entry = sanitized("Invalid TeamSpeak identity. Select an exported TS3 identity INI file.") {
            require(text.length in 1..65536)
            canonical(parse(text.removePrefix("\uFEFF").trim()))
        }
        return synchronized(lock) { changeDefault(load(), entry) }
    }

    fun generateIdentity(level: Int): IdentityInfo {
        val entry = generate(level)
        return synchronized(lock) { changeDefault(load(), entry) }
    }

    private fun changeDefault(book: Book, entry: Entry): IdentityInfo {
        book.select(entry)
        save(book)
        return entry.info(book.previous.isNotEmpty())
    }

    private fun generate(level: Int): Entry = sanitized("Cannot create a TeamSpeak identity.") {
        canonical(LocalIdentity.generateNew(level.coerceIn(0, 30)))
    }

    private fun canonical(identity: LocalIdentity): Entry {
        val exported = identity.export()
        val entry = Entry(parse(exported), exported)
        check(entry.uid == identity.uid.toBase64())
        return entry
    }

    private companion object {
        // UI and background jobs each construct their own backend.
        val lock = Any()
        const val LEGACY_CURRENT = "identity_export"
        const val LEGACY_BACKUP = "identity_export_backup"
        const val MISSING = "Saved identity unavailable. Import it again or choose another identity for this server."
        const val READ_FAILED = "Cannot read saved identities. Check device storage and unlock the device."
        const val WRITE_FAILED = "Cannot save identity. Check device storage and unlock the device."

        fun parse(exported: String): LocalIdentity =
            exported.byteInputStream(Charsets.UTF_8).use { LocalIdentity.read(it) }

        // INI parsers may echo input verbatim in exception text. Do not pass
        // those messages, or the original cause chain, to UI or diagnostics.
        inline fun <T> sanitized(message: String, block: () -> T): T =
            try { block() } catch (_: Exception) { error(message) }
    }
}
