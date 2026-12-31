package com.morsen.ts3xclient.protocol;

import java.util.Base64;

/** TS3 avatar paths use the 20-byte client UID. */
public final class TeamSpeakIdentity {
    private TeamSpeakIdentity() { }

    public static String avatarFileName(String serverUid) {
        byte[] uid;
        try { uid = Base64.getDecoder().decode(serverUid.trim()); }
        catch (IllegalArgumentException error) { throw new IllegalArgumentException("Invalid TeamSpeak client UID", error); }
        if (uid.length != 20)
            throw new IllegalArgumentException("Unsupported TeamSpeak UID length: " + uid.length);
        String alphabet = "abcdefghijklmnop";
        StringBuilder filename = new StringBuilder("avatar_");
        for (byte b : uid) {
            int value = b & 0xff;
            filename.append(alphabet.charAt(value >>> 4)).append(alphabet.charAt(value & 15));
        }
        return filename.toString();
    }

    /** ftdeletefile takes the virtual avatar path with the original Base64 UID. */
    public static String avatarDeletePath(String serverUid) {
        avatarFileName(serverUid); // Validate the identifier without altering it.
        return "/avatar_" + serverUid.trim();
    }
}
