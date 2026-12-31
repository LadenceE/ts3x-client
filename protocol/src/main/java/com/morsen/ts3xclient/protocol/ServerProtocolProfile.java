package com.morsen.ts3xclient.protocol;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable, session-local facts announced by the server, never by other clients. */
public final class ServerProtocolProfile {
    public enum Generation { UNKNOWN, TS3 }

    private static final Pattern VERSION = Pattern.compile(
            "^(?:(?:TeamSpeak|TS)\\s*(?:Server\\s*)?)?(\\d+)\\.\\d+(?:\\.\\d+)?(?:[-+\\s\\[].*)?$",
            Pattern.CASE_INSENSITIVE);

    private final String version;
    private final String platform;
    private final Generation generation;
    private final long defaultChannelGroupId;
    private final long defaultServerGroupId;

    private ServerProtocolProfile(String version, String platform, long channelGroup,
                                  long serverGroup) {
        this.version = version;
        this.platform = platform;
        Matcher matcher = VERSION.matcher(version);
        String major = matcher.matches() ? matcher.group(1) : "";
        this.generation = "3".equals(major) ? Generation.TS3 : Generation.UNKNOWN;
        this.defaultChannelGroupId = channelGroup;
        this.defaultServerGroupId = serverGroup;
    }

    public static ServerProtocolProfile unknown() {
        return new ServerProtocolProfile("", "", 0, 0);
    }

    /** Only virtualserver_* keys are accepted here; client_version is never evidence. */
    public ServerProtocolProfile mergeServerProperties(Map<String, ?> properties) {
        return new ServerProtocolProfile(
                nonEmpty(string(properties, "virtualserver_version"), version),
                nonEmpty(string(properties, "virtualserver_platform"), platform),
                positiveId(properties.get("virtualserver_default_channel_group"), defaultChannelGroupId),
                positiveId(properties.get("virtualserver_default_server_group"), defaultServerGroupId));
    }

    /** The explicit full-client `version` response is a fallback when initserver omits it. */
    public ServerProtocolProfile mergeVersionResponse(Map<String, ?> response) {
        return new ServerProtocolProfile(nonEmpty(string(response, "version"), version),
                nonEmpty(string(response, "platform"), platform), defaultChannelGroupId,
                defaultServerGroupId);
    }

    private static String string(Map<String, ?> map, String key) {
        Object value = map.get(key);
        return value == null ? null : value.toString().trim();
    }

    private static String nonEmpty(String value, String fallback) {
        return value == null || value.isEmpty() || "null".equalsIgnoreCase(value) ? fallback : value;
    }

    private static long positiveId(Object value, long fallback) {
        try {
            long id = Long.parseLong(String.valueOf(value));
            return id > 0 ? id : fallback;
        } catch (NumberFormatException ignored) { return fallback; }
    }

    public String getVersion() { return version; }
    public String getPlatform() { return platform; }
    public Generation getGeneration() { return generation; }
    public long getDefaultChannelGroupId() { return defaultChannelGroupId; }
    public long getDefaultServerGroupId() { return defaultServerGroupId; }

    @Override public String toString() {
        return generation + " version=" + (version.isEmpty() ? "unknown" : version)
                + " platform=" + platform
                + " defaultChannelGroup=" + defaultChannelGroupId
                + " defaultServerGroup=" + defaultServerGroupId;
    }
}
