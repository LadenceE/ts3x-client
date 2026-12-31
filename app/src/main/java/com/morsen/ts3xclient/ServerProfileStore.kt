package com.morsen.ts3xclient

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedServerProfile(
    val id: String = UUID.randomUUID().toString(),
    /**
     * Optional user override. If non-empty, it always wins over the name
     * reported by the TeamSpeak server.
     */
    val name: String = "",
    /**
     * Cached server-reported VIRTUALSERVER_NAME.
     */
    val serverName: String = "",
    val host: String,
    val port: Int = 9987,
    val password: String = "",
    val monitorEnabled: Boolean = false,
    val monitoredChannelIds: Set<Long> = emptySet(),
    val identityUid: String = "",
    val lastChannelId: Long? = null
) {
    override fun toString(): String = "SavedServerProfile(id=$id)"

    val displayName: String
        get() = name.trim().ifBlank {
            serverName.trim().ifBlank { host }
        }

    fun monitorDescription(intervalMinutes: Int): String {
        if (!monitorEnabled) {
            return "Online monitoring disabled"
        }

        val period = formatMonitorPeriod(intervalMinutes)

        val channels = if (monitoredChannelIds.isEmpty()) {
            "all channels"
        } else {
            monitoredChannelIds
                .sorted()
                .joinToString(", ")
        }

        return "Check Online every $period: $channels"
    }

    private fun formatMonitorPeriod(minutes: Int): String =
        when (minutes) {
            1 -> "1 min"
            in 2..59 -> "$minutes min"
            60 -> "1 hour"
            120 -> "2 hours"
            300 -> "5 hours"
            720 -> "12 hours"
            else -> if (minutes % 60 == 0) {
                "${minutes / 60} hours"
            } else {
                "$minutes min"
            }
        }
}

class ServerProfileStore internal constructor(private val storage: CredentialStorage) {
    constructor(context: Context) : this(
        EncryptedPreferences(context, "teamspeak_saved_servers", LEGACY_PROFILES)
    )

    @Volatile var lastError: String? = null
        private set

    fun list(): List<SavedServerProfile> = synchronized(lock) {
        try {
            load().also { lastError = null }
        } catch (_: Exception) {
            lastError = READ_FAILED
            emptyList()
        }
    }

    fun get(id: String): SavedServerProfile? = list().firstOrNull { it.id == id }

    fun upsert(profile: SavedServerProfile): Boolean = edit { items ->
        val index = items.indexOfFirst { it.id == profile.id }
        if (index >= 0) items[index] = profile else items.add(profile)
    }

    /** Recompute matches under the store lock, since profiles can change after preview. */
    internal fun importBookmarks(
        batch: BookmarkBatch,
        identityUid: String,
        bindExisting: Boolean = false
    ): Result<BookmarkImportResult> = synchronized(lock) {
        var added = 0
        var bound = 0
        val saved = edit { items ->
            val plan = DesktopBookmarks.plan(batch, items)
            if (bindExisting && identityUid.isNotBlank()) {
                for (index in plan.bindableIndices) {
                    items[index] = items[index].copy(identityUid = identityUid)
                    bound++
                }
            }
            for (entry in plan.additions) {
                items.add(SavedServerProfile(
                    name = entry.name,
                    host = entry.host,
                    port = entry.port,
                    identityUid = identityUid
                ))
                added++
            }
        }
        if (saved) Result.success(BookmarkImportResult(added, bound, batch.entries.size - added - bound))
        else Result.failure(IllegalStateException(lastError ?: "无法保存收藏。"))
    }

    fun updateServerName(id: String, serverName: String): Boolean =
        update(id) { if (serverName.isBlank()) it else it.copy(serverName = serverName.trim()) }

    fun rememberIdentity(id: String, uid: String): Boolean =
        update(id) { if (uid.isBlank()) it else it.copy(identityUid = uid) }

    fun rememberChannel(id: String, channelId: Long): Boolean =
        update(id) { if (channelId <= 0) it else it.copy(lastChannelId = channelId) }

    fun reorder(orderedIds: List<String>): Boolean = edit { items ->
        val priorities = orderedIds.withIndex().associate { it.value to it.index }
        items.sortBy { priorities[it.id] ?: Int.MAX_VALUE }
    }

    fun delete(id: String): Boolean = edit { items -> items.removeAll { it.id == id } }

    private fun update(id: String, change: (SavedServerProfile) -> SavedServerProfile): Boolean =
        edit { items ->
            val index = items.indexOfFirst { it.id == id }
            if (index >= 0) items[index] = change(items[index])
        }

    private fun edit(change: (MutableList<SavedServerProfile>) -> Unit): Boolean = synchronized(lock) {
        // Never turn a failed read into a successful replacement with an empty list.
        val current = try {
            // Fold any pending legacy migration into the same encrypted write.
            load(migrateOnRead = false)
        } catch (_: Exception) {
            lastError = READ_FAILED
            return@synchronized false
        }
        try {
            val items = current.toMutableList()
            change(items)
            if (items != current) save(items)
            lastError = null
            true
        } catch (_: Exception) {
            lastError = "无法保存收藏，请解锁设备并检查存储空间。"
            false
        }
    }

    private fun load(migrateOnRead: Boolean = true): List<SavedServerProfile> {
        val encrypted = storage.read()
        val raw = encrypted ?: storage.legacy(LEGACY_PROFILES) ?: return emptyList()
        val array = JSONArray(raw)
        val items = List(array.length()) { i ->
            val obj = array.getJSONObject(i)
            val channels = obj.optJSONArray("monitorChannels")
            val ids = buildSet<Long> {
                if (channels != null) for (j in 0 until channels.length()) {
                    val channelId = channels.optLong(j)
                    if (channelId > 0L) add(channelId)
                }
            }
            val host = obj.getString("host").trim()
            check(host.isNotEmpty())
            SavedServerProfile(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = obj.optString("nameOverride"),
                serverName = obj.optString("serverName").ifBlank { obj.optString("name") },
                host = host,
                port = obj.optInt("port", 9987),
                password = obj.optString("password"),
                monitorEnabled = obj.optBoolean("monitorEnabled", false),
                monitoredChannelIds = ids,
                identityUid = obj.optString("identityUid"),
                lastChannelId = obj.optLong("lastChannelId").takeIf { it > 0L }
            )
        }
        if (encrypted == null && migrateOnRead) save(items)
        return items
    }

    private fun save(items: List<SavedServerProfile>) {
        val array = JSONArray()
        items.forEach { profile ->
            array.put(JSONObject().apply {
                put("id", profile.id)
                put("nameOverride", profile.name)
                put("serverName", profile.serverName)
                put("host", profile.host)
                put("port", profile.port)
                put("password", profile.password)
                put("monitorEnabled", profile.monitorEnabled)
                put("monitorChannels", JSONArray(profile.monitoredChannelIds.sorted()))
                put("identityUid", profile.identityUid)
                profile.lastChannelId?.let { put("lastChannelId", it) }
            })
        }
        storage.write(array.toString())
    }

    private companion object {
        // Monitoring and the activity may access the same profiles simultaneously.
        val lock = Any()
        const val LEGACY_PROFILES = "profiles_json"
        const val READ_FAILED = "无法读取收藏，已保留原数据。请解锁设备并检查存储空间。"
    }
}
