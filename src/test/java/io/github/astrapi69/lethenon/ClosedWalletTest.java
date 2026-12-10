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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A wallet is closed when its holder is done with it: {@link Wallet#close()} overwrites the entropy
 * and the seed the wallet kept, and from then on every use of the wallet is refused, instead of
 * answering with the keys of a seed of zeros (decided by the maintainer on 2026-12-10, #311). The
 * overwrite is asserted on the arrays themselves, through the package-visible close that hands them
 * to a test before it overwrites them.
 */
class ClosedWalletTest
{

	@TempDir
	Path directory;

	@Test
	void closing_overwritesTheEntropyAndTheSeed_theWalletKept()
	{
		Wallet wallet = Wallet.create();
		byte[] entropy = wallet.entropy();
		byte[] seed = SeedPhrase.seed(wallet.phraseChars(), "");
		List<byte[]> held = new ArrayList<>();
		List<byte[]> asTheyWere = new ArrayList<>();

		wallet.close(copy -> {
			held.add((byte[])copy);
			asTheyWere.add(((byte[])copy).clone());
		});

		assertEquals(2, held.size(), "the entropy and the seed are what a wallet keeps");
		assertArrayEquals(entropy, asTheyWere.get(0), "the first array closed is the entropy");
		assertArrayEquals(seed, asTheyWere.get(1), "the second is the seed of its words");
		assertArrayEquals(new byte[entropy.length], held.get(0), "the entropy is zero-filled");
		assertArrayEquals(new byte[seed.length], held.get(1), "the seed is zero-filled");
	}

	@Test
	void aWalletInTryWithResources_isClosedWhenTheBlockEnds()
	{
		Wallet kept;
		try (Wallet wallet = Wallet.create())
		{
			kept = wallet;
			assertEquals(wallet.address(), kept.address());
		}

		assertRefused(() -> kept.address());
	}

	@Test
	void closingTwice_isAllowed_andTheWalletStaysClosed()
	{
		Wallet wallet = Wallet.create();
		wallet.close();

		assertDoesNotThrow(() -> wallet.close());

		assertRefused(wallet::phraseChars);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("everyUse")
	void everyUseOfAClosedWallet_isRefused(final Use use)
	{
		Wallet wallet = Wallet.create();
		Consumer<Wallet> onceClosed = use.prepared().apply(wallet);
		wallet.close();

		assertRefused(() -> onceClosed.accept(wallet));
	}

	@Test
	void aClosedWallet_isNotWrittenToAFile_ratherThanAsAWalletOfZeros()
	{
		Wallet wallet = Wallet.create();
		wallet.close();
		Path file = directory.resolve("closed.lethenon");

		assertRefused(() -> WalletFile.write(file, wallet, "a password".toCharArray()));

		assertFalse(Files.exists(file), "nothing is written for a closed wallet");
	}

	@SuppressWarnings("deprecation")
	static Stream<Use> everyUse()
	{
		return Stream.of(Use.of("phraseChars()", Wallet::phraseChars),
			Use.of("phrase()", Wallet::phrase),
			Use.of("phrase(held)", closed -> closed.phrase(copy -> {
			})), Use.of("split(2, 3)", closed -> closed.split(2, 3)),
			Use.of("spendKey(ED25519)", closed -> closed.spendKey(SignatureSuite.ED25519)),
			Use.of("spendKey(ML_DSA_65)", closed -> closed.spendKey(SignatureSuite.ML_DSA_65)),
			Use.of("address()", Wallet::address), Use.of("viewKeyPair()", Wallet::viewKeyPair),
			Use.of("entropy(), which the wallet file seals", Wallet::entropy),
			Use.of("toBytes, which seals it for a host's store",
				closed -> WalletFile.toBytes(closed, "a password".toCharArray())),
			new Use("sign(body, ED25519) of a transfer from its own account", open -> {
				TransactionBody body = aTransferFrom(open);
				return closed -> closed.sign(body, SignatureSuite.ED25519);
			}), new Use("oneTimeKey(destination) of a payment to its own address", open -> {
				Destination paid = OneTimeAddresses.destinationFor(open.address(),
					OneTimeAddresses.newEphemeralKeyPair());
				return closed -> closed.oneTimeKey(paid);
			}));
	}

	private static TransactionBody aTransferFrom(final Wallet sender)
	{
		Wallet recipient = Wallet.create();
		return new TransactionBody(Chain.TEST_IDENTIFIER, 0L,
			sender.spendKey(SignatureSuite.ED25519),
			OneTimeAddresses.destinationFor(recipient.address(),
				OneTimeAddresses.newEphemeralKeyPair()),
			Amount.ofLeth(1L), Amount.ZERO, "from a wallet about to be closed");
	}

	private static void assertRefused(final ThrowingUse use)
	{
		IllegalStateException refused = assertThrows(IllegalStateException.class, use::run);
		assertTrue(refused.getMessage().contains("closed"), refused.getMessage());
	}

	/** Something done with a wallet, which may throw what the wallet file throws */
	@FunctionalInterface
	private interface ThrowingUse
	{
		void run() throws Exception;
	}

	/**
	 * One use of a wallet: what is prepared while it is open - a transfer from it, a payment to it
	 * - and what is then asked of it once it is closed
	 *
	 * @param name
	 *            what the use is, the case's name
	 * @param prepared
	 *            given the open wallet, the use of the closed one
	 */
	record Use(String name, Function<Wallet, Consumer<Wallet>> prepared) {

		static Use of(final String name, final Consumer<Wallet> use)
		{
			return new Use(name, open -> use);
		}

		@Override
		public String toString()
		{
			return name;
		}
	}
}
