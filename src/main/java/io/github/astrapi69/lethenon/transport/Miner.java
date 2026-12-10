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

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.stream.IntStream;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.Mining;

/**
 * Mines on a node: the next block on the node's tip, carrying the node's waiting transfers, paid to
 * one account, handed to the node, which verifies, writes and relays it like any block
 * <p>
 * It mines in rounds and looks at the tip between rounds, so a block that arrives from a peer stops
 * work on a tip that is no longer the tip. In a round each of its threads tries up to
 * {@link #ATTEMPTS_PER_ROUND} counters of the same block, thread {@code i} of {@code n} the
 * counters {@code i, i + n, i + 2n, ...}, so no two threads try the same pun; the first thread that
 * finds the block ends the round for the others within {@link #ATTEMPTS_PER_LOOK} attempts (#201).
 * With one thread, the default, it tries the counters of the round in order from 0, as it did
 * before there was a choice.
 * <p>
 * The threads that compute are platform threads: a virtual thread that computes and never waits
 * keeps its carrier, and as many of them as the machine has processors would hold every carrier the
 * node's own virtual threads need to answer its peers.
 */
public final class Miner implements AutoCloseable
{

	/** How many puns each thread tries in one round before the tip is looked at again */
	static final long ATTEMPTS_PER_ROUND = 100_000L;

	/** How many puns a thread tries before it looks whether another thread found the block */
	static final long ATTEMPTS_PER_LOOK = 1_000L;

	private final AtomicBoolean running = new AtomicBoolean(true);

	private final AtomicLong mined = new AtomicLong();

	private final AtomicLongArray tried;

	private final ExecutorService workers;

	private Thread thread;

	private Miner(final int threads)
	{
		tried = new AtomicLongArray(threads);
		workers = Executors.newFixedThreadPool(threads,
			Thread.ofPlatform().daemon().name("lethenon-miner-", 0).factory());
	}

	/**
	 * Starts mining on one thread
	 *
	 * @param node
	 *            the node whose tip and pool it mines on
	 * @param beneficiary
	 *            the account the blocks pay
	 * @param pun
	 *            the words mining varies
	 * @return the running miner
	 */
	public static Miner start(final Node node, final Bytes beneficiary, final String pun)
	{
		return start(node, beneficiary, pun, 1);
	}

	/**
	 * Starts mining on the given number of threads (#201)
	 *
	 * @param node
	 *            the node whose tip and pool it mines on
	 * @param beneficiary
	 *            the account the blocks pay
	 * @param pun
	 *            the words mining varies
	 * @param threads
	 *            how many threads mine, from 1 to the processors of the machine
	 * @return the running miner
	 * @throws IllegalArgumentException
	 *             when the number of threads is outside that range
	 */
	public static Miner start(final Node node, final Bytes beneficiary, final String pun,
		final int threads)
	{
		Miner miner = new Miner(requireThreads(threads));
		miner.thread = Thread.ofVirtual().name("lethenon-miner")
			.start(() -> miner.mine(node, beneficiary, pun));
		return miner;
	}

	/**
	 * Checks a number of mining threads: from 1 to as many as the machine has processors, since a
	 * thread more than that only takes turns with the others (#201)
	 *
	 * @param threads
	 *            the number asked for
	 * @return the number, when it is in range
	 * @throws IllegalArgumentException
	 *             naming the range and the number, when it is not
	 */
	public static int requireThreads(final int threads)
	{
		int processors = Runtime.getRuntime().availableProcessors();
		if (threads < 1 || threads > processors)
		{
			throw new IllegalArgumentException("mining runs on 1 to " + processors
				+ " threads, the processors this machine has, not on " + threads);
		}
		return threads;
	}

	/**
	 * How many threads this miner mines on (#201)
	 *
	 * @return the number given when it was started, 1 by default
	 */
	public int threads()
	{
		return tried.length();
	}

	/**
	 * How many blocks this miner found that the node adopted
	 *
	 * @return the count
	 */
	public long minedBlocks()
	{
		return mined.get();
	}

	/**
	 * How many counters each thread has tried, counted in whole looks of
	 * {@link #ATTEMPTS_PER_LOOK}: one entry for each thread
	 *
	 * @return the counts, a copy
	 */
	long[] triedByThread()
	{
		return IntStream.range(0, tried.length()).mapToLong(tried::get).toArray();
	}

	private void mine(final Node node, final Bytes beneficiary, final String pun)
	{
		while (running.get())
		{
			BlockBody next = Mining.nextBlock(Chain.TEST_IDENTIFIER, node.chain(), beneficiary,
				node.pending(), pun, System.currentTimeMillis());
			Optional<BlockBody> found = round(next);
			if (found.isPresent() && node.submitBlock(found.get()))
			{
				mined.incrementAndGet();
			}
		}
	}

	private Optional<BlockBody> round(final BlockBody next)
	{
		int threads = tried.length();
		AtomicReference<BlockBody> found = new AtomicReference<>();
		List<Callable<Void>> parts = IntStream.range(0, threads)
			.<Callable<Void>> mapToObj(part -> () -> {
				minePart(next, part, threads, () -> found.get() != null || !running.get(),
					attempts -> tried.addAndGet(part, attempts))
						.ifPresent(block -> found.compareAndSet(null, block));
				return null;
			}).toList();
		try
		{
			for (Future<Void> part : workers.invokeAll(parts))
			{
				part.get();
			}
		}
		catch (InterruptedException interrupted)
		{
			Thread.currentThread().interrupt();
			running.set(false);
		}
		catch (ExecutionException failed)
		{
			throw new IllegalStateException("a mining thread failed: " + failed.getCause(),
				failed.getCause());
		}
		return Optional.ofNullable(found.get());
	}

	/**
	 * The work of thread {@code part} of {@code threads} in one round: its counters of the block, a
	 * look of {@link #ATTEMPTS_PER_LOOK} at a time, until it finds the block, has tried
	 * {@link #ATTEMPTS_PER_ROUND} of them, or the round is over. It always takes the first look, so
	 * that every thread of a round tries its counters (#201).
	 *
	 * @param next
	 *            the block to mine
	 * @param part
	 *            the thread, from 0
	 * @param threads
	 *            how many threads share the block
	 * @param roundOver
	 *            asked after each look: whether another thread found the block or the miner stops
	 * @param looked
	 *            told the attempts of each look
	 * @return the mined block, or empty when this thread did not find it
	 */
	static Optional<BlockBody> minePart(final BlockBody next, final int part, final int threads,
		final BooleanSupplier roundOver, final LongConsumer looked)
	{
		long done = 0L;
		do
		{
			Optional<BlockBody> block = Blocks.mine(next, ATTEMPTS_PER_LOOK, part + done * threads,
				threads);
			looked.accept(ATTEMPTS_PER_LOOK);
			done += ATTEMPTS_PER_LOOK;
			if (block.isPresent())
			{
				return block;
			}
		}
		while (done < ATTEMPTS_PER_ROUND && !roundOver.getAsBoolean());
		return Optional.empty();
	}

	/**
	 * Stops after the look in progress
	 */
	@Override
	public void close()
	{
		running.set(false);
		try
		{
			thread.join(Duration.ofSeconds(30));
		}
		catch (InterruptedException interrupted)
		{
			Thread.currentThread().interrupt();
		}
		finally
		{
			workers.shutdown();
		}
	}
}
