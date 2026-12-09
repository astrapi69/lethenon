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
	@DisplayName("today: a write leaves the chain database at version 1 of its tables")
	void aWrite_leavesVersion1() throws Exception
	{
		Path path = written();

		assertEquals(1, userVersion(path));
	}

	@Test
	@DisplayName("today: a chain database of version 2, with the table of the node that serves it, is refused")
	void aDatabaseOfVersion2_isRefused() throws Exception
	{
		Path path = written();
		execute(path, "CREATE TABLE served (host TEXT NOT NULL, port INTEGER NOT NULL, "
			+ "process INTEGER NOT NULL, started INTEGER)", "PRAGMA user_version = 2");

		IOException refused = assertThrows(IOException.class, () -> new ChainFile(path).read());

		assertTrue(refused.getMessage().contains("version 2"), refused.getMessage());
		assertTrue(refused.getMessage().contains("not used"), refused.getMessage());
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
