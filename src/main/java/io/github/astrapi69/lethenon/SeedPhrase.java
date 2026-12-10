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

import java.io.IOException;
import java.io.InputStream;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import io.github.astrapi69.mystic.crypt.secret.SecretBuffers;
import io.github.astrapi69.mystic.crypt.secret.SecretCopies;

/**
 * The words a person writes down to get a wallet back: BIP-39, English word list.
 * <p>
 * The entropy is turned into words with its own checksum - the first bits of its SHA-256 - so a
 * mistyped or swapped word is refused rather than restoring some other wallet, as far as the
 * checksum reaches: 24 words carry eight bits of it and 12 words four, so about one wrong phrase in
 * 256, or in 16, still holds its checksum and is a valid phrase of another wallet. The words, and
 * an optional passphrase, are then stretched with PBKDF2-HMAC-SHA512 into the 64 byte seed the key
 * derivation starts from.
 * <p>
 * The words go in and out as a character array, {@link #phraseChars(byte[])} and
 * {@link #toEntropy(char[])}, which the caller overwrites when it is done with it, as it does with
 * a password (#311). The forms that hand out or take a {@link String} stay and are deprecated: a
 * String cannot be overwritten, and the words in it stay in memory until something else is written
 * there. The copies made on the way, the checksum of the entropy and the entropy of a phrase that
 * is refused, are overwritten before they are dropped, through mystic-crypt's {@link SecretCopies}.
 * The package-visible forms that take a {@code held} consumer exist only so that a test can see
 * those copies, since SecretCopies shows what it held only to a test in its own package
 * (mystic-crypt#416).
 * <p>
 * BIP-39 rather than an own scheme for the same reason the derivation is SLIP-0010: a backup is
 * read years later, maybe by other software, and a published standard with test vectors is what
 * makes that checkable. Nothing here is a primitive: SHA-256 is the chain's own digest, PBKDF2 is
 * the platform's. The family has no seed phrase.
 * <p>
 * The word list is the BIP-39 English list, carried as a resource and checked against its published
 * SHA-256 before it is used. A list that was altered - one word, one line ending - would turn every
 * phrase into a different wallet, so it fails closed instead.
 *
 * @see <a href="https://github.com/bitcoin/bips/blob/master/bip-0039.mediawiki">BIP-39</a>
 */
public final class SeedPhrase
{

	/** The SHA-256 of the English word list as BIP-39 publishes it */
	static final String WORD_LIST_SHA_256 = "2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda";

	/**
	 * PBKDF2 over HMAC-SHA512. A literal because crypt-api names no PBKDF2 factory (crypt-api#15)
	 */
	private static final String KEY_STRETCHING = "PBKDF2WithHmacSHA512";

	private static final int ITERATIONS = 2048;

	private static final int SEED_BITS = 512;

	private static final int BITS_PER_WORD = 11;

	/**
	 * What stands between the words of a phrase: the spaces of {@link TypedText#SPACES}, which
	 * addresses drop as well, and commas. Until #309 this was {@code [\\s\\p{Z},]+}; the list is
	 * exactly what that matched on OpenJDK 25 ({@code TypedTextTest})
	 */
	private static final Pattern SEPARATORS = Pattern
		.compile("[" + TypedText.asCharacterClass() + ",]+");

	/** A number in front of a word, as a backup sheet numbers the words */
	private static final Pattern NUMBERING = Pattern.compile("^\\d+[.):]?");

	/** What may follow the number in front of a word: {@code 1.}, {@code 1)} or {@code 1:} */
	private static final String AFTER_A_NUMBER = ".):";

	/**
	 * The capital I with a dot above. {@link String#toLowerCase(Locale)} turns it into an i and a
	 * combining dot, which is no word of the list, while {@link Character#toLowerCase(char)} turns
	 * it into a plain i; the characters are read as the String is, so it is kept as it is
	 */
	private static final char CAPITAL_I_WITH_DOT = 'İ';

	private static final List<String> WORDS = loadWordList();

	private static final Map<String, Integer> INDEX = indexOf(WORDS);

	private SeedPhrase()
	{
	}

	/**
	 * The words for some entropy
	 *
	 * @param entropy
	 *            16, 20, 24, 28 or 32 bytes
	 * @return 12 to 24 words, the last one carrying the checksum
	 * @deprecated the order of the words in the list is the secret, and the list cannot be
	 *             overwritten; {@link #phraseChars(byte[])} gives the same words as characters the
	 *             caller can overwrite (#311)
	 */
	@Deprecated(since = "0.10.0")
	public static List<String> fromEntropy(final byte[] entropy)
	{
		List<String> words = new ArrayList<>();
		eachWordOf(entropy, copy -> {
		}, words::add);
		return List.copyOf(words);
	}

	/**
	 * The words for some entropy, as characters: what {@link #fromEntropy(byte[])} gives, separated
	 * by single spaces, without a {@link String} that holds the phrase (#311). Each word is copied
	 * out of the list character by character, so the array returned is the one copy of the phrase
	 * this makes
	 *
	 * @param entropy
	 *            16, 20, 24, 28 or 32 bytes; read, not modified
	 * @return 12 to 24 words separated by single spaces, the last one carrying the checksum; the
	 *         caller's, to be overwritten when it is no longer needed
	 */
	public static char[] phraseChars(final byte[] entropy)
	{
		return phraseChars(entropy, copy -> {
		});
	}

	/**
	 * {@link #phraseChars(byte[])}, handing every copy it makes to {@code held} as soon as it
	 * exists, so that a test can keep them and assert they are zero-filled once this returns
	 *
	 * @param held
	 *            given the checksum of the entropy, once for each pass over the words
	 */
	static char[] phraseChars(final byte[] entropy, final Consumer<Object> held)
	{
		AtomicInteger length = new AtomicInteger(-1);
		eachWordOf(entropy, held, word -> length.addAndGet(word.length() + 1));
		CharBuffer phrase = CharBuffer.allocate(length.get());
		eachWordOf(entropy, held,
			word -> (phrase.position() == 0 ? phrase : phrase.put(' ')).put(word));
		return phrase.array();
	}

	/**
	 * The entropy some words stand for, after checking that every word is in the list and the
	 * checksum holds
	 *
	 * @param words
	 *            12, 15, 18, 21 or 24 words
	 * @return the entropy
	 * @throws IllegalArgumentException
	 *             naming the word that is not in the list, a wrong word count, or a checksum that
	 *             does not match. That refuses a phrase with one wrong word unless the wrong word
	 *             happens to keep the checksum, which about one in 256 does for 24 words and one in
	 *             16 for 12; such a phrase is returned as the entropy of another wallet
	 * @deprecated words that arrive as strings cannot be overwritten; {@link #toEntropy(char[])}
	 *             reads the phrase as characters the caller can overwrite (#311)
	 */
	@Deprecated(since = "0.10.0")
	public static byte[] toEntropy(final List<String> words)
	{
		return entropyOf(words.size(), position -> indexOfWord(words.get(position), position),
			copy -> {
			});
	}

	/**
	 * The entropy a phrase stands for, read as {@link #parse(String)} reads it - any space of
	 * {@link TypedText#SPACES} and commas between the words, a backup sheet's number in front of a
	 * word, any case - without a {@link String} that holds a word of it (#311). The phrase is read,
	 * not modified and not kept: the caller overwrites it when it is done with it. Only a word that
	 * is refused becomes a String, for the message that names it
	 *
	 * @param phrase
	 *            12, 15, 18, 21 or 24 words
	 * @return the entropy; the caller's, to be overwritten when it is no longer needed
	 * @throws IllegalArgumentException
	 *             as {@link #toEntropy(List)} does, with the same message
	 */
	public static byte[] toEntropy(final char[] phrase)
	{
		return toEntropy(phrase, copy -> {
		});
	}

	/**
	 * {@link #toEntropy(char[])}, handing every buffer it makes to {@code held} as soon as it
	 * exists, so that a test can keep them and assert they are zero-filled once this returns
	 *
	 * @param held
	 *            given the entropy, which is the caller's unless the phrase is refused, and the
	 *            checksum of the entropy
	 */
	static byte[] toEntropy(final char[] phrase, final Consumer<Object> held)
	{
		TypedWords counted = new TypedWords(phrase);
		int count = 0;
		while (counted.next())
		{
			count++;
		}
		TypedWords words = new TypedWords(phrase);
		return entropyOf(count, position -> {
			words.next();
			return words.indexInTheList(position);
		}, held);
	}

	/**
	 * The words of a phrase as somebody typed or pasted it: any whitespace between them, the
	 * non-breaking space and every other Unicode space separator included, and commas; a number in
	 * front of a word, as a backup sheet numbers it ({@code 1.}, {@code 1)}, {@code 01}, {@code 1:}
	 * or bare), is dropped; any case (#286). No word of the list holds a digit or a comma, so
	 * nothing of a word is lost; what is left that is no word is refused later, as an unknown word
	 * or a wrong count. A whole phrase is read without a String of it by {@link #toEntropy(char[])}
	 *
	 * @param phrase
	 *            the phrase
	 * @return the words, lower case
	 */
	public static List<String> parse(final String phrase)
	{
		List<String> words = new ArrayList<>();
		for (String token : SEPARATORS.split(phrase))
		{
			String word = NUMBERING.matcher(token).replaceFirst("");
			if (!word.isEmpty())
			{
				words.add(word.toLowerCase(Locale.ROOT));
			}
		}
		return List.copyOf(words);
	}

	/**
	 * Whether a word is in the BIP-39 English word list, read as {@link #parse} reads it: in any
	 * case, without the whitespace, the Unicode space separators and the commas around it, and
	 * without a number in front of it; what is left must be exactly one word, so two words are no
	 * known word. A program that asks for words one at a time can name a misspelled word at once,
	 * without reading an error message
	 *
	 * @param word
	 *            the word as entered
	 * @return true for a word of the list
	 */
	public static boolean isKnownWord(final String word)
	{
		List<String> words = parse(word);
		return words.size() == 1 && INDEX.containsKey(words.getFirst());
	}

	/**
	 * The words of the BIP-39 English word list that start with what is typed, for a program that
	 * offers them while a word is entered (#305). What is typed is read as {@link #parse} reads a
	 * word: in any case, without the whitespace, the Unicode space separators and the commas around
	 * it, and without a number in front of it; nothing typed, or more than one word, gives no word.
	 * The list is laid out so that the first four letters of a word give that word alone (BIP-39,
	 * "Wordlist")
	 *
	 * @param typed
	 *            the start of a word as entered
	 * @return the words that start so, in the order of the list; unmodifiable
	 */
	public static List<String> wordsStartingWith(final String typed)
	{
		List<String> read = parse(typed);
		if (read.size() != 1)
		{
			return List.of();
		}
		String start = read.getFirst();
		return WORDS.stream().filter(word -> word.startsWith(start)).toList();
	}

	/**
	 * The 64 byte seed of BIP-39: PBKDF2-HMAC-SHA512 over the words, salted with "mnemonic" and the
	 * passphrase, 2048 rounds, both in Unicode NFKD.
	 * <p>
	 * The words are those {@link #phraseChars(byte[])} gives: words of the list and single spaces,
	 * all ASCII, which is its own NFKD, so they go in as they are, without the String a normalizer
	 * would make of them (#311). The key spec's copy of them is cleared before this returns. The
	 * platform's PBKDF2 key keeps a copy of the words and of the seed of its own until the
	 * collector reaches it, and offers no way to overwrite it sooner
	 *
	 * @param mnemonic
	 *            the phrase as {@link #phraseChars(byte[])} gives it; read, not modified
	 * @param passphrase
	 *            the optional passphrase, empty for none
	 * @return the seed
	 */
	static byte[] seed(final char[] mnemonic, final String passphrase)
	{
		byte[] salt = Normalizer.normalize("mnemonic" + passphrase, Normalizer.Form.NFKD)
			.getBytes(StandardCharsets.UTF_8);
		try (SecretCopies copies = SecretCopies.open())
		{
			PBEKeySpec spec = copies.hold(new PBEKeySpec(mnemonic, salt, ITERATIONS, SEED_BITS));
			return SecretKeyFactory.getInstance(KEY_STRETCHING).generateSecret(spec).getEncoded();
		}
		catch (GeneralSecurityException missing)
		{
			throw new IllegalStateException("this Java runtime has no " + KEY_STRETCHING, missing);
		}
	}

	/**
	 * Hands each word of some entropy, in order, to {@code word}: the list's own strings, so no
	 * copy of a word is made. The checksum of the entropy is overwritten before this returns
	 */
	private static void eachWordOf(final byte[] entropy, final Consumer<Object> held,
		final Consumer<String> word)
	{
		if (entropy.length < 16 || entropy.length > 32 || entropy.length % 4 != 0)
		{
			throw new IllegalArgumentException("BIP-39 takes 16, 20, 24, 28 or 32 bytes of "
				+ "entropy, and this is " + entropy.length + " bytes");
		}
		int entropyBits = entropy.length * 8;
		int total = entropyBits + entropyBits / 32;
		try (SecretCopies copies = SecretCopies.open())
		{
			byte[] checksum = copies.hold(SigningPayload.digestOf(entropy));
			held.accept(checksum);
			for (int offset = 0; offset < total; offset += BITS_PER_WORD)
			{
				int index = 0;
				for (int bit = offset; bit < offset + BITS_PER_WORD; bit++)
				{
					boolean set = bit < entropyBits
						? bitOf(entropy, bit)
						: bitOf(checksum, bit - entropyBits);
					index = (index << 1) | (set ? 1 : 0);
				}
				word.accept(WORDS.get(index));
			}
		}
	}

	/**
	 * The entropy of {@code count} words whose places in the list {@code indexAt} gives in order,
	 * after checking the count and the checksum. A refused phrase leaves no entropy behind: what
	 * was filled in of it is overwritten before the refusal is thrown
	 */
	private static byte[] entropyOf(final int count, final IntUnaryOperator indexAt,
		final Consumer<Object> held)
	{
		if (count < 12 || count > 24 || count % 3 != 0)
		{
			throw new IllegalArgumentException(
				"a BIP-39 phrase has 12, 15, 18, 21 or 24 words, and this one has " + count
					+ " words");
		}
		int total = count * BITS_PER_WORD;
		int checksumBits = total / 33;
		byte[] entropy = new byte[(total - checksumBits) / 8];
		held.accept(entropy);
		try
		{
			int checksum = 0;
			for (int position = 0; position < count; position++)
			{
				int index = indexAt.applyAsInt(position);
				for (int bit = 0; bit < BITS_PER_WORD; bit++)
				{
					int target = position * BITS_PER_WORD + bit;
					boolean set = ((index >> (BITS_PER_WORD - 1 - bit)) & 1) == 1;
					if (target < entropy.length * 8)
					{
						if (set)
						{
							entropy[target / 8] |= (byte)(0x80 >>> (target % 8));
						}
					}
					else
					{
						checksum = (checksum << 1) | (set ? 1 : 0);
					}
				}
			}
			requireChecksum(entropy, checksum, checksumBits, held);
			return entropy;
		}
		catch (IllegalArgumentException refused)
		{
			SecretBuffers.wipe(entropy);
			throw refused;
		}
	}

	private static void requireChecksum(final byte[] entropy, final int checksum,
		final int checksumBits, final Consumer<Object> held)
	{
		try (SecretCopies copies = SecretCopies.open())
		{
			byte[] digest = copies.hold(SigningPayload.digestOf(entropy));
			held.accept(digest);
			if (checksum != (digest[0] & 0xFF) >>> (8 - checksumBits))
			{
				throw new IllegalArgumentException("the phrase's checksum does not match its "
					+ "words: one of them is wrong or two are swapped");
			}
		}
	}

	private static int indexOfWord(final String word, final int position)
	{
		Integer index = INDEX.get(word);
		if (index == null)
		{
			throw unknownWord(word, position);
		}
		return index;
	}

	private static IllegalArgumentException unknownWord(final String word, final int position)
	{
		return new IllegalArgumentException(
			"word " + (position + 1) + ", '" + word + "', is not in the BIP-39 English word list");
	}

	private static boolean bitOf(final byte[] bytes, final int bit)
	{
		return ((bytes[bit / 8] >> (7 - bit % 8)) & 1) == 1;
	}

	private static List<String> loadWordList()
	{
		try (InputStream stream = SeedPhrase.class.getResourceAsStream("bip39-english.txt"))
		{
			if (stream == null)
			{
				throw new IllegalStateException("the BIP-39 word list is missing from the build");
			}
			return checkedWordList(stream.readAllBytes());
		}
		catch (IOException unreadable)
		{
			throw new IllegalStateException("the BIP-39 word list cannot be read", unreadable);
		}
	}

	/**
	 * The words of a word list, after checking that it is the published one
	 *
	 * @param content
	 *            the bytes of the list
	 * @return the 2048 words in order
	 * @throws IllegalStateException
	 *             when the bytes are not exactly the published list
	 */
	static List<String> checkedWordList(final byte[] content)
	{
		String digest = Bytes.of(SigningPayload.digestOf(content)).toString();
		if (!WORD_LIST_SHA_256.equals(digest))
		{
			throw new IllegalStateException("the BIP-39 word list has SHA-256 " + digest
				+ " instead of " + WORD_LIST_SHA_256 + "; every phrase would name another wallet");
		}
		return List.of(new String(content, StandardCharsets.UTF_8).strip().split("\n"));
	}

	private static Map<String, Integer> indexOf(final List<String> words)
	{
		Map<String, Integer> index = new HashMap<>();
		for (int position = 0; position < words.size(); position++)
		{
			index.put(words.get(position), position);
		}
		return Map.copyOf(index);
	}

	/**
	 * The words of a phrase held as characters, found where {@link #parse(String)} finds them and
	 * looked up in the list without a String of any of them: between the words the spaces of
	 * {@link TypedText} and commas, in front of a word a backup sheet's number, and a letter in any
	 * case, compared with the list character by character
	 */
	private static final class TypedWords
	{

		private final char[] phrase;

		private int at;

		private int start;

		private int end;

		TypedWords(final char[] phrase)
		{
			this.phrase = phrase;
		}

		/**
		 * Moves to the next word
		 *
		 * @return false when there is none left
		 */
		boolean next()
		{
			while (at < phrase.length)
			{
				while (at < phrase.length && separates(phrase[at]))
				{
					at++;
				}
				int token = at;
				while (at < phrase.length && !separates(phrase[at]))
				{
					at++;
				}
				start = afterTheNumber(token, at);
				end = at;
				if (start < end)
				{
					return true;
				}
			}
			return false;
		}

		/**
		 * The place of the current word in the list. The list is in the order
		 * {@link String#compareTo(String)} sorts it ({@code SeedPhraseTest}), so it is searched by
		 * halves
		 *
		 * @param position
		 *            the place of the word in the phrase, for the message that refuses it
		 * @return the index
		 * @throws IllegalArgumentException
		 *             when the word is not in the list, naming it as {@link #parse(String)} would
		 */
		int indexInTheList(final int position)
		{
			int low = 0;
			int high = WORDS.size() - 1;
			while (low <= high)
			{
				int middle = (low + high) >>> 1;
				int order = compareWith(WORDS.get(middle));
				if (order == 0)
				{
					return middle;
				}
				if (order < 0)
				{
					low = middle + 1;
				}
				else
				{
					high = middle - 1;
				}
			}
			throw unknownWord(new String(phrase, start, end - start).toLowerCase(Locale.ROOT),
				position);
		}

		private int compareWith(final String listed)
		{
			int length = end - start;
			int shorter = Math.min(listed.length(), length);
			for (int offset = 0; offset < shorter; offset++)
			{
				int difference = listed.charAt(offset) - lowerCase(phrase[start + offset]);
				if (difference != 0)
				{
					return difference;
				}
			}
			return listed.length() - length;
		}

		private int afterTheNumber(final int from, final int to)
		{
			int digits = from;
			while (digits < to && phrase[digits] >= '0' && phrase[digits] <= '9')
			{
				digits++;
			}
			if (digits > from && digits < to && AFTER_A_NUMBER.indexOf(phrase[digits]) >= 0)
			{
				digits++;
			}
			return digits;
		}

		private static boolean separates(final char character)
		{
			return character == ',' || TypedText.isSpace(character);
		}

		private static char lowerCase(final char character)
		{
			return character == CAPITAL_I_WITH_DOT ? character : Character.toLowerCase(character);
		}
	}
}
