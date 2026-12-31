package com.morsen.ts3xclient

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Accept desktop INI exports without reading an arbitrarily large document into memory. */
internal const val IDENTITY_LIMIT = 64 * 1024

internal fun readIdentityDocument(stream: InputStream): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        val count = stream.read(buffer)
        if (count == -1) break
        require(count > 0 && out.size() + count <= IDENTITY_LIMIT)
        out.write(buffer, 0, count)
    }
    return out.toString("UTF-8").removePrefix("\uFEFF").trim().also { require(it.isNotEmpty()) }
}

internal fun rememberedChannelForEdit(
    previous: SavedServerProfile?, host: String, port: Int, identityUid: String
): Long? = previous?.takeIf {
    it.host.equals(host, ignoreCase = true) && it.port == port && it.identityUid == identityUid
}?.lastChannelId
