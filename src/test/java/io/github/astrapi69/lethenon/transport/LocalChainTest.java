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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.astrapi69.lethenon.Amount;
import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.BlockLimits;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.CanonicalEncoding;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.Destination;
import io.github.astrapi69.lethenon.Replay;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.SignedTransaction;
import io.github.astrapi69.lethenon.TransactionBody;
import io.github.astrapi69.lethenon.Wallet;

/**
 * What a peer's chain means for a node's own, decided without a socket
 */
class LocalChainTest
{

	private static final Bytes MINER = Bytes.of(new byte[] { 9 });

	/** What a BLOCKS frame holds besides its blocks: its type byte, the version and the count */
	private static final int FRAME_OVERHEAD = 1 + 1 + Long.BYTES;

	/** Block 0 alone: nothing here spends, so the holder's block 1 would only shift the heights */
	private final List<BlockBody> genesis = testGenesis(Bytes.of(new byte[] { 1 })).subList(0, 1);

	private final List<BlockBody> two = extended(extended(genesis, MINER, List.of()), MINER,
		List.of());

	private final List<BlockBody> four = extended(extended(two, MINER, List.of()), MINER,
		List.of());

	private static LocalChain on(final List<BlockBody> chain)
	{
		return new LocalChain(chain, Replay.verify(chain));
	}

	private static List<Bytes> hashesOf(final List<BlockBody> blocks)
	{
		return blocks.stream().map(Blocks::hashOf).toList();
	}

	@Test
	@DisplayName("a peer whose chain extends this one is fetched from the tip on")
	void aChainThatExtendsThisOne_isFetchedFromTheTip() throws ProtocolViolation
	{
		LocalChain.Plan plan = on(two).plan(new ChainEntry(0L, hashesOf(four.subList(1, 5))));

		Fetch fetch = assertInstanceOfFetching(plan);
		assertEquals(2L, fetch.base(), "the hashes this chain has are skipped");
		assertEquals(3L, fetch.nextHeight());
		assertEquals(hashesOf(four.subList(3, 5)), fetch.expected());
		assertFalse(fetch.more());
	}

	@Test
	@DisplayName("a full answer is marked so that a further GET_CHAIN follows")
	void aFullAnswer_isMarkedForMore() throws ProtocolViolation
	{
		List<Bytes> full = java.util.Collections.nCopies(ChainEntry.LIMIT,
			Bytes.of(new byte[] { 3 }));

		assertTrue(assertInstanceOfFetching(on(genesis).plan(new ChainEntry(0L, full))).more());
	}

	@Test
	@DisplayName("a peer that has nothing this chain lacks is left alone")
	void aChainThatIsAPrefix_meansNothing() throws ProtocolViolation
	{
		assertEquals(new LocalChain.Plan.Nothing(),
			on(four).plan(new ChainEntry(0L, hashesOf(two.subList(1, 3)))));
		assertEquals(new LocalChain.Plan.Nothing(), on(four).plan(new ChainEntry(4L, List.of())));
	}

	@Test
	@DisplayName("an answer sharing a height this chain does not have is a protocol violation")
	void anAnswerBeyondTheTip_isAViolation()
	{
		ProtocolViolation violation = assertThrows(ProtocolViolation.class,
			() -> on(two).plan(new ChainEntry(3L, List.of())));

		assertEquals("a CHAIN answer sharing height 3 of a locator whose newest block is at 2",
			violation.getMessage());
	}

	@Test
	@DisplayName("a peer whose chain leaves this one below the tip is fetched from the fork point")
	void aChainThatLeavesBelowTheTip_isFetchedFromTheForkPoint() throws ProtocolViolation
	{
		List<BlockBody> theirs = extended(genesis, Bytes.of(new byte[] { 8 }), List.of());

		Fetch fetch = assertInstanceOfFetching(
			on(two).plan(new ChainEntry(0L, hashesOf(theirs.subList(1, 2)))));

		assertEquals(0L, fetch.base());
		assertEquals(Blocks.hashOf(genesis.getFirst()), fetch.baseHash());
		assertEquals(1L, fetch.nextHeight());
	}

	private static Fetch fetchOn(final List<BlockBody> base, final List<BlockBody> fetched)
	{
		return new Fetch(base.size() - 1L, Blocks.hashOf(base.getLast()), List.of(), fetched,
			false);
	}

	@Test
	@DisplayName("a candidate with more work becomes the chain, and the rest of the fetch goes on")
	void aCandidateWithMoreWork_becomesTheChain() throws ProtocolViolation
	{
		List<BlockBody> theirs = extended(
			extended(extended(genesis, Bytes.of(new byte[] { 8 }), List.of()), MINER, List.of()),
			MINER, List.of());
		LocalChain local = on(two);

		LocalChain.Outcome outcome = local.consider(fetchOn(genesis, theirs.subList(1, 4)));

		assertEquals(theirs, local.blocks());
		assertEquals(
			new LocalChain.Outcome.Switched(
				new Fetch(3L, Blocks.hashOf(theirs.getLast()), List.of(), List.of(), false)),
			outcome);
		assertTrue(local.knows(theirs.getLast()));
		assertFalse(local.knows(two.getLast()), "the dropped blocks are forgotten");
		assertEquals(Locator.of(hashesOf(theirs)), local.locator(),
			"the locator names the new chain and nothing of the dropped one");
	}

	@Test
	@DisplayName("a candidate with equal work waits, and the chain seen first stays")
	void aCandidateWithEqualWork_waits() throws ProtocolViolation
	{
		List<BlockBody> theirs = extended(extended(genesis, Bytes.of(new byte[] { 8 }), List.of()),
			MINER, List.of());
		LocalChain local = on(two);
		Fetch fetch = fetchOn(genesis, theirs.subList(1, 3));

		assertEquals(new LocalChain.Outcome.Waiting(fetch), local.consider(fetch));
		assertEquals(two, local.blocks());
	}

	@Test
	@DisplayName("a fetch whose base the chain no longer has is stale")
	void aFetchWhoseBaseIsGone_isStale() throws ProtocolViolation
	{
		List<BlockBody> theirs = extended(genesis, Bytes.of(new byte[] { 8 }), List.of());

		assertEquals(new LocalChain.Outcome.Stale(),
			on(two).consider(fetchOn(theirs, four.subList(3, 5))));
		assertEquals(new LocalChain.Outcome.Stale(), on(two).consider(fetchOn(four, List.of())));
		assertEquals(new LocalChain.Outcome.Stale(),
			on(two).consider(fetchOn(four.subList(0, 4), List.of())), "a base one above the tip");
	}

	@Test
	@DisplayName("a heavier candidate that does not verify is refused and changes nothing")
	void aHeavierCandidateThatDoesNotVerify_isRefused()
	{
		List<BlockBody> broken = List.of(four.get(1), four.get(2), four.get(4));
		LocalChain local = on(two);

		assertThrows(ProtocolViolation.class, () -> local.consider(fetchOn(genesis, broken)));
		assertEquals(two, local.blocks());
	}

	@Test
	@DisplayName("a locator answered from a long chain gets the full limit of hashes after the block it shares")
	void aLocatorAnsweredFromALongChain_getsTheFullLimit() throws ProtocolViolation
	{
		List<BlockBody> chain = genesis;
		while (chain.size() < ChainEntry.LIMIT + 2)
		{
			chain = extended(chain, MINER, List.of());
		}

		ChainEntry answer = on(chain).answer(new Locator(hashesOf(genesis)));

		assertEquals(new ChainEntry(0L, hashesOf(chain.subList(1, ChainEntry.LIMIT + 1))), answer);
	}

	@Test
	@DisplayName("blocks that fill a BLOCKS frame to the byte go in one frame, and the frame is within the limit")
	void blocksThatFillAFrameToTheByte_goInOneFrame() throws IOException
	{
		List<BlockBody> chain = blocksOfExactly(Frames.MAXIMUM_FRAME - FRAME_OVERHEAD);
		List<BlockBody> filling = chain.subList(1, chain.size() - 1);
		assertEquals(Frames.MAXIMUM_FRAME - FRAME_OVERHEAD,
			filling.stream().mapToLong(CanonicalEncoding::blockSize).sum(),
			"the premise: the blocks fill the frame to the byte");
		LocalChain local = new LocalChain(chain, Replay.verify(genesis));

		List<BlockBody> sent = local.blocksFor(new BlockRequest(1L, chain.size() - 1));

		assertEquals(heightsOf(filling), heightsOf(sent),
			"every block that fits, and the one after them waits for the next request");
		ByteArrayOutputStream wire = new ByteArrayOutputStream();
		Frames.write(new DataOutputStream(wire),
			new Frame(MessageType.BLOCKS, CanonicalEncoding.encodeChain(sent)));
		assertEquals(Integer.BYTES + Frames.MAXIMUM_FRAME, wire.size(),
			"the frame is as long as the limit allows");
	}

	private static List<Long> heightsOf(final List<BlockBody> blocks)
	{
		return blocks.stream().map(BlockBody::height).toList();
	}

	/**
	 * The genesis block, then blocks that are together exactly the given number of bytes, then one
	 * block more. They are built, not mined: answering GET_BLOCKS counts the bytes of blocks that
	 * were verified when they came, and verifies nothing itself
	 */
	private List<BlockBody> blocksOfExactly(final long bytes)
	{
		Wallet sender = Wallet.create();
		SignedTransaction full = transferWithMemo(sender, TransactionBody.MEMO_LIMIT);
		List<BlockBody> chain = new ArrayList<>(genesis);
		int perBlock = (BlockLimits.MAXIMUM_BLOCK_BYTES
			- CanonicalEncoding.blockSize(next(chain, List.of(), "")))
			/ CanonicalEncoding.sizeInBlock(full);
		List<SignedTransaction> fullBlock = Collections.nCopies(perBlock, full);
		long fullBlockSize = CanonicalEncoding.blockSize(next(chain, fullBlock, ""));
		long remaining = bytes;
		while (remaining > fullBlockSize)
		{
			chain.add(next(chain, fullBlock, ""));
			remaining -= fullBlockSize;
		}
		long free = remaining
			- CanonicalEncoding.blockSize(next(chain, List.of(transferWithMemo(sender, 0)), ""));
		List<SignedTransaction> last = new ArrayList<>(
			Collections.nCopies((int)(free / CanonicalEncoding.sizeInBlock(full)), full));
		int rest = (int)(free % CanonicalEncoding.sizeInBlock(full));
		int punLength = Math.min(rest, BlockBody.PUN_LIMIT);
		last.add(transferWithMemo(sender, rest - punLength));
		chain.add(next(chain, last, "p".repeat(punLength)));
		chain.add(next(chain, List.of(), "one more"));
		return chain;
	}

	private static BlockBody next(final List<BlockBody> chain,
		final List<SignedTransaction> transfers, final String pun)
	{
		BlockBody tip = chain.getLast();
		return new BlockBody(Chain.TEST_IDENTIFIER, chain.size(), Blocks.hashOf(tip), MINER,
			transfers, tip.timestamp() + 1L, tip.difficulty(), pun);
	}

	private static SignedTransaction transferWithMemo(final Wallet sender, final int memoLength)
	{
		Bytes account = sender.spendKey(SignatureSuite.ED25519);
		return sender.sign(new TransactionBody(Chain.TEST_IDENTIFIER, 0L, account,
			Destination.direct(Bytes.of(new byte[] { 7 })), Amount.ofLeth(1L), Amount.ZERO,
			"m".repeat(memoLength)), SignatureSuite.ED25519);
	}

	private static Fetch assertInstanceOfFetching(final LocalChain.Plan plan)
	{
		if (plan instanceof LocalChain.Plan.Fetching fetching)
		{
			return fetching.fetch();
		}
		throw new AssertionError("expected blocks to fetch, and the plan is " + plan);
	}
}
