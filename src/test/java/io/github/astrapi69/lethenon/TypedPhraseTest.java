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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What a phrase may carry when a person types or pastes it, read through
 * {@link Wallet#fromPhrase(String)} and through {@link Wallet#fromPhrase(char[])} alike (#311): the
 * spaces of {@link TypedText}, commas, the numbers of a backup sheet and the case of a letter are
 * read as nothing, everything else is refused, naming the word it stands in (#286, #309). A wallet
 * whose first word starts with an i and whose second starts with a k, the two letters whose
 * capitals a reader can turn into something else
 */
class TypedPhraseTest
{

	/** Where "inch" and "kite" stand in the BIP-39 English word list, counted from 0 */
	private static final int INCH = 914;

	private static final int KITE = 985;

	private static final Wallet WALLET = Wallet.ofEntropy(entropyStartingWith(INCH, KITE));

	/**
	 * A phrase as somebody may type it
	 *
	 * @param name
	 *            what is typed differently
	 * @param form
	 *            the phrase as the wallet writes it, to the phrase as typed
	 */
	record Typed(String name, UnaryOperator<String> form) {

		@Override
		public String toString()
		{
			return name;
		}
	}

	/**
	 * A phrase that is refused, and the words the refusal has to name
	 *
	 * @param name
	 *            what is typed wrongly
	 * @param form
	 *            the phrase as the wallet writes it, to the phrase as typed
	 * @param refusal
	 *            what the message has to contain
	 */
	record Refused(String name, UnaryOperator<String> form, String refusal) {

		@Override
		public String toString()
		{
			return name;
		}
	}

	@BeforeAll
	static void thePremise_theFirstWordStartsWithAnI_theSecondWithAK()
	{
		assertTrue(WALLET.phrase().startsWith("inch kite "), WALLET.phrase());
	}

	static Stream<Typed> readAsTheWallet()
	{
		return Stream.of(new Typed("as the wallet writes it", phrase -> phrase),
			new Typed("a no-break space between the first two words",
				phrase -> phrase.replaceFirst(" ", " ")),
			new Typed("an ideographic space between the first two words",
				phrase -> phrase.replaceFirst(" ", "　")),
			new Typed("a line feed and a tab around the phrase",
				phrase -> "\n\t" + phrase + "\t\n"),
			new Typed("a comma in front of the first word", phrase -> "," + phrase),
			new Typed("numbered 1. in front of the first word, without a space",
				phrase -> "1." + phrase),
			new Typed("a number alone behind the last word, ending the phrase",
				phrase -> phrase + " 25"),
			new Typed("the first word in capitals", phrase -> "INCH" + phrase.substring(4)),
			new Typed("the Kelvin sign in place of the k of the second word",
				phrase -> phrase.replaceFirst("kite", "Kite")));
	}

	static Stream<Refused> refused()
	{
		return Stream.of(
			new Refused("a zero-width space in front of the first word", phrase -> "​" + phrase,
				"word 1, '​inch'"),
			new Refused("a byte order mark in front of the first word", phrase -> "﻿" + phrase,
				"word 1, '﻿inch'"),
			new Refused("a dot alone in front of the first word", phrase -> "." + phrase,
				"word 1, '.inch'"),
			new Refused("an Arabic-Indic one in front of the first word", phrase -> "١" + phrase,
				"word 1, '١inch'"),
			new Refused("a capital I with a dot in place of the i of the first word",
				phrase -> "İ" + phrase.substring(1), "word 1, 'i̇nch'"),
			new Refused("a fullwidth i in place of the i of the first word",
				phrase -> "ｉ" + phrase.substring(1), "word 1, 'ｉnch'"),
			new Refused("a word that is no word in place of the second",
				phrase -> phrase.replaceFirst("kite", "lethenon"), "word 2, 'lethenon'"),
			new Refused("the last word missing",
				phrase -> phrase.substring(0, phrase.lastIndexOf(' ')), "this one has 23 words"));
	}

	/** The two ways a phrase reaches a wallet */
	enum Form
	{
		/**
		 * {@link Wallet#fromPhrase(String)}, deprecated since the words have a form of their own
		 */
		STRING {
			@Override
			Wallet read(final String phrase)
			{
				return Wallet.fromPhrase(phrase);
			}
		},

		/** {@link Wallet#fromPhrase(char[])} (#311) */
		CHARACTERS {
			@Override
			Wallet read(final String phrase)
			{
				return Wallet.fromPhrase(phrase.toCharArray());
			}
		};

		abstract Wallet read(String phrase);
	}

	static Stream<Arguments> readAsTheWalletInEitherForm()
	{
		return eachForm(readAsTheWallet());
	}

	static Stream<Arguments> refusedInEitherForm()
	{
		return eachForm(refused());
	}

	private static Stream<Arguments> eachForm(final Stream<?> cases)
	{
		return cases
			.flatMap(typed -> Stream.of(Form.values()).map(form -> Arguments.of(form, typed)));
	}

	@ParameterizedTest(name = "{1}, {0}")
	@MethodSource("readAsTheWalletInEitherForm")
	@DisplayName("a phrase typed with spaces, commas, numbers or capitals gives the wallet")
	void aTypedPhrase_givesTheWallet(final Form form, final Typed typed)
	{
		Wallet read = form.read(typed.form().apply(WALLET.phrase()));

		assertEquals(WALLET.address(), read.address());
	}

	@ParameterizedTest(name = "{1}, {0}")
	@MethodSource("refusedInEitherForm")
	@DisplayName("a phrase with anything else in it is refused, naming the word it stands in")
	void aPhraseWithAnythingElse_isRefused_namingTheWord(final Form form, final Refused typed)
	{
		String phrase = typed.form().apply(WALLET.phrase());

		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
			() -> form.read(phrase));

		assertTrue(refused.getMessage().contains(typed.refusal()), refused.getMessage());
	}

	/**
	 * The reader of characters is a second reader of the same text, so it is held to the first over
	 * every code point of the Basic Multilingual Plane, in four places: in front of the first word,
	 * in place of its first letter, in place of the first letter of the second word, and in place
	 * of the space between them. Each place gives the same entropy, or the same refusal with the
	 * same message (#311)
	 */
	@Test
	@DisplayName("as characters a phrase is read as the String is, over every code point of the Basic Multilingual Plane")
	void asCharacters_aPhraseIsReadAsTheStringIs_overEveryCodePointOfTheBasicPlane()
	{
		String phrase = WALLET.phrase();
		List<String> differences = new ArrayList<>();
		int compared = 0;
		for (int codePoint = 0; codePoint <= 0xFFFF; codePoint++)
		{
			String typed = String.valueOf((char)codePoint);
			for (String variant : List.of(typed + phrase, typed + phrase.substring(1),
				phrase.substring(0, 5) + typed + phrase.substring(6),
				phrase.substring(0, 4) + typed + phrase.substring(5)))
			{
				String asString = outcome(() -> SeedPhrase.toEntropy(SeedPhrase.parse(variant)));
				String asCharacters = outcome(() -> SeedPhrase.toEntropy(variant.toCharArray()));
				compared++;
				if (!asString.equals(asCharacters))
				{
					differences.add(String.format(Locale.ROOT, "U+%04X: %s / %s", codePoint,
						asString, asCharacters));
				}
			}
		}

		assertEquals(4 * 0x10000, compared, "phrases compared");
		assertEquals(List.of(), differences);
	}

	private static String outcome(final Supplier<byte[]> read)
	{
		try
		{
			return Bytes.of(read.get()).toString();
		}
		catch (IllegalArgumentException refused)
		{
			return "refused: " + refused.getMessage();
		}
	}

	/** 32 bytes whose first two words are the given ones of the list */
	private static byte[] entropyStartingWith(final int first, final int second)
	{
		byte[] entropy = new byte[Wallet.ENTROPY_LENGTH];
		for (int index = 0; index < entropy.length; index++)
		{
			entropy[index] = (byte)(index * 37 + 11);
		}
		elevenBitsAt(entropy, 0, first);
		elevenBitsAt(entropy, 11, second);
		return entropy;
	}

	private static void elevenBitsAt(final byte[] bytes, final int from, final int value)
	{
		for (int bit = 0; bit < 11; bit++)
		{
			int target = from + bit;
			int mask = 0x80 >>> (target % 8);
			boolean set = ((value >> (10 - bit)) & 1) == 1;
			bytes[target / 8] = (byte)(set ? bytes[target / 8] | mask : bytes[target / 8] & ~mask);
		}
	}
}
