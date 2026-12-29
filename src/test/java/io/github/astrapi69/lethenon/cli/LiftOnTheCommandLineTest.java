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

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.transport.Node;

/**
 * What the command line says when a write lifts a chain database's tables from version 1, which
 * lethenon 0.6.0 to 0.9.0 write, to version 2: the moment after which 0.9.0 can no longer read the
 * chain
 */
class LiftOnTheCommandLineTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private Path chain;

	private String password;

	private String wallet;

	@BeforeEach
	void aChainOfVersion1() throws Exception
	{
		chain = directory.resolve("chain.lethenon");
		password = aPassword();
		wallet = directory.resolve("holder.wallet").toString();
		assertEquals(0, run(password, "wallet", "create", "--wallet", wallet), err);
		assertEquals(0,
			run(password, "mine", "--testnet", "--chain", chain.toString(), "--wallet", wallet),
			err);
		asVersion1(chain);
	}

	private static String liftedLine(final Path chain)
	{
		return "lifted the tables of " + chain + " from version 1 to version 2; lethenon 0.9.0 "
			+ "and earlier can no longer read it";
	}

	@Test
	@DisplayName("a command that writes into a chain of version 1 says that it lifted it, in its first line, once")
	void aCommandThatWrites_saysSoOnce() throws Exception
	{
		assertEquals(0, run(password, "mine", "--chain", chain.toString(), "--wallet", wallet),
			err);

		assertEquals(2, userVersion(chain));
		assertEquals(liftedLine(chain), out.lines().findFirst().orElseThrow(), out);
		assertEquals(1, out.lines().filter(line -> line.startsWith("lifted")).count(), out);

		assertEquals(0, run(password, "mine", "--chain", chain.toString(), "--wallet", wallet),
			err);
		assertFalse(out.contains("lifted"), "the next command finds version 2: " + out);
	}

	@Test
	@DisplayName("a command that only reads a chain of version 1 lifts nothing and says nothing about it")
	void aCommandThatReads_liftsNothing() throws Exception
	{
		assertEquals(0, run(password, "balance", "--chain", chain.toString(), "--wallet", wallet),
			err);

		assertEquals(1, userVersion(chain));
		assertFalse(out.contains("lifted"), out);
	}

	@Test
	@DisplayName("a node on a chain of version 1 says that it lifted it, before its start line")
	void aNode_saysSoBeforeItsStartLine() throws Exception
	{
		assertEquals(0, run("", "node", "--chain", chain.toString(), "--listen", "0",
			"--no-discovery", "--no-default-peers", "--status-every", "0", "--for", "1"), err);

		assertEquals(2, userVersion(chain));
		List<String> lines = out.lines().toList();
		assertEquals(liftedLine(chain), lines.get(0), out);
		assertTrue(lines.get(1).startsWith("node on "), out);
	}

	@Test
	@DisplayName("sync into a chain of version 1 says that it lifted it, before what it took")
	void syncIntoVersion1_saysSo() throws Exception
	{
		List<BlockBody> blocks = new ChainFile(chain).require();
		Path source = directory.resolve("source.lethenon");
		new ChainFile(source).write(blocks);
		assertEquals(0, run(password, "mine", "--chain", source.toString(), "--wallet", wallet),
			err);
		List<BlockBody> longer = new ChainFile(source).require();
		try (Node node = Node.on(longer))
		{
			int port = node.listen(0);

			assertEquals(0,
				run("", "sync", "--chain", chain.toString(), "--peer", "127.0.0.1:" + port), err);
		}

		assertEquals(longer, new ChainFile(chain).require());
		List<String> lines = out.lines().toList();
		assertEquals(liftedLine(chain), lines.get(0), out);
		assertTrue(lines.get(1).contains("took 1 block(s)"), out);
	}

	@Test
	@DisplayName("sync from a peer on the same chain writes nothing, so a chain of version 1 stays at version 1")
	void syncThatTakesNothing_liftsNothing() throws Exception
	{
		List<BlockBody> blocks = new ChainFile(chain).require();
		try (Node node = Node.on(blocks))
		{
			int port = node.listen(0);

			assertEquals(0,
				run("", "sync", "--chain", chain.toString(), "--peer", "127.0.0.1:" + port), err);
		}

		assertEquals(1, userVersion(chain));
		assertFalse(out.contains("lifted"), out);
		assertTrue(out.contains("took 0 block(s)"), out);
	}

	/** The tables as 0.6.0 to 0.9.0 wrote them */
	private static void asVersion1(final Path path) throws SQLException
	{
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + path);
			Statement statement = connection.createStatement())
		{
			statement.execute("DROP TABLE IF EXISTS served");
			statement.execute("PRAGMA user_version = 1");
		}
	}

	private static int userVersion(final Path path) throws SQLException
	{
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + path);
			Statement statement = connection.createStatement();
			ResultSet rows = statement.executeQuery("PRAGMA user_version"))
		{
			return rows.getInt(1);
		}
	}
}
