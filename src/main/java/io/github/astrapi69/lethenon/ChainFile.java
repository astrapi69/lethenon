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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * A chain on disk, and the transfers waiting for its next block (lethenon#32, #202).
 * <p>
 * Since 0.6.0 the file at the chain's path is an SQLite database (ADR 0006). Every change is one
 * transaction: a new block, a rollback over a fork of any depth, and the waiting transfers written
 * with them are on the disk whole or not at all, after a killed process as after a power cut. Every
 * read verifies the chain against its hashes before it returns it, and a database that does not
 * verify is refused, not used.
 * <p>
 * A chain file of an earlier version is migrated the first time it is read or written: copied into
 * the database, compared block by block, and kept beside it as {@code <chain>.legacy} (see
 * {@link ChainMigration}). Whoever has to say so, as the command line does (#219), learns of it
 * through the {@link Migration} the constructor's second argument receives.
 * {@link #needsMigration()} says beforehand whether the next read or write starts with one (#222).
 * <p>
 * A database whose tables are of an earlier version than this build writes is read as it is, and
 * the first write lifts its tables, in the transaction of that write: after it, lethenon 0.9.0 and
 * earlier refuse the chain. {@link #nextWriteLiftsTables()} says beforehand whether the next write
 * does, and the third argument of the constructor learns of each {@link Lift} when it happens.
 * <p>
 * The command line and the desktop plugin both read and write chains through this class, so there
 * is one format and one way to write it.
 */
public final class ChainFile
{

	/**
	 * The version of the pending file of 0.5.0 and earlier, {@code <chain>.pending}: a version
	 * byte, the number of transfers, then each transfer as its length and its canonical encoding.
	 * Read when such a chain is migrated, never written
	 */
	public static final byte PENDING_VERSION = 1;

	private final Path chain;

	private final Consumer<Migration> migrated;

	private final Consumer<Lift> lifted;

	/**
	 * A chain at the given path, which need not exist yet; a migration it makes is not reported
	 *
	 * @param chain
	 *            the chain's file
	 */
	public ChainFile(final Path chain)
	{
		this(chain, migration -> {
		});
	}

	/**
	 * A chain at the given path, which need not exist yet, that reports each migration it makes
	 * (#219)
	 *
	 * @param chain
	 *            the chain's file
	 * @param migrated
	 *            told once a chain file of 0.5.0 or earlier is in a database at the chain's path,
	 *            compared and in place, or once a migration an earlier run began is finished
	 */
	public ChainFile(final Path chain, final Consumer<Migration> migrated)
	{
		this(chain, migrated, lift -> {
		});
	}

	/**
	 * A chain at the given path, which need not exist yet, that reports each migration it makes
	 * (#219) and each lift of its tables
	 *
	 * @param chain
	 *            the chain's file
	 * @param migrated
	 *            told once a chain file of 0.5.0 or earlier is in a database at the chain's path,
	 *            compared and in place, or once a migration an earlier run began is finished
	 * @param lifted
	 *            told once a write through this chain file has lifted the tables of its database to
	 *            the version this build writes, after the write is committed
	 */
	public ChainFile(final Path chain, final Consumer<Migration> migrated,
		final Consumer<Lift> lifted)
	{
		this.chain = Objects.requireNonNull(chain);
		this.migrated = Objects.requireNonNull(migrated);
		this.lifted = Objects.requireNonNull(lifted);
	}

	/**
	 * What a write did that lifted the tables of a chain database to the version this build writes:
	 * after it, a lethenon that reads only the earlier version refuses the chain
	 *
	 * @param chain
	 *            the chain's path
	 * @param from
	 *            the version the tables had; 1 is the version lethenon 0.6.0 to 0.9.0 write
	 * @param to
	 *            the version they have now
	 */
	public record Lift(Path chain, int from, int to) {
	}

	/**
	 * What a migration of a chain file of 0.5.0 or earlier into a database did (#219, ADR 0006)
	 *
	 * @param chain
	 *            the chain's path, where the database is now
	 * @param kept
	 *            the old files, kept beside it: {@code <chain>.legacy} and, if there was a pending
	 *            file, {@code <chain>.pending.legacy}
	 * @param blocks
	 *            how many blocks were compared with the chain file, all of them identical
	 * @param waiting
	 *            how many waiting transfers were compared with the pending file, all of them
	 *            identical
	 * @param interrupted
	 *            whether it finished a migration an earlier run had begun and not put in place
	 */
	public record Migration(Path chain, List<Path> kept, int blocks, int waiting,
		boolean interrupted) {

		/**
		 * Copies the kept files
		 */
		public Migration {
			kept = List.copyOf(kept);
		}
	}

	/**
	 * The chain, verified; empty when there is none yet
	 *
	 * @return the blocks, genesis first
	 * @throws IOException
	 *             if it cannot be read, or does not verify
	 */
	public List<BlockBody> read() throws IOException
	{
		if (!databaseExists())
		{
			return List.of();
		}
		return database().blocks();
	}

	/**
	 * Whether the next read or write of this chain starts with a migration into a database (#222,
	 * ADR 0006). A program that has to say so before it happens asks this first, because lethenon
	 * 0.5.0 can no longer read the chain afterwards. It reads at most the first 16 bytes of the
	 * chain's file, and creates, changes and deletes no file.
	 *
	 * @return true when the file at the chain's path is not an SQLite database, which the migration
	 *         takes for a chain file of 0.5.0 and copies, or refuses, naming the file, when it is
	 *         none; true when a migration an earlier run began stopped after the old chain stepped
	 *         aside and before the database took its place; false for a database, and when there is
	 *         no chain yet
	 * @throws IOException
	 *             if the file at the chain's path cannot be read
	 */
	public boolean needsMigration() throws IOException
	{
		if (Files.exists(chain))
		{
			return !ChainDatabase.isDatabase(chain);
		}
		return new ChainMigration(chain).wasInterruptedBeforeTheDatabaseTookItsPlace();
	}

	/**
	 * Whether the next write of this chain lifts the tables of its database to the version this
	 * build writes. A program that has to say so before it happens asks this first, because
	 * lethenon 0.9.0 and earlier can no longer read the chain afterwards. A read lifts nothing. It
	 * reads the version of the tables, and creates, changes and deletes no file.
	 *
	 * @return true for a chain database whose tables are of an earlier version; false for one of
	 *         this version, for a database without tables yet, when there is no chain yet, and for
	 *         a chain file of 0.5.0, whose migration {@link #needsMigration()} answers for and
	 *         which writes tables of this version directly
	 * @throws IOException
	 *             if the database cannot be read, or is one of another program or of a later
	 *             version, which a read refuses as well
	 */
	public boolean nextWriteLiftsTables() throws IOException
	{
		if (!Files.exists(chain) || !ChainDatabase.isDatabase(chain))
		{
			return false;
		}
		return new ChainDatabase(chain).liftsOnWrite();
	}

	/**
	 * The chain, which has to exist
	 *
	 * @return the blocks, genesis first
	 * @throws IllegalArgumentException
	 *             when there is no chain yet
	 * @throws IOException
	 *             if it cannot be read, or does not verify
	 */
	public List<BlockBody> require() throws IOException
	{
		List<BlockBody> blocks = read();
		if (blocks.isEmpty())
		{
			throw new IllegalArgumentException(
				"there is no chain at " + chain + " yet; mine its genesis block first");
		}
		return blocks;
	}

	/**
	 * Writes the chain in one transaction, leaving the waiting transfers as they are
	 *
	 * @param blocks
	 *            the whole chain, genesis first
	 * @throws IOException
	 *             if it cannot be written; then nothing of it is
	 */
	public void write(final List<BlockBody> blocks) throws IOException
	{
		change(Objects.requireNonNull(blocks), null);
	}

	/**
	 * Writes the chain and the transfers waiting for its next block, in one transaction
	 *
	 * @param blocks
	 *            the whole chain, genesis first
	 * @param transfers
	 *            all the transfers to wait, in order
	 * @throws IOException
	 *             if they cannot be written; then nothing of them is
	 */
	public void write(final List<BlockBody> blocks, final List<SignedTransaction> transfers)
		throws IOException
	{
		change(Objects.requireNonNull(blocks), Objects.requireNonNull(transfers));
	}

	/**
	 * The transfers waiting for the next block
	 *
	 * @return the transfers, in the order they were signed; none when there is no chain yet
	 * @throws IOException
	 *             if they cannot be read
	 */
	public List<SignedTransaction> readPending() throws IOException
	{
		if (!databaseExists())
		{
			return List.of();
		}
		return database().waiting();
	}

	/**
	 * Replaces the transfers waiting for the next block, in one transaction
	 *
	 * @param transfers
	 *            all of them; none leaves none waiting
	 * @throws IOException
	 *             if they cannot be written
	 */
	public void writePending(final List<SignedTransaction> transfers) throws IOException
	{
		change(null, Objects.requireNonNull(transfers));
	}

	/**
	 * Writes the chain and the transfers waiting for its next block, in one transaction, the
	 * waiting transfers computed from the ones the file holds at that moment: what a node that
	 * serves the file uses, so that a transfer another program wrote since the node's last write is
	 * offered to its pool instead of being written over (#299)
	 *
	 * @param blocks
	 *            the whole chain, genesis first; null leaves the chain as it is
	 * @param waitingAfter
	 *            what the waiting transfers become, given the ones the file holds, read in the same
	 *            transaction; it runs while the transaction holds the write lock
	 * @throws IOException
	 *             if they cannot be written; then nothing of them is
	 */
	public void writeMerging(final List<BlockBody> blocks,
		final UnaryOperator<List<SignedTransaction>> waitingAfter) throws IOException
	{
		Objects.requireNonNull(waitingAfter);
		databaseExists();
		database().changeMerging(blocks, waitingAfter);
	}

	/**
	 * The node that marked this file as the one it serves (#299). A program that writes into the
	 * file, through {@link #writePending(List)} for example, asks this first: while the node runs
	 * ({@link ServingNode#isRunning()}), a transfer is handed to it at
	 * {@link ServingNode#address()}, and one written into the file waits until the node's next
	 * write takes it into its pool.
	 *
	 * @return the mark, whether its node still runs or not; none when no node marked the file, and
	 *         none in a file that no version since the mark was introduced has written
	 * @throws IOException
	 *             if the file cannot be read
	 */
	public Optional<ServingNode> servedBy() throws IOException
	{
		if (!databaseExists())
		{
			return Optional.empty();
		}
		return database().served();
	}

	/**
	 * Marks this file as served by the given node, in place of any earlier mark
	 *
	 * @param node
	 *            the node
	 * @throws IOException
	 *             if it cannot be written
	 */
	public void markServedBy(final ServingNode node) throws IOException
	{
		Objects.requireNonNull(node);
		databaseExists();
		database().mark(node);
	}

	/**
	 * Removes the given node's mark from this file; the mark of another node stays
	 *
	 * @param node
	 *            the node whose mark goes
	 * @throws IOException
	 *             if it cannot be written
	 */
	public void unmarkServedBy(final ServingNode node) throws IOException
	{
		Objects.requireNonNull(node);
		if (databaseExists())
		{
			database().unmark(node);
		}
	}

	/**
	 * The settings the database runs with (ADR 0006)
	 *
	 * @return journal_mode, synchronous and fullfsync as SQLite reports them
	 * @throws IOException
	 *             if the database cannot be opened
	 */
	Map<String, String> settingsInForce() throws IOException
	{
		return database().settingsInForce();
	}

	private void change(final List<BlockBody> blocks, final List<SignedTransaction> transfers)
		throws IOException
	{
		databaseExists();
		database().change(blocks, transfers);
	}

	/**
	 * Whether there is a database at the chain's path, after completing whatever migration a chain
	 * file of an earlier version or an interrupted one asks for
	 */
	private boolean databaseExists() throws IOException
	{
		ChainMigration migration = new ChainMigration(chain);
		if (Files.exists(chain))
		{
			if (!ChainDatabase.isDatabase(chain))
			{
				migrated.accept(migration.run());
			}
			return true;
		}
		if (migration.wasInterruptedBeforeTheDatabaseTookItsPlace())
		{
			migrated.accept(migration.finish());
			return true;
		}
		return false;
	}

	private ChainDatabase database()
	{
		return new ChainDatabase(chain,
			from -> lifted.accept(new Lift(chain, from, ChainDatabase.SCHEMA_VERSION)));
	}
}
