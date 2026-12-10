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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.Amount;
import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.Destination;
import io.github.astrapi69.lethenon.Replay;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.SignedTransaction;
import io.github.astrapi69.lethenon.TransactionBody;
import io.github.astrapi69.lethenon.Wallet;

/**
 * A node that mines extends its chain from its pool, and the other nodes follow (ADR 0003, the node
 * command)
 */
class MinerTest
{

	private static final Bytes MINER = Bytes.of(new byte[] { 9 });

	private final Wallet holder = Wallet.create();

	private final Bytes account = holder.spendKey(SignatureSuite.ED25519);

	private final List<BlockBody> genesis = testGenesis(account);

	private SignedTransaction transfer(final long nonce)
	{
		return holder.sign(
			new TransactionBody(Chain.TEST_IDENTIFIER, nonce, account,
				Destination.direct(Bytes.of(new byte[] { 7 })), Amount.ofLeth(3L), Amount.ZERO, ""),
			SignatureSuite.ED25519);
	}

	@Test
	@DisplayName("a mining node carries the waiting transfer, and the other node follows")
	void aMiningNode_carriesTheWaitingTransfer_andTheOtherFollows() throws IOException
	{
		SignedTransaction first = transfer(0L);
		try (Node mining = Node.on(genesis); Node following = Node.on(genesis))
		{
			following.connect("127.0.0.1", mining.listen(0));
			await("the handshake", () -> mining.peers().size() == 1);
			mining.submitTransfer(first);
			await("the transfer at the other node", () -> following.pending().size() == 1);

			try (Miner miner = Miner.start(mining, MINER, "a pun"))
			{
				await("three blocks at the other node", () -> following.chain().size() >= 3);
				await("every pool empty",
					() -> mining.pending().isEmpty() && following.pending().isEmpty());
			}

			List<BlockBody> chain = following.chain();
			assertEquals(1L, Replay.verify(chain).transactions());
			assertEquals(MINER, chain.getLast().beneficiary());
		}
	}

	@Test
	@DisplayName("a miner started without a number mines on one thread (#201)")
	void aMinerWithoutANumber_minesOnOneThread() throws IOException
	{
		try (Node mining = Node.on(genesis); Miner miner = Miner.start(mining, MINER, "a pun"))
		{
			await("a block", () -> mining.chain().size() >= 2);

			assertEquals(1, miner.threads());
			assertEquals(1, miner.triedByThread().length);
		}
	}

	@Test
	@DisplayName("two threads mine blocks that verify, and each of them tries counters (#201)")
	void twoThreads_mineBlocksThatVerify_andEachTries() throws IOException
	{
		assumeTrue(Runtime.getRuntime().availableProcessors() >= 2,
			"two mining threads need a machine with two processors");
		try (Node mining = Node.on(genesis))
		{
			long[] tried;
			try (Miner miner = Miner.start(mining, MINER, "a pun", 2))
			{
				await("three blocks", () -> mining.chain().size() >= 4);
				tried = miner.triedByThread();
			}

			Replay.verify(mining.chain());
			assertEquals(2, tried.length);
			assertTrue(Arrays.stream(tried).allMatch(count -> count >= Miner.ATTEMPTS_PER_LOOK),
				Arrays.toString(tried));
		}
	}

	record Threads(String name, int threads) {
		@Override
		public String toString()
		{
			return name;
		}
	}

	static List<Threads> takenThreads()
	{
		return List.of(new Threads("one thread", 1), new Threads("as many threads as processors",
			Runtime.getRuntime().availableProcessors()));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("takenThreads")
	@DisplayName("a miner runs on 1 to as many threads as the machine has processors (#201)")
	void oneToTheProcessors_areTaken(final Threads threads)
	{
		assertEquals(threads.threads(), Miner.requireThreads(threads.threads()));
	}

	static List<Threads> refusedThreads()
	{
		return List.of(new Threads("no thread", 0), new Threads("a negative number", -1),
			new Threads("one thread more than processors",
				Runtime.getRuntime().availableProcessors() + 1));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("refusedThreads")
	@DisplayName("any other number of threads is refused with the range and the number (#201)")
	void anyOtherNumber_isRefused(final Threads threads)
	{
		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
			() -> Miner.requireThreads(threads.threads()));

		assertEquals(
			"mining runs on 1 to " + Runtime.getRuntime().availableProcessors()
				+ " threads, the processors this machine has, not on " + threads.threads(),
			refused.getMessage());
	}

	@Test
	@DisplayName("starting a miner checks the number of threads as well (#201)")
	void startingAMiner_checksTheThreads() throws IOException
	{
		int tooMany = Runtime.getRuntime().availableProcessors() + 1;
		try (Node mining = Node.on(genesis))
		{
			IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
				() -> Miner.start(mining, MINER, "a pun", tooMany));

			assertTrue(refused.getMessage().endsWith("not on " + tooMany), refused.getMessage());
		}
	}

	/** A block that is the same in every run, so which counter mines it is known in advance */
	private static BlockBody aBlockOfDifficulty(final int difficulty)
	{
		return new BlockBody(Chain.IDENTIFIER, 1L, Bytes.of(new byte[32]), MINER, List.of(),
			1_759_000_000_000L, difficulty, "counted, not watched");
	}

	static List<Threads> parts()
	{
		return List.of(new Threads("part 0 of 1", 1), new Threads("part 1 of 2", 2),
			new Threads("part 2 of 3", 3), new Threads("part 3 of 4", 4));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("parts")
	@DisplayName("the last thread of a round tries its own counters of the block, i, i + n and on, and finds the first of them that mines it (#201)")
	void aThread_triesItsOwnCounters(final Threads part)
	{
		BlockBody block = aBlockOfDifficulty(6);
		int last = part.threads() - 1;
		BlockBody expected = Blocks.mine(block, Miner.ATTEMPTS_PER_ROUND, last, part.threads())
			.orElseThrow();

		assertEquals(Optional.of(expected),
			Miner.minePart(block, last, part.threads(), () -> false, attempts -> {
			}));
	}

	@Test
	@DisplayName("a thread whose round is over stops after the look in progress (#201)")
	void aThreadWhoseRoundIsOver_stopsAfterTheLook()
	{
		BlockBody block = aBlockOfDifficulty(24);
		assertTrue(Blocks.mine(block, Miner.ATTEMPTS_PER_ROUND, 0L, 1).isEmpty(),
			"the premise: none of the counters of a round mines it");
		AtomicLong looked = new AtomicLong();

		assertFalse(Miner.minePart(block, 0, 1, () -> true, looked::addAndGet).isPresent());
		assertEquals(Miner.ATTEMPTS_PER_LOOK, looked.get());
	}

	@Test
	@DisplayName("a thread tries the counters of one round and no more (#201)")
	void aThread_triesOneRoundAndNoMore()
	{
		BlockBody block = aBlockOfDifficulty(24);
		AtomicLong looked = new AtomicLong();

		assertFalse(Miner.minePart(block, 0, 1, () -> false, looked::addAndGet).isPresent());
		assertEquals(Miner.ATTEMPTS_PER_ROUND, looked.get());
	}
}
