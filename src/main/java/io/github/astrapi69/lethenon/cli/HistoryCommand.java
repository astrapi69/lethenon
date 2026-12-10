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

import java.io.IOException;
import java.io.PrintStream;
import java.time.Instant;
import java.util.List;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;
import io.github.astrapi69.lethenon.ChainState;
import io.github.astrapi69.lethenon.SignatureSuite;
import io.github.astrapi69.lethenon.Wallet;
import io.github.astrapi69.lethenon.WalletHistory;
import io.github.astrapi69.lethenon.WalletHistory.Direction;
import io.github.astrapi69.lethenon.WalletHistory.Kind;
import io.github.astrapi69.lethenon.WalletHistory.Movement;
import picocli.CommandLine.Command;

/**
 * Every movement of this wallet's money, computed from the chain file and asked of nobody (#266).
 * <p>
 * The chain is replayed first; a chain that does not verify has no history, and the reason is
 * printed instead. Then one line per movement, in the order of the chain, the transfers waiting
 * next to the chain file last, and a closing line that says what was read and what it adds up to.
 */
@Command(name = "history", description = "Replay the chain file and print every movement of this "
	+ "wallet's money, the waiting transfers last. The password is the first line of standard input.")
class HistoryCommand extends ChainCommand
{

	/**
	 * Creates the command; picocli instantiates it reflectively
	 */
	HistoryCommand()
	{
	}

	@Override
	int run(final PrintStream out) throws IOException
	{
		return withWallet(owner -> list(out, owner));
	}

	private int list(final PrintStream out, final Wallet owner) throws IOException
	{
		List<BlockBody> blocks = requireChain();
		WalletHistory history = WalletHistory.of(blocks, readPending(),
			List.of(owner.spendKey(SignatureSuite.ED25519),
				owner.spendKey(SignatureSuite.ML_DSA_65)),
			owner.address(), owner.viewKeyPair().getPrivate());
		String chain = chainOf(blocks);
		for (Movement movement : history.movements())
		{
			out.println(lineOf(movement, chain));
		}
		out.println(history.describe());
		return 0;
	}

	/**
	 * One movement as a line: where it is, which way and what kind it went, the amount and the fee
	 * the wallet paid, the other side, and the memo
	 *
	 * @param movement
	 *            the movement
	 * @param chainIdentifier
	 *            the chain an account is written for
	 * @return the line
	 */
	static String lineOf(final Movement movement, final String chainIdentifier)
	{
		String where = movement.waiting()
			? "waiting for a block"
			: "block " + movement.height() + ", " + Instant.ofEpochMilli(movement.timestamp());
		String fee = movement.direction() == Direction.IN
			? ""
			: ", fee " + movement.fee() + " LETH";
		String memo = movement.memo().isEmpty() ? "" : ", memo \"" + movement.memo() + "\"";
		return where + ": " + directionOf(movement.direction()) + ", " + kindOf(movement.kind())
			+ ", " + movement.amount() + " LETH" + fee + ", " + sideOf(movement) + " "
			+ counterpartyOf(movement, chainIdentifier) + memo;
	}

	private static String directionOf(final Direction direction)
	{
		return switch (direction)
		{
			case IN -> "in";
			case OUT -> "out";
			case WITHIN -> "within the wallet";
		};
	}

	private static String kindOf(final Kind kind)
	{
		return switch (kind)
		{
			case TRANSFER -> "transfer";
			case ONE_TIME_PAYMENT -> "payment to a one-time destination";
			case SWEEP -> "sweep";
			case BLOCK_REWARD -> "block reward";
		};
	}

	private static String sideOf(final Movement movement)
	{
		return movement.direction() == Direction.IN ? "from" : "to";
	}

	/**
	 * The other side: an account in its written form, a one-time destination named as one, since
	 * the published address it was made for is not in the chain, and the mining pool by name
	 */
	private static String counterpartyOf(final Movement movement, final String chainIdentifier)
	{
		Bytes counterparty = movement.counterparty();
		if (ChainState.POOL.equals(counterparty))
		{
			return "the mining pool";
		}
		if (movement.kind() == Kind.ONE_TIME_PAYMENT && movement.direction() != Direction.IN)
		{
			return "a one-time destination";
		}
		return accountText(counterparty, chainIdentifier);
	}
}
