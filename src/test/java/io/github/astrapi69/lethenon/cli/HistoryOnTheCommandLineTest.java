package io.github.astrapi69.lethenon.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code lethenon history} (#266): every movement of a wallet's money, one line each, through the
 * command line with nothing but what one command printed and another took
 */
class HistoryOnTheCommandLineTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private Path chain;

	private String holderPassword;

	private String holderWallet;

	private String holderAccount;

	@BeforeEach
	void aChainWhoseFirstRewardGoesToTheHolder()
	{
		chain = directory.resolve("chain.lethenon");
		holderPassword = aPassword();
		holderWallet = directory.resolve("holder.wallet").toString();
		assertEquals(0, run(holderPassword, "wallet", "create", "--wallet", holderWallet), err);
		holderAccount = matchIn(ACCOUNT, out);
		// block 0 pays the burn account (#148), block 1 the holder
		assertEquals(0, run(holderPassword, "mine", "--testnet", "--chain", chain.toString(),
			"--wallet", holderWallet), err);
		assertEquals(0,
			run(holderPassword, "mine", "--chain", chain.toString(), "--wallet", holderWallet),
			err);
	}

	@Test
	@DisplayName("a payment to a published address shows on both sides, and the payee's sweep reads as one movement within the wallet")
	void aPaymentAndItsSweep_showOnBothSides()
	{
		String payeePassword = aPassword();
		String payeeWallet = directory.resolve("payee.wallet").toString();
		assertEquals(0, run(payeePassword, "wallet", "create", "--wallet", payeeWallet), err);
		String address = matchIn(ADDRESS, out);
		String payeeAccount = matchIn(ACCOUNT, out);
		assertEquals(0, run(holderPassword, "send", "--chain", chain.toString(), "--wallet",
			holderWallet, "--to-address", address, "--amount", "20", "--memo", "for the address"),
			err);
		assertEquals(0,
			run(holderPassword, "mine", "--chain", chain.toString(), "--wallet", holderWallet),
			err);
		assertEquals(0,
			run(payeePassword, "sweep", "--chain", chain.toString(), "--wallet", payeeWallet), err);
		assertEquals(0,
			run(holderPassword, "mine", "--chain", chain.toString(), "--wallet", holderWallet),
			err);

		assertEquals(0,
			run(payeePassword, "history", "--chain", chain.toString(), "--wallet", payeeWallet),
			err);

		List<String> lines = out.lines().toList();
		assertEquals(3, lines.size(), out);
		assertTrue(
			lines.get(0).matches("block 2, \\S+Z: in, payment to a one-time destination, "
				+ "20\\.00000000 LETH, from \\Q" + holderAccount + "\\E, memo \"for the address\""),
			lines.get(0));
		assertTrue(
			lines.get(1)
				.matches("block 3, \\S+Z: within the wallet, sweep, "
					+ "20\\.00000000 LETH, fee 0\\.00000000 LETH, to \\Q" + payeeAccount + "\\E.*"),
			lines.get(1));
		assertTrue(
			lines.get(2).startsWith("read 4 blocks with 2 transfers and 0 waiting "
				+ "transfers, found 2 movements of this wallet in blocks and 0 waiting; received "
				+ "20.00000000 LETH, spent 0.00000000 LETH, holding 20.00000000 LETH"),
			lines.get(2));
	}

	@Test
	@DisplayName("the sender sees its rewards, its payment to a one-time destination without the address it was made for, and a transfer that waits")
	void theSender_seesRewardsPaymentsAndWhatWaits()
	{
		String payeePassword = aPassword();
		String payeeWallet = directory.resolve("payee.wallet").toString();
		assertEquals(0, run(payeePassword, "wallet", "create", "--wallet", payeeWallet), err);
		String address = matchIn(ADDRESS, out);
		String payeeAccount = matchIn(ACCOUNT, out);
		assertEquals(0, run(holderPassword, "send", "--chain", chain.toString(), "--wallet",
			holderWallet, "--to-address", address, "--amount", "20", "--fee", "1"), err);
		assertEquals(0,
			run(holderPassword, "mine", "--chain", chain.toString(), "--wallet", holderWallet),
			err);
		assertEquals(0, run(holderPassword, "send", "--chain", chain.toString(), "--wallet",
			holderWallet, "--to", payeeAccount, "--amount", "3"), err);

		assertEquals(0,
			run(holderPassword, "history", "--chain", chain.toString(), "--wallet", holderWallet),
			err);

		List<String> lines = out.lines().toList();
		assertEquals(5, lines.size(), out);
		assertTrue(
			lines.get(0)
				.matches("block 1, \\S+Z: in, block reward, \\S+ LETH, " + "from the mining pool"),
			lines.get(0));
		assertTrue(
			lines.get(1)
				.matches("block 2, \\S+Z: out, payment to a one-time destination, "
					+ "20\\.00000000 LETH, fee 1\\.00000000 LETH, to a one-time destination"),
			lines.get(1));
		assertTrue(
			lines.get(2)
				.matches("block 2, \\S+Z: in, block reward, \\S+ LETH, " + "from the mining pool"),
			lines.get(2));
		assertTrue(lines.get(3).matches("waiting for a block: out, transfer, 3\\.00000000 LETH, "
			+ "fee \\S+ LETH, to \\Q" + payeeAccount + "\\E.*"), lines.get(3));
		assertTrue(lines.get(4).contains(
			"1 waiting transfers, found 3 movements of this wallet " + "in blocks and 1 waiting"),
			lines.get(4));
	}

	@Test
	@DisplayName("a chain that does not verify has no history: the reason goes to standard error, with exit code 1")
	void aChainThatDoesNotVerify_isRefused() throws Exception
	{
		byte[] bytes = Files.readAllBytes(chain);
		Path broken = directory.resolve("broken.lethenon");
		Files.write(broken, java.util.Arrays.copyOf(bytes, bytes.length / 2));

		assertEquals(1,
			run(holderPassword, "history", "--chain", broken.toString(), "--wallet", holderWallet),
			out);
		assertTrue(out.isEmpty(), "no line of a history: " + out);
		assertTrue(!err.isBlank(), "the reason is given");
	}
}
