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
package io.github.astrapi69.lethenon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.security.KeyPair;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The version of the chain database's tables (ADR 0006): which versions this build reads, and which
 * one it writes (#299)
 */
class ChainSchemaVersionTest
{

	@TempDir
	Path directory;

	private final KeyPair holder = TransactionSigner.newKeyPair(SignatureSuite.ED25519);

	private final Bytes holderKey = TransactionSigner.asBytes(holder.getPublic());

	private final List<BlockBody> chain = TestChains.chainWith(holderKey);

	private Path written() throws IOException
	{
		Path path = directory.resolve("chain.lethenon");
		new ChainFile(path).write(chain);
		return path;
	}

	@Test
	@DisplayName("a write leaves the chain database at version 2 of its tables, with the table of the node that serves it")
	void aWrite_leavesVersion2() throws Exception
	{
		Path path = written();

		assertEquals(2, userVersion(path));
		assertTrue(hasTheServedTable(path));
	}

	@Test
	@DisplayName("a chain database of version 2, with the table of the node that serves it, is read")
	void aDatabaseOfVersion2_isRead() throws Exception
	{
		Path path = asVersion1(written());
		execute(path, "CREATE TABLE served (host TEXT NOT NULL, port INTEGER NOT NULL, "
			+ "process INTEGER NOT NULL, started INTEGER)", "PRAGMA user_version = 2");

		assertEquals(chain, new ChainFile(path).read());
	}

	@Test
	@DisplayName("a chain database of version 1 is read as it is, and has no mark")
	void aDatabaseOfVersion1_isReadAsItIs() throws Exception
	{
		Path path = asVersion1(written());

		assertEquals(chain, new ChainFile(path).read());
		assertEquals(List.of(), new ChainFile(path).readPending());
		assertEquals(Optional.empty(), new ChainFile(path).servedBy());
		assertEquals(1, userVersion(path), "reading lifts nothing");
	}

	@Test
	@DisplayName("a write lifts a chain database of version 1 to version 2, in the same transaction, and keeps its chain")
	void aWrite_liftsVersion1To2() throws Exception
	{
		Path path = asVersion1(written());
		SignedTransaction waiting = TransactionSigner.sign(new TransactionBody(Chain.IDENTIFIER, 0L,
			holderKey, Destination.direct(Bytes.of(new byte[] { 7 })), Amount.ofLeth(1L),
			Amount.ZERO, "lifted"), SignatureSuite.ED25519, holder.getPrivate());

		new ChainFile(path).writePending(List.of(waiting));

		assertEquals(2, userVersion(path));
		assertTrue(hasTheServedTable(path));
		assertEquals(chain, new ChainFile(path).read());
		assertEquals(List.of(waiting), new ChainFile(path).readPending());
	}

	@Test
	@DisplayName("a chain database of a later version than this build knows is refused, naming its version")
	void aDatabaseOfALaterVersion_isRefused() throws Exception
	{
		Path path = written();
		execute(path, "PRAGMA user_version = 3");

		IOException refused = assertThrows(IOException.class, () -> new ChainFile(path).read());

		assertTrue(refused.getMessage().contains("version 3"), refused.getMessage());
		assertTrue(refused.getMessage().contains("not used"), refused.getMessage());
	}

	/** The tables as 0.6.0 to 0.9.0 wrote them */
	private static Path asVersion1(final Path path) throws SQLException
	{
		execute(path, "DROP TABLE IF EXISTS served", "PRAGMA user_version = 1");
		assertFalse(hasTheServedTable(path));
		return path;
	}

	private static boolean hasTheServedTable(final Path path) throws SQLException
	{
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + path);
			Statement statement = connection.createStatement();
			ResultSet rows = statement.executeQuery(
				"SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = 'served'"))
		{
			return rows.getInt(1) == 1;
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

	private static void execute(final Path path, final String... statements) throws SQLException
	{
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + path);
			Statement statement = connection.createStatement())
		{
			for (String sql : statements)
			{
				statement.execute(sql);
			}
		}
	}
}
