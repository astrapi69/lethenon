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

import static io.github.astrapi69.lethenon.transport.Networks.extended;
import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigInteger;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.CanonicalEncoding;

/**
 * How a node ends a synchronisation with a peer, and what it refuses on the way (ADR 0003,
 * synchronisation), told by a peer that speaks the protocol frame by frame. While a synchronisation
 * runs, a CHAIN answer is taken; once it has ended, the next CHAIN answer is one nobody asked for
 * and disconnects the peer, which is how these tests see that it ended
 */
class SyncEndTest
{

	private static final Bytes OURS = Bytes.of(new byte[] { 8 });

	private static final Bytes THEIRS = Bytes.of(new byte[] { 9 });

	private static final Bytes OTHERS = Bytes.of(new byte[] { 10 });

	/** The genesis block and block 1, so every fork here starts at height 2 */
	private final List<BlockBody> genesis = testGenesis(Bytes.of(new byte[] { 1 }));

	private static List<BlockBody> grown(final List<BlockBody> from, final Bytes miner,
		final int blocks)
	{
		List<BlockBody> chain = from;
		while (chain.size() < blocks)
		{
			chain = extended(chain, miner, List.of());
		}
		return chain;
	}

	private static ChainEntry entry(final long sharedHeight, final List<BlockBody> after)
	{
		return new ChainEntry(sharedHeight, after.stream().map(Blocks::hashOf).toList());
	}

	private static byte[] blocks(final List<BlockBody> blocks)
	{
		return CanonicalEncoding.encodeChain(blocks);
	}

	@Test
	@DisplayName("BLOCKS without a block end the synchronisation: the peer no longer has what it announced")
	void blocksWithoutABlock_endTheSynchronisation() throws IOException
	{
		List<BlockBody> theirs = grown(genesis, THEIRS, 4);
		ChainEntry announced = entry(1L, theirs.subList(2, 4));
		try (Node node = Node.on(genesis);
			RawPeer peer = new RawPeer(node.listen(0), Hello.of(theirs)))
		{
			peer.expect(MessageType.GET_CHAIN);
			peer.send(MessageType.CHAIN, announced.encode());
			assertEquals(new BlockRequest(2L, 2),
				BlockRequest.decode(peer.expect(MessageType.GET_BLOCKS).payload()));

			peer.send(MessageType.BLOCKS, blocks(List.of()));
			peer.send(MessageType.CHAIN, announced.encode());

			peer.expectDisconnect(node, "a CHAIN answer nobody asked for");
			assertEquals(genesis, node.chain());
		}
	}

	@Test
	@DisplayName("BLOCKS whose second block is not the one the peer announced are refused, naming its height")
	void blocksWithABlockThePeerDidNotAnnounce_areRefusedAtItsHeight() throws IOException
	{
		List<BlockBody> theirs = grown(genesis, THEIRS, 4);
		BlockBody another = extended(genesis, OTHERS, List.of()).getLast();
		try (Node node = Node.on(genesis);
			RawPeer peer = new RawPeer(node.listen(0), Hello.of(theirs)))
		{
			peer.expect(MessageType.GET_CHAIN);
			peer.send(MessageType.CHAIN, entry(1L, theirs.subList(2, 4)).encode());
			peer.expect(MessageType.GET_BLOCKS);

			peer.send(MessageType.BLOCKS, blocks(List.of(theirs.get(2), another)));

			peer.expectDisconnect(node,
				"BLOCKS carries at height 3 a block whose hash the peer did not announce");
			assertEquals(genesis, node.chain());
		}
	}

	@Test
	@DisplayName("BLOCKS that arrive after the chain moved away from their fork point end the synchronisation")
	void blocksForAForkPointTheChainLeft_endTheSynchronisation() throws IOException
	{
		List<BlockBody> ours = grown(genesis, OURS, 3);
		List<BlockBody> onOurs = grown(ours, THEIRS, 5);
		List<BlockBody> heavier = grown(genesis, OTHERS, 5);
		ChainEntry fromOurs = entry(2L, onOurs.subList(3, 5));
		try (Node node = Node.on(ours))
		{
			int port = node.listen(0);
			try (RawPeer slow = new RawPeer(port, Hello.of(onOurs)))
			{
				slow.expect(MessageType.GET_CHAIN);
				slow.send(MessageType.CHAIN, fromOurs.encode());
				assertEquals(new BlockRequest(3L, 2),
					BlockRequest.decode(slow.expect(MessageType.GET_BLOCKS).payload()));
				try (RawPeer fast = new RawPeer(port, Hello.of(heavier)))
				{
					fast.expect(MessageType.GET_CHAIN);
					fast.send(MessageType.CHAIN, entry(1L, heavier.subList(2, 5)).encode());
					fast.expect(MessageType.GET_BLOCKS);
					fast.send(MessageType.BLOCKS, blocks(heavier.subList(2, 5)));
					// the switch to the heavier chain, relayed to every other peer
					slow.expect(MessageType.BLOCK);
				}
				assertEquals(heavier, node.chain());

				slow.send(MessageType.BLOCKS, blocks(onOurs.subList(3, 5)));
				slow.send(MessageType.CHAIN, fromOurs.encode());

				slow.expectDisconnect(node, "a CHAIN answer nobody asked for");
				assertEquals(heavier, node.chain());
			}
		}
	}

	@Test
	@DisplayName("a fork that carries no more work is recorded with the height it starts at, and the synchronisation ends")
	void aForkWithNoMoreWork_isRecordedAndEndsTheSynchronisation() throws IOException
	{
		List<BlockBody> ours = grown(genesis, OURS, 4);
		List<BlockBody> lighter = grown(genesis, THEIRS, 3);
		Hello claim = Hello.of(lighter);
		Hello heavy = new Hello(claim.protocolVersion(), claim.chainIdentifier(),
			claim.genesisHash(), claim.bestHeight(), claim.bestHash(), BigInteger.TWO.pow(40));
		ChainEntry announced = entry(1L, lighter.subList(2, 3));
		try (Node node = Node.on(ours); RawPeer peer = new RawPeer(node.listen(0), heavy))
		{
			peer.expect(MessageType.GET_CHAIN);
			peer.send(MessageType.CHAIN, announced.encode());
			assertEquals(new BlockRequest(2L, 1),
				BlockRequest.decode(peer.expect(MessageType.GET_BLOCKS).payload()));

			peer.send(MessageType.BLOCKS, blocks(lighter.subList(2, 3)));
			peer.send(MessageType.CHAIN, announced.encode());

			peer.expectDisconnect(node, "a CHAIN answer nobody asked for");
			assertEquals(1, node.refusals().stream()
				.filter(refusal -> refusal.endsWith(
					"'s fork from height 2 was not followed: 1 blocks carry no more work"))
				.count(), node.refusals().toString());
			assertEquals(ours, node.chain());
		}
	}

	@Test
	@DisplayName("a heavier fork taken whole within one CHAIN answer ends the synchronisation without asking again")
	void aForkTakenWhole_endsTheSynchronisation() throws IOException
	{
		List<BlockBody> ours = grown(genesis, OURS, 3);
		List<BlockBody> heavier = grown(genesis, THEIRS, 4);
		ChainEntry announced = entry(1L, heavier.subList(2, 4));
		try (Node node = Node.on(ours);
			RawPeer peer = new RawPeer(node.listen(0), Hello.of(heavier)))
		{
			peer.expect(MessageType.GET_CHAIN);
			peer.send(MessageType.CHAIN, announced.encode());
			peer.expect(MessageType.GET_BLOCKS);

			peer.send(MessageType.BLOCKS, blocks(heavier.subList(2, 4)));
			peer.send(MessageType.CHAIN, announced.encode());

			peer.expectDisconnect(node, "a CHAIN answer nobody asked for");
			assertEquals(heavier, node.chain());
		}
	}

	@Test
	@DisplayName("after a full CHAIN answer the node asks again, and BLOCKS before the next answer are ones it did not ask for")
	void afterAFullChainAnswer_blocksBeforeTheNextAnswerWereNotAskedFor() throws IOException
	{
		List<BlockBody> theirs = grown(genesis, THEIRS, genesis.size() + ChainEntry.LIMIT);
		try (Node node = Node.on(genesis);
			RawPeer peer = new RawPeer(node.listen(0), Hello.of(theirs)))
		{
			peer.expect(MessageType.GET_CHAIN);
			peer.send(MessageType.CHAIN, entry(1L, theirs.subList(2, theirs.size())).encode());
			Frame next = peer.read();
			for (int batch = 0; next.type() == MessageType.GET_BLOCKS; batch++)
			{
				assertTrue(batch < ChainEntry.LIMIT, "more GET_BLOCKS than announced blocks");
				BlockRequest asked = BlockRequest.decode(next.payload());
				int first = (int)asked.first();
				peer.send(MessageType.BLOCKS, blocks(theirs.subList(first, first + asked.count())));
				next = peer.read();
			}
			assertEquals(MessageType.GET_CHAIN, next.type());
			assertEquals(theirs, node.chain());

			peer.send(MessageType.BLOCKS, blocks(List.of(theirs.getLast())));

			peer.expectDisconnect(node, "BLOCKS that were not asked for");
		}
	}
}
