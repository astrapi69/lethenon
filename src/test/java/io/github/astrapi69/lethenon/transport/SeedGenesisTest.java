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

import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.ChainFixtures;

/**
 * The genesis block a sync takes from one of the test network's seed nodes (#342). Every test here
 * reaches a seed's address only through the test SOCKS5 server, which answers for it with a local
 * node; nothing dials the real seed.
 */
class SeedGenesisTest
{

	private static final Duration WITHIN = Duration.ofSeconds(20);

	/** A test chain of its own: its genesis block is not the one the seeds serve */
	private final List<BlockBody> foreign = testGenesis(Bytes.of(new byte[] { 3 }));

	@TempDir
	Path directory;

	/**
	 * A seed of each kind: the first clearnet address and the first onion address
	 */
	static Stream<PeerAddress> seeds()
	{
		return Stream.of(TestNetworkSeeds.CLEARNET.getFirst(), TestNetworkSeeds.ONION.getFirst());
	}

	@ParameterizedTest(name = "seed {0}")
	@MethodSource("seeds")
	@DisplayName("a sync from a seed's address refuses another genesis block than the seeds serve, and writes nothing")
	void aSyncFromASeed_refusesAnotherGenesis(final PeerAddress seed)
	{
		assertNotEquals(TestNetworkSeeds.GENESIS_HASH, Blocks.hashOf(foreign.getFirst()));
		Path empty = directory.resolve("empty.lethenon");

		IOException refused = assertThrows(IOException.class,
			() -> syncThroughAStandIn(empty, seed, foreign));

		String message = refused.getMessage();
		assertTrue(message.contains(seed.toString()), message);
		assertTrue(message.contains(Blocks.hashOf(foreign.getFirst()).toString()), message);
		assertTrue(message.contains(TestNetworkSeeds.GENESIS_HASH.toString()), message);
		assertFalse(Files.exists(empty), "a refused sync writes no chain file");
	}

	@ParameterizedTest(name = "seed {0}")
	@MethodSource("seeds")
	@DisplayName("a sync from a seed's address takes the test network's genesis block")
	void aSyncFromASeed_takesTheTestNetworksGenesis(final PeerAddress seed) throws IOException
	{
		List<BlockBody> testNetwork = ChainFixtures.testNetworkGenesis();
		Path empty = directory.resolve("empty.lethenon");

		syncThroughAStandIn(empty, seed, testNetwork);

		assertEquals(testNetwork, new ChainFile(empty).require());
	}

	@Test
	@DisplayName("a sync from a peer that is not a seed still takes its genesis block on first use")
	void aSyncFromAnotherPeer_takesItsGenesisOnFirstUse() throws IOException
	{
		ChainFile file = new ChainFile(directory.resolve("empty.lethenon"));
		try (Node peer = Node.on(foreign))
		{
			int port = peer.listen(0);

			Sync.once(file, new PeerAddress("127.0.0.1", port), WITHIN);
		}

		assertEquals(foreign, file.require());
	}

	/**
	 * Syncs an empty chain file from the given address, which the test SOCKS5 server routes to a
	 * local node on the given chain
	 */
	private static void syncThroughAStandIn(final Path chainFile, final PeerAddress address,
		final List<BlockBody> chain) throws IOException
	{
		try (Socks5Server socks = Socks5Server.start(); Node stand = Node.on(chain))
		{
			socks.route(address.host(), address.port(), stand.listen(0));

			Sync.once(new ChainFile(chainFile), address, WITHIN, Outbound.through(socks.address()));
		}
	}
}
