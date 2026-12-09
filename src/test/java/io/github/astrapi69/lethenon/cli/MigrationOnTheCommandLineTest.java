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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.CanonicalEncoding;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.transport.Node;

/**
 * What the command line says when it moves a chain file of 0.5.0 into a database (#219, ADR 0006):
 * the one moment after which 0.5.0 can no longer read the chain
 */
class MigrationOnTheCommandLineTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private Path chain;

	private Path legacy;

	private String password;

	private String wallet;

	private List<BlockBody> blocks;

	@BeforeEach
	void aChainOfTwoBlocks() throws Exception
	{
		chain = directory.resolve("chain.lethenon");
		legacy = directory.resolve("chain.lethenon.legacy");
		password = aPassword();
		wallet = directory.resolve("holder.wallet").toString();
		assertEquals(0, run(password, "wallet", "create", "--wallet", wallet), err);
		assertEquals(0,
			run(password, "mine", "--testnet", "--chain", chain.toString(), "--wallet", wallet),
			err);
		assertEquals(0, run(password, "mine", "--chain", chain.toString(), "--wallet", wallet),
			err);
		blocks = new ChainFile(chain).require();
	}

	/** Puts the chain back into the file format of 0.5.0, with no transfer waiting */
	private void asTheFileOf050(final Path path, final List<BlockBody> held) throws Exception
	{
		Files.delete(path);
		Files.write(path, CanonicalEncoding.encodeChain(held));
	}

	/** The line the issue asks for, for a chain of two blocks and nothing waiting */
	private static String migratedLine(final Path from, final int blocks)
	{
		return "migrated " + from + " from the file format of 0.5.0 into a database: " + blocks
			+ (blocks == 1 ? " block" : " blocks") + " and 0 waiting transfers compared, "
			+ "identical. lethenon 0.5.0 can no longer read it; the old file is kept as " + from
			+ ".legacy";
	}

	@Test
	@DisplayName("a command that migrates a chain file of 0.5.0 says so in its first line, once")
	void aCommandThatMigrates_saysSoOnce() throws Exception
	{
		asTheFileOf050(chain, blocks);

		assertEquals(0, run(password, "balance", "--chain", chain.toString(), "--wallet", wallet),
			err);

		assertTrue(Files.exists(legacy), "the migration happened");
		assertEquals(migratedLine(chain, 2), out.lines().findFirst().orElseThrow(), out);
		assertEquals(1, out.lines().filter(line -> line.contains("migrated")).count(), out);

		assertEquals(0, run(password, "balance", "--chain", chain.toString(), "--wallet", wallet),
			err);
		assertFalse(out.contains("migrated"), "the next command finds a database: " + out);
	}

	@Test
	@DisplayName("a node that migrates its chain file says so before its start line")
	void aNodeThatMigrates_saysSoBeforeItsStartLine() throws Exception
	{
		asTheFileOf050(chain, blocks);

		assertEquals(0, run("", "node", "--chain", chain.toString(), "--listen", "0",
			"--no-discovery", "--no-default-peers", "--status-every", "0", "--for", "1"), err);

		assertTrue(Files.exists(legacy), "the migration happened");
		List<String> lines = out.lines().toList();
		assertEquals(migratedLine(chain, 2), lines.get(0), out);
		assertTrue(lines.get(1).startsWith("node on "), out);
	}

	@Test
	@DisplayName("sync into a chain file of 0.5.0 says that it migrated it, before what it took")
	void syncIntoAFileOf050_saysSo() throws Exception
	{
		Path target = directory.resolve("target.lethenon");
		new ChainFile(target).write(blocks.subList(0, 1));
		asTheFileOf050(target, blocks.subList(0, 1));
		try (Node node = Node.on(blocks))
		{
			int port = node.listen(0);

			assertEquals(0,
				run("", "sync", "--chain", target.toString(), "--peer", "127.0.0.1:" + port), err);
		}

		assertTrue(Files.exists(directory.resolve("target.lethenon.legacy")),
			"the migration happened");
		assertEquals(blocks, new ChainFile(target).require());
		List<String> lines = out.lines().toList();
		assertEquals(migratedLine(target, 1), lines.get(0), out);
		assertTrue(lines.get(1).contains("took 1 block(s)"), out);
	}

	@Test
	@DisplayName("a command on a chain database prints no line about a migration")
	void aCommandOnADatabase_printsNoMigration()
	{
		assertEquals(0, run(password, "balance", "--chain", chain.toString(), "--wallet", wallet),
			err);

		assertFalse(Files.exists(legacy));
		assertFalse(out.contains("migrated"), out);
	}
}
