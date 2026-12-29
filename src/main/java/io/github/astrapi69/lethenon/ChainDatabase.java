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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;

import org.sqlite.JDBC;

/**
 * One SQLite database holding a chain and the transfers waiting for its next block (#202, ADR
 * 0006).
 * <p>
 * Every change is one transaction, taken with the write lock up front, so that a second program
 * waits for it instead of failing half way. Every read verifies what it reads before it returns it:
 * SQLite's own integrity check, heights from zero without a gap, every block under the hash stored
 * for it, and every block naming the hash of the one below. A database that fails is not used and
 * not repaired; the exception says what failed and where, and the file stays as it is.
 * <p>
 * The settings that make a commit survive a power cut are set on every connection, in
 * {@link #open(Path)}, and nowhere else.
 */
final class ChainDatabase
{

	/** "LETH": what marks an SQLite database as a lethenon chain */
	static final int APPLICATION_ID = 0x4C455448;

	/**
	 * The version of the tables below, which every write leaves behind; a later version of lethenon
	 * may change them. Version 2 added the table of the node that serves the chain (#299)
	 */
	static final int SCHEMA_VERSION = 2;

	/** The earliest version this build reads; a write lifts it to {@link #SCHEMA_VERSION} */
	static final int OLDEST_READ_VERSION = 1;

	/** The node that serves the chain, one row at most, written while it runs (#299) */
	private static final String SERVED_TABLE = "CREATE TABLE served (host TEXT NOT NULL, "
		+ "port INTEGER NOT NULL, process INTEGER NOT NULL, started INTEGER)";

	private static final List<String> SCHEMA = List.of(
		"CREATE TABLE block (height INTEGER PRIMARY KEY, hash BLOB NOT NULL, body BLOB NOT NULL)",
		"CREATE TABLE waiting (position INTEGER PRIMARY KEY, body BLOB NOT NULL)", SERVED_TABLE,
		"PRAGMA application_id = " + APPLICATION_ID, "PRAGMA user_version = " + SCHEMA_VERSION);

	/** What lifts tables of version 1 to version 2, in the transaction of the write that does it */
	private static final List<String> LIFT_FROM_VERSION_1 = List.of(SERVED_TABLE,
		"PRAGMA user_version = " + SCHEMA_VERSION);

	/** How long a program waits for another one's write before it gives up */
	private static final int BUSY_TIMEOUT_MILLIS = 30_000;

	private final Path path;

	private final IntConsumer lifted;

	ChainDatabase(final Path path)
	{
		this(path, from -> {
		});
	}

	/**
	 * A database that reports each lift of its tables a write makes
	 *
	 * @param path
	 *            the database
	 * @param lifted
	 *            given the version the tables had, once a write that lifted them is committed
	 */
	ChainDatabase(final Path path, final IntConsumer lifted)
	{
		this.path = path;
		this.lifted = lifted;
	}

	/**
	 * Whether the next write lifts the tables to {@link #SCHEMA_VERSION}. Reads the version and
	 * nothing else, on a connection that leaves the journal mode as it is, so that it changes no
	 * file
	 *
	 * @return true for tables of an earlier version; false for this version and for a database
	 *         without tables yet
	 * @throws IOException
	 *             when the database cannot be read, or is one of another program or of a later
	 *             version
	 */
	boolean liftsOnWrite() throws IOException
	{
		try (Connection connection = connect(path))
		{
			int version = requireIdentity(connection);
			return version >= OLDEST_READ_VERSION && version < SCHEMA_VERSION;
		}
		catch (SQLException unreadable)
		{
			throw new IOException(
				"the chain database at " + path + " cannot be read: " + unreadable.getMessage(),
				unreadable);
		}
	}

	/**
	 * The chain, verified
	 *
	 * @return the blocks, genesis first; none in a database that was created and never written
	 * @throws IOException
	 *             when the database cannot be read or does not verify
	 */
	List<BlockBody> blocks() throws IOException
	{
		try (Connection connection = open(path))
		{
			if (requireIdentity(connection) == 0)
			{
				return List.of();
			}
			requireIntegrity(connection);
			return verifiedBlocks(connection);
		}
		catch (SQLException unreadable)
		{
			throw new IOException(
				"the chain database at " + path + " cannot be read: " + unreadable.getMessage(),
				unreadable);
		}
	}

	/**
	 * The transfers waiting for the next block
	 *
	 * @return them, in the order they wait
	 * @throws IOException
	 *             when the database cannot be read
	 */
	List<SignedTransaction> waiting() throws IOException
	{
		try (Connection connection = open(path))
		{
			if (requireIdentity(connection) == 0)
			{
				return List.of();
			}
			return waitingIn(connection);
		}
		catch (SQLException unreadable)
		{
			throw new IOException(
				"the chain database at " + path + " cannot be read: " + unreadable.getMessage(),
				unreadable);
		}
	}

	/**
	 * Changes the chain, the waiting transfers or both, in one transaction: the blocks above the
	 * highest one the database holds with the same hash are deleted, the new ones inserted
	 *
	 * @param blocks
	 *            the whole chain as it is to be, genesis first; null leaves the chain as it is
	 * @param transfers
	 *            all the transfers to wait; null leaves them as they are
	 * @throws IOException
	 *             when it cannot be written; then nothing of it is
	 */
	void change(final List<BlockBody> blocks, final List<SignedTransaction> transfers)
		throws IOException
	{
		changeMerging(blocks, transfers == null ? null : held -> transfers);
	}

	/**
	 * Changes the chain, the waiting transfers or both, in one transaction, the waiting transfers
	 * computed from the ones the database holds at that moment: what a node that serves the chain
	 * needs to take in what another program wrote since its last write (#299)
	 *
	 * @param blocks
	 *            the whole chain as it is to be, genesis first; null leaves the chain as it is
	 * @param waitingAfter
	 *            what the waiting transfers become, given the ones the database holds, read in the
	 *            same transaction; null leaves them as they are
	 * @throws IOException
	 *             when it cannot be written; then nothing of it is
	 */
	void changeMerging(final List<BlockBody> blocks,
		final UnaryOperator<List<SignedTransaction>> waitingAfter) throws IOException
	{
		inTransaction(connection -> {
			if (blocks != null)
			{
				replaceBlocks(connection, blocks);
			}
			if (waitingAfter != null)
			{
				replaceWaiting(connection, waitingAfter.apply(waitingIn(connection)));
			}
		});
	}

	/**
	 * The node that marked the chain as the one it serves, whether it still runs or not
	 *
	 * @return the mark; none in tables of version 1, which have no place for one
	 * @throws IOException
	 *             when the database cannot be read
	 */
	Optional<ServingNode> served() throws IOException
	{
		try (Connection connection = open(path))
		{
			if (requireIdentity(connection) < SCHEMA_VERSION)
			{
				return Optional.empty();
			}
			try (Statement select = connection.createStatement();
				ResultSet rows = select
					.executeQuery("SELECT host, port, process, started FROM served"))
			{
				if (!rows.next())
				{
					return Optional.empty();
				}
				String host = rows.getString(1);
				int port = rows.getInt(2);
				long process = rows.getLong(3);
				long started = rows.getLong(4);
				return Optional.of(new ServingNode(host, port, process,
					rows.wasNull()
						? Optional.empty()
						: Optional.of(Instant.ofEpochMilli(started))));
			}
		}
		catch (SQLException unreadable)
		{
			throw new IOException(
				"the chain database at " + path + " cannot be read: " + unreadable.getMessage(),
				unreadable);
		}
	}

	/**
	 * Marks the chain as served by the given node, in place of any earlier mark
	 *
	 * @param node
	 *            the node
	 * @throws IOException
	 *             when it cannot be written
	 */
	void mark(final ServingNode node) throws IOException
	{
		inTransaction(connection -> {
			try (Statement delete = connection.createStatement())
			{
				delete.execute("DELETE FROM served");
			}
			try (PreparedStatement insert = connection.prepareStatement(
				"INSERT INTO served (host, port, process, started) VALUES (?, ?, ?, ?)"))
			{
				bind(insert, node);
				insert.executeUpdate();
			}
		});
	}

	/**
	 * Removes the given node's mark; a mark another node wrote since stays
	 *
	 * @param node
	 *            the node
	 * @throws IOException
	 *             when it cannot be written
	 */
	void unmark(final ServingNode node) throws IOException
	{
		inTransaction(connection -> {
			try (PreparedStatement delete = connection.prepareStatement("DELETE FROM served "
				+ "WHERE host = ? AND port = ? AND process = ? AND started IS ?"))
			{
				bind(delete, node);
				delete.executeUpdate();
			}
		});
	}

	private static void bind(final PreparedStatement statement, final ServingNode node)
		throws SQLException
	{
		statement.setString(1, node.host());
		statement.setInt(2, node.port());
		statement.setLong(3, node.process());
		statement.setObject(4, node.started().map(Instant::toEpochMilli).orElse(null));
	}

	/**
	 * One write, as one transaction with the write lock taken up front: new tables for an empty
	 * database, and tables of an earlier version lifted to {@link #SCHEMA_VERSION} first, in the
	 * same transaction (#299)
	 */
	private void inTransaction(final Write write) throws IOException
	{
		try (Connection connection = open(path))
		{
			try (Statement transaction = connection.createStatement())
			{
				transaction.execute("BEGIN IMMEDIATE");
				int version;
				try
				{
					version = requireIdentity(connection);
					if (version == 0)
					{
						createTables(connection);
					}
					else if (version < SCHEMA_VERSION)
					{
						execute(connection, LIFT_FROM_VERSION_1);
					}
					write.to(connection);
					transaction.execute("COMMIT");
				}
				catch (SQLException | IOException | RuntimeException failed)
				{
					transaction.execute("ROLLBACK");
					throw failed;
				}
				if (version >= OLDEST_READ_VERSION && version < SCHEMA_VERSION)
				{
					lifted.accept(version);
				}
			}
		}
		catch (SQLException unwritable)
		{
			throw new IOException(
				"the chain database at " + path + " cannot be written: " + unwritable.getMessage(),
				unwritable);
		}
	}

	/** What one transaction writes */
	@FunctionalInterface
	private interface Write
	{
		/**
		 * @param connection
		 *            the connection, inside the transaction
		 */
		void to(Connection connection) throws SQLException, IOException;
	}

	/**
	 * The settings a connection runs with, for the test that they are the ones ADR 0006 names
	 *
	 * @return journal_mode, synchronous and fullfsync as SQLite reports them
	 * @throws IOException
	 *             when the database cannot be opened
	 */
	Map<String, String> settingsInForce() throws IOException
	{
		try (Connection connection = open(path); Statement pragma = connection.createStatement())
		{
			Map<String, String> settings = new LinkedHashMap<>();
			for (String name : List.of("journal_mode", "synchronous", "fullfsync"))
			{
				try (ResultSet value = pragma.executeQuery("PRAGMA " + name))
				{
					settings.put(name, value.next() ? value.getString(1) : null);
				}
			}
			return settings;
		}
		catch (SQLException unreadable)
		{
			throw new IOException(
				"the chain database at " + path + " cannot be read: " + unreadable.getMessage(),
				unreadable);
		}
	}

	/**
	 * Whether a file is an SQLite database, by its first sixteen bytes
	 *
	 * @param file
	 *            the file, which exists
	 * @return true for an SQLite database
	 * @throws IOException
	 *             if it cannot be read
	 */
	static boolean isDatabase(final Path file) throws IOException
	{
		byte[] header = "SQLite format 3\0".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		try (var in = Files.newInputStream(file))
		{
			return java.util.Arrays.equals(header, in.readNBytes(header.length));
		}
	}

	/**
	 * Deletes a database and the files SQLite keeps beside it
	 *
	 * @param database
	 *            the database
	 * @throws IOException
	 *             if one cannot be deleted
	 */
	static void delete(final Path database) throws IOException
	{
		for (String suffix : List.of("", "-wal", "-shm", "-journal"))
		{
			Files.deleteIfExists(database.resolveSibling(database.getFileName() + suffix));
		}
	}

	private static Connection open(final Path database) throws SQLException
	{
		Connection connection = connect(database);
		try (Statement pragma = connection.createStatement())
		{
			pragma.execute("PRAGMA journal_mode = WAL");
			pragma.execute("PRAGMA synchronous = FULL");
			pragma.execute("PRAGMA fullfsync = ON");
			pragma.execute("PRAGMA checkpoint_fullfsync = ON");
		}
		catch (SQLException refused)
		{
			connection.close();
			throw refused;
		}
		return connection;
	}

	/**
	 * A connection that waits for another program's write and changes nothing about the database:
	 * the journal mode and the other settings are {@link #open(Path)}'s, for writing
	 */
	private static Connection connect(final Path database) throws SQLException
	{
		SqliteNativeLibrary.prepare();
		// through sqlite-jdbc's own driver, not the registry: DriverManager hands out only drivers
		// its caller's class loader can see, and a host that loads lethenon in a loader of its own
		// set the registry up from another one (#223)
		Connection connection = JDBC.createConnection("jdbc:sqlite:" + database.toAbsolutePath(),
			new Properties());
		try (Statement pragma = connection.createStatement())
		{
			pragma.execute("PRAGMA busy_timeout = " + BUSY_TIMEOUT_MILLIS);
		}
		catch (SQLException refused)
		{
			connection.close();
			throw refused;
		}
		return connection;
	}

	/**
	 * Refuses a database of another program or of a later schema
	 *
	 * @return the schema version, 0 for a database without tables yet
	 */
	private int requireIdentity(final Connection connection) throws SQLException, IOException
	{
		int application = pragmaNumber(connection, "application_id");
		int version = pragmaNumber(connection, "user_version");
		if (application == 0 && version == 0 && isEmpty(connection))
		{
			return 0;
		}
		if (application != APPLICATION_ID)
		{
			throw new IOException(path + " is an SQLite database but not a lethenon chain "
				+ "(application id " + application + "); it is not used");
		}
		if (version < OLDEST_READ_VERSION || version > SCHEMA_VERSION)
		{
			throw new IOException("the chain database at " + path + " has tables of version "
				+ version + " and this build reads versions " + OLDEST_READ_VERSION + " to "
				+ SCHEMA_VERSION + "; it is not used");
		}
		return version;
	}

	private void requireIntegrity(final Connection connection) throws SQLException, IOException
	{
		List<String> found = new ArrayList<>();
		try (Statement check = connection.createStatement();
			ResultSet rows = check.executeQuery("PRAGMA integrity_check"))
		{
			while (rows.next())
			{
				found.add(rows.getString(1));
			}
		}
		if (!found.equals(List.of("ok")))
		{
			throw refused("SQLite's integrity check reports " + found);
		}
	}

	private List<BlockBody> verifiedBlocks(final Connection connection)
		throws SQLException, IOException
	{
		List<BlockBody> blocks = new ArrayList<>();
		Bytes below = null;
		try (Statement select = connection.createStatement();
			ResultSet rows = select
				.executeQuery("SELECT height, hash, body FROM block ORDER BY height"))
		{
			while (rows.next())
			{
				long height = rows.getLong(1);
				if (height != blocks.size())
				{
					throw refused("there is no block at height " + blocks.size()
						+ "; the next one is at height " + height);
				}
				BlockBody block = decoded(height, rows.getBytes(3));
				Bytes hash = Blocks.hashOf(block);
				if (!hash.equals(Bytes.of(rows.getBytes(2))))
				{
					throw refused(
						"the block at height " + height + " does not have the hash stored for it");
				}
				if (below != null && !below.equals(block.previousHash()))
				{
					throw refused(
						"the block at height " + height + " does not name the block below it");
				}
				blocks.add(block);
				below = hash;
			}
		}
		return blocks;
	}

	private BlockBody decoded(final long height, final byte[] body) throws IOException
	{
		List<BlockBody> decoded;
		try
		{
			decoded = CanonicalEncoding.readChain(body);
		}
		catch (IllegalArgumentException unreadable)
		{
			throw refused(
				"the block at height " + height + " cannot be decoded: " + unreadable.getMessage());
		}
		if (decoded.size() != 1 || decoded.getFirst().height() != height)
		{
			throw refused(
				"the bytes stored at height " + height + " are not the block of that " + "height");
		}
		return decoded.getFirst();
	}

	private IOException refused(final String what)
	{
		return new IOException("the chain database at " + path + " does not verify: " + what
			+ "; it is not used, and it is left as it is");
	}

	private static void createTables(final Connection connection) throws SQLException
	{
		execute(connection, SCHEMA);
	}

	private static void execute(final Connection connection, final List<String> statements)
		throws SQLException
	{
		try (Statement execute = connection.createStatement())
		{
			for (String statement : statements)
			{
				execute.execute(statement);
			}
		}
	}

	private static List<SignedTransaction> waitingIn(final Connection connection)
		throws SQLException
	{
		List<SignedTransaction> transfers = new ArrayList<>();
		try (Statement select = connection.createStatement();
			ResultSet rows = select.executeQuery("SELECT body FROM waiting ORDER BY position"))
		{
			while (rows.next())
			{
				transfers.add(CanonicalEncoding.readSignedTransaction(rows.getBytes(1)));
			}
		}
		return transfers;
	}

	private static void replaceBlocks(final Connection connection, final List<BlockBody> blocks)
		throws SQLException
	{
		int kept = heldAlready(connection, blocks);
		try (PreparedStatement delete = connection
			.prepareStatement("DELETE FROM block WHERE height >= ?"))
		{
			delete.setLong(1, kept);
			delete.executeUpdate();
		}
		try (PreparedStatement insert = connection
			.prepareStatement("INSERT INTO block (height, hash, body) VALUES (?, ?, ?)"))
		{
			for (BlockBody block : blocks.subList(kept, blocks.size()))
			{
				insert.setLong(1, block.height());
				insert.setBytes(2, Blocks.hashOf(block).toByteArray());
				insert.setBytes(3, CanonicalEncoding.encodeChain(List.of(block)));
				insert.executeUpdate();
			}
		}
	}

	/**
	 * How many blocks at the bottom of the chain the database holds already: the height above the
	 * highest block it holds with the same hash, searched from the top, since a block's hash covers
	 * every block below it
	 */
	private static int heldAlready(final Connection connection, final List<BlockBody> blocks)
		throws SQLException
	{
		try (PreparedStatement hashAt = connection
			.prepareStatement("SELECT hash FROM block WHERE height = ?"))
		{
			for (int height = Math.min(blocks.size(), storedCount(connection))
				- 1; height >= 0; height--)
			{
				hashAt.setLong(1, height);
				try (ResultSet stored = hashAt.executeQuery())
				{
					if (stored.next()
						&& Blocks.hashOf(blocks.get(height)).equals(Bytes.of(stored.getBytes(1))))
					{
						return height + 1;
					}
				}
			}
		}
		return 0;
	}

	private static int storedCount(final Connection connection) throws SQLException
	{
		try (Statement count = connection.createStatement();
			ResultSet rows = count.executeQuery("SELECT count(*) FROM block"))
		{
			rows.next();
			return rows.getInt(1);
		}
	}

	private static void replaceWaiting(final Connection connection,
		final List<SignedTransaction> transfers) throws SQLException
	{
		try (Statement delete = connection.createStatement())
		{
			delete.execute("DELETE FROM waiting");
		}
		try (PreparedStatement insert = connection
			.prepareStatement("INSERT INTO waiting (position, body) VALUES (?, ?)"))
		{
			for (int position = 0; position < transfers.size(); position++)
			{
				insert.setInt(1, position);
				insert.setBytes(2, CanonicalEncoding.encode(transfers.get(position)));
				insert.executeUpdate();
			}
		}
	}

	private static int pragmaNumber(final Connection connection, final String name)
		throws SQLException
	{
		try (Statement pragma = connection.createStatement();
			ResultSet value = pragma.executeQuery("PRAGMA " + name))
		{
			return value.next() ? value.getInt(1) : 0;
		}
	}

	private static boolean isEmpty(final Connection connection) throws SQLException
	{
		try (Statement count = connection.createStatement();
			ResultSet rows = count.executeQuery("SELECT count(*) FROM sqlite_schema"))
		{
			rows.next();
			return rows.getInt(1) == 0;
		}
	}
}
