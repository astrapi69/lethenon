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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.ServingNode;
import io.github.astrapi69.lethenon.transport.Node;

/**
 * send without --node into a chain file that a running node serves (#299). The node runs in this
 * test's own process, as the desktop plugin runs one.
 */
class ServedChainFileOnTheCommandLineTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private Path chain;

	private String password;

	private String wallet;

	private String account;

	@BeforeEach
	void aTestChain()
	{
		chain = directory.resolve("chain.lethenon");
		password = aPassword();
		wallet = directory.resolve("holder.wallet").toString();
		assertEquals(0, run(password, "wallet", "create", "--wallet", wallet), err);
		account = matchIn(ACCOUNT, out);
		assertEquals(0,
			run(password, "mine", "--testnet", "--chain", chain.toString(), "--wallet", wallet),
			err);
		// block 0 pays the burn account (#148), block 1 this wallet
		assertEquals(0, run(password, "mine", "--chain", chain.toString(), "--wallet", wallet),
			err);
	}

	@Test
	@DisplayName("send without --node into a served file hands the transfer to the node that serves it")
	void sendIntoAServedFile_handsItToTheNode() throws IOException
	{
		try (Node node = Node.serving(new ChainFile(chain)))
		{
			int port = node.listen(0);

			assertEquals(0, run(password, "send", "--chain", chain.toString(), "--wallet", wallet,
				"--to", account, "--amount", "1"), err);

			assertTrue(out.contains("handed it to the node that serves " + chain + " at 127.0.0.1:"
				+ port + "; it waits in its pool (1 waiting)"), out);
			assertEquals(1, node.pending().size());
			assertEquals(node.pending(), new ChainFile(chain).readPending());
		}
	}

	@Test
	@DisplayName("send without --node into a file whose node no longer runs writes into the file, and says so")
	void sendIntoAFileWithADeadMark_writesIntoTheFile() throws IOException
	{
		ChainFile file = new ChainFile(chain);
		ServingNode dead = new ServingNode("127.0.0.1", 18480, ProcessHandle.current().pid(),
			Optional.of(Instant.EPOCH));
		file.markServedBy(dead);

		assertEquals(0, run(password, "send", "--chain", chain.toString(), "--wallet", wallet,
			"--to", account, "--amount", "1"), err);

		assertTrue(out.contains("no longer runs"), out);
		assertTrue(out.contains("it waits for the next block (1 waiting)"), out);
		assertEquals(1, file.readPending().size());
	}

	@Test
	@DisplayName("send without --node into a file whose running node does not take the transfer fails, names --node, and writes nothing")
	void sendToARunningNodeThatDoesNotTakeIt_failsAndNamesTheOption() throws IOException
	{
		int closedPort;
		try (ServerSocket probe = new ServerSocket(0))
		{
			closedPort = probe.getLocalPort();
		}
		ChainFile file = new ChainFile(chain);
		file.markServedBy(ServingNode.inThisProcess("127.0.0.1", closedPort));

		int exit = run(password, "send", "--chain", chain.toString(), "--wallet", wallet, "--to",
			account, "--amount", "1");

		assertEquals(1, exit, out);
		assertTrue(err.contains("127.0.0.1:" + closedPort), err);
		assertTrue(err.contains("--node"), err);
		assertTrue(err.contains("nothing was written"), err);
		assertEquals(List.of(), file.readPending());
	}
}
