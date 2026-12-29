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

import static io.github.astrapi69.lethenon.transport.Networks.await;
import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;

/**
 * Two nodes keep one connection between them, however many each opens (#117): a second connection
 * to a node identity that is already a peer is closed, and both ends close the same one
 */
class DuplicateConnectionTest
{

	/** How long a test waits to be sure that a second connection did not stay */
	private static final long QUIET_MILLIS = 700L;

	private final List<BlockBody> genesis = testGenesis(Bytes.of(new byte[] { 1 }));

	@Test
	@DisplayName("a node that dials a peer which already dialled it ends up with one connection")
	void dialingBack_leavesOneConnection() throws Exception
	{
		try (Node a = Node.on(genesis).discoverPeers(false);
			Node b = Node.on(genesis).discoverPeers(false))
		{
			int portOfA = a.listen(0);
			int portOfB = b.listen(0);
			a.connect("127.0.0.1", portOfB);
			await("a and b connected", () -> a.peers().size() == 1 && b.peers().size() == 1);

			b.connect("127.0.0.1", portOfA);

			Thread.sleep(QUIET_MILLIS);
			assertEquals(1, a.peers().size(), "a: " + a.refusals());
			assertEquals(1, b.peers().size(), "b: " + b.refusals());
		}
	}

	/**
	 * Which of the two connections both ends keep is decided, not left to the order of the
	 * handshakes: the one the node with the smaller identity dialled, which on that node is its one
	 * outgoing connection and on the other node no outgoing connection at all
	 */
	@Test
	@DisplayName("the connection both ends keep is the one the node with the smaller identity dialled")
	void theConnectionBothKeep_isTheOneTheSmallerIdentityDialled() throws Exception
	{
		try (Node a = Node.on(genesis).discoverPeers(false);
			Node b = Node.on(genesis).discoverPeers(false))
		{
			int portOfA = a.listen(0);
			int portOfB = b.listen(0);
			a.connect("127.0.0.1", portOfB);
			await("a and b connected", () -> a.peers().size() == 1 && b.peers().size() == 1);
			b.connect("127.0.0.1", portOfA);
			long identityOfA = b.peers().getFirst().nodeId();
			long identityOfB = a.peers().getFirst().nodeId();
			Node smaller = identityOfA < identityOfB ? a : b;
			Node larger = smaller == a ? b : a;

			await("the smaller identity's own connection kept, the other one closed",
				() -> smaller.outgoingConnections() == 1 && larger.outgoingConnections() == 0);
			awaitOnePeerEach(a, b);
		}
	}

	/**
	 * A second connection that is not kept is closed at both ends, not only left out of the peers:
	 * open, it would hold an outgoing slot on the node that dialled it and an incoming one on the
	 * other for as long as it lasted. Dialled by the same node as the first, it is exactly as
	 * preferred as the first, so both ends keep the older one whichever identity is the smaller
	 */
	@Test
	@DisplayName("a second connection that is not kept is closed at both ends")
	void aSecondConnectionThatIsNotKept_isClosedAtBothEnds() throws Exception
	{
		try (Node a = Node.on(genesis).discoverPeers(false);
			Node b = Node.on(genesis).discoverPeers(false))
		{
			int portOfB = b.listen(0);
			a.connect("127.0.0.1", portOfB);
			await("a and b connected", () -> a.peers().size() == 1 && b.peers().size() == 1);

			a.connect("127.0.0.1", portOfB);

			await(
				() -> "the second connection closed at both ends; a: " + a.outgoingConnections()
					+ " outgoing " + a.refusals() + ", b: " + b.incomingConnections() + " incoming "
					+ b.refusals(),
				() -> a.outgoingConnections() == 1 && b.incomingConnections() == 1);
			assertTrue(
				a.refusals().stream().anyMatch(
					reason -> reason.contains("is already a peer over another connection")),
				"a: " + a.refusals());
			assertEquals(1, a.peers().size(), "a: " + a.refusals());
			assertEquals(1, b.peers().size(), "b: " + b.refusals());
		}
	}

	/**
	 * The replacement, made certain: the node with the larger identity dials first, so the first
	 * connection is the one neither end keeps, and the node with the smaller identity dials back.
	 * Whichever end admits the second connection first finds the first one there, closes it and
	 * records it; the other end may find it already gone. It records after it closed, so the other
	 * end can see the close before the record is there: the record is waited for, not read at the
	 * moment the counts show the close (a gate run on 2026-12-26 read it in that window). The
	 * identities are read beforehand from the HELLO each node sends first on a connection
	 */
	@Test
	@DisplayName("a second connection the smaller identity dials replaces the first, which is closed and recorded")
	void aSecondConnectionTheSmallerIdentityDials_replacesTheFirst() throws Exception
	{
		try (Node a = Node.on(genesis).discoverPeers(false);
			Node b = Node.on(genesis).discoverPeers(false))
		{
			int portOfA = a.listen(0);
			int portOfB = b.listen(0);
			boolean aIsLarger = identityOf(portOfA) > identityOf(portOfB);
			Node larger = aIsLarger ? a : b;
			Node smaller = aIsLarger ? b : a;
			larger.connect("127.0.0.1", aIsLarger ? portOfB : portOfA);
			await("the larger identity's connection",
				() -> a.peers().size() == 1 && b.peers().size() == 1);

			smaller.connect("127.0.0.1", aIsLarger ? portOfA : portOfB);

			await(() -> "the first connection closed at the end that dialled it; larger: "
				+ larger.outgoingConnections() + " outgoing " + larger.refusals() + ", smaller: "
				+ smaller.outgoingConnections() + " outgoing " + smaller.refusals(),
				() -> larger.outgoingConnections() == 0 && smaller.outgoingConnections() == 1);
			await(
				() -> "the replaced connection recorded; a: " + a.refusals() + ", b: "
					+ b.refusals(),
				() -> Stream.concat(a.refusals().stream(), b.refusals().stream())
					.anyMatch(reason -> reason.contains(
						"is a peer over another connection, which both ends keep; this one is closed")));
			awaitOnePeerEach(a, b);
		}
	}

	/**
	 * The identity a node names in the HELLO it sends first on a connection; the connection closes
	 * without a HELLO of its own
	 */
	private static long identityOf(final int port) throws IOException
	{
		try (Socket socket = new Socket("127.0.0.1", port))
		{
			socket.setSoTimeout(10_000);
			return Hello.decode(Frames
				.read(new DataInputStream(socket.getInputStream()), Frames.MAXIMUM_FRAME).payload())
				.nodeId();
		}
	}

	@Test
	@DisplayName("two nodes that dial each other at the same time keep exactly one connection")
	void dialingEachOtherAtOnce_leavesOneConnection() throws Exception
	{
		for (int round = 0; round < 10; round++)
		{
			try (Node a = Node.on(genesis).discoverPeers(false);
				Node b = Node.on(genesis).discoverPeers(false))
			{
				int portOfA = a.listen(0);
				int portOfB = b.listen(0);

				Thread dialing = Thread.ofVirtual().start(() -> connect(a, portOfB));
				connect(b, portOfA);
				dialing.join();

				await("one connection in round " + round,
					() -> a.peers().size() == 1 && b.peers().size() == 1);
				Thread.sleep(QUIET_MILLIS / 7);
				assertEquals(1, a.peers().size(), "round " + round + ", a: " + a.refusals());
				assertEquals(1, b.peers().size(), "round " + round + ", b: " + b.refusals());
			}
		}
	}

	@Test
	@DisplayName("two commands handing over at once are not taken for one peer")
	void commandsWithoutAnIdentity_areNotDuplicates() throws Exception
	{
		try (Node node = Node.on(genesis);
			Client first = Client.open(new PeerAddress("127.0.0.1", node.listen(0)),
				Outbound.DIRECT);
			Client second = Client.open(new PeerAddress("127.0.0.1", node.listen(0)),
				Outbound.DIRECT))
		{
			first.send(new Frame(MessageType.HELLO, Hello.of(genesis).encode()));
			second.send(new Frame(MessageType.HELLO, Hello.of(genesis).encode()));

			await("both commands connected", () -> node.peers().size() == 2);
		}
	}

	/**
	 * Waits until each of the two nodes has one peer. Where one connection replaces another, the
	 * counts of the connections can stand before the peers do: the node with the larger identity
	 * closes the first connection as soon as it has the other's HELLO, and the node that dialled
	 * back can see that close before it has read the HELLO on its own connection. Until then it has
	 * no peer (develop's build of 2026-12-27 read it there)
	 */
	private static void awaitOnePeerEach(final Node a, final Node b)
	{
		await(
			() -> "one peer at each end; a: " + a.peers().size() + " " + a.refusals() + ", b: "
				+ b.peers().size() + " " + b.refusals(),
			() -> a.peers().size() == 1 && b.peers().size() == 1);
	}

	private static void connect(final Node node, final int port)
	{
		try
		{
			node.connect("127.0.0.1", port);
		}
		catch (IOException failed)
		{
			throw new IllegalStateException(failed);
		}
	}
}
