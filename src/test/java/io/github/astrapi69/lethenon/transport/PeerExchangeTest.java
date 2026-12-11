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

import static io.github.astrapi69.lethenon.transport.Networks.announcedAtTheHub;
import static io.github.astrapi69.lethenon.transport.Networks.await;
import static io.github.astrapi69.lethenon.transport.Networks.connectedInTurn;
import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.Amount;
import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.Destination;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.TransactionBody;
import io.github.astrapi69.lethenon.Wallet;

/**
 * Peer exchange after Monero's handshake (ADR 0003): a node passes on the addresses of nodes it has
 * itself been connected to, learns addresses from its peers, and connects to them while it has room
 */
class PeerExchangeTest
{

	/** How long a test watches for a dial that must not come: well inside the handshake time */
	private static final long QUIET_MILLIS = 700L;

	private final Wallet holder = Wallet.create();

	private final List<BlockBody> genesis = testGenesis(holder.spendKey(SignatureSuite.ED25519));

	@Test
	@DisplayName("a HELLO carries the listening port and the node identity")
	void aHello_carriesThePortAndTheIdentity() throws ProtocolViolation
	{
		Hello hello = Hello.of(genesis, 18431, 42L);

		assertEquals(hello, Hello.decode(hello.encode()));
		assertEquals(3, Hello.PROTOCOL_VERSION);
	}

	@Test
	@DisplayName("two nodes that know only a third find each other through it")
	void twoNodesThatKnowOnlyAThird_findEachOther() throws IOException
	{
		try (Node hub = Node.on(genesis).keepingLocalAddresses();
			Node first = Node.on(genesis).keepingLocalAddresses();
			Node second = Node.on(genesis).keepingLocalAddresses())
		{
			int hubPort = hub.listen(0);
			first.listen(0);
			second.listen(0);
			first.connect("127.0.0.1", hubPort);
			await("first at the hub", () -> hub.peers().size() == 1);

			second.connect("127.0.0.1", hubPort);

			await("the second connected to the first as well",
				() -> first.peers().size() == 2 && second.peers().size() == 2);
		}
	}

	@Test
	@DisplayName("a node that is told its own address connects to it once, and never again")
	void aNodeToldItsOwnAddress_doesNotConnectToItself() throws IOException
	{
		try (Node node = Node.on(genesis))
		{
			int port = node.listen(0);

			node.connect("127.0.0.1", port);

			await("the refusal", () -> node.refusals().stream()
				.anyMatch(reason -> reason.contains("this node itself")));
			assertEquals(List.of(), node.peers());
		}
	}

	/**
	 * A peer can pass a node its own address: the hub here has confirmed it, from a connection that
	 * announced the newcomer's port, and from the newcomer's own HELLO. The dial ends at the
	 * newcomer's own listener and is recognised by the node identity at both ends. Discovery then
	 * forgets the address for good (#205), rather than keeping it as one that failed and waits to
	 * be tried again
	 */
	@Test
	@DisplayName("a learnt address that turns out to be this node is forgotten, not kept to wait")
	void aLearntAddressThatIsThisNode_isForgotten() throws IOException
	{
		try (Node hub = Node.on(genesis).discoverPeers(false).keepingLocalAddresses();
			Node newcomer = Node.on(genesis).keepingLocalAddresses())
		{
			int hubPort = hub.listen(0);
			PeerAddress itself = new PeerAddress("127.0.0.1", newcomer.listen(0));
			try (Socket announcing = announcedAtTheHub(genesis, hubPort, itself.port()))
			{
				await("the address confirmed at the hub", () -> hub.peers().size() == 1);

				newcomer.connect("127.0.0.1", hubPort);

				await(
					() -> "the dial of its own address recognised at both ends, and ended; "
						+ newcomer.refusals(),
					() -> newcomer.refusals().stream()
						.filter(reason -> reason.endsWith(" is this node itself")).count() == 2
						&& !newcomer.handshakingAddresses().contains(itself));
				assertFalse(newcomer.heardOf().contains(itself),
					() -> "heard of " + newcomer.heardOf());
				assertFalse(newcomer.waitingAddresses().contains(itself),
					() -> "waiting " + newcomer.waitingAddresses());
			}
		}
	}

	/**
	 * A node told to stay with its peers still learns the addresses a peer passes on, and dials
	 * none of them. The learnt address here listens and never accepts, so a dial of it would stay
	 * in its handshake for {@link Node#HANDSHAKE_MILLIS}, longer than the test looks
	 */
	@Test
	@DisplayName("a node told to stay with its peers learns an address and does not dial it")
	void aNodeThatStaysWithItsPeers_learnsAnAddress_andDoesNotDialIt() throws Exception
	{
		try (Node hub = Node.on(genesis).discoverPeers(false).keepingLocalAddresses();
			Node staying = Node.on(genesis).discoverPeers(false).keepingLocalAddresses();
			ServerSocket listening = new ServerSocket(0, 50, InetAddress.getLoopbackAddress()))
		{
			int hubPort = hub.listen(0);
			PeerAddress learnt = new PeerAddress("127.0.0.1", listening.getLocalPort());
			try (Socket announcing = announcedAtTheHub(genesis, hubPort, learnt.port()))
			{
				await("the address confirmed at the hub", () -> hub.peers().size() == 1);

				staying.connect("127.0.0.1", hubPort);

				await(() -> "the address learnt; heard of " + staying.heardOf(),
					() -> staying.heardOf().contains(learnt));
				Thread.sleep(QUIET_MILLIS);
				assertEquals(1, staying.outgoingConnections(),
					() -> "outgoing connections, the hub's alone; in a handshake with "
						+ staying.handshakingAddresses());
				assertEquals(Set.of(), staying.handshakingAddresses());
			}
		}
	}

	@Test
	@DisplayName("a command that handed over a transfer is never passed on as a peer")
	void aCommandThatHandedOverATransfer_isNeverPassedOn() throws IOException
	{
		try (Node node = Node.on(genesis).keepingLocalAddresses();
			Node listening = Node.on(genesis))
		{
			int port = node.listen(0);
			int listeningPort = listening.listen(0);
			listening.connect("127.0.0.1", port);
			Handover.send(new PeerAddress("127.0.0.1", port), genesis,
				holder.sign(new TransactionBody(Chain.TEST_IDENTIFIER, 0L,
					holder.spendKey(SignatureSuite.ED25519),
					Destination.direct(Bytes.of(new byte[] { 7 })), Amount.ofLeth(1L), Amount.ZERO,
					""), SignatureSuite.ED25519));
			await("the transfer", () -> node.pending().size() == 1);

			List<PeerAddress> passedOn = askForPeers(port);

			assertEquals(List.of(new PeerAddress("127.0.0.1", listeningPort)), passedOn);
		}
	}

	/**
	 * The addresses the newcomer learns beyond the ones it has room for: fourteen others, of which
	 * eleven fill the slots the hub leaves
	 */
	private static final int NOT_DIALLED = 3;

	/**
	 * Whether a node that has only the hub has learnt the hub's addresses: from then on it holds
	 * another peer, still hears of an address, or has a failed one with its refusal recorded.
	 * Before the PEERS answer it has none of these, and would look settled
	 */
	private static boolean hasLearnt(final Node node)
	{
		return node.peers().size() > 1 || !node.heardOf().isEmpty() || !node.refusals().isEmpty();
	}

	/**
	 * Whether a node has stopped dialling: twelve peers, or no address left to dial and no
	 * handshake open. A learnt address whose dial fails waits (ADR 0003, #296), so a node can end
	 * below twelve with only waiting addresses heard of, under load as well as with an address that
	 * refuses (#278)
	 */
	private static boolean hasSettled(final Node node)
	{
		return node.peers().size() == Node.MAXIMUM_OUTGOING
			|| dialable(node).isEmpty() && node.outgoingConnections() == node.peers().size();
	}

	/** The addresses a node has heard of and could dial now: those that do not wait (#296) */
	private static List<PeerAddress> dialable(final Node node)
	{
		List<PeerAddress> waiting = node.waitingAddresses();
		return node.heardOf().stream().filter(address -> !waiting.contains(address)).toList();
	}

	private static String stateOf(final Node node)
	{
		return node.peers().size() + " peers, " + node.outgoingConnections()
			+ " outgoing, heard of " + node.heardOf() + ", waiting " + node.waitingAddresses()
			+ ", refusals " + node.refusals();
	}

	static Stream<Arguments> learntAddressesThatRefuse()
	{
		return Stream.of(Arguments.of("every learnt address answers", 0),
			Arguments.of("three learnt addresses refuse", 3));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("learntAddressesThatRefuse")
	@DisplayName("a node keeps at most twelve outgoing connections however many it learns of")
	void aNodeKeepsAtMostTwelveOutgoing_howeverManyItLearnsOf(final String description,
		final int refusing) throws IOException
	{
		List<Node> others = new ArrayList<>();
		try (Node hub = Node.on(genesis).discoverPeers(false).keepingLocalAddresses();
			Node newcomer = Node.on(genesis).keepingLocalAddresses())
		{
			int hubPort = hub.listen(0);
			others.addAll(connectedInTurn(genesis, hub, hubPort, Node.MAXIMUM_OUTGOING + 2));
			for (int index = 0; index < refusing; index++)
			{
				others.get(index).close();
			}
			await("the refusing nodes gone from the hub",
				() -> hub.peers().size() == Node.MAXIMUM_OUTGOING + 2 - refusing);

			newcomer.connect("127.0.0.1", hubPort);

			await(() -> "the newcomer learnt the hub's addresses; " + stateOf(newcomer),
				() -> hasLearnt(newcomer));
			await(() -> "the newcomer settled, twelve peers or nothing left to dial; "
				+ stateOf(newcomer), () -> hasSettled(newcomer));
			assertTrue(newcomer.outgoingConnections() <= Node.MAXIMUM_OUTGOING,
				() -> "more than twelve outgoing; " + stateOf(newcomer));
			assertTrue(
				dialable(newcomer).isEmpty() || newcomer.peers().size() == Node.MAXIMUM_OUTGOING,
				() -> "below twelve while an address could still be dialled; " + stateOf(newcomer));
			assertTrue(!newcomer.refusals().isEmpty() || newcomer.heardOf().size() == NOT_DIALLED,
				() -> "with no dial failed, the addresses beyond the twelve are not all heard of; "
					+ stateOf(newcomer));
			// discovery counts the outgoing connections before it takes an address, so it never
			// dials one this node has no room for: no refusal for the node's own limit
			assertTrue(
				newcomer.refusals().stream()
					.noneMatch(refusal -> refusal.contains("learnt from a peer, was not dialled")),
				() -> "an address taken while the node was full; " + stateOf(newcomer));
		}
		finally
		{
			others.forEach(Node::close);
		}
	}

	@Test
	@DisplayName("PEERS that nobody asked for disconnects")
	void peersThatNobodyAskedFor_disconnect() throws IOException
	{
		try (Node node = Node.on(genesis); Socket socket = handshake(node.listen(0)))
		{
			DataInputStream in = new DataInputStream(socket.getInputStream());
			Frames.write(new DataOutputStream(socket.getOutputStream()),
				new Frame(MessageType.PEERS,
					new PeerList(List.of(new PeerAddress("127.0.0.1", 1))).encode()));

			assertThrows(EOFException.class, () -> Frames.read(in, Frames.MAXIMUM_FRAME));
			await("the reason", () -> node.refusals().stream()
				.anyMatch(reason -> reason.contains("PEERS nobody asked for")));
		}
	}

	@Test
	@DisplayName("PEERS with one address more than 250 does not decode")
	void peersAboveTheLimit_doNotDecode()
	{
		List<PeerAddress> tooMany = IntStream.rangeClosed(1, PeerList.LIMIT + 1)
			.mapToObj(port -> new PeerAddress("127.0.0.1", port)).toList();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		Wire.writeInt(out, tooMany.size());
		tooMany.forEach(address -> {
			Wire.writeText(out, address.host());
			Wire.writeInt(out, address.port());
		});

		assertThrows(ProtocolViolation.class, () -> PeerList.decode(out.toByteArray()));
		assertEquals(PeerList.LIMIT, 250);
	}

	@Test
	@DisplayName("the address book passes on only confirmed addresses, the newest 250")
	void theBook_passesOnOnlyConfirmedAddresses()
	{
		PeerBook book = new PeerBook();
		book.heard(List.of(new PeerAddress("198.51.100.1", 1)));
		for (int port = 1; port <= PeerList.LIMIT + 10; port++)
		{
			book.confirmed(new PeerAddress("198.51.100.2", port));
		}

		List<PeerAddress> shared = book.shareable();

		assertEquals(PeerList.LIMIT, shared.size());
		assertEquals(new PeerAddress("198.51.100.2", PeerList.LIMIT + 10), shared.getLast());
		assertTrue(shared.stream().noneMatch(address -> address.host().equals("198.51.100.1")));
	}

	@Test
	@DisplayName("a node accepted from 127.0.0.1, as one through an onion service is, is not passed on (#194)")
	void aNodeAcceptedFromLoopback_isNotPassedOn() throws IOException
	{
		try (Node seed = Node.on(genesis); Node behindTor = Node.on(genesis))
		{
			int port = seed.listen(0);
			behindTor.listen(0);
			behindTor.connect("127.0.0.1", port);
			await("the connection", () -> seed.peers().size() == 1);

			assertEquals(List.of(), askForPeers(port));
		}
	}

	@Test
	@DisplayName("of the addresses a peer passes on, a node keeps neither 127.0.0.1 nor one from 10.0.0.0/8 (#194)")
	void learntAddresses_keepNeitherLoopbackNorPrivate() throws IOException
	{
		PeerAddress reachable = new PeerAddress("198.51.100.7", 18480);
		try (Node node = Node.on(genesis).discoverPeers(false);
			ServerSocket server = new ServerSocket(0))
		{
			node.connect("127.0.0.1", server.getLocalPort());
			try (Socket peer = server.accept())
			{
				peer.setSoTimeout(10_000);
				DataInputStream in = new DataInputStream(peer.getInputStream());
				DataOutputStream out = new DataOutputStream(peer.getOutputStream());
				Frames.write(out,
					new Frame(MessageType.HELLO, Hello.of(genesis, 18480, 42L).encode()));
				readUntil(in, MessageType.GET_PEERS);

				Frames.write(out,
					new Frame(MessageType.PEERS,
						new PeerList(List.of(new PeerAddress("127.0.0.1", 18481),
							new PeerAddress("10.0.0.1", 18482), reachable)).encode()));

				await("the reachable address", () -> node.heardOf().contains(reachable));
				assertEquals(List.of(reachable), node.heardOf());
			}
		}
	}

	private static void readUntil(final DataInputStream in, final MessageType type)
		throws IOException
	{
		Frame frame = Frames.read(in, Frames.MAXIMUM_FRAME);
		while (frame.type() != type)
		{
			frame = Frames.read(in, Frames.MAXIMUM_FRAME);
		}
	}

	private List<PeerAddress> askForPeers(final int port) throws IOException
	{
		try (Socket socket = handshake(port))
		{
			DataInputStream in = new DataInputStream(socket.getInputStream());
			Frames.write(new DataOutputStream(socket.getOutputStream()),
				new Frame(MessageType.GET_PEERS, new byte[0]));
			Frame answer = Frames.read(in, Frames.MAXIMUM_FRAME);
			assertEquals(MessageType.PEERS, answer.type());
			return PeerList.decode(answer.payload()).addresses();
		}
	}

	private Socket handshake(final int port) throws IOException
	{
		Socket socket = new Socket("127.0.0.1", port);
		socket.setSoTimeout(10_000);
		DataInputStream in = new DataInputStream(socket.getInputStream());
		Frames.write(new DataOutputStream(socket.getOutputStream()),
			new Frame(MessageType.HELLO, Hello.of(genesis).encode()));
		Frames.read(in, Frames.MAXIMUM_FRAME);
		return socket;
	}
}
