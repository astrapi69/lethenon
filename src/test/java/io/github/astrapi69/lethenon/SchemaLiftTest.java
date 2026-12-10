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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Whether the next write lifts the chain database's tables to the version this build writes, and
 * the report of the lift when it happens. After it, lethenon 0.9.0 and earlier, which write and
 * read version 1, refuse the chain; a program that has to say so, as the command line does, learns
 * of it through {@link ChainFile#nextWriteLiftsTables()} beforehand and through the
 * {@link ChainFile.Lift} its constructor's third argument receives when it happens.
 */
class SchemaLiftTest
{

	private static final String CHAIN = "chain.lethenon";

	private static final KeyPair HOLDER = TransactionSigner.newKeyPair(SignatureSuite.ED25519);

	private static final Bytes HOLDER_KEY = TransactionSigner.asBytes(HOLDER.getPublic());

	private static final List<BlockBody> BLOCKS = TestChains.chainWith(HOLDER_KEY);

	private static final ServingNode NODE = ServingNode.inThisProcess("127.0.0.1", 18480);

	@TempDir
	Path directory;

	/**
	 * Puts a chain's path into a state
	 */
	@FunctionalInterface
	interface Setup
	{
		void into(Path chain) throws Exception;
	}

	/**
	 * A state of the chain's path, and whether the next write lifts its tables
	 *
	 * @param name
	 *            what the state is
	 * @param setup
	 *            how a test gets there
	 * @param lifts
	 *            whether the next write lifts the tables
	 */
	record State(String name, Setup setup, boolean lifts) {

		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<State> states()
	{
		return Stream.of(
			new State("a database of version 1, as 0.6.0 to 0.9.0 wrote it",
				chain -> asVersion1(written(chain)), true),
			new State("a database of version 2", SchemaLiftTest::written, false),
			new State("a database without tables yet",
				chain -> execute(chain, "CREATE TABLE gone (x)", "DROP TABLE gone"), false),
			new State("a chain file of 0.5.0, which a migration moves into tables of version 2",
				chain -> Files.write(chain, CanonicalEncoding.encodeChain(BLOCKS)), false),
			new State("no file at all", chain -> {
			}, false));
	}

	/**
	 * Writes through a chain file
	 */
	@FunctionalInterface
	interface Writing
	{
		void to(ChainFile file) throws IOException;
	}

	/**
	 * A write a program can make, each one through a transaction of its own
	 *
	 * @param name
	 *            the method
	 * @param writing
	 *            the write
	 */
	record Write(String name, Writing writing) {

		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<Write> writes()
	{
		return Stream.of(new Write("write(blocks)", file -> file.write(BLOCKS)),
			new Write("write(blocks, transfers)", file -> file.write(BLOCKS, List.of(aTransfer()))),
			new Write("writePending", file -> file.writePending(List.of())),
			new Write("writeMerging", file -> file.writeMerging(null, waiting -> waiting)),
			new Write("markServedBy", file -> file.markServedBy(NODE)),
			new Write("unmarkServedBy", file -> file.unmarkServedBy(NODE)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("states")
	void theQuestion_answersWhatTheNextWriteDoes_andChangesNoFile(final State state)
		throws Exception
	{
		Path chain = directory.resolve(CHAIN);
		state.setup().into(chain);
		Map<String, Bytes> before = files();
		List<ChainFile.Lift> reported = new ArrayList<>();

		boolean answer = new ChainFile(chain, migration -> {
		}, reported::add).nextWriteLiftsTables();

		assertEquals(state.lifts(), answer);
		assertEquals(before, files(), "the question changed no file");
		assertEquals(List.of(), reported, "the question lifted nothing it could report");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("writes")
	void eachWrite_liftsVersion1_andReportsItOnce(final Write write) throws Exception
	{
		Path chain = asVersion1(written(directory.resolve(CHAIN)));
		List<ChainFile.Lift> reported = new ArrayList<>();
		ChainFile file = new ChainFile(chain, migration -> {
		}, reported::add);

		write.writing().to(file);
		write.writing().to(file);

		assertEquals(2, userVersion(chain));
		assertEquals(List.of(new ChainFile.Lift(chain, 1, 2)), reported,
			"the first write reported the lift, the second nothing");
		assertFalse(file.nextWriteLiftsTables());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("states")
	void aWrite_reportsALift_exactlyWhenTheQuestionSaidItWould(final State state) throws Exception
	{
		Path chain = directory.resolve(CHAIN);
		state.setup().into(chain);
		List<ChainFile.Lift> reported = new ArrayList<>();
		ChainFile file = new ChainFile(chain, migration -> {
		}, reported::add);
		boolean answer = file.nextWriteLiftsTables();

		file.write(BLOCKS);

		assertEquals(answer ? List.of(new ChainFile.Lift(chain, 1, 2)) : List.of(), reported);
		assertEquals(2, userVersion(chain));
	}

	@Test
	@DisplayName("a read lifts nothing and reports nothing")
	void aRead_liftsNothing() throws Exception
	{
		Path chain = asVersion1(written(directory.resolve(CHAIN)));
		List<ChainFile.Lift> reported = new ArrayList<>();
		ChainFile file = new ChainFile(chain, migration -> {
		}, reported::add);

		assertEquals(BLOCKS, file.read());
		file.readPending();
		file.servedBy();

		assertEquals(List.of(), reported);
		assertEquals(1, userVersion(chain));
		assertTrue(file.nextWriteLiftsTables());
	}

	@Test
	@DisplayName("a write that fails lifts nothing and reports nothing")
	void aWriteThatFails_liftsNothing() throws Exception
	{
		Path chain = asVersion1(written(directory.resolve(CHAIN)));
		List<ChainFile.Lift> reported = new ArrayList<>();
		ChainFile file = new ChainFile(chain, migration -> {
		}, reported::add);

		assertThrows(IllegalStateException.class, () -> file.writeMerging(null, waiting -> {
			throw new IllegalStateException("refused on purpose");
		}));

		assertEquals(List.of(), reported);
		assertEquals(1, userVersion(chain), "the lift was rolled back with the write");
	}

	@Test
	@DisplayName("the question refuses a database of a later version, as a read does, naming it")
	void theQuestion_refusesALaterVersion() throws Exception
	{
		Path chain = written(directory.resolve(CHAIN));
		execute(chain, "PRAGMA user_version = 3");

		IOException refused = assertThrows(IOException.class,
			() -> new ChainFile(chain).nextWriteLiftsTables());

		assertTrue(refused.getMessage().contains("version 3"), refused.getMessage());
	}

	private static SignedTransaction aTransfer()
	{
		return TransactionSigner.sign(new TransactionBody(Chain.IDENTIFIER, 0L, HOLDER_KEY,
			Destination.direct(Bytes.of(new byte[] { 7 })), Amount.ofLeth(1L), Amount.ZERO,
			"lifted"), SignatureSuite.ED25519, HOLDER.getPrivate());
	}

	private static Path written(final Path chain) throws IOException
	{
		new ChainFile(chain).write(BLOCKS);
		return chain;
	}

	/** The tables as 0.6.0 to 0.9.0 wrote them */
	private static Path asVersion1(final Path chain) throws SQLException
	{
		execute(chain, "DROP TABLE IF EXISTS served", "PRAGMA user_version = 1");
		return chain;
	}

	private Map<String, Bytes> files() throws IOException
	{
		Map<String, Bytes> contents = new TreeMap<>();
		try (Stream<Path> listed = Files.list(directory))
		{
			for (Path file : listed.toList())
			{
				contents.put(file.getFileName().toString(), Bytes.of(Files.readAllBytes(file)));
			}
		}
		return contents;
	}

	private static int userVersion(final Path chain) throws SQLException
	{
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + chain);
			Statement statement = connection.createStatement();
			ResultSet rows = statement.executeQuery("PRAGMA user_version"))
		{
			return rows.getInt(1);
		}
	}

	private static void execute(final Path chain, final String... statements) throws SQLException
	{
		try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + chain);
			Statement statement = connection.createStatement())
		{
			for (String sql : statements)
			{
				statement.execute(sql);
			}
		}
	}
}
