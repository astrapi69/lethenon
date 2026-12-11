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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;

/**
 * A configured peer that could not be reached is dialled again, after a pause that grows with every
 * failed attempt, as Monero keeps redialling its priority peers (#128). An attempt this node
 * refused for its own limit is no failure of the peer: its pause stays, and it is dialled on the
 * next round (#177).
 */
class RedialTest
{

	private static final Duration FIRST = Duration.ofMillis(100);

	private static final Duration LONGEST = Duration.ofMillis(800);

	private final List<BlockBody> genesis = testGenesis(Bytes.of(new byte[] { 1 }));

	/**
	 * A port held without listening: a dial to it is refused, and no outgoing connection is given
	 * it as its local port, which a port bound once and released could be while the node dials it
	 * (#247). With SO_REUSEADDR, so that a node binds the port beside it before it is released.
	 */
	private static Socket aHeldPort() throws IOException
	{
		return aHeldPort(0);
	}

	/** The given port held the same way, or any free one for 0 */
	private static Socket aHeldPort(final int port) throws IOException
	{
		Socket held = new Socket();
		held.setReuseAddress(true);
		held.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
		return held;
	}

	/** The refusals that record a failed dial of the configured address */
	private static long notConnected(final Node node, final PeerAddress address)
	{
		return node.refusals().stream()
			.filter(refusal -> refusal.startsWith(address + " was not connected: ")).count();
	}

	/**
	 * A connection starts the count of a configured peer's failures afresh: after it ends, the
	 * first failure is the first again and is recorded, as the first one before the connection was
	 */
	@Test
	@DisplayName("a configured peer that was connected records its next failure again")
	void aConfiguredPeerThatWasConnected_recordsItsNextFailureAgain() throws IOException
	{
		Socket held = aHeldPort();
		int port = held.getLocalPort();
		PeerAddress address = new PeerAddress("127.0.0.1", port);
		try (Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST))
		{
			node.connectAll(List.of(address));
			assertEquals(1, notConnected(node, address), node.refusals().toString());
			try (Node peer = Node.on(genesis))
			{
				assertEquals(port, peer.listen(port));
				held.close();
				await("the configured peer, connected", () -> node.peers().size() == 1);
			}
			held = aHeldPort(port);

			await(() -> "the failure after the connection, recorded; " + node.refusals(),
				() -> notConnected(node, address) == 2);
		}
		finally
		{
			held.close();
		}
	}

	/** The same for a configured onion address, connected through the anonymity zone */
	@Test
	@DisplayName("a configured onion address that was connected records its next failure again")
	void aConfiguredOnionAddressThatWasConnected_recordsItsNextFailureAgain() throws IOException
	{
		PeerAddress onion = PeerAddress
			.parse("dddddddddddddddddddddddddddddddddddddddddddddddddddddddd.onion:18484");
		try (Socks5Server socks = Socks5Server.start();
			Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST)
				.anonymityZone(Outbound.through(socks.address()), 10))
		{
			node.connectAll(List.of(onion));
			assertEquals(1, notConnected(node, onion),
				"the proxy has no route to it yet: " + node.refusals());
			try (Node peer = Node.on(genesis).anonymityZone(Outbound.through(socks.address()), 10))
			{
				socks.route(onion.host(), onion.port(), peer.listenAnonymously(onion, 0, 16));
				await("the configured onion address, connected",
					() -> node.anonymousPeers().size() == 1);
			}

			await(() -> "the failure after the connection, recorded; " + node.refusals(),
				() -> notConnected(node, onion) == 2);
		}
	}

	@Test
	@DisplayName("a configured peer that is reachable only after the first attempt is connected once it is")
	void aPeerReachableOnlyAfterTheFirstAttempt_isConnectedOnceItIs()
		throws IOException, InterruptedException
	{
		try (Socket held = aHeldPort(); Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST))
		{
			int port = held.getLocalPort();
			PeerAddress later = new PeerAddress("127.0.0.1", port);
			node.connectAll(List.of(later));
			assertTrue(node.peers().isEmpty());
			// the attempts after 100 and 300 ms fail as well, before the peer starts listening
			Thread.sleep(FIRST.multipliedBy(5).toMillis());
			assertTrue(node.peers().isEmpty());
			assertEquals(1, refusalsOf(node, later), node.refusals().toString());

			try (Node peer = Node.on(genesis))
			{
				assertEquals(port, peer.listen(port));
				held.close();

				await("the configured peer, dialled again", () -> node.peers().size() == 1);
				assertEquals(1, refusalsOf(node, later),
					"the refusal is recorded once, not on every attempt: " + node.refusals());
			}
		}
	}

	/**
	 * A configured peer whose connections open and end before its HELLO has failed, as one that
	 * cannot be reached has: each attempt waits a longer pause than the one before. A connection
	 * that ended after its handshake is no failure, and counting it as one, or this as none, would
	 * dial the peer again after the first pause every time
	 */
	@Test
	@DisplayName("a configured peer that ends every handshake waits longer each time")
	void aConfiguredPeerThatEndsEveryHandshake_waitsLongerEachTime() throws Exception
	{
		try (ServerSocket closing = closingServer();
			Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST))
		{
			assertTheFourthAttemptWaitsThePauseAfterThree(node,
				new PeerAddress("127.0.0.1", closing.getLocalPort()), closing);
		}
	}

	/** The same for a configured onion address, dialled through the anonymity zone */
	@Test
	@DisplayName("a configured onion address that ends every handshake waits longer each time")
	void aConfiguredOnionAddressThatEndsEveryHandshake_waitsLongerEachTime() throws Exception
	{
		PeerAddress onion = PeerAddress
			.parse("cccccccccccccccccccccccccccccccccccccccccccccccccccccccc.onion:18484");
		try (ServerSocket closing = closingServer();
			Socks5Server socks = Socks5Server.start();
			Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST)
				.anonymityZone(Outbound.through(socks.address()), 10))
		{
			socks.route(onion.host(), onion.port(), closing.getLocalPort());

			assertTheFourthAttemptWaitsThePauseAfterThree(node, onion, closing);
		}
	}

	/** A listener that closes every connection as soon as it has accepted it, before any HELLO */
	private static ServerSocket closingServer() throws IOException
	{
		return new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
	}

	/**
	 * Configures the peer, notes when each attempt reaches the closing listener, and checks the gap
	 * between the third and the fourth: the failure is recorded after the accept and the next
	 * attempt is due a pause later, so the gap is at least the pause after three failures (400 ms
	 * here, against 100 ms when the attempts were not counted as failures)
	 */
	private static void assertTheFourthAttemptWaitsThePauseAfterThree(final Node node,
		final PeerAddress peer, final ServerSocket closing) throws IOException
	{
		List<Long> accepted = new CopyOnWriteArrayList<>();
		Thread.ofVirtual().start(() -> {
			while (!closing.isClosed())
			{
				try (Socket socket = closing.accept())
				{
					accepted.add(System.nanoTime());
				}
				catch (IOException closed)
				{
					return;
				}
			}
		});
		node.connectAll(List.of(peer));

		await("four attempts", () -> accepted.size() >= 4);

		long pauseAfterThree = new Redials(FIRST, LONGEST).pauseAfter(3).toMillis();
		long thirdToFourth = (accepted.get(3) - accepted.get(2)) / 1_000_000L;
		assertTrue(thirdToFourth >= pauseAfterThree - 5L,
			"between the third and the fourth " + "attempt " + thirdToFourth
				+ " ms, the pause after three failures is " + pauseAfterThree + " ms; "
				+ node.refusals());
	}

	@Test
	@DisplayName("a configured peer that disconnects is dialled again")
	void aConfiguredPeerThatDisconnects_isDialledAgain() throws IOException
	{
		try (Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST);
			Node peer = Node.on(genesis))
		{
			int port = peer.listen(0);
			node.connectAll(List.of(new PeerAddress("127.0.0.1", port)));
			await("the first connection", () -> node.peers().size() == 1);

			peer.dropConnections();
			await("the disconnect", () -> node.peers().isEmpty());
			await("the configured peer, dialled again", () -> node.peers().size() == 1);
		}
	}

	@Test
	@DisplayName("a configured peer that turns out to be this node is dialled once, and never again (#205)")
	void aConfiguredPeerThatIsThisNode_isNotDialledAgain() throws IOException, InterruptedException
	{
		try (Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST))
		{
			PeerAddress itself = new PeerAddress("127.0.0.1", node.listen(0));
			node.connectAll(List.of(itself));
			await("the first attempt, recognised as this node", () -> countItself(node) == 2);

			// long enough for five rounds of the pauses, which grow from 100 to 800 ms
			Thread.sleep(LONGEST.multipliedBy(3).toMillis());

			assertEquals(2, countItself(node),
				"one attempt, seen from both ends of its connection: " + node.refusals());
			assertTrue(node.peers().isEmpty());
		}
	}

	private static long countItself(final Node node)
	{
		return node.refusals().stream().filter(reason -> reason.endsWith(" is this node itself"))
			.count();
	}

	@Test
	@DisplayName("without a configured peer nothing is dialled")
	void withoutConfiguredPeers_nothingIsDialled() throws IOException
	{
		try (Node node = Node.on(genesis).redialingAfter(FIRST, LONGEST))
		{
			node.connectAll(List.of());
			assertTrue(node.refusals().isEmpty());
			assertTrue(node.peers().isEmpty());
		}
	}

	@ParameterizedTest(name = "after {0} failed attempt(s) the pause is {1} ms")
	@CsvSource({ "1, 100", "2, 200", "3, 400", "4, 800", "5, 800", "40, 800" })
	void thePause_doublesUpToTheLongest(final int failures, final long millis)
	{
		assertEquals(Duration.ofMillis(millis), new Redials(FIRST, LONGEST).pauseAfter(failures));
	}

	/** How one attempt at a configured peer ended */
	enum Outcome
	{
		/** the peer could not be reached */
		UNREACHABLE,
		/** this node refused the dial for its own limit: NoRoom */
		FULL
	}

	/** A sequence of attempts and the pause before each next one, in milliseconds */
	record Attempts(String name, List<Outcome> outcomes, List<Long> pauses) {
		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<Attempts> attempts()
	{
		return Stream.of(
			new Attempts("unreachable three times: the pause grows, 100, 200, 400 ms",
				List.of(Outcome.UNREACHABLE, Outcome.UNREACHABLE, Outcome.UNREACHABLE),
				List.of(100L, 200L, 400L)),
			new Attempts(
				"unreachable twice, then this node is full: dialled on the next round, and the pause does not grow",
				List.of(Outcome.UNREACHABLE, Outcome.UNREACHABLE, Outcome.FULL,
					Outcome.UNREACHABLE),
				List.of(100L, 200L, 0L, 400L)),
			new Attempts(
				"full twice, then unreachable: the first real failure waits the first pause",
				List.of(Outcome.FULL, Outcome.FULL, Outcome.UNREACHABLE), List.of(0L, 0L, 100L)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("attempts")
	void thePause_growsOnlyWithRealFailures(final Attempts attempts)
	{
		Redials redials = new Redials(FIRST, LONGEST);
		PeerAddress peer = new PeerAddress("127.0.0.1", 18480);
		redials.dialling(peer);
		long now = 1_000_000L;
		List<Long> pauses = new ArrayList<>();
		for (Outcome outcome : attempts.outcomes())
		{
			if (outcome == Outcome.FULL)
			{
				redials.full(peer, now);
			}
			else
			{
				redials.failed(peer, now);
			}
			// the earliest moment the redial loop finds the peer due again; due marks it as dialled
			long pause = 0;
			while (!redials.due(now + pause).contains(peer))
			{
				pause++;
				assertTrue(pause <= LONGEST.toMillis(), "never due again after " + pauses);
			}
			pauses.add(pause);
			now += pause;
		}
		assertEquals(attempts.pauses(), pauses);
	}

	@Test
	@DisplayName("a full node's refusal is worth recording once, not on every round")
	void aFullNodesRefusal_isRecordedOnce()
	{
		Redials redials = new Redials(FIRST, LONGEST);
		PeerAddress peer = new PeerAddress("127.0.0.1", 18480);
		redials.dialling(peer);

		assertTrue(redials.full(peer, 0L), "the first refusal is recorded");
		redials.due(0L);
		assertFalse(redials.full(peer, 1L), "the next one on the next round is not");
	}

	@Test
	@DisplayName("the longest pause may be the first one: every pause is then the first")
	void theLongestPause_mayBeTheFirst()
	{
		Redials redials = new Redials(FIRST, FIRST);

		assertEquals(List.of(FIRST, FIRST, FIRST),
			List.of(redials.pauseAfter(1), redials.pauseAfter(2), redials.pauseAfter(3)));
	}

	@ParameterizedTest(name = "a first pause of {0} ms: the loop looks again after {1} ms")
	@CsvSource({ "100, 100", "1000, 1000", "5000, 1000" })
	void theLoop_looksAgainAfterTheFirstPause_butAtLeastEverySecond(final long firstMillis,
		final long tickMillis)
	{
		assertEquals(Duration.ofMillis(tickMillis),
			new Redials(Duration.ofMillis(firstMillis), Redials.LONGEST).tick());
	}

	@Test
	@DisplayName("a configured peer whose connection ended is due again after the first pause, not before")
	void aPeerWhoseConnectionEnded_isDueAfterTheFirstPause()
	{
		Redials redials = new Redials(FIRST, LONGEST);
		PeerAddress peer = new PeerAddress("127.0.0.1", 18480);
		redials.dialling(peer);
		redials.connected(peer);
		long now = 1_000_000L;

		redials.disconnected(peer, now);

		assertEquals(List.of(), redials.due(now + FIRST.toMillis() - 1));
		assertEquals(List.of(peer), redials.due(now + FIRST.toMillis()));
	}

	@Test
	@DisplayName("the default pauses: five seconds first, five minutes at most")
	void theDefaultPauses()
	{
		assertEquals(Duration.ofSeconds(5), Redials.FIRST);
		assertEquals(Duration.ofMinutes(5), Redials.LONGEST);
		assertEquals(Duration.ofSeconds(80), Redials.standard().pauseAfter(5));
		assertEquals(Duration.ofMinutes(5), Redials.standard().pauseAfter(7));
	}

	private static long refusalsOf(final Node node, final PeerAddress address)
	{
		return node.refusals().stream().filter(refusal -> refusal.startsWith(address.toString()))
			.count();
	}
}
