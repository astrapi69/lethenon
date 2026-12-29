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
package io.github.astrapi69.lethenon.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.CanonicalEncoding;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.Genesis;
import io.github.astrapi69.lethenon.Mining;
import io.github.astrapi69.lethenon.Replay;
import io.github.astrapi69.lethenon.transport.Node;

/**
 * lethenon node: a node of the test network as a command of its own (ADR 0003)
 */
class NodeCommandTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private Path chain;

	private String password;

	private String wallet;

	@BeforeEach
	void aWallet()
	{
		chain = directory.resolve("chain.lethenon");
		password = aPassword();
		wallet = directory.resolve("miner.wallet").toString();
		assertEquals(0, run(password, "wallet", "create", "--wallet", wallet), err);
	}

	@Test
	@DisplayName("node --mine --no-default-peers on an empty file starts a test chain and mines on it")
	void mineOnAnEmptyFile_startsATestChainAndMines() throws Exception
	{
		Set<Thread> minersBefore = minerThreads();

		assertEquals(0, run(password, "node", "--chain", chain.toString(), "--listen", "0",
			"--no-default-peers", "--mine", "--wallet", wallet, "--for", "2"), err);

		List<BlockBody> blocks = new ChainFile(chain).require();
		assertEquals(Chain.TEST_IDENTIFIER, blocks.getFirst().chainIdentifier());
		assertTrue(blocks.size() >= 2, blocks.size() + " blocks");
		Replay.verify(blocks);
		assertTrue(out.contains("mined the genesis block of " + Chain.TEST_IDENTIFIER), out);
		assertTrue(out.contains("listening on 0.0.0.0 port"), out);
		assertTrue(
			out.contains("stopped at height " + (blocks.size() - 1) + ", mined "
				+ (blocks.size() - 1) + " block(s)"),
			"every block after the genesis block is the miner's: " + out);
		assertTrue(minerThreadsEnd(minersBefore), "the miner stops with the node");
	}

	/**
	 * The threads a miner mines on, by the names Miner gives them; virtual ones are not listed, its
	 * workers are
	 */
	private static Set<Thread> minerThreads()
	{
		return Thread.getAllStackTraces().keySet().stream()
			.filter(thread -> thread.getName().startsWith("lethenon-miner"))
			.collect(Collectors.toSet());
	}

	/**
	 * Whether the miner threads started since the given ones have ended, within 10 seconds
	 */
	private static boolean minerThreadsEnd(final Set<Thread> before) throws InterruptedException
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < deadline)
		{
			Set<Thread> started = new HashSet<>(minerThreads());
			started.removeAll(before);
			if (started.isEmpty())
			{
				return true;
			}
			Thread.sleep(50);
		}
		return false;
	}

	@Test
	@DisplayName("node --peer on an empty file takes the peer's chain")
	void aPeerOnAnEmptyFile_takesThePeersChain() throws IOException
	{
		assertEquals(0,
			run(password, "mine", "--testnet", "--chain", chain.toString(), "--wallet", wallet),
			err);
		assertEquals(0, run(password, "mine", "--chain", chain.toString(), "--wallet", wallet),
			err);
		List<BlockBody> theirs = new ChainFile(chain).require();
		Path empty = directory.resolve("empty.lethenon");
		try (Node peer = Node.serving(new ChainFile(chain)))
		{
			int port = peer.listen(0);

			assertEquals(0, run("", "node", "--chain", empty.toString(), "--listen", "0", "--peer",
				"127.0.0.1:" + port, "--for", "2"), err);
		}

		assertEquals(theirs, new ChainFile(empty).require());
	}

	@Test
	@DisplayName("a main chain file is refused")
	void aMainChain_isRefused() throws Exception
	{
		// a main chain file as the start day writes it; this build does not start one itself
		Files
			.write(chain,
				CanonicalEncoding
					.encodeChain(List.of(Blocks
						.mine(Mining.nextBlock(Chain.IDENTIFIER, List.of(), Genesis.NOBODY,
							List.of(), "main", System.currentTimeMillis()), 1_000_000L)
						.orElseThrow())));

		assertEquals(1, run("", "node", "--chain", chain.toString(), "--listen", "0", "--for", "1"),
			out);
		assertTrue(err.contains("'" + Chain.TEST_IDENTIFIER + "'"), err);
	}

	@Test
	@DisplayName("--mine without --wallet fails with a message")
	void mineWithoutAWallet_fails()
	{
		assertEquals(1,
			run("", "node", "--chain", chain.toString(), "--listen", "0", "--mine", "--for", "1"),
			out);
		assertTrue(err.contains("--wallet"), err);
	}

	@Test
	@DisplayName("node --mine --threads mines on that many threads and says so (#201)")
	void mineOnTwoThreads_minesAndSaysSo() throws IOException
	{
		int threads = Math.min(2, Runtime.getRuntime().availableProcessors());

		assertEquals(0,
			run(password, "node", "--chain", chain.toString(), "--listen", "0",
				"--no-default-peers", "--mine", "--wallet", wallet, "--threads",
				String.valueOf(threads), "--for", "2", "--status-every", "1"),
			err);

		List<BlockBody> blocks = new ChainFile(chain).require();
		assertTrue(blocks.size() >= 2, blocks.size() + " blocks");
		Replay.verify(blocks);
		List<String> lines = out.lines().toList();
		assertTrue(lines.stream().anyMatch(
			line -> line.startsWith("node on ") && line.endsWith(" on " + threads + " thread(s)")),
			out);
		assertTrue(lines.stream().anyMatch(line -> line.startsWith("status: ")
			&& line.contains(" block(s) on " + threads + " thread(s), ")), out);
	}

	@ParameterizedTest(name = "--threads {0}")
	@MethodSource("refusedThreads")
	@DisplayName("--threads outside 1 to the processors is refused before the password is read or a chain started (#201)")
	void threadsOutsideTheRange_areRefusedBeforeAnything(final int threads)
	{
		assertEquals(1,
			run(password, "node", "--chain", chain.toString(), "--listen", "0",
				"--no-default-peers", "--mine", "--wallet", wallet, "--threads",
				String.valueOf(threads), "--for", "1"),
			out);
		assertTrue(err.contains("mining runs on 1 to " + Runtime.getRuntime().availableProcessors()
			+ " threads, the processors this machine has, not on " + threads), err);
		assertFalse(Files.exists(chain), "no chain was started");
	}

	static IntStream refusedThreads()
	{
		return IntStream.of(0, Runtime.getRuntime().availableProcessors() + 1);
	}

	@Test
	@DisplayName("an empty file without --mine, --peer or default peers fails with a message")
	void anEmptyFileWithNothingToStartFrom_fails()
	{
		assertEquals(1, run("", "node", "--chain", chain.toString(), "--listen", "0",
			"--no-default-peers", "--for", "1"), out);
		assertTrue(err.contains("--peer"), err);
		assertTrue(err.contains("--mine"), err);
	}
}
