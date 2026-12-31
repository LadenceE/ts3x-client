package com.github.manevolent.ts3j;

import com.github.manevolent.ts3j.protocol.Packet;
import com.github.manevolent.ts3j.protocol.ProtocolRole;
import com.github.manevolent.ts3j.protocol.client.ClientConnectionState;
import com.github.manevolent.ts3j.protocol.packet.PacketBody;
import com.github.manevolent.ts3j.protocol.packet.PacketBody2Command;
import com.github.manevolent.ts3j.protocol.socket.client.HandshakeRejectedException;
import com.github.manevolent.ts3j.protocol.socket.client.LocalTeamspeakClientSocket;
import org.junit.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.*;

import static org.junit.Assert.*;

public class HandshakeRejectionTest {
    /** Exercise the real connect waiter and packet handlers without sending any packets. */
    public static final class SocketFixture extends LocalTeamspeakClientSocket {
        final CountDownLatch ready = new CountDownLatch(1);
        @Override protected void start() { }
        @Override public void writePacket(PacketBody packet) { }
        @Override public void setState(ClientConnectionState state) throws IOException, TimeoutException {
            super.setState(state);
            if (state == ClientConnectionState.CONNECTING) ready.countDown();
        }
    }

    @Test public void initialRejectionStopsConnectWithoutWaitingForTimeout() throws Exception {
        assertRejection(false, "invalid\\sserver\\spassword", HandshakeRejectedException.Reason.PASSWORD);
    }

    @Test public void lateRejectionStopsConnectWithMultipleCandidates() throws Exception {
        assertRejection(true, "invalid\\sclient\\sidentity", HandshakeRejectedException.Reason.IDENTITY);
    }

    private void assertRejection(boolean late, String message, HandshakeRejectedException.Reason reason)
            throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        InetSocketAddress local = new InetSocketAddress("127.0.0.1", 9987);
        try (SocketFixture socket = new SocketFixture()) {
            Future<HandshakeRejectedException> result = worker.submit(() ->
                    assertThrows(HandshakeRejectedException.class,
                            () -> socket.connect(local, null, 10_000, late ? 2_500 : 10_000)));
            assertTrue(socket.ready.await(2, TimeUnit.SECONDS));
            if (late) socket.setState(ClientConnectionState.RETRIEVING_DATA);
            Packet packet = new Packet(ProtocolRole.SERVER);
            packet.setBody(new PacketBody2Command(ProtocolRole.SERVER, "error msg=" + message + "\\ssentinel"));
            socket.getHandler().handlePacket(packet);
            HandshakeRejectedException failure = result.get(2, TimeUnit.SECONDS);
            assertEquals(reason, failure.getReason());
            assertFalse(failure.toString().contains("sentinel"));
            assertFalse(socket.wasLastConnectUnanswered());
            assertEquals(ClientConnectionState.DISCONNECTED, socket.getState());
            // The next unanswered attempt must not inherit this refusal.
            assertThrows(TimeoutException.class, () -> socket.connect(local, null, 50));
            assertTrue(socket.wasLastConnectUnanswered());
        } finally {
            worker.shutdownNow();
        }
    }
}
