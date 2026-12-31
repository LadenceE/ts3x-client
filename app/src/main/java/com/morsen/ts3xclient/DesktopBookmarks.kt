package com.morsen.ts3xclient

import com.morsen.ts3xclient.protocol.TeamSpeakServerAddress
import okhttp3.HttpUrl
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Collections

/** The parser retains only validated fields, never the source text or rejected lines. */
internal class DesktopBookmark(val name: String, val host: String, val port: Int)

internal class BookmarkBatch(
    val entries: List<DesktopBookmark>,
    val duplicateCount: Int,
    val invalidLines: List<Int>
)

internal data class BookmarkPreview(val added: Int, val bindable: Int, val existing: Int)
internal data class BookmarkImportResult(val added: Int, val bound: Int, val skipped: Int)

internal object DesktopBookmarks {
    const val MAX_BYTES = 64 * 1024
    const val MAX_ENTRIES = 200
    private const val SCHEME = "ts3server://"
    private const val TOO_LARGE = "文件或文本超过 64 KiB，请分批导入。"
    private val label = Regex("""[\p{L}\p{M}\p{Nd} ._(),，·（）【】\-]{1,64}""")
    private val dnsPart = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val dnsSuffix = Regex("[a-z]{2,63}|xn--[a-z0-9-]{1,59}")
    private val secretMarker = Regex(
        """(?i)\[identity\]|-----begin|private[ _-]?key|密码|私钥|(?:^|[\s,;:])(password|passwd|token|passphrase|identity|serverpassword|channelpassword)\s*[:= \t]"""
    )
    private val opaque = Regex("[A-Za-z0-9_+/=-]{48,}")
    private val portQuery = Regex("port=([0-9]{1,5})", RegexOption.IGNORE_CASE)

    /** The caller owns the stream. Read at most one byte beyond the limit. */
    fun read(input: InputStream): Result<BookmarkBatch> = try {
        val data = ByteArray(MAX_BYTES + 1)
        var length = 0
        while (length < data.size) {
            val count = input.read(data, length, data.size - length)
            if (count < 0) break
            check(count > 0)
            length += count
        }
        if (length > MAX_BYTES) reject(TOO_LARGE)
        else parse(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data, 0, length)).toString())
    } catch (_: Exception) {
        reject("无法读取收藏，请选择 UTF-8 纯文本。")
    }

    /** Reject credential-bearing files as a whole. Permit an unfinished ?port= while typing. */
    fun containsSecrets(text: String): Boolean = text.lineSequence().any { line ->
        val raw = line.trim(' ')
        val address = raw.substringAfter('\t').trim(' ')
        val beforeQuery = raw.substringBefore('?')
        val query = address.substringAfter('?', "")
        val allowedPort = address.startsWith(SCHEME, true) && '?' !in raw.substringBefore('\t', "") &&
            ("port=".startsWith(query, true) || portQuery.matches(query))
        raw.count { it == '\t' } > 1 || raw.any { it in "@%&#;" } ||
            '=' in beforeQuery || secretMarker.containsMatchIn(raw) || opaque.containsMatchIn(raw) ||
            ('?' in raw && !allowedPort)
    }

    fun parse(text: String): Result<BookmarkBatch> {
        if (text.length > MAX_BYTES || text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            return reject(TOO_LARGE)
        }
        val content = text.removePrefix("\uFEFF")
        if (containsSecrets(content)) return reject("请移除密码、身份文件和额外参数，仅保留显示名、地址与端口。")
        val unique = linkedMapOf<Pair<String, Int>, DesktopBookmark>()
        val invalid = mutableListOf<Int>()
        var duplicates = 0
        var count = 0
        for ((index, line) in content.lineSequence().withIndex()) {
            if (line.isBlank()) continue
            if (++count > MAX_ENTRIES) return reject("一次最多导入 200 条，请分批导入。")
            val entry = parseLine(line)
            when {
                entry == null -> invalid.add(index + 1)
                unique.putIfAbsent(entry.host to entry.port, entry) != null -> duplicates++
            }
        }
        if (unique.isEmpty()) return reject("没有可导入的地址，请填写完整域名、IP 地址或 TS3 链接。")
        return Result.success(BookmarkBatch(
            Collections.unmodifiableList(unique.values.toList()), duplicates, Collections.unmodifiableList(invalid)
        ))
    }

    private fun reject(message: String): Result<BookmarkBatch> =
        Result.failure(IllegalArgumentException(message))

    private fun parseLine(line: String): DesktopBookmark? {
        if (line.length > 512) return null
        val name = line.substringBefore('\t', "").trim(' ')
        if ('\t' in line && !label.matches(name)) return null
        val address = line.substringAfter('\t').trim(' ')
        if (address.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = address.startsWith(SCHEME, true)
        val location = if (uri) address.substring(SCHEME.length) else address
        val endpoint = if (uri) location.substringBefore('?').removeSuffix("/") else location
        val queryPort = if ('?' in location) {
            portQuery.matchEntire(location.substringAfter('?'))?.groupValues?.get(1) ?: return null
        } else null
        val parsed = try {
            TeamSpeakServerAddress.parse(endpoint, queryPort ?: "9987")
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (queryPort != null && parsed.hasExplicitPort()) return null
        val host = canonicalHost(parsed.host) ?: return null
        return DesktopBookmark(name, host, parsed.port)
    }

    /** OkHttp normalizes IDNs and IPv6 literals locally. Never resolve a pasted token via DNS. */
    private fun canonicalHost(raw: String): String? {
        if (raw.isEmpty() || raw.length > 253 || '%' in raw) return null
        val host = try {
            HttpUrl.Builder().scheme("https").host(raw.removeSuffix(".")).build().host
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (host.length > 253) return null
        if (':' in host || host == "localhost") return host
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { field ->
                field.toIntOrNull()?.let { it in 0..255 && it.toString() == field } == true
            }) return host
        // A single bare word could be a password, nickname or private token.
        if (parts.size < 2 || !dnsSuffix.matches(parts.last()) || !parts.all(dnsPart::matches)) return null
        return host
    }

    internal class Plan(val additions: List<DesktopBookmark>, val bindableIndices: List<Int>)

    internal fun plan(batch: BookmarkBatch, existing: List<SavedServerProfile>): Plan {
        val byAddress = existing.indices.groupBy {
            val row = existing[it]
            canonicalHost(row.host) to row.port
        }
        val additions = mutableListOf<DesktopBookmark>()
        val bindable = mutableListOf<Int>()
        for (entry in batch.entries) {
            val matches = byAddress[entry.host to entry.port]
            if (matches == null) additions.add(entry)
            else if (matches.size == 1 && existing[matches.first()].identityUid.isEmpty()) {
                bindable.add(matches.first())
            }
        }
        return Plan(additions, bindable)
    }

    fun preview(batch: BookmarkBatch, existing: List<SavedServerProfile>): BookmarkPreview {
        val plan = plan(batch, existing)
        return BookmarkPreview(plan.additions.size, plan.bindableIndices.size, batch.entries.size - plan.additions.size)
    }
}
