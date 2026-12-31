package com.github.manevolent.ts3j.protocol.socket.client;

import java.io.IOException;
import java.util.Locale;

/** An explicit server refusal. Never retain or log arbitrary text from the wire. */
public final class HandshakeRejectedException extends IOException {
    public enum Reason { PASSWORD, IDENTITY, VERSION, FULL, BANNED, NICKNAME, THROTTLED, PERMISSION, OTHER }

    private final Reason reason;

    public HandshakeRejectedException(String message) {
        this(classify(message == null ? "" : message.toLowerCase(Locale.ROOT)));
    }

    private HandshakeRejectedException(Reason reason) {
        super("Handshake rejected: " + reason.name());
        this.reason = reason;
    }

    public Reason getReason() { return reason; }

    private static Reason classify(String text) {
        if (text.contains("invalid server password") || text.contains("incorrect server password"))
            return Reason.PASSWORD;
        if (text.contains("could not validate client identity") || text.contains("invalid client identity")
                || text.contains("identity security level")) return Reason.IDENTITY;
        if (text.contains("client version is too old") || text.contains("client version too old"))
            return Reason.VERSION;
        if (text.contains("server is full") || text.contains("server maxclients reached")
                || text.contains("server maximum clients reached")) return Reason.FULL;
        if (text.contains("banned")) return Reason.BANNED;
        if (text.contains("nickname") || text.contains("invalid client name")) return Reason.NICKNAME;
        if (text.contains("flood") || text.contains("too many connections")) return Reason.THROTTLED;
        if (text.contains("insufficient") && text.contains("permission")) return Reason.PERMISSION;
        return Reason.OTHER;
    }
}
