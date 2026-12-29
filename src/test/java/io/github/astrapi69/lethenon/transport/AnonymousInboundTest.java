/*
 * The MIT License
 *
 * Copyright (C) 2015 Asterios Raptis
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
 * LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
 * OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package io.github.astrapi69.lethenon.transport;

import static io.github.astrapi69.lethenon.transport.Networks.addressBookOf;
import static io.github.astrapi69.lethenon.transport.Networks.await;
import static io.github.astrapi69.lethenon.transport.Networks.leftItsHandshakeWhileTheBookWasHeld;
import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static io.github.astrapi69.lethenon.transport.Networks.writersRunning;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;

/**
 * A node reached through its onion service (ADR 0004, step 3, #120): its peers there belong to the
 * anonymity zone, its onion address travels only inside the zone, and zone peers pass onion
 * addresses on among themselves
 */
class AnonymousInboundTest
{

	private static final PeerAddress ONION_A = PeerAddress
		.parse("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.onion:18484");

	private static final PeerAddress ONION_B = PeerAddress
		.parse("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.onion:18484");

	private final List<BlockBody> genesis = testGenesis(Bytes.of(new byte[] { 1 }));

	/**
	 * A node with an onion service, reached through the given SOCKS server and through every other
	 * one given
	 */
	private Node onionNode(final Socks5Server socks, final PeerAddress onion,
		final Socks5Server... alsoRoutedBy) throws IOException
	{
		Node node = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10);
		int port = node.listenAnonymously(onion, 0, 16);
		socks.route(onion.host(), onion.port(), port);
		for (Socks5Server other : alsoRoutedBy)
		{
			other.route(onion.host(), onion.port(), port);
		}
		return node;
	}

	@Test
	@DisplayName("a connection through the onion service is a zone peer on both ends")
	void aConnectionThroughTheOnionService_isAZonePeerOnBothEnds() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start();
			Node b = onionNode(socks, ONION_B);
			Node a = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10))
		{
			a.connectAll(List.of(ONION_B));

			await("zone peers on both ends",
				() -> a.anonymousPeers().size() == 1 && b.anonymousPeers().size() == 1);
			assertEquals(List.of(), a.peers());
			assertEquals(List.of(), b.peers(), "an onion connection is not a clearnet peer");
		}
	}

	@Test
	@DisplayName("the zone HELLO names the onion address, the clearnet HELLO never does")
	void theOnionAddress_travelsOnlyInTheZone() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start();
			Node b = onionNode(socks, ONION_B);
			Node a = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10))
		{
			a.connectAll(List.of(ONION_B));
			await("the zone peer", () -> a.anonymousPeers().size() == 1);

			Hello zone = a.anonymousPeers().getFirst();
			assertEquals(ONION_B.host(), zone.onionHost());
			assertEquals(ONION_B.port(), zone.listenPort());
			Hello clearnet = clearnetHelloOf(b);
			assertEquals("", clearnet.onionHost());
		}
	}

	@Test
	@DisplayName("a third node finds a second onion node through the first, inside the zone")
	void onionAddresses_arePassedOnInsideTheZone() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start();
			Node a = onionNode(socks, ONION_A);
			Node b = onionNode(socks, ONION_B);
			Node c = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10))
		{
			a.connectAll(List.of(ONION_B));
			await("a and b in the zone", () -> b.anonymousPeers().size() == 1);

			c.connectAll(List.of(ONION_B));

			await("c connected to a as well", () -> c.anonymousPeers().size() == 2);
			assertTrue(c.anonymousPeers().stream()
				.anyMatch(hello -> ONION_A.host().equals(hello.onionHost())));
		}
	}

	/**
	 * c's zone takes one connection and has it, to b, when b passes a's onion address on: peer
	 * exchange counts the zone's open connections and leaves the address in the book, rather than
	 * dialling it only to be refused for the zone's own limit
	 */
	@Test
	@DisplayName("a full anonymity zone does not dial the onion addresses it learns")
	void aFullZone_doesNotDialWhatItLearns() throws Exception
	{
		try (Socks5Server socks = Socks5Server.start();
			Node a = onionNode(socks, ONION_A);
			Node b = onionNode(socks, ONION_B);
			Node c = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 1))
		{
			a.connectAll(List.of(ONION_B));
			await("a and b in the zone", () -> b.anonymousPeers().size() == 1);

			c.connectAll(List.of(ONION_B));

			await("c heard of a from b", () -> c.anonymousHeardOf().contains(ONION_A));
			Thread.sleep(700L);
			assertEquals(1, c.anonymousPeers().size(), "c: " + c.refusals());
			assertTrue(c.refusals().stream().noneMatch(reason -> reason.contains(ONION_A.host())),
				"a's address was not dialled at all: " + c.refusals());
		}
	}

	/**
	 * The silent address is a real onion node for b and a, and a mute listener for c alone: b keeps
	 * it confirmed and passes it on for as long as the test runs. Up to 2026-11 b learnt it from a
	 * handshake that left at once, dialled it itself, and forgot it when its own handshake timed
	 * out: a c that asked b more than {@link Node#HANDSHAKE_MILLIS} later never heard of it, filled
	 * its slot with a, and the test failed with no refusal (run 41783361755)
	 */
	@Test
	@DisplayName("a learnt onion address that never says HELLO gives its zone slot back")
	void aSilentOnionAddress_givesItsZoneSlotBack() throws Exception
	{
		PeerAddress silentOnion = PeerAddress
			.parse("ssssssssssssssssssssssssssssssssssssssssssssssssssssssss.onion:18484");
		List<Socket> held = new java.util.concurrent.CopyOnWriteArrayList<>();
		try (Socks5Server socks = Socks5Server.start();
			Socks5Server routeOfC = Socks5Server.start();
			Node b = onionNode(socks, ONION_B, routeOfC);
			Node speaking = onionNode(socks, silentOnion);
			java.net.ServerSocket silent = new java.net.ServerSocket(0))
		{
			Thread.ofVirtual().start(() -> {
				while (!silent.isClosed())
				{
					try
					{
						held.add(silent.accept());
					}
					catch (IOException closed)
					{
						return;
					}
				}
			});
			routeOfC.route(silentOnion.host(), silentOnion.port(), silent.getLocalPort());
			speaking.connectAll(List.of(ONION_B));
			await("the silent address confirmed at b", () -> b.anonymousPeers().size() == 1);
			try (Node a = onionNode(socks, ONION_A, routeOfC);
				Node c = Node.on(genesis).anonymityZone(Outbound.through(routeOfC.address()), 2))
			{
				a.connectAll(List.of(ONION_B));
				await("a at b",
					() -> b.anonymousPeers().size() >= 2 && a.anonymousPeers().size() >= 1);

				c.connectAll(List.of(ONION_B));

				await("c dialled the silent onion address", () -> !held.isEmpty());
				long deadline = System.currentTimeMillis() + 2L * Node.HANDSHAKE_MILLIS + 5_000L;
				while (c.anonymousPeers().size() < 2 && System.currentTimeMillis() < deadline)
				{
					Thread.sleep(20L);
				}
				assertEquals(2, c.anonymousPeers().size(), "c: " + c.refusals());
				assertEquals(1,
					c.refusals().stream().filter(reason -> reason.contains("ended the handshake"))
						.count(),
					"the silent address waits after its handshake timed out, it is not dialled "
						+ "again: " + c.refusals());
				assertTrue(c.anonymousPeers().stream()
					.anyMatch(hello -> ONION_A.host().equals(hello.onionHost())));
			}
		}
		finally
		{
			for (Socket socket : held)
			{
				socket.close();
			}
		}
	}

	/**
	 * The same as for the clearnet (FailedDialTest): a learnt onion address whose connection
	 * through the proxy opens and closes before HELLO stays in the zone's handshakes until
	 * Node.serveAnonymously has recorded its failure (#296). The test holds c's zone address book
	 * while it closes the far end, which stops the connection's thread where it records the
	 * failure. Before, refillTheZone recorded it after the address had left its handshake, and it
	 * was neither busy nor waiting there
	 */
	@Test
	@DisplayName("an onion address whose handshake ends without HELLO stays in its handshake until its failure is recorded")
	void anOnionAddressWhoseHandshakeEndsWithoutHello_staysInItsHandshake_untilItsFailureIsRecorded()
		throws Exception
	{
		PeerAddress silentOnion = PeerAddress
			.parse("ssssssssssssssssssssssssssssssssssssssssssssssssssssssss.onion:18484");
		List<Socket> held = new java.util.concurrent.CopyOnWriteArrayList<>();
		try (Socks5Server socks = Socks5Server.start();
			Socks5Server routeOfC = Socks5Server.start();
			Node b = onionNode(socks, ONION_B, routeOfC);
			Node speaking = onionNode(socks, silentOnion);
			java.net.ServerSocket silent = new java.net.ServerSocket(0))
		{
			Thread.ofVirtual().start(() -> {
				while (!silent.isClosed())
				{
					try
					{
						held.add(silent.accept());
					}
					catch (IOException closed)
					{
						return;
					}
				}
			});
			routeOfC.route(silentOnion.host(), silentOnion.port(), silent.getLocalPort());
			speaking.connectAll(List.of(ONION_B));
			await("the silent address confirmed at b", () -> b.anonymousPeers().size() == 1);
			try (Node c = Node.on(genesis).anonymityZone(Outbound.through(routeOfC.address()), 2))
			{
				c.connectAll(List.of(ONION_B));
				await(
					() -> "c in its handshake with the silent onion address; refusals "
						+ c.refusals(),
					() -> !held.isEmpty() && c.anonymousHandshaking().contains(silentOnion));

				Optional<List<PeerAddress>> waitingWhenItLeft = leftItsHandshakeWhileTheBookWasHeld(
					addressBookOf(c, true), held.get(0), silentOnion, c::anonymousHandshaking,
					c::anonymousWaitingAddresses);

				await(
					() -> "the failure recorded; waiting " + c.anonymousWaitingAddresses()
						+ ", refusals " + c.refusals(),
					() -> !c.anonymousHandshaking().contains(silentOnion)
						&& c.anonymousWaitingAddresses().contains(silentOnion));
				assertEquals(Optional.empty(), waitingWhenItLeft,
					"what was waiting when the silent onion address left its handshake");
			}
		}
		finally
		{
			for (Socket socket : held)
			{
				socket.close();
			}
		}
	}

	/**
	 * A node that does not discover peers stays with its zone peers as well: it hears of the onion
	 * addresses they pass on and dials none of them, whichever of the two it is told first. Up to
	 * 2026-11 the flag reached the clearnet only
	 */
	@ParameterizedTest(name = "discovery switched off {argumentSetName}")
	@MethodSource("bothOrders")
	void aNodeThatDoesNotDiscover_dialsNoLearntOnionAddress(final boolean beforeTheZone)
		throws Exception
	{
		try (Socks5Server socks = Socks5Server.start();
			Socks5Server routeOfC = Socks5Server.start();
			Node a = onionNode(socks, ONION_A, routeOfC);
			Node b = onionNode(socks, ONION_B, routeOfC);
			Node c = notDiscovering(routeOfC, beforeTheZone))
		{
			a.connectAll(List.of(ONION_B));
			await("a at b", () -> b.anonymousPeers().size() == 1);

			c.connectAll(List.of(ONION_B));

			await("c heard of a from b, or dialled it",
				() -> c.anonymousHeardOf().contains(ONION_A) || c.anonymousPeers().size() > 1);
			// a dial would start on a thread of its own after the address is heard of; through the
			// local SOCKS stub it opens within milliseconds, so a second is room enough to see one
			Thread.sleep(1_000L);
			assertEquals(1, c.anonymousPeers().size(), "c: " + c.refusals());
			assertEquals(List.of(ONION_B.host()),
				routeOfC.requests().stream().map(Socks5Server.Request::host).toList(),
				"c opened a connection to b alone");
		}
	}

	static Stream<Arguments> bothOrders()
	{
		return Stream.of(Arguments.argumentSet("before the zone, as the command line does", true),
			Arguments.argumentSet("after the zone", false));
	}

	private Node notDiscovering(final Socks5Server route, final boolean beforeTheZone)
	{
		Node node = Node.on(genesis);
		if (beforeTheZone)
		{
			return node.discoverPeers(false).anonymityZone(Outbound.through(route.address()), 10);
		}
		return node.anonymityZone(Outbound.through(route.address()), 10).discoverPeers(false);
	}

	@Test
	@DisplayName("no onion address reaches a clearnet PEERS answer")
	void noOnionAddress_reachesTheClearnet() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start();
			Node b = onionNode(socks, ONION_B);
			Node a = onionNode(socks, ONION_A))
		{
			a.connectAll(List.of(ONION_B));
			await("a and b in the zone", () -> b.anonymousPeers().size() == 1);
			int clearnetPort = b.listen(0);

			try (Socket socket = new Socket("127.0.0.1", clearnetPort))
			{
				socket.setSoTimeout(10_000);
				DataInputStream in = new DataInputStream(socket.getInputStream());
				DataOutputStream out = new DataOutputStream(socket.getOutputStream());
				Frames.read(in, Frames.MAXIMUM_FRAME);
				Frames.write(out,
					new Frame(MessageType.HELLO, Hello.of(genesis, 18999, 77L).encode()));
				Frames.write(out, new Frame(MessageType.GET_PEERS, new byte[0]));
				Frame answer = Frames.read(in, Frames.MAXIMUM_FRAME);
				while (answer.type() != MessageType.PEERS)
				{
					answer = Frames.read(in, Frames.MAXIMUM_FRAME);
				}
				List<PeerAddress> passedOn = PeerList.decode(answer.payload()).addresses();
				assertFalse(passedOn.stream().anyMatch(PeerAddress::isOnion), passedOn.toString());
			}
		}
	}

	@Test
	@DisplayName("a clearnet HELLO that carries an onion address is refused")
	void aClearnetHelloWithAnOnionAddress_isRefused() throws IOException
	{
		try (Node node = Node.on(genesis); Socket socket = new Socket("127.0.0.1", node.listen(0)))
		{
			socket.setSoTimeout(10_000);
			DataInputStream in = new DataInputStream(socket.getInputStream());
			Frames.read(in, Frames.MAXIMUM_FRAME);
			Hello plain = Hello.of(genesis, 18999, 77L);
			Frames.write(new DataOutputStream(socket.getOutputStream()),
				new Frame(MessageType.HELLO,
					new Hello(plain.protocolVersion(), plain.chainIdentifier(), plain.genesisHash(),
						plain.bestHeight(), plain.bestHash(), plain.work(), plain.listenPort(),
						plain.nodeId(), ONION_A.host()).encode()));

			assertThrows(EOFException.class, () -> Frames.read(in, Frames.MAXIMUM_FRAME));
			await("the reason", () -> node.refusals().stream()
				.anyMatch(reason -> reason.contains("onion address")));
		}
	}

	@Test
	@DisplayName("a HELLO of protocol version 2 is refused with its version")
	void aVersionTwoHello_isRefused() throws IOException
	{
		try (Node node = Node.on(genesis); Socket socket = new Socket("127.0.0.1", node.listen(0)))
		{
			socket.setSoTimeout(10_000);
			DataInputStream in = new DataInputStream(socket.getInputStream());
			Frames.read(in, Frames.MAXIMUM_FRAME);
			Hello plain = Hello.of(genesis, 18999, 77L);
			byte[] withAnEmptyOnionField = new Hello(2, plain.chainIdentifier(),
				plain.genesisHash(), plain.bestHeight(), plain.bestHash(), plain.work(),
				plain.listenPort(), plain.nodeId()).encode();
			// version 2 ends after the node identity: drop the empty onion field's length prefix
			byte[] versionTwo = Arrays.copyOf(withAnEmptyOnionField,
				withAnEmptyOnionField.length - Integer.BYTES);
			Frames.write(new DataOutputStream(socket.getOutputStream()),
				new Frame(MessageType.HELLO, versionTwo));

			assertThrows(EOFException.class, () -> Frames.read(in, Frames.MAXIMUM_FRAME));
			await("the reason",
				() -> node.refusals().stream().anyMatch(reason -> reason.contains("version 2")));
		}
	}

	@Test
	@DisplayName("the onion service's listener binds loopback only")
	void theOnionListener_bindsLoopback() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start(); Node b = onionNode(socks, ONION_B))
		{
			assertTrue(b.anonymouslyListeningOn().isLoopbackAddress());
		}
	}

	/**
	 * The onion service's limit counts the zone peers it accepts, and 1 is a limit like any other:
	 * the service starts with it, takes its first connection and refuses the next with the reason
	 */
	@Test
	@DisplayName("an onion service with a limit of one takes one zone peer and refuses the second")
	void anOnionServiceWithALimitOfOne_takesOneZonePeer_andRefusesTheSecond() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start();
			Node b = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10);
			Node a = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10);
			Node c = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10))
		{
			int port = b.listenAnonymously(ONION_B, 0, 1);
			socks.route(ONION_B.host(), ONION_B.port(), port);

			a.connectAll(List.of(ONION_B));
			await("the first zone peer", () -> b.anonymousPeers().size() == 1);
			c.connectAll(List.of(ONION_B));

			await("the second connection refused for the limit", () -> b.refusals().stream()
				.anyMatch(reason -> reason.contains("it has 1 connections, its limit")));
			assertEquals(1, b.anonymousPeers().size(), "zone peers of the service");
			assertEquals(List.of(), c.anonymousPeers(), "zone peers of the second node");
			// a refused connection is closed at once, without a HELLO, not left to time out
			try (Socket another = new Socket(b.anonymouslyListeningOn(), port))
			{
				another.setSoTimeout(10_000);
				DataInputStream in = new DataInputStream(another.getInputStream());

				assertThrows(EOFException.class, () -> Frames.read(in, Frames.MAXIMUM_FRAME),
					"closed without a HELLO");
			}
		}
	}

	@Test
	@DisplayName("an onion address the route cannot reach gives its zone slot back")
	void anOnionAddressTheRouteCannotReach_givesItsZoneSlotBack() throws IOException
	{
		PeerAddress unrouted = PeerAddress
			.parse("uuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuu.onion:18484");
		try (Socks5Server socks = Socks5Server.start();
			Node b = onionNode(socks, ONION_B);
			Node a = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 1))
		{
			assertThrows(IOException.class, () -> a.connect(unrouted.host(), unrouted.port()),
				"the proxy has no route to it");

			a.connect(ONION_B.host(), ONION_B.port());

			await(() -> "a at b through the zone's one slot; " + a.refusals(),
				() -> a.anonymousPeers().size() == 1);
		}
	}

	/**
	 * A zone peer that disconnects leaves the zone's peers, and the node stops its writer with it,
	 * as for a clearnet peer; a writer left behind would hold its thread and its peer until the
	 * node closes
	 */
	@Test
	@DisplayName("a zone peer that disconnects leaves the zone's peers, and its writer ends")
	void aZonePeerThatDisconnects_leavesTheZone_andItsWriterEnds() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start(); Node b = onionNode(socks, ONION_B))
		{
			long before = writersRunning();
			try (Node a = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10))
			{
				a.connectAll(List.of(ONION_B));
				await("zone peers on both ends",
					() -> a.anonymousPeers().size() == 1 && b.anonymousPeers().size() == 1);
			}

			await(() -> "a gone from b's zone; " + b.refusals(),
				() -> b.anonymousPeers().isEmpty());
			await(
				() -> "the writers ended; " + writersRunning() + " writers, " + before + " before",
				() -> writersRunning() == before);
		}
	}

	@Test
	@DisplayName("a connection through the onion service whose HELLO is refused is closed")
	void aZoneConnectionWhoseHelloIsRefused_isClosed() throws IOException
	{
		try (Socks5Server socks = Socks5Server.start();
			Node b = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10))
		{
			int port = b.listenAnonymously(ONION_B, 0, 16);
			try (Socket socket = new Socket(b.anonymouslyListeningOn(), port))
			{
				socket.setSoTimeout(10_000);
				DataInputStream in = new DataInputStream(socket.getInputStream());
				assertEquals(MessageType.HELLO, Frames.read(in, Frames.MAXIMUM_FRAME).type());

				Frames.write(new DataOutputStream(socket.getOutputStream()), new Frame(
					MessageType.HELLO, Hello.of(testGenesis(Bytes.of(new byte[] { 2 }))).encode()));

				assertThrows(EOFException.class, () -> Frames.read(in, Frames.MAXIMUM_FRAME),
					"closed after the refusal");
			}
			await(() -> "the reason, among " + b.refusals(), () -> b.refusals().stream()
				.anyMatch(reason -> reason.contains("the peer's genesis block is")));
		}
	}

	@Test
	@DisplayName("an onion service without an anonymity zone is refused")
	void anOnionServiceWithoutAZone_isRefused()
	{
		try (Node node = Node.on(genesis))
		{
			IllegalStateException refused = assertThrows(IllegalStateException.class,
				() -> node.listenAnonymously(ONION_B, 0, 16));

			assertTrue(refused.getMessage().contains("--tx-proxy"), refused.getMessage());
		}
	}

	private Hello clearnetHelloOf(final Node node) throws IOException
	{
		try (Socket socket = new Socket("127.0.0.1", node.listen(0)))
		{
			socket.setSoTimeout(10_000);
			return Hello.decode(
				Frames.read(new DataInputStream(socket.getInputStream()), Frames.MAXIMUM_FRAME)
					.payload());
		}
	}
}
