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
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.ChainFile;

/**
 * The genesis block a sync takes from one of the test network's seed nodes (#342). Every test here
 * reaches the seed's onion address only through the test SOCKS5 server, which answers for it with a
 * local node; nothing dials the real seed.
 */
class SeedGenesisTest
{

	private static final Duration WITHIN = Duration.ofSeconds(20);

	private static final PeerAddress SEED = TestNetworkSeeds.ONION.getFirst();

	/** A test chain of its own: its genesis block is not the one the seeds serve */
	private final List<BlockBody> foreign = testGenesis(Bytes.of(new byte[] { 3 }));

	@TempDir
	Path directory;

	@Test
	@DisplayName("today: a sync from a seed's address takes whatever genesis block the node there sends")
	void aSyncFromASeed_takesWhateverGenesisTheSeedSends() throws IOException
	{
		assertNotEquals(TestNetworkSeeds.GENESIS_HASH, Blocks.hashOf(foreign.getFirst()));
		ChainFile file = new ChainFile(directory.resolve("empty.lethenon"));
		try (Socks5Server socks = Socks5Server.start(); Node stand = Node.on(foreign))
		{
			socks.route(SEED.host(), SEED.port(), stand.listen(0));

			Sync.once(file, SEED, WITHIN, Outbound.through(socks.address()));
		}

		assertEquals(foreign, file.require());
	}
}
