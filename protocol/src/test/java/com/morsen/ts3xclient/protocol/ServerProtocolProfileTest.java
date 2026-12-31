package com.morsen.ts3xclient.protocol;

import org.junit.Test;
import java.util.Map;
import static org.junit.Assert.*;

public class ServerProtocolProfileTest {
    @Test public void identifiesServerWithoutUsingTheConnectingClientsVersion() {
        ServerProtocolProfile profile = ServerProtocolProfile.unknown().mergeServerProperties(Map.of(
                "virtualserver_version", "3.13.7 [Build: 1655727713]",
                "virtualserver_platform", "Linux", "client_version", "custom"));
        assertEquals(ServerProtocolProfile.Generation.TS3, profile.getGeneration());
        assertEquals("Linux", profile.getPlatform());
        assertEquals("3.13.7 [Build: 1655727713]", profile.getVersion());
    }

    @Test public void clientVersionsDoNotImpersonateAServerVersion() {
        ServerProtocolProfile profile = ServerProtocolProfile.unknown().mergeServerProperties(Map.of(
                "client_version", "3.5.6", "version", "3.13.7"));
        assertEquals(ServerProtocolProfile.Generation.UNKNOWN, profile.getGeneration());
    }

    @Test public void incrementalUpdatesRetainServerFactsAndUseAnnouncedGroupIds() {
        ServerProtocolProfile profile = ServerProtocolProfile.unknown().mergeServerProperties(Map.of(
                "virtualserver_version", "3.13.7",
                "virtualserver_default_channel_group", "4294967296",
                "virtualserver_default_server_group", "314"));
        profile = profile.mergeServerProperties(Map.of("virtualserver_clientsonline", "2"));
        assertEquals(ServerProtocolProfile.Generation.TS3, profile.getGeneration());
        assertEquals(4294967296L, profile.getDefaultChannelGroupId());
        assertEquals(314, profile.getDefaultServerGroupId());
        assertEquals(314, profile.mergeServerProperties(Map.of(
                "virtualserver_default_server_group", "-1")).getDefaultServerGroupId());
    }

    @Test public void unrecognizedServersStayUnrecognizedAndKeepTheirVersionText() {
        for (String version : new String[]{"", "custom", "7.0.0", "build 3.13.7", "myserver 3.13.7"}) {
            ServerProtocolProfile profile = ServerProtocolProfile.unknown()
                    .mergeVersionResponse(Map.of("version", version));
            assertEquals(ServerProtocolProfile.Generation.UNKNOWN, profile.getGeneration());
            assertEquals(version, profile.getVersion());
        }
    }

    @Test public void explicitVersionResponseIsAValidFallbackButNotASessionCache() {
        ServerProtocolProfile profile = ServerProtocolProfile.unknown()
                .mergeVersionResponse(Map.of("version", "TeamSpeak Server 3.13.7", "platform", "Linux"));
        assertEquals(ServerProtocolProfile.Generation.TS3, profile.getGeneration());
        assertEquals(ServerProtocolProfile.Generation.UNKNOWN, ServerProtocolProfile.unknown().getGeneration());
        assertEquals(0, ServerProtocolProfile.unknown().getDefaultChannelGroupId());
        assertEquals(profile.getVersion(), profile.mergeServerProperties(Map.of(
                "virtualserver_version", "null", "virtualserver_default_channel_group", "-1")).getVersion());
    }
}
