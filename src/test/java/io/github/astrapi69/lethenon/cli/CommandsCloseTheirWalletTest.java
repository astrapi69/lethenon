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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.Wallet;

/**
 * Every command that opens or makes a wallet closes it once it has what it needs from it, on
 * success and when it refuses, so that the entropy and the seed are overwritten before the command
 * ends (decided by the maintainer on 2026-12-10, #311). A command is watched through the method it
 * opens its wallet with; a closed wallet shows itself by refusing every use.
 */
class CommandsCloseTheirWalletTest extends AbstractCliTest
{

	private static final PrintStream NOWHERE = new PrintStream(OutputStream.nullOutputStream());

	@TempDir
	Path directory;

	private final String walletPassword = aPassword();

	private final List<Wallet> opened = new ArrayList<>();

	private Path walletFile;

	@BeforeEach
	void aWalletFile()
	{
		walletFile = directory.resolve("wallet.lethenon");
		assertEquals(0,
			run(walletPassword + "\n", "wallet", "create", "--wallet", walletFile.toString()), err);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("theCommandsThatNeedAChain")
	void aCommandThatRefuses_closesItsWalletAllTheSame(final Watched watched)
	{
		ChainCommand command = watched.made().apply(this);
		command.chain = directory.resolve("no-chain-yet.lethenon");

		assertThrows(IllegalArgumentException.class, () -> command.run(NOWHERE));

		assertOpenedOnceAndClosed();
	}

	@Test
	void mining_closesTheWallet_itTookTheBeneficiaryFrom() throws Exception
	{
		MineCommand mine = mine();
		mine.chain = directory.resolve("chain.lethenon");

		assertEquals(0, mine.run(NOWHERE));

		assertOpenedOnceAndClosed();
	}

	@Test
	void balance_closesTheWalletOnceItHasReported() throws Exception
	{
		Path chain = directory.resolve("chain.lethenon");
		assertEquals(0, run(walletPassword + "\n", "mine", "--chain", chain.toString(), "--wallet",
			walletFile.toString(), "--testnet"), err);
		BalanceCommand balance = balance();
		balance.chain = chain;

		assertEquals(0, balance.run(NOWHERE));

		assertOpenedOnceAndClosed();
	}

	@Test
	void theNode_closesTheWallet_itTookTheBeneficiaryFrom() throws Exception
	{
		Wallet miner = Wallet.create();
		Bytes expected = miner.spendKey(SignatureSuite.ED25519);
		NodeCommand node = new NodeCommand()
		{
			@Override
			Wallet openWallet()
			{
				return seen(miner);
			}
		};

		assertEquals(expected, node.beneficiary());

		assertOpenedOnceAndClosed();
	}

	@Test
	void creatingAWallet_closesIt_onceItsWordsArePrinted() throws Exception
	{
		WalletCommand.Create create = new WalletCommand.Create();
		create.wallet = directory.resolve("created.lethenon");

		assertEquals(0, create.created(seen(Wallet.create()), aPassword().toCharArray()));

		assertOpenedOnceAndClosed();
	}

	@Test
	void creatingAWallet_overAnExistingFile_closesItAllTheSame()
	{
		WalletCommand.Create create = new WalletCommand.Create();
		create.wallet = walletFile;

		assertThrows(FileAlreadyExistsException.class,
			() -> create.created(seen(Wallet.create()), aPassword().toCharArray()));

		assertOpenedOnceAndClosed();
	}

	@Test
	void restoringAWallet_closesIt_onceItsFileIsWritten() throws Exception
	{
		WalletCommand.Restore restore = new WalletCommand.Restore();
		restore.wallet = directory.resolve("restored.lethenon");

		assertEquals(0, restore.restored(seen(Wallet.create()), linesOf(aPassword())));

		assertTrue(Files.exists(restore.wallet), "the restored wallet is written");
		assertOpenedOnceAndClosed();
	}

	@Test
	void restoringAWallet_withoutAPassword_closesItAllTheSame()
	{
		WalletCommand.Restore restore = new WalletCommand.Restore();
		restore.wallet = directory.resolve("restored.lethenon");

		assertThrows(IllegalArgumentException.class,
			() -> restore.restored(seen(Wallet.create()), linesOf(" ")));

		assertOpenedOnceAndClosed();
	}

	static Stream<Watched> theCommandsThatNeedAChain()
	{
		return Stream.of(new Watched("balance", CommandsCloseTheirWalletTest::balance),
			new Watched("faucet", CommandsCloseTheirWalletTest::faucet),
			new Watched("history", CommandsCloseTheirWalletTest::history),
			new Watched("send", CommandsCloseTheirWalletTest::send),
			new Watched("sweep", CommandsCloseTheirWalletTest::sweep));
	}

	private BalanceCommand balance()
	{
		return watching(new BalanceCommand()
		{
			@Override
			Wallet openWallet() throws IOException
			{
				return seen(openWallet(walletPassword.toCharArray()));
			}
		});
	}

	private FaucetCommand faucet()
	{
		return watching(new FaucetCommand()
		{
			@Override
			Wallet openWallet() throws IOException
			{
				return seen(openWallet(walletPassword.toCharArray()));
			}
		});
	}

	private HistoryCommand history()
	{
		return watching(new HistoryCommand()
		{
			@Override
			Wallet openWallet() throws IOException
			{
				return seen(openWallet(walletPassword.toCharArray()));
			}
		});
	}

	private SendCommand send()
	{
		return watching(new SendCommand()
		{
			@Override
			Wallet openWallet() throws IOException
			{
				return seen(openWallet(walletPassword.toCharArray()));
			}
		});
	}

	private SweepCommand sweep()
	{
		return watching(new SweepCommand()
		{
			@Override
			Wallet openWallet() throws IOException
			{
				return seen(openWallet(walletPassword.toCharArray()));
			}
		});
	}

	private MineCommand mine()
	{
		MineCommand mine = watching(new MineCommand()
		{
			@Override
			Wallet openWallet() throws IOException
			{
				return seen(openWallet(walletPassword.toCharArray()));
			}
		});
		mine.testnet = true;
		mine.pun = "a pun for a closed wallet";
		mine.attempts = 10_000_000L;
		return mine;
	}

	private <C extends ChainCommand> C watching(final C command)
	{
		command.wallet = walletFile;
		return command;
	}

	private Wallet seen(final Wallet wallet)
	{
		opened.add(wallet);
		return wallet;
	}

	private void assertOpenedOnceAndClosed()
	{
		assertEquals(1, opened.size(), "the command opens one wallet");
		IllegalStateException refused = assertThrows(IllegalStateException.class,
			() -> opened.get(0).address(), "the wallet is still open after the command");
		assertTrue(refused.getMessage().contains("closed"), refused.getMessage());
	}

	private static BufferedReader linesOf(final String line)
	{
		return new BufferedReader(new StringReader(line + "\n"));
	}

	/**
	 * A command that opens a wallet, made so that the wallet it opens is seen
	 *
	 * @param name
	 *            the command, the case's name
	 * @param made
	 *            makes the watched command for a test
	 */
	record Watched(String name, Function<CommandsCloseTheirWalletTest, ChainCommand> made) {

		@Override
		public String toString()
		{
			return name;
		}
	}
}
