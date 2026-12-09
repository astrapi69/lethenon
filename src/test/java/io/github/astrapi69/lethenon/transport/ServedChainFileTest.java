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
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.astrapi69.lethenon.Amount;
import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.Destination;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.SignedTransaction;
import io.github.astrapi69.lethenon.TransactionBody;
import io.github.astrapi69.lethenon.Wallet;

/**
 * A transfer that another program writes into a chain file while a node serves it (#299): the node
 * owns the waiting list of the file it serves and writes its pool over it at every block and every
 * transfer it admits (#90).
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
	@DisplayName("today: a transfer another program writes into a served file is gone at the node's next block, and nothing says so")
	void aTransferWrittenIntoAServedFile_isGoneAtTheNextBlock() throws IOException
	{
		ChainFile file = servedFile(List.of());
		SignedTransaction written = transfer(0L, 3L);
		try (Node node = Node.serving(file))
		{
			anotherProgramsView().writePending(List.of(written));
			assertEquals(List.of(written), file.readPending());

			node.submitBlock(extended(genesis, MINER, List.of()).getLast());

			assertEquals(List.of(), file.readPending());
			assertEquals(List.of(), node.pending());
			assertEquals(List.of(), node.refusals());
		}
	}

	@Test
	@DisplayName("today: a double spend another program writes into a served file is gone at the node's next block, without a refusal")
	void aDoubleSpendWrittenIntoAServedFile_isGoneWithoutARefusal() throws IOException
	{
		SignedTransaction first = transfer(0L, 3L);
		SignedTransaction again = transfer(0L, 5L);
		ChainFile file = servedFile(List.of(first));
		try (Node node = Node.serving(file))
		{
			anotherProgramsView().writePending(List.of(first, again));

			node.submitBlock(extended(genesis, MINER, List.of()).getLast());

			assertEquals(List.of(first), file.readPending());
			assertEquals(List.of(), node.refusals());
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
}
