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

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.ChainFile;

/**
 * The line a command prints after a migration (#219), for each shape a migration can have
 */
class MigrationLineTest
{

	private static final Path CHAIN = Path.of("chain.lethenon");

	private static final Path LEGACY = Path.of("chain.lethenon.legacy");

	private static final Path PENDING_LEGACY = Path.of("chain.lethenon.pending.legacy");

	record Shape(String description, ChainFile.Migration migration, String line) {
		@Override
		public String toString()
		{
			return description;
		}
	}

	static Stream<Shape> shapes()
	{
		return Stream.of(
			new Shape(
				"733 blocks, nothing waiting, the chain file kept",
				new ChainFile.Migration(CHAIN, List.of(LEGACY), 733, 0,
					false),
				"migrated chain.lethenon from the file format of 0.5.0 into a database: 733 blocks "
					+ "and 0 waiting transfers compared, identical. lethenon 0.5.0 can no longer "
					+ "read it; the old file is kept as chain.lethenon.legacy"),
			new Shape("one block and one waiting transfer, both old files kept",
				new ChainFile.Migration(CHAIN, List.of(LEGACY, PENDING_LEGACY), 1, 1, false),
				"migrated chain.lethenon from the file format of 0.5.0 into a database: 1 block "
					+ "and 1 waiting transfer compared, identical. lethenon 0.5.0 can no longer "
					+ "read it; the old files are kept as chain.lethenon.legacy and "
					+ "chain.lethenon.pending.legacy"),
			new Shape("a migration an earlier run began",
				new ChainFile.Migration(CHAIN, List.of(LEGACY), 2, 0, true),
				"finished the migration of chain.lethenon into a database that an earlier run had "
					+ "begun: 2 blocks and 0 waiting transfers compared, identical. lethenon 0.5.0 "
					+ "can no longer read it; the old file is kept as chain.lethenon.legacy"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("shapes")
	void theLine_namesTheChainWhatWasComparedAndTheOldFiles(final Shape shape)
	{
		assertEquals(shape.line(), MigrationLine.of(shape.migration()));
	}
}
