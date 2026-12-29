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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.ChainFixtures;
import io.github.astrapi69.lethenon.Genesis;

/**
 * The test network's seed nodes in the code (#197): which addresses a node dials, and for which
 * chain. The genesis block is the test network's own, taken from seed node 1's chain
 * ({@code src/test/resources/chain/README.md}).
 */
class TestNetworkSeedsTest
{

	private static final PeerAddress ONION_SEED = TestNetworkSeeds.ONION.getFirst();

	/**
	 * An address and the genesis hash a node holds it to (#342)
	 *
	 * @param description
	 *            what the address is
	 * @param address
	 *            the address
	 * @param expected
	 *            the hash, or empty for an address whose genesis is taken on first use
	 */
	record ServedCase(String description, PeerAddress address, Optional<Bytes> expected) {

		@Override
		public String toString()
		{
			return description;
		}
	}

	static Stream<ServedCase> servedCases()
	{
		Optional<Bytes> seeds = Optional.of(TestNetworkSeeds.GENESIS_HASH);
		Stream<ServedCase> withoutTor = TestNetworkSeeds.CLEARNET.stream()
			.flatMap(seed -> Stream.of(new ServedCase("the seed " + seed, seed, seeds),
				new ServedCase("the host of " + seed + " on the next port",
					new PeerAddress(seed.host(), seed.port() + 1), Optional.empty())));
		return Stream
			.concat(withoutTor,
				Stream.of(new ServedCase("an onion seed", ONION_SEED, seeds),
					new ServedCase("an onion seed written in upper case",
						new PeerAddress(ONION_SEED.host().toUpperCase(Locale.ROOT),
							ONION_SEED.port()),
						seeds),
					new ServedCase("this machine on the seeds' port",
						new PeerAddress("127.0.0.1", ONION_SEED.port()), Optional.empty()),
					new ServedCase("the onion seed's host on the port before",
						new PeerAddress(ONION_SEED.host(), ONION_SEED.port() - 1),
						Optional.empty()),
					new ServedCase("another onion address on the seeds' port",
						new PeerAddress("a".repeat(56) + ".onion", ONION_SEED.port()),
						Optional.empty())));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("servedCases")
	@DisplayName("a seed's address is held to the genesis hash in the code, any other address to none")
	void genesisServedAt_namesTheSeedsGenesisForASeedOnly(final ServedCase served)
	{
		assertEquals(served.expected(), TestNetworkSeeds.genesisServedAt(served.address()));
	}


	@Test
	@DisplayName("the genesis hash in the code is the hash of the test network's genesis block")
	void theGenesisHash_isTheTestNetworksGenesis()
	{
		assertEquals(TestNetworkSeeds.GENESIS_HASH,
			Blocks.hashOf(ChainFixtures.testNetworkGenesis().getFirst()));
	}

	@Test
	@DisplayName("the seeds serve an empty chain file and the test network's chain, not a chain of its own")
	void theSeeds_serveTheTestNetworkOnly()
	{
		assertTrue(TestNetworkSeeds.serve(List.of()));
		assertTrue(TestNetworkSeeds.serve(ChainFixtures.testNetworkGenesis()));
		assertFalse(TestNetworkSeeds
			.serve(List.of(Genesis.start(Chain.TEST_IDENTIFIER, "a chain of its own", 0L))));
	}

	@Test
	@DisplayName("without Tor the seeds' IP addresses, of which there is none at present, with Tor their onion addresses, never a local one")
	void theRoute_choosesTheAddresses()
	{
		assertEquals(TestNetworkSeeds.CLEARNET, TestNetworkSeeds.reachedThrough(false));
		assertEquals(TestNetworkSeeds.ONION, TestNetworkSeeds.reachedThrough(true));
		assertEquals(List.of(), TestNetworkSeeds.CLEARNET);
		assertFalse(TestNetworkSeeds.ONION.isEmpty());
		assertTrue(TestNetworkSeeds.CLEARNET.stream()
			.noneMatch(address -> address.isOnion() || address.isLocal()));
		assertTrue(TestNetworkSeeds.ONION.stream().allMatch(PeerAddress::isOnion));
	}
}
