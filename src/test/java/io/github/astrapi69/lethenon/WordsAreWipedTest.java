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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.crypto.spec.PBEKeySpec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.mystic.crypt.key.SeedDerivation;
import io.github.astrapi69.mystic.crypt.key.SeedDerivation.Curve;
import io.github.astrapi69.mystic.crypt.secret.SecretBuffers;
import io.github.astrapi69.mystic.crypt.secret.SecretCopies;
import io.github.astrapi69.mystic.crypt.secret.SecretShare;

/**
 * Every copy of the entropy or of the words a wallet makes on its way is overwritten before it is
 * dropped (#311): the fresh entropy of a new wallet, the entropy of the words or of the shares, the
 * checksum of the entropy, the words the seed is stretched from and the key spec that holds them,
 * the characters of a deprecated String form, and what each key of a wallet is derived through.
 * <p>
 * The test watches with mystic-crypt's {@link SecretCopies#watch}, which shows every copy that went
 * through a SecretCopies once it is overwritten, the wallet made or refused. So a copy that is only
 * dropped is one that is missing from the list each test names.
 */
class WordsAreWipedTest
{

	/** Entropy whose words are not all the same, and whose checksum is not zero */
	private static final byte[] ENTROPY = entropy();

	/** Every copy a call overwrote, in the order they were overwritten */
	private static final class Copies
	{

		private final List<Object> overwritten = new ArrayList<>();

		/** What a call gives, made while this watches it */
		<T> T of(final Supplier<T> call)
		{
			try (SecretCopies.Watch watching = SecretCopies.watch(overwritten::add))
			{
				return call.get();
			}
		}

		/**
		 * Asserts how many copies were overwritten, of which kind in order, and that each one holds
		 * nothing now
		 */
		void assertEachIsZeroNow(final String... kinds)
		{
			assertEquals(List.of(kinds), kinds(), "the copies overwritten, in order");
			for (int index = 0; index < overwritten.size(); index++)
			{
				assertFalse(holdsAnything(overwritten.get(index)),
					"copy " + index + " (" + kinds[index] + ") holds nothing any more");
			}
		}

		/** Which kind of copy each one is, in order */
		List<String> kinds()
		{
			return overwritten.stream().map(Copies::kindOf).toList();
		}

		private static String kindOf(final Object copy)
		{
			return switch (copy)
			{
				case char[] characters -> "characters";
				case byte[] bytes -> "bytes " + bytes.length;
				case PBEKeySpec keySpec -> "key spec";
				default -> throw new AssertionError("a copy of " + copy.getClass());
			};
		}

		private static boolean holdsAnything(final Object copy)
		{
			return switch (copy)
			{
				case char[] characters -> !Arrays.equals(new char[characters.length], characters);
				case byte[] bytes -> !Arrays.equals(new byte[bytes.length], bytes);
				case PBEKeySpec keySpec -> !isCleared(keySpec);
				default -> throw new AssertionError("a copy of " + copy.getClass());
			};
		}

		/** A key spec whose password is cleared refuses to hand it out */
		private static boolean isCleared(final PBEKeySpec keySpec)
		{
			try
			{
				keySpec.getPassword();
				return false;
			}
			catch (IllegalStateException cleared)
			{
				return true;
			}
		}
	}

	@Test
	@DisplayName("the words as characters overwrite the checksum they were read with, twice")
	void phraseChars_overwritesTheChecksum_ofEachPassOverTheWords()
	{
		Copies copies = new Copies();

		char[] words = copies.of(() -> SeedPhrase.phraseChars(ENTROPY));

		assertArrayEquals(SeedPhrase.phraseChars(ENTROPY), words);
		copies.assertEachIsZeroNow("bytes 32", "bytes 32");
	}

	@Test
	@DisplayName("reading words as characters hands out the entropy and overwrites its own copy and the checksum")
	void toEntropy_overwritesTheChecksum_andHandsTheEntropyToTheCaller()
	{
		char[] words = SeedPhrase.phraseChars(ENTROPY);
		Copies copies = new Copies();

		byte[] entropy = copies.of(() -> SeedPhrase.toEntropy(words));

		copies.assertEachIsZeroNow("bytes 32", "bytes 32");
		assertArrayEquals(ENTROPY, entropy, "the entropy handed out is the caller's");
	}

	@Test
	@DisplayName("words whose checksum does not hold leave no entropy and no checksum behind")
	void toEntropy_ofAWrongChecksum_overwritesTheEntropyAndTheChecksum()
	{
		char[] wrong = withTheLastWord("zoo");
		Copies copies = new Copies();

		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
			() -> copies.of(() -> SeedPhrase.toEntropy(wrong)));

		assertTrue(refused.getMessage().contains("checksum"), refused.getMessage());
		copies.assertEachIsZeroNow("bytes 32", "bytes 32");
	}

	@Test
	@DisplayName("words with one that is not in the list leave no entropy behind")
	void toEntropy_ofAnUnknownWord_overwritesWhatWasFilledInOfTheEntropy()
	{
		char[] unknown = withTheLastWord("lethenon");
		Copies copies = new Copies();

		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
			() -> copies.of(() -> SeedPhrase.toEntropy(unknown)));

		assertTrue(refused.getMessage().contains("word 24, 'lethenon'"), refused.getMessage());
		copies.assertEachIsZeroNow("bytes 32");
	}

	@Test
	@DisplayName("a new wallet overwrites its fresh entropy, the checksums and the words of its seed")
	void create_overwritesTheFreshEntropy_andTheWordsOfItsSeed()
	{
		Copies copies = new Copies();

		Wallet created = copies.of(Wallet::create);

		assertNotEquals(Wallet.create().address(), created.address(), "fresh randomness");
		copies.assertEachIsZeroNow("bytes 32", "bytes 32", "key spec", "characters", "bytes 32");
	}

	@Test
	@DisplayName("a wallet from its words as characters overwrites every copy and leaves the words")
	void fromPhrase_asCharacters_overwritesEveryCopy_andLeavesTheCallersWords()
	{
		char[] words = SeedPhrase.phraseChars(ENTROPY);
		char[] given = words.clone();
		Copies copies = new Copies();

		Wallet read = copies.of(() -> Wallet.fromPhrase(given));

		assertEquals(Wallet.ofEntropy(ENTROPY).address(), read.address());
		assertArrayEquals(words, given, "the caller's array is the caller's to overwrite");
		copies.assertEachIsZeroNow("bytes 32", "bytes 32", "bytes 32", "bytes 32", "key spec",
			"characters", "bytes 32");
	}

	@Test
	@DisplayName("a wallet from its words as a String overwrites the characters it took out of it")
	void fromPhrase_asAString_overwritesItsCharacters_andEveryOtherCopy()
	{
		String words = new String(SeedPhrase.phraseChars(ENTROPY));
		Copies copies = new Copies();

		Wallet read = copies.of(() -> Wallet.fromPhrase(words));

		assertEquals(Wallet.ofEntropy(ENTROPY).address(), read.address());
		copies.assertEachIsZeroNow("bytes 32", "bytes 32", "bytes 32", "bytes 32", "key spec",
			"characters", "bytes 32", "characters");
	}

	@Test
	@DisplayName("a wallet from its shares overwrites the entropy they combine into")
	void restore_overwritesTheEntropyOfTheShares_andTheWordsOfItsSeed()
	{
		List<SecretShare> shares = Wallet.ofEntropy(ENTROPY).split(2, 3);
		Copies copies = new Copies();

		Wallet restored = copies.of(() -> Wallet.restore(shares.subList(1, 3)));

		assertEquals(Wallet.ofEntropy(ENTROPY).address(), restored.address());
		copies.assertEachIsZeroNow("bytes 32", "bytes 32", "key spec", "characters", "bytes 32");
	}

	@Test
	@DisplayName("the words as a String overwrite the characters the String is made of")
	void phrase_asAString_overwritesTheCharactersItIsMadeOf()
	{
		Wallet wallet = Wallet.ofEntropy(ENTROPY);
		Copies copies = new Copies();

		String phrase = copies.of(wallet::phrase);

		assertEquals(new String(wallet.phraseChars()), phrase);
		copies.assertEachIsZeroNow("bytes 32", "bytes 32", "characters");
	}

	@Test
	@DisplayName("each call gives the words in a new array, so overwriting one leaves the next whole")
	void phraseChars_givesANewArrayEachTime()
	{
		Wallet wallet = Wallet.ofEntropy(ENTROPY);
		char[] first = wallet.phraseChars();
		char[] expected = first.clone();

		SecretBuffers.wipe(first);

		assertArrayEquals(expected, wallet.phraseChars());
	}

	/**
	 * A key of a wallet: where its path branches off, after the class comment of {@link Wallet},
	 * and what makes the wallet derive it
	 */
	record DerivedKey(String name, Curve curve, int role, Consumer<Wallet> use) {
		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<DerivedKey> theKeysOfAWallet()
	{
		return Stream.of(
			new DerivedKey("the Ed25519 spend key", Curve.ED25519, 0,
				wallet -> wallet.spendKey(SignatureSuite.ED25519)),
			new DerivedKey("the view key", Curve.CURVE25519, 1, Wallet::viewKeyPair),
			new DerivedKey("the ML-DSA-65 spend key", Curve.ED25519, 2,
				wallet -> wallet.spendKey(SignatureSuite.ML_DSA_65)));
	}

	/**
	 * mystic-crypt shows every copy a derivation held once it is overwritten, those of the node the
	 * key is taken from only when that node is closed (mystic-crypt#422). So the wallet has to show
	 * what the same derivation shows when this test closes its node, and the 32 bytes the key pair
	 * is made from besides
	 */
	@ParameterizedTest(name = "{0} leaves nothing it was derived through")
	@MethodSource("theKeysOfAWallet")
	void aKey_overwritesTheNodeItIsTakenFrom(final DerivedKey key)
	{
		Wallet wallet = Wallet.ofEntropy(ENTROPY);
		Copies derivation = new Copies();
		derivation.of(() -> {
			SeedDerivation
				.derive(key.curve(), new byte[64], Wallet.PURPOSE, Wallet.ACCOUNT, key.role())
				.close();
			return null;
		});
		Copies copies = new Copies();

		copies.of(() -> {
			key.use().accept(wallet);
			return null;
		});

		List<String> expected = new ArrayList<>(derivation.kinds());
		expected.add("bytes " + DeterministicKeys.SEED_LENGTH);
		copies.assertEachIsZeroNow(expected.toArray(String[]::new));
	}

	/** The words of {@link #ENTROPY} with the last one replaced */
	private static char[] withTheLastWord(final String word)
	{
		String words = new String(SeedPhrase.phraseChars(ENTROPY));
		assertNotEquals(word, words.substring(words.lastIndexOf(' ') + 1), "the premise");
		return (words.substring(0, words.lastIndexOf(' ') + 1) + word).toCharArray();
	}

	private static byte[] entropy()
	{
		byte[] entropy = new byte[Wallet.ENTROPY_LENGTH];
		for (int index = 0; index < entropy.length; index++)
		{
			entropy[index] = (byte)(index * 37 + 11);
		}
		return entropy;
	}
}
