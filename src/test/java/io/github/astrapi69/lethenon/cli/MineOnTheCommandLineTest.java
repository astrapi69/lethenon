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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Chain;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.DifficultyRule;
import io.github.astrapi69.lethenon.Replay;

/**
 * lethenon mine: what it prints when a block is found, and what it says when the attempts run out
 * before one is
 */
class MineOnTheCommandLineTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private Path chain;

	private String password;

	private String wallet;

	@BeforeEach
	void aTestChainOfOneBlock()
	{
		chain = directory.resolve("chain.lethenon");
		password = aPassword();
		wallet = directory.resolve("miner.wallet").toString();
		assertEquals(0, run(password, "wallet", "create", "--wallet", wallet), err);
		assertEquals(0,
			run(password, "mine", "--testnet", "--chain", chain.toString(), "--wallet", wallet),
			err);
	}

	@Test
	@DisplayName("a genesis block mined says that its reward goes to the burn account")
	void aGenesisBlockMined_saysItPaysTheBurnAccount()
	{
		String started = directory.resolve("started.lethenon").toString();

		assertEquals(0, run(password, "mine", "--testnet", "--chain", started, "--wallet", wallet),
			err);

		assertTrue(out.contains("mined block 0: \""), out);
		assertTrue(out.contains("paying its reward to the burn account, which nobody can spend"),
			out);
	}

	@Test
	@DisplayName("a mined block is followed by its chain and by the replay of the whole chain")
	void aMinedBlock_isFollowedByItsChainAndTheReplay() throws Exception
	{
		assertEquals(0, run(password, "mine", "--chain", chain.toString(), "--wallet", wallet),
			err);

		assertTrue(out.contains("mined block 1 with 0 transfer(s)"), out);
		List<String> lines = out.lines().toList();
		assertTrue(lines.contains("chain " + Chain.TEST_IDENTIFIER), out);
		assertTrue(lines.contains(Replay.verify(new ChainFile(chain).require()).describe()), out);
	}

	@Test
	@DisplayName("attempts that run out are refused with their number and the difficulty, and nothing is written")
	void attemptsThatRunOut_areRefusedWithTheDifficulty_andNothingIsWritten() throws Exception
	{
		List<BlockBody> blocks = new ChainFile(chain).require();

		assertEquals(1, run(password, "mine", "--chain", chain.toString(), "--wallet", wallet,
			"--attempts", "0"), out);

		assertTrue(err.contains("no pun of 0 attempts reached difficulty "
			+ DifficultyRule.requiredFor(blocks) + "; try more attempts"), err);
		assertEquals(blocks, new ChainFile(chain).require(), "the chain stays as it was");
	}
}
