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

import java.nio.file.Path;
import java.util.stream.Collectors;

import io.github.astrapi69.lethenon.ChainFile;

/**
 * The line a command prints when it has moved a chain file of 0.5.0 into a database (#219, ADR
 * 0006): the one moment after which 0.5.0 can no longer read the chain, so it is said when it
 * happens, on standard output, before anything else the command prints about the chain
 */
final class MigrationLine
{

	private MigrationLine()
	{
	}

	/**
	 * The line for a migration
	 *
	 * @param migration
	 *            what the migration did
	 * @return one line, naming the chain, what was compared and where the old files are
	 */
	static String of(final ChainFile.Migration migration)
	{
		String kept = migration.kept().stream().map(Path::toString)
			.collect(Collectors.joining(" and "));
		return (migration.interrupted()
			? "finished the migration of " + migration.chain()
				+ " into a database that an earlier run had begun: "
			: "migrated " + migration.chain() + " from the file format of 0.5.0 into a database: ")
			+ count(migration.blocks(), "block") + " and "
			+ count(migration.waiting(), "waiting transfer")
			+ " compared, identical. lethenon 0.5.0 can no longer read it; the "
			+ (migration.kept().size() == 1 ? "old file is" : "old files are") + " kept as " + kept;
	}

	private static String count(final int number, final String what)
	{
		return number + " " + what + (number == 1 ? "" : "s");
	}
}
