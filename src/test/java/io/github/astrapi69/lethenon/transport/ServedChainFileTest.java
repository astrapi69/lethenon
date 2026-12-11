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
import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.astrapi69.lethenon.Amount;
import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.CanonicalEncoding;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.Destination;
import io.github.astrapi69.lethenon.ServingNode;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.SignedTransaction;
import io.github.astrapi69.lethenon.TransactionBody;
import io.github.astrapi69.lethenon.TransactionPool.Outcome;
import io.github.astrapi69.lethenon.Wallet;

/**
 * A transfer that another program writes into a chain file while a node serves it (#299): the node
 * writes its pool over the waiting list of the file it serves at every block and every transfer it
 * admits (#90), and offers its pool first what was written there past it, in the same transaction.
 * A node that listens marks the file, so that a program can hand it a transfer instead.
 */
class ServedChainFileTest
{

	private static final Bytes MINER = Bytes.of(new byte[] { 9 });

	private static final Destination SOMEONE = Destination.direct(Bytes.of(new byte[] { 7 }));

	@TempDir
	Path directory;

	private final Wallet holder = Wallet.create();

	private final Bytes account = holder.spendKey(SignatureSuite.ED25519);

	private final List<BlockBody> genesis = testGenesis(account);

	private SignedTransaction transfer(final long nonce, final long leth)
	{
		return holder.sign(new TransactionBody(Chain.TEST_IDENTIFIER, nonce, account, SOMEONE,
			Amount.ofLeth(leth), Amount.ZERO, leth + " LETH"), SignatureSuite.ED25519);
	}

	private ChainFile servedFile(final List<SignedTransaction> pending) throws IOException
	{
		ChainFile file = new ChainFile(directory.resolve("chain.lethenon"));
		file.write(genesis);
		file.writePending(pending);
		return file;
	}

	/** The same file as another program opens it: through a ChainFile of its own */
	private ChainFile anotherProgramsView()
	{
		return new ChainFile(directory.resolve("chain.lethenon"));
	}

	@Test
	@DisplayName("a transfer another program writes into a served file is taken into the node's pool at its next block")
	void aTransferWrittenIntoAServedFile_isTakenInAtTheNextBlock() throws IOException
	{
		ChainFile file = servedFile(List.of());
		SignedTransaction written = transfer(0L, 3L);
		try (Node node = Node.serving(file))
		{
			anotherProgramsView().writePending(List.of(written));
			assertEquals(List.of(written), file.readPending());

			node.submitBlock(extended(genesis, MINER, List.of()).getLast());

			assertEquals(List.of(written), file.readPending());
			assertEquals(List.of(written), node.pending());
			assertEquals(List.of(), node.refusals());
		}
	}

	@Test
	@DisplayName("a double spend another program writes into a served file is dropped at the node's next block, with a refusal")
	void aDoubleSpendWrittenIntoAServedFile_isDroppedWithARefusal() throws IOException
	{
		SignedTransaction first = transfer(0L, 3L);
		SignedTransaction again = transfer(0L, 5L);
		ChainFile file = servedFile(List.of(first));
		try (Node node = Node.serving(file))
		{
			anotherProgramsView().writePending(List.of(first, again));

			node.submitBlock(extended(genesis, MINER, List.of()).getLast());

			assertEquals(List.of(first), file.readPending());
			assertEquals(1, node.refusals().size(), node.refusals().toString());
			String refusal = node.refusals().getFirst();
			assertTrue(refusal.contains("another program wrote into the served chain file"),
				refusal);
			assertTrue(refusal.contains("double spend"), refusal);
		}
	}

	@Test
	@DisplayName("a double spend another program writes into a served file is not sent on to the node's peers")
	void aDoubleSpendWrittenIntoAServedFile_isNotSentOn() throws IOException
	{
		SignedTransaction first = transfer(0L, 3L);
		SignedTransaction again = transfer(0L, 5L);
		ChainFile file = servedFile(List.of(first));
		BlockBody next = extended(genesis, MINER, List.of()).getLast();
		try (Node node = Node.serving(file);
			RawPeer peer = new RawPeer(node.listen(0), Hello.of(genesis)))
		{
			await("the handshake", () -> node.peers().size() == 1);
			anotherProgramsView().writePending(List.of(first, again));

			assertTrue(node.submitBlock(next));

			assertArrayEquals(CanonicalEncoding.encodeChain(List.of(next)),
				peer.expect(MessageType.BLOCK).payload());
		}
	}

	@Test
	@DisplayName("a served file that can no longer be written is named in a refusal, for the chain and for the pool")
	void aServedFileThatCannotBeWritten_isNamedInARefusal() throws IOException
	{
		ChainFile file = servedFile(List.of());
		try (Node node = Node.serving(file))
		{
			Path served = directory.resolve("chain.lethenon");
			Files.delete(served);
			Files.createDirectory(served);

			assertTrue(node.submitBlock(extended(genesis, MINER, List.of()).getLast()));
			assertEquals(Outcome.ADMITTED, node.submitTransfer(transfer(0L, 3L)).outcome());

			List<String> refusals = node.refusals();
			assertEquals(2, refusals.size(), refusals.toString());
			assertTrue(refusals.get(0).startsWith("the chain could not be written: "),
				refusals.get(0));
			assertTrue(refusals.get(1).startsWith("the pool could not be written: "),
				refusals.get(1));
		}
	}

	@Test
	@DisplayName("a transfer the file holds when the node starts is refused once, as one the node read, not as one another program wrote")
	void aTransferInTheFileAtStart_isRefusedOnce() throws IOException
	{
		SignedTransaction first = transfer(0L, 3L);
		SignedTransaction again = transfer(0L, 5L);
		ChainFile file = servedFile(List.of(first, again));
		try (Node node = Node.serving(file))
		{
			assertEquals(1, node.refusals().size(), node.refusals().toString());
			String refusal = node.refusals().getFirst();
			assertFalse(refusal.contains("another program"), refusal);
			assertTrue(refusal.contains("double spend"), refusal);
			assertEquals(List.of(first), file.readPending());
		}
	}

	@Test
	@DisplayName("a transfer taken in from the served file is sent on to the node's peers")
	void aTransferTakenInFromTheFile_isSentOnToThePeers() throws IOException
	{
		ChainFile file = servedFile(List.of());
		SignedTransaction written = transfer(0L, 3L);
		try (Node node = Node.serving(file); Node peer = Node.on(genesis))
		{
			node.connect("127.0.0.1", peer.listen(0));
			await("the handshake", () -> peer.peers().size() == 1);
			anotherProgramsView().writePending(List.of(written));

			node.submitBlock(extended(genesis, MINER, List.of()).getLast());

			await("the transfer at the peer", () -> peer.pending().contains(written));
		}
	}

	@Test
	@DisplayName("a transfer that leaves the pool through a block leaves the file without a refusal")
	void aTransferMinedIntoABlock_leavesTheFileWithoutARefusal() throws IOException
	{
		SignedTransaction first = transfer(0L, 3L);
		ChainFile file = servedFile(List.of(first));
		List<BlockBody> carrying = extended(genesis, MINER, List.of(first));
		try (Node node = Node.serving(file))
		{
			assertTrue(node.submitBlock(carrying.getLast()));

			assertEquals(carrying, file.read());
			assertEquals(List.of(), file.readPending());
			assertEquals(List.of(), node.pending());
			assertEquals(List.of(), node.refusals());
		}
	}

	@Test
	@DisplayName("a node that listens marks its file with its address and process, and removes the mark when it closes")
	void aListeningNode_marksItsFile_untilItCloses() throws IOException
	{
		ChainFile file = servedFile(List.of());
		Node node = Node.serving(file);
		try (node)
		{
			assertEquals(Optional.empty(), file.servedBy(), "not before it listens");

			int port = node.listen(0);

			ServingNode mark = file.servedBy().orElseThrow();
			assertEquals(ServingNode.inThisProcess("127.0.0.1", port), mark);
			assertTrue(mark.isRunning());
		}
		assertEquals(Optional.empty(), file.servedBy());
	}

	/**
	 * A mark that cannot be written is a refusal and no more: the node listens all the same (#299)
	 */
	@Test
	@DisplayName("a node whose file cannot be marked listens all the same, and the refusal says why")
	void aNodeWhoseFileCannotBeMarked_listensAllTheSame() throws IOException
	{
		ChainFile file = servedFile(List.of());
		try (Node node = Node.serving(file))
		{
			Path served = directory.resolve("chain.lethenon");
			Files.delete(served);
			Files.createDirectory(served);

			int port = node.listen(0);

			assertEquals(1, node.refusals().size(), node.refusals().toString());
			assertTrue(
				node.refusals().getFirst()
					.startsWith("the chain file could not be marked as served by this node: "),
				node.refusals().getFirst());
			try (Socket dial = new Socket(InetAddress.getLoopbackAddress(), port))
			{
				assertTrue(dial.isConnected(), "the port takes a dial");
			}
		}
	}

	@Test
	@DisplayName("a node whose mark cannot be removed when it closes says so in a refusal")
	void aNodeWhoseMarkCannotBeRemoved_saysSo() throws IOException
	{
		ChainFile file = servedFile(List.of());
		Node node = Node.serving(file);
		try (node)
		{
			node.listen(0);
			assertTrue(file.servedBy().isPresent(), "marked once it listens");
			Path served = directory.resolve("chain.lethenon");
			Files.delete(served);
			Files.createDirectory(served);
		}

		assertEquals(1, node.refusals().size(), node.refusals().toString());
		assertTrue(
			node.refusals().getFirst()
				.startsWith("the mark of this node could not be removed from the chain file: "),
			node.refusals().getFirst());
	}

	@Test
	@DisplayName("a node that closes leaves the mark of another node in place")
	void aClosingNode_leavesAnotherNodesMark() throws IOException
	{
		ChainFile file = servedFile(List.of());
		ServingNode another = new ServingNode("127.0.0.1", 18480, ProcessHandle.current().pid(),
			Optional.of(Instant.EPOCH));
		try (Node node = Node.serving(file))
		{
			node.listen(0);
			file.markServedBy(another);
		}

		assertEquals(Optional.of(another), file.servedBy());
	}
}
