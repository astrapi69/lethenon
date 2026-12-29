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
import static io.github.astrapi69.lethenon.transport.Networks.extended;
import static io.github.astrapi69.lethenon.transport.Networks.genesis;
import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.astrapi69.lethenon.Amount;
import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Blocks;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.CanonicalEncoding;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.ChainWork;
import io.github.astrapi69.lethenon.Destination;
import io.github.astrapi69.lethenon.DifficultyRule;
import io.github.astrapi69.lethenon.Mining;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.SignedTransaction;
import io.github.astrapi69.lethenon.TransactionBody;
import io.github.astrapi69.lethenon.Wallet;

/**
 * A one-shot sync brings a chain file up to a node's tip and stops (#107): every block verified by
 * the replay a node uses, the file written once and only when the chain changed, nothing written
 * when the sync fails
 */
class SyncTest
{

	private static final Bytes MINER = Bytes.of(new byte[] { 9 });

	private static final Bytes FAST_MINER = Bytes.of(new byte[] { 8 });

	private static final Bytes OTHER_MINER = Bytes.of(new byte[] { 7 });

	private static final Duration WITHIN = Duration.ofSeconds(20);

	private final List<BlockBody> genesis = testGenesis(Bytes.of(new byte[] { 1 }));

	private final List<BlockBody> ahead = chainOf(BlockRequest.LIMIT + 7);

	@TempDir
	Path directory;

	private List<BlockBody> chainOf(final int blocks)
	{
		List<BlockBody> chain = genesis;
		while (chain.size() < blocks)
		{
			chain = extended(chain, MINER, List.of());
		}
		return chain;
	}

	/**
	 * A fork after the second block whose blocks follow one another a second apart, up to the first
	 * retarget: its block at that height has to declare {@link DifficultyRule#MAXIMUM_STEP} bits
	 * more than the minimum, so the fork carries more work than a chain at the target block time
	 * with as many blocks, and with a few more
	 */
	private List<BlockBody> fastFork()
	{
		List<BlockBody> fork = new ArrayList<>(genesis);
		while (fork.size() <= DifficultyRule.INTERVAL)
		{
			fork.add(
				Blocks.mine(Mining.nextBlock(fork, FAST_MINER, List.of(), "fast " + fork.size(),
					fork.getLast().timestamp() + 1_000L), 1_000_000L).orElseThrow());
		}
		return List.copyOf(fork);
	}

	@Test
	@DisplayName("an empty chain file takes the peer's whole chain, genesis block included")
	void anEmptyFile_takesThePeersWholeChain() throws IOException
	{
		ChainFile file = new ChainFile(directory.resolve("empty.lethenon"));
		try (Node peer = Node.on(ahead))
		{
			Sync.Synced synced = Sync.once(file, local(peer.listen(0)), WITHIN);

			assertEquals(ahead, file.require());
			assertEquals(0L, synced.blocksBefore());
			assertEquals(ahead.size(), synced.blocksAfter());
			assertEquals(0L, synced.replaced(), "an empty file has no block to replace");
			assertEquals(Chain.TEST_IDENTIFIER, synced.chainIdentifier());
		}
	}

	@Test
	@DisplayName("a chain file behind the peer ends at the peer's tip")
	void aFileBehind_endsAtThePeersTip() throws IOException
	{
		Path path = fileWith(genesis);
		ChainFile file = new ChainFile(path);
		try (Node peer = Node.on(ahead))
		{
			Sync.Synced synced = Sync.once(file, local(peer.listen(0)), WITHIN);

			assertEquals(ahead, file.require());
			assertEquals(genesis.size(), synced.blocksBefore());
			assertEquals(ahead.size(), synced.blocksAfter());
			assertEquals(0L, synced.replaced(), "the file's chain only grew");
		}
	}

	@Test
	@DisplayName("a chain file ahead of the peer is left as it was, and the sync says so")
	void aFileAhead_isLeftAsItWas() throws IOException
	{
		Path path = fileWith(ahead);
		ChainFile file = new ChainFile(path);
		byte[] before = Files.readAllBytes(path);
		try (Node peer = Node.on(genesis))
		{
			Sync.Synced synced = Sync.once(file, local(peer.listen(0)), WITHIN);

			assertArrayEquals(before, Files.readAllBytes(path));
			assertEquals(synced.blocksBefore(), synced.blocksAfter());
			assertEquals(0L, synced.replaced(), "the file's chain stayed as it was");
		}
	}

	@ParameterizedTest(name = "a chain file {0} block(s) longer than the peer''s heavier fork")
	@ValueSource(ints = { 0, 2 })
	@DisplayName("a peer on a heavier fork of no more blocks: the file ends on the fork, as the sync does")
	void aHeavierForkOfNoMoreBlocks_isWrittenToTheFile(final int longer) throws IOException
	{
		List<BlockBody> fast = fastFork();
		List<BlockBody> slow = chainOf(fast.size() + longer);
		assertEquals(DifficultyRule.MINIMUM + DifficultyRule.MAXIMUM_STEP,
			fast.getLast().difficulty(), "the fork's last block is the retargeted one");
		assertTrue(ChainWork.of(fast).compareTo(ChainWork.of(slow)) > 0,
			"the fork carries more work than the file's chain");
		Path path = fileWith(slow);
		ChainFile file = new ChainFile(path);
		try (Node peer = Node.on(fast))
		{
			Sync.Synced synced = Sync.once(file, local(peer.listen(0)), WITHIN);

			assertEquals(fast, file.require(), "the file holds the fork the sync ended on");
			assertEquals(slow.size(), synced.blocksBefore());
			assertEquals(fast.size(), synced.blocksAfter(), "the sync ended on the fork");
			assertEquals(slow.size() - genesis.size(), synced.replaced(),
				"the fork replaced every block of the file after the two it shares with it");
		}
	}

	@Test
	@DisplayName("a peer on another genesis block is refused, and the file is not written")
	void aPeerOnAnotherGenesis_isRefused() throws IOException
	{
		Path path = fileWith(genesis);
		ChainFile file = new ChainFile(path);
		byte[] before = Files.readAllBytes(path);
		List<BlockBody> other = testGenesis(Bytes.of(new byte[] { 2 }));
		try (Node peer = Node.on(extended(other, MINER, List.of())))
		{
			PeerAddress address = local(peer.listen(0));

			IOException refused = assertThrows(IOException.class,
				() -> Sync.once(file, address, WITHIN));

			assertTrue(refused.getMessage().contains(address.toString()), refused.getMessage());
			assertTrue(refused.getMessage().contains(" refused the handshake: "),
				refused.getMessage());
			assertArrayEquals(before, Files.readAllBytes(path));
		}
	}

	@Test
	@DisplayName("a peer that cannot be reached is named, and an empty file stays empty")
	void anUnreachablePeer_isNamed() throws IOException
	{
		Path path = directory.resolve("empty.lethenon");
		ChainFile file = new ChainFile(path);
		PeerAddress nobody = local(aClosedPort());

		IOException refused = assertThrows(IOException.class,
			() -> Sync.once(file, nobody, WITHIN));

		assertTrue(refused.getMessage().contains(nobody.toString()), refused.getMessage());
		assertFalse(Files.exists(path));
	}

	@Test
	@DisplayName("a peer that announces a tip and never sends it fails the sync when the time is up")
	void aPeerThatNeverSendsItsTip_failsWhenTheTimeIsUp() throws Exception
	{
		Path path = fileWith(genesis);
		ChainFile file = new ChainFile(path);
		byte[] before = Files.readAllBytes(path);
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try (ServerSocket server = new ServerSocket(0))
		{
			threads.submit(() -> silentPeer(server, boasting()));

			IOException refused = assertThrows(IOException.class,
				() -> Sync.once(file, local(server.getLocalPort()), Duration.ofMillis(1_500)));

			String message = refused.getMessage();
			assertTrue(message.endsWith(" announced height 1000, and this chain reached height "
				+ (genesis.size() - 1) + " within 1500 ms"), message);
			assertArrayEquals(before, Files.readAllBytes(path));
		}
		finally
		{
			threads.shutdownNow();
			threads.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("a sync that runs out of time names what the node refused meanwhile")
	void aSyncThatRunsOutOfTime_namesWhatTheNodeRefused() throws Exception
	{
		ChainFile file = new ChainFile(fileWith(genesis));
		Frame unfunded = new Frame(MessageType.TRANSFER,
			CanonicalEncoding.encode(aTransferFromAnEmptyAccount()));
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try (ServerSocket server = new ServerSocket(0))
		{
			threads.submit(() -> silentPeer(server, boasting(), unfunded));

			IOException refused = assertThrows(IOException.class,
				() -> Sync.once(file, local(server.getLocalPort()), Duration.ofMillis(1_500)));

			String message = refused.getMessage();
			assertTrue(message.contains(" within 1500 ms: "), message);
			assertTrue(message.contains(" sent a transfer that was refused: "), message);
		}
		finally
		{
			threads.shutdownNow();
			threads.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("a peer on a fork with as much work ends the sync at once, and the file stays as it was")
	void aPeerOnAForkWithAsMuchWork_endsTheSyncAtOnce() throws IOException
	{
		List<BlockBody> ours = chainOf(5);
		List<BlockBody> theirs = genesis;
		while (theirs.size() < ours.size())
		{
			theirs = extended(theirs, OTHER_MINER, List.of());
		}
		assertEquals(ChainWork.of(ours), ChainWork.of(theirs), "as much work");
		assertFalse(theirs.contains(ours.getLast()), "another tip");
		Path path = fileWith(ours);
		byte[] before = Files.readAllBytes(path);
		try (Node peer = Node.on(theirs))
		{
			Sync.Synced synced = Sync.once(new ChainFile(path), local(peer.listen(0)), WITHIN);

			assertEquals(0L, synced.taken());
			assertArrayEquals(before, Files.readAllBytes(path));
		}
	}

	@Test
	@DisplayName("a peer that announces a tip the file holds ends the sync at once, whatever work it claims")
	void aPeerThatAnnouncesATipTheFileHolds_endsTheSyncAtOnce() throws Exception
	{
		List<BlockBody> held = chainOf(5);
		Path path = fileWith(held);
		byte[] before = Files.readAllBytes(path);
		Hello ours = Hello.of(held);
		Hello claiming = new Hello(ours.protocolVersion(), ours.chainIdentifier(),
			ours.genesisHash(), ours.bestHeight(), ours.bestHash(), BigInteger.TWO.pow(200));
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try (ServerSocket server = new ServerSocket(0))
		{
			threads.submit(() -> silentPeer(server, claiming));

			Sync.Synced synced = Sync.once(new ChainFile(path), local(server.getLocalPort()),
				WITHIN);

			assertEquals(0L, synced.taken());
			assertArrayEquals(before, Files.readAllBytes(path));
		}
		finally
		{
			threads.shutdownNow();
			threads.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("a sync whose thread is interrupted while it waits ends, and the thread stays interrupted")
	void anInterruptedSync_ends_andTheThreadStaysInterrupted() throws Exception
	{
		ChainFile file = new ChainFile(fileWith(genesis));
		ExecutorService threads = Executors.newSingleThreadExecutor();
		AtomicReference<String> ended = new AtomicReference<>("not ended");
		try (ServerSocket server = new ServerSocket(0))
		{
			threads.submit(() -> silentPeer(server, boasting()));
			Thread syncing = Thread.ofPlatform().start(() -> {
				try
				{
					Sync.once(file, local(server.getLocalPort()), WITHIN);
					ended.set("ended without the interrupt");
				}
				catch (IOException interrupted)
				{
					ended.set(interrupted.getMessage() + ", interrupted afterwards: "
						+ Thread.currentThread().isInterrupted());
				}
			});
			await("the sync waiting for the tip",
				() -> syncing.getState() == Thread.State.TIMED_WAITING);

			syncing.interrupt();
			syncing.join(WITHIN.toMillis());

			assertEquals("the sync was interrupted, interrupted afterwards: true", ended.get());
		}
		finally
		{
			threads.shutdownNow();
			threads.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("a main chain file is refused before anything is sent: the network is the test network's")
	void aMainChainFile_isRefused() throws IOException
	{
		Path path = fileWith(genesis(Chain.IDENTIFIER, Bytes.of(new byte[] { 1 })));
		ChainFile file = new ChainFile(path);
		try (Node peer = Node.on(ahead))
		{
			PeerAddress address = local(peer.listen(0));

			IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
				() -> Sync.once(file, address, WITHIN));

			assertTrue(refused.getMessage().contains(Chain.IDENTIFIER), refused.getMessage());
		}
	}

	@Test
	@DisplayName("a test chain file from before the rules of 0.4.0 is refused before anything is sent, and the reason says so")
	void aTestChainFileUnderTheRetiredIdentifier_isRefused() throws IOException
	{
		BlockBody retired = Blocks.mine(
			new BlockBody("lethenon-test-1", 0L, Bytes.of(new byte[32]), Bytes.of(new byte[] { 1 }),
				List.of(), 1_759_000_000_000L, DifficultyRule.MINIMUM, "in the beginning"),
			1_000_000L).orElseThrow();
		ChainFile file = new ChainFile(fileWith(List.of(retired)));
		try (Node peer = Node.on(ahead))
		{
			PeerAddress address = local(peer.listen(0));

			IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
				() -> Sync.once(file, address, WITHIN));

			assertTrue(refused.getMessage().contains("'lethenon-test-1'"), refused.getMessage());
			assertTrue(
				refused.getMessage().contains("started under the rules before lethenon 0.4.0"),
				refused.getMessage());
			assertTrue(refused.getMessage().contains("'" + Chain.TEST_IDENTIFIER + "'"),
				refused.getMessage());
		}
	}

	private Path fileWith(final List<BlockBody> chain) throws IOException
	{
		Path path = directory.resolve("chain-" + chain.size() + ".lethenon");
		new ChainFile(path).write(chain);
		return path;
	}

	private static PeerAddress local(final int port)
	{
		return new PeerAddress("127.0.0.1", port);
	}

	private static int aClosedPort() throws IOException
	{
		try (ServerSocket socket = new ServerSocket(0))
		{
			return socket.getLocalPort();
		}
	}

	/**
	 * A HELLO on the genesis chain that announces a tip at height 1000 and far more work than any
	 * chain here carries
	 */
	private Hello boasting()
	{
		Hello ours = Hello.of(genesis);
		return new Hello(ours.protocolVersion(), ours.chainIdentifier(), ours.genesisHash(), 1_000L,
			Bytes.of(new byte[32]), BigInteger.TWO.pow(200));
	}

	/**
	 * A transfer of one LETH from an account that holds nothing, which a pool refuses
	 */
	private static SignedTransaction aTransferFromAnEmptyAccount()
	{
		Wallet empty = Wallet.create();
		return empty.sign(
			new TransactionBody(Chain.TEST_IDENTIFIER, 0L, empty.spendKey(SignatureSuite.ED25519),
				Destination.direct(MINER), Amount.ofLeth(1), Amount.ZERO, "from nothing"),
			SignatureSuite.ED25519);
	}

	/**
	 * Accepts one connection, shakes hands with the given HELLO, sends the given frames and then
	 * answers nothing
	 */
	private static Void silentPeer(final ServerSocket server, final Hello hello,
		final Frame... after) throws IOException
	{
		try (Socket socket = server.accept())
		{
			DataOutputStream out = new DataOutputStream(socket.getOutputStream());
			Frames.write(out, new Frame(MessageType.HELLO, hello.encode()));
			for (Frame frame : after)
			{
				Frames.write(out, frame);
			}
			DataInputStream in = new DataInputStream(socket.getInputStream());
			while (true)
			{
				Frames.read(in, Frames.MAXIMUM_FRAME);
			}
		}
	}
}
