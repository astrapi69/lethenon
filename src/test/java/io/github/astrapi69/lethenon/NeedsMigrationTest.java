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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Whether reading a chain first migrates it from the file format of 0.5.0 into a database (#222,
 * ADR 0006). A program that has to say so before it happens, as the desktop plugin does, needs to
 * know it before the first read: after the migration, lethenon 0.5.0 can no longer read the chain.
 * Each state the migration knows is one case: a chain file of 0.5.0, the two places a migration can
 * be interrupted at, a database, and no file at all.
 */
class NeedsMigrationTest
{

	private static final String CHAIN = "chain.lethenon";

	private static final List<BlockBody> BLOCKS = TestChains
		.extended(TestChains.chainWith(Bytes.of(new byte[] { 7 })), 2, "needs migration");

	@TempDir
	Path directory;

	/**
	 * Puts a chain's path into one of the states a migration knows
	 */
	@FunctionalInterface
	interface Setup
	{
		void into(Path directory) throws IOException;
	}

	/**
	 * A state of the chain's path, and whether a read migrates it
	 *
	 * @param name
	 *            what the state is
	 * @param setup
	 *            how a test gets there
	 * @param migrates
	 *            whether a read migrates the chain before it returns it
	 */
	record State(String name, Setup setup, boolean migrates) {

		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<State> states()
	{
		return Stream.of(
			new State("a chain file of 0.5.0",
				directory -> Files.write(directory.resolve(CHAIN),
					CanonicalEncoding.encodeChain(BLOCKS)),
				true),
			new State("a migration interrupted before its comparison", directory -> {
				Files.write(directory.resolve(CHAIN), CanonicalEncoding.encodeChain(BLOCKS));
				Files.write(directory.resolve(CHAIN + ".migrating"), new byte[] { 1, 2, 3 });
			}, true), new State("a migration interrupted between its two renames", directory -> {
				new ChainFile(directory.resolve(CHAIN + ".migrating")).write(BLOCKS);
				Files.write(directory.resolve(CHAIN + ".legacy"),
					CanonicalEncoding.encodeChain(BLOCKS));
			}, true),
			new State("a database",
				directory -> new ChainFile(directory.resolve(CHAIN)).write(BLOCKS), false),
			new State("no file at all", directory -> {
			}, false));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("states")
	void aRead_changesTheFiles_exactlyWhenItMigrates(final State state) throws IOException
	{
		state.setup().into(directory);
		Map<String, Bytes> before = files();

		new ChainFile(directory.resolve(CHAIN)).read();

		assertEquals(state.migrates(), !before.equals(files()),
			"files before: " + before.keySet() + ", after: " + files().keySet());
	}

	/**
	 * Every file in the directory with its content, by name
	 */
	private Map<String, Bytes> files() throws IOException
	{
		Map<String, Bytes> files = new TreeMap<>();
		try (Stream<Path> paths = Files.list(directory))
		{
			for (Path path : paths.toList())
			{
				files.put(path.getFileName().toString(), Bytes.of(Files.readAllBytes(path)));
			}
		}
		return files;
	}
}
