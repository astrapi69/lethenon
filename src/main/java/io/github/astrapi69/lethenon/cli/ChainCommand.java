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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import io.github.astrapi69.lethenon.AddressText;
import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.ChainFile;
import io.github.astrapi69.lethenon.ChainRejected;
import io.github.astrapi69.lethenon.ServingNode;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.SignedTransaction;
import io.github.astrapi69.lethenon.Wallet;
import io.github.astrapi69.lethenon.WalletFile;
import io.github.astrapi69.lethenon.transport.PeerAddress;
import io.github.astrapi69.mystic.crypt.secret.SecretBuffers;
import io.github.astrapi69.mystic.crypt.secret.WipingCharWriter;
import picocli.CommandLine.Option;

/**
 * What every command that works on a chain shares: the chain file, the transfers waiting for the
 * next block, the wallet and its password, and the one place where a refusal becomes exit code 1.
 * <p>
 * The transfers waiting for a block live in the chain's database beside the blocks (ADR 0006), each
 * signed transfer in its canonical encoding. {@code send} adds to them, {@code mine} empties them
 * into a block, and writes the block and what still waits in one transaction. It is not part of the
 * chain and nobody has to trust it: a block made from it is replayed before it is written, and a
 * transfer that does not hold makes {@code mine} refuse rather than write a chain that would not
 * verify.
 */
abstract class ChainCommand implements Callable<Integer>
{

	/**
	 * How many characters a secret line has room for before the writer collecting it grows: the
	 * longest 24 words of the list with their spaces are 215
	 */
	private static final int LINE_CAPACITY = 256;

	@Option(names = "--chain", required = true, description = "the chain file")
	Path chain;

	@Option(names = "--wallet", required = true, description = "the wallet file; its password is read from the first line of standard input")
	Path wallet;

	/**
	 * Runs the command, turning every refusal into its reason on standard error and exit code 1
	 */
	@Override
	public final Integer call()
	{
		try
		{
			return run(System.out);
		}
		catch (ChainRejected | IllegalArgumentException | IllegalStateException | SecurityException
			| IOException refused)
		{
			System.err.println(refused.getMessage());
			return 1;
		}
	}

	/**
	 * What the command does
	 *
	 * @param out
	 *            where to report
	 * @return the exit code
	 * @throws IOException
	 *             if a file cannot be read or written
	 */
	abstract int run(PrintStream out) throws IOException;

	/**
	 * Opens the wallet, hands it to what the command does with it, and closes it once that is done,
	 * on success and on failure, which overwrites its entropy and its seed (#311)
	 *
	 * @param use
	 *            what the command does with the wallet
	 * @return the exit code
	 * @throws IOException
	 *             if the wallet file, or a file the command reads or writes, cannot be read or
	 *             written
	 */
	int withWallet(final WalletUse use) throws IOException
	{
		try (Wallet opened = openWallet())
		{
			return use.with(opened);
		}
	}

	/**
	 * The account a miner is paid to, the Ed25519 spend key of its wallet; the wallet is closed
	 * once the key is taken from it, as the mining that follows needs nothing else of it (#311)
	 *
	 * @param miner
	 *            the miner's wallet, closed when this returns
	 * @return the account key
	 */
	static Bytes beneficiaryOf(final Wallet miner)
	{
		try (miner)
		{
			return miner.spendKey(SignatureSuite.ED25519);
		}
	}

	/**
	 * Opens the wallet with the password on the first line of standard input
	 *
	 * @return the wallet, the caller's to close
	 * @throws IOException
	 *             if the wallet file cannot be read
	 */
	Wallet openWallet() throws IOException
	{
		return openWallet(firstLineOfStandardInput());
	}

	/**
	 * Opens the wallet with the given password and overwrites it afterwards, on success and on
	 * failure. The array is this command's own, read from standard input; WalletFile reads it
	 * without touching it, in either layout (#45), so this is the one wipe there is.
	 * Package-visible so that the zeros can be asserted rather than assumed
	 *
	 * @param password
	 *            the password, zero-filled when this returns
	 * @return the wallet
	 * @throws IOException
	 *             if the wallet file cannot be read
	 */
	Wallet openWallet(final char[] password) throws IOException
	{
		return openWallet(wallet, password);
	}

	/**
	 * Opens a wallet file with the given password and overwrites the password afterwards, on
	 * success and on failure; for commands that name their wallet some other way
	 *
	 * @param file
	 *            the wallet file
	 * @param password
	 *            the password, zero-filled when this returns
	 * @return the wallet
	 * @throws IOException
	 *             if the wallet file cannot be read
	 */
	static Wallet openWallet(final Path file, final char[] password) throws IOException
	{
		try
		{
			return WalletFile.read(file, password);
		}
		finally
		{
			SecretBuffers.wipe(password);
		}
	}

	/**
	 * The chain as the file holds it, empty when there is no file yet
	 *
	 * @return the blocks, genesis first
	 * @throws IOException
	 *             if the file cannot be read
	 */
	List<BlockBody> readChain() throws IOException
	{
		return chainFile().read();
	}

	/**
	 * The chain, which has to exist for this command
	 *
	 * @return the blocks, genesis first
	 * @throws IOException
	 *             if the file cannot be read
	 */
	List<BlockBody> requireChain() throws IOException
	{
		return chainFile().require();
	}

	/**
	 * Writes the chain and the transfers still waiting, in one transaction - see {@link ChainFile}
	 *
	 * @param blocks
	 *            the whole chain
	 * @param transfers
	 *            all the transfers still waiting
	 * @throws IOException
	 *             if they cannot be written; then nothing of them is
	 */
	void writeChain(final List<BlockBody> blocks, final List<SignedTransaction> transfers)
		throws IOException
	{
		chainFile().write(blocks, transfers);
	}

	/**
	 * The transfers waiting for the next block
	 *
	 * @return the transfers, in the order they were signed
	 * @throws IOException
	 *             if the file cannot be read
	 */
	List<SignedTransaction> readPending() throws IOException
	{
		return chainFile().readPending();
	}

	/**
	 * Replaces the transfers waiting for the next block
	 *
	 * @param transfers
	 *            all of them; none deletes the file
	 * @throws IOException
	 *             if it cannot be written
	 */
	void writePending(final List<SignedTransaction> transfers) throws IOException
	{
		chainFile().writePending(transfers);
	}

	/**
	 * The node that marked the chain file as the one it serves, running or not (#299)
	 *
	 * @return the mark, or none
	 * @throws IOException
	 *             if the file cannot be read
	 */
	Optional<ServingNode> servedBy() throws IOException
	{
		return chainFile().servedBy();
	}

	/**
	 * Reads the next line of standard input, a secret - a password or the 24 words - as characters
	 * that can be overwritten, with no String of it on the way (#311). The line ends where
	 * {@link BufferedReader#readLine()} ends it, at a line feed, a carriage return, both, or the
	 * end of the input, and is taken as it stands, spaces included. The reader's own buffer holds
	 * the characters as well, out of reach of anything here
	 *
	 * @param input
	 *            standard input, as {@link #standardInput()} gave it
	 * @param what
	 *            what the line is expected to hold, for the message when it is missing
	 * @return the line; the caller's, to be overwritten when it is no longer needed
	 * @throws IllegalArgumentException
	 *             when there is no line, or a blank one
	 * @throws IOException
	 *             if standard input cannot be read
	 */
	static char[] nextLineOfStandardInput(final BufferedReader input, final String what)
		throws IOException
	{
		return nextLineOfStandardInput(input, what, new WipingCharWriter(LINE_CAPACITY));
	}

	/**
	 * {@link #nextLineOfStandardInput(BufferedReader, String)}, collecting the line in the given
	 * writer, which is wiped before this returns, the line read or refused. Package-visible so that
	 * the wipe can be asserted
	 *
	 * @param line
	 *            the writer the characters are collected in
	 */
	static char[] nextLineOfStandardInput(final BufferedReader input, final String what,
		final WipingCharWriter line) throws IOException
	{
		try
		{
			boolean blank = true;
			int character = input.read();
			while (character != -1 && character != '\n' && character != '\r')
			{
				blank = blank && Character.isWhitespace(character);
				line.write(character);
				character = input.read();
			}
			if (character == '\r')
			{
				skipALineFeed(input);
			}
			if (blank)
			{
				throw new IllegalArgumentException("expected " + what + " on standard input");
			}
			return line.toCharArray();
		}
		finally
		{
			line.wipe();
		}
	}

	/** After a carriage return, the line feed of a Windows line ending, as readLine skips it */
	private static void skipALineFeed(final BufferedReader input) throws IOException
	{
		input.mark(1);
		if (input.read() != '\n')
		{
			input.reset();
		}
	}

	/**
	 * Standard input as lines, for the commands that read more than the password
	 *
	 * @return a reader over standard input
	 */
	static BufferedReader standardInput()
	{
		return new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
	}

	/**
	 * An account in its written form for a chain, as every command prints it and --to takes it: its
	 * network, its key and a checksum (ADR 0007, #309)
	 *
	 * @param account
	 *            the account key
	 * @param chainIdentifier
	 *            the chain the account is printed for
	 * @return the written form
	 */
	static String accountText(final Bytes account, final String chainIdentifier)
	{
		return AddressText.ofAccount(account, chainIdentifier);
	}

	/**
	 * The chain a list of blocks belongs to: the identifier of its genesis block
	 *
	 * @param blocks
	 *            the chain, not empty
	 * @return the chain identifier
	 */
	static String chainOf(final List<BlockBody> blocks)
	{
		return blocks.getFirst().chainIdentifier();
	}

	/**
	 * Refuses an onion peer that no option of the command routes through Tor, naming those options.
	 * The library refuses it as well, in words without an option, since its callers have none
	 * (#135)
	 *
	 * @param peers
	 *            the peers given on the command line
	 * @param routed
	 *            whether an option routes onion peers through Tor
	 * @param options
	 *            the options that would, as the message names them
	 */
	static void refuseAnOnionPeerWithoutTor(final List<PeerAddress> peers, final boolean routed,
		final String options)
	{
		if (routed)
		{
			return;
		}
		peers.stream().filter(PeerAddress::isOnion).findFirst().ifPresent(onion -> {
			throw new IllegalArgumentException("the onion address " + onion
				+ " is reached only through Tor: give its SOCKS proxy with " + options);
		});
	}

	static char[] firstLineOfStandardInput() throws IOException
	{
		return nextLineOfStandardInput(standardInput(), "the wallet's password");
	}

	private ChainFile chainFile()
	{
		return new ChainFile(chain, migration -> System.out.println(MigrationLine.of(migration)),
			lift -> System.out.println(LiftLine.of(lift)));
	}

	/**
	 * What a command does with its wallet while it is open
	 */
	@FunctionalInterface
	interface WalletUse
	{

		/**
		 * Does it
		 *
		 * @param wallet
		 *            the open wallet, closed once this returns
		 * @return the exit code
		 * @throws IOException
		 *             if a file cannot be read or written
		 */
		int with(Wallet wallet) throws IOException;
	}
}
