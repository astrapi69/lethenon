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

import java.security.KeyPair;
import java.security.SecureRandom;
import java.util.List;
import java.util.function.Consumer;

import io.github.astrapi69.crypt.api.algorithm.key.KeyPairGeneratorAlgorithm;
import io.github.astrapi69.mystic.crypt.key.Ed25519ExpandedPrivateKey;
import io.github.astrapi69.mystic.crypt.key.SeedDerivation;
import io.github.astrapi69.mystic.crypt.key.SeedDerivation.Curve;
import io.github.astrapi69.mystic.crypt.key.SeedDerivation.Node;
import io.github.astrapi69.mystic.crypt.secret.SecretBuffers;
import io.github.astrapi69.mystic.crypt.secret.SecretCopies;
import io.github.astrapi69.mystic.crypt.secret.SecretShare;
import io.github.astrapi69.mystic.crypt.secret.SecretSharing;

/**
 * A wallet that can be recovered: 32 bytes of entropy, every key derived from them, and two ways
 * back - the 24 words of its {@link SeedPhrase BIP-39 phrase}, or enough Shamir shares of the
 * entropy (lethenon#2, milestone 4). Both reach the same wallet: the shares split the entropy, and
 * the entropy is what the words encode.
 * <p>
 * The keys are never stored on their own. The phrase is stretched into the 64 byte BIP-39 seed,
 * with an empty passphrase, and each key is a path below that seed, after SLIP-0010:
 *
 * <pre>
 * ed25519 tree     m/1984'/0'/0'   the Ed25519 spend key
 * curve25519 tree  m/1984'/0'/1'   the X25519 view key of the published address
 * ed25519 tree     m/1984'/0'/2'   the seed xi of the ML-DSA-65 spend key
 * </pre>
 *
 * 1984 is this chain's purpose number, the 0 after it the account. SLIP-0010 knows nothing of
 * ML-DSA; its 32 byte seed is taken from a branch of the ed25519 tree, which gives 32 bytes that
 * nothing else uses, and FIPS 204 makes the key pair from them. These paths are a recovery format:
 * once a wallet exists, changing one makes its keys unreachable from its own backup.
 * <p>
 * The backup is {@link SecretSharing} from mystic-crypt - Shamir over the entropy, with every share
 * knowing its split and its threshold, so shares of two different wallets or too few of them are
 * refused instead of combining into wrong entropy and a wallet that is silently somebody else's.
 * <p>
 * The words go in and out as a character array, {@link #phraseChars()} and
 * {@link #fromPhrase(char[])}, which the caller overwrites when it is done with it (#311). Every
 * copy of the entropy or of the words a wallet makes on its way to being one - the fresh entropy,
 * the entropy of the words or the shares, the words the seed is stretched from - is overwritten
 * before it is dropped. What a wallet keeps, its entropy and its seed, it keeps until it is
 * {@link #close() closed}: closing overwrites both, and from then on every use of the wallet is
 * refused with an {@link IllegalStateException} rather than answered with the keys of a seed of
 * zeros. The methods that read the two arrays hold the wallet's lock, as closing does, so a close
 * waits for a key being derived instead of overwriting the seed under it. The 32 bytes each of its
 * key pairs is made from are overwritten once the pair exists, and so is every node of the
 * derivation they come from, the last one because the wallet closes it (mystic-crypt#422). Out of
 * reach are the copies the JDK makes inside {@code Mac} and {@code SecretKeySpec}. The
 * package-visible forms that take a {@code held} consumer exist only so that a test can see those
 * copies, since mystic-crypt's SecretCopies shows what it held only to a test in its own package
 * (mystic-crypt#416).
 */
public final class Wallet implements AutoCloseable
{

	/** How many bytes of entropy a wallet is: 24 words */
	public static final int ENTROPY_LENGTH = 32;

	/** This chain's purpose number, the first step of every path */
	static final int PURPOSE = 1984;

	/** The only account so far */
	static final int ACCOUNT = 0;

	private final byte[] entropy;

	private final byte[] seed;

	private boolean closed;

	/**
	 * The wallet of some entropy, for the wallet file
	 *
	 * @param entropy
	 *            32 bytes; copied
	 * @return the wallet
	 */
	static Wallet ofEntropy(final byte[] entropy)
	{
		return new Wallet(entropy, copy -> {
		});
	}

	/**
	 * The entropy, for the wallet file
	 *
	 * @return a copy the caller is expected to overwrite
	 */
	synchronized byte[] entropy()
	{
		requireOpen();
		return entropy.clone();
	}

	/**
	 * The wallet of some entropy, its seed stretched from the words of the entropy
	 *
	 * @param entropy
	 *            32 bytes; copied, not modified
	 * @param held
	 *            given every copy the stretching makes, the words among them, as soon as it exists
	 */
	private Wallet(final byte[] entropy, final Consumer<Object> held)
	{
		if (entropy.length != ENTROPY_LENGTH)
		{
			throw new IllegalArgumentException("a wallet is " + ENTROPY_LENGTH
				+ " bytes of entropy, 24 words, and this is " + entropy.length + " bytes");
		}
		this.entropy = entropy.clone();
		try (SecretCopies copies = SecretCopies.open())
		{
			char[] words = copies.hold(SeedPhrase.phraseChars(entropy, held));
			held.accept(words);
			this.seed = SeedPhrase.seed(words, "");
		}
	}

	/**
	 * A new wallet from fresh randomness
	 *
	 * @return the wallet
	 */
	public static Wallet create()
	{
		return create(copy -> {
		});
	}

	/**
	 * {@link #create()}, handing every copy it makes to {@code held} as soon as it exists, so that
	 * a test can keep them and assert they are zero-filled once this returns (#311)
	 *
	 * @param held
	 *            given the fresh entropy and every copy the stretching makes
	 * @return the wallet
	 */
	static Wallet create(final Consumer<Object> held)
	{
		try (SecretCopies copies = SecretCopies.open())
		{
			byte[] entropy = copies.hold(new byte[ENTROPY_LENGTH]);
			held.accept(entropy);
			new SecureRandom().nextBytes(entropy);
			return new Wallet(entropy, held);
		}
	}

	/**
	 * The wallet that the given shares are the backup of
	 *
	 * @param shares
	 *            at least as many shares of one split as that split needs
	 * @return the wallet, with every key it had
	 * @throws IllegalArgumentException
	 *             for too few shares, shares of different splits, a share given twice, or a secret
	 *             that is not a wallet's entropy
	 */
	public static Wallet restore(final List<SecretShare> shares)
	{
		return restore(shares, copy -> {
		});
	}

	/**
	 * {@link #restore(List)}, handing every copy it makes to {@code held} as soon as it exists, so
	 * that a test can keep them and assert they are zero-filled once this returns (#311)
	 *
	 * @param shares
	 *            at least as many shares of one split as that split needs
	 * @param held
	 *            given the entropy the shares combine into and every copy the stretching makes
	 * @return the wallet
	 */
	static Wallet restore(final List<SecretShare> shares, final Consumer<Object> held)
	{
		try (SecretCopies copies = SecretCopies.open())
		{
			byte[] entropy = copies.hold(SecretSharing.combine(shares));
			held.accept(entropy);
			return new Wallet(entropy, held);
		}
	}

	/**
	 * The wallet that a phrase was written down for, from the phrase as characters (#311)
	 *
	 * @param phrase
	 *            the 24 words, read as {@link SeedPhrase#toEntropy(char[])} reads them: separated
	 *            by any space or commas, numbered or not, in any case; read, not modified and not
	 *            kept, the caller's to overwrite
	 * @return the wallet, with every key it had
	 * @throws IllegalArgumentException
	 *             for a word that is not in the list, a checksum that does not match, or a valid
	 *             phrase of fewer words, which is not a wallet of this chain
	 */
	public static Wallet fromPhrase(final char[] phrase)
	{
		return fromPhrase(phrase, copy -> {
		});
	}

	/**
	 * {@link #fromPhrase(char[])}, handing every copy it makes to {@code held} as soon as it
	 * exists, so that a test can keep them and assert they are zero-filled once this returns
	 *
	 * @param phrase
	 *            the 24 words
	 * @param held
	 *            given the entropy of the words, its checksum and every copy the stretching makes
	 * @return the wallet
	 */
	static Wallet fromPhrase(final char[] phrase, final Consumer<Object> held)
	{
		try (SecretCopies copies = SecretCopies.open())
		{
			return new Wallet(copies.hold(SeedPhrase.toEntropy(phrase, held)), held);
		}
	}

	/**
	 * The wallet that a phrase was written down for
	 *
	 * @param phrase
	 *            the 24 words, separated by any whitespace, in any case
	 * @return the wallet, with every key it had
	 * @throws IllegalArgumentException
	 *             for a word that is not in the list, a checksum that does not match, or a valid
	 *             phrase of fewer words, which is not a wallet of this chain
	 * @deprecated a String cannot be overwritten, so the words stay in memory after the wallet is
	 *             made; {@link #fromPhrase(char[])} takes them as characters (#311)
	 */
	@Deprecated(since = "0.10.0")
	public static Wallet fromPhrase(final String phrase)
	{
		return fromPhrase(phrase, copy -> {
		});
	}

	/**
	 * {@link #fromPhrase(String)}, handing every copy it makes to {@code held}: the characters of
	 * the String first, then what {@link #fromPhrase(char[], Consumer)} hands on
	 *
	 * @param phrase
	 *            the 24 words
	 * @param held
	 *            given every copy made
	 * @return the wallet
	 */
	static Wallet fromPhrase(final String phrase, final Consumer<Object> held)
	{
		try (SecretCopies copies = SecretCopies.open())
		{
			char[] characters = copies.hold(phrase.toCharArray());
			held.accept(characters);
			return fromPhrase(characters, held);
		}
	}

	/**
	 * The 24 words to write down, as characters (#311)
	 *
	 * @return the phrase, words separated by single spaces; a new array on every call, the
	 *         caller's, to be overwritten when it is no longer needed
	 */
	public synchronized char[] phraseChars()
	{
		requireOpen();
		return SeedPhrase.phraseChars(entropy);
	}

	/**
	 * The 24 words to write down
	 *
	 * @return the phrase, words separated by single spaces
	 * @deprecated a String cannot be overwritten, so the words stay in memory until something else
	 *             is written there; {@link #phraseChars()} gives them as characters (#311)
	 */
	@Deprecated(since = "0.10.0")
	public String phrase()
	{
		return phrase(copy -> {
		});
	}

	/**
	 * {@link #phrase()}, handing the characters the String is made of to {@code held}, so that a
	 * test can assert they are zero-filled once this returns
	 *
	 * @param held
	 *            given the characters of the phrase
	 * @return the phrase
	 */
	String phrase(final Consumer<Object> held)
	{
		try (SecretCopies copies = SecretCopies.open())
		{
			char[] characters = copies.hold(phraseChars());
			held.accept(characters);
			return new String(characters);
		}
	}

	/**
	 * Splits the wallet's entropy into shares, of which any {@code threshold} give the wallet back
	 * (Shamir's secret sharing, from mystic-crypt)
	 *
	 * @param threshold
	 *            how many shares restore the wallet
	 * @param shares
	 *            how many shares to make
	 * @return the shares
	 */
	public synchronized List<SecretShare> split(final int threshold, final int shares)
	{
		requireOpen();
		return SecretSharing.split(entropy, threshold, shares);
	}

	/**
	 * The account key of a suite, the bytes a transfer names as its sender
	 *
	 * @param suite
	 *            the signature scheme
	 * @return the encoded public key
	 */
	public Bytes spendKey(final SignatureSuite suite)
	{
		return TransactionSigner.asBytes(spendKeyPair(suite).getPublic());
	}

	/**
	 * What this wallet publishes to be paid at one-time destinations: the X25519 view key and the
	 * Ed25519 spend key
	 *
	 * @return the published address
	 */
	public PublishedAddress address()
	{
		return PublishedAddress.of(viewKeyPair(), spendKeyPair(SignatureSuite.ED25519));
	}

	/**
	 * The view key pair, whose private half recognises payments to {@link #address()} and moves
	 * nothing
	 *
	 * @return the X25519 key pair
	 */
	public synchronized KeyPair viewKeyPair()
	{
		requireOpen();
		return keyPairAt(KeyPairGeneratorAlgorithm.X25519.getAlgorithm(), Curve.CURVE25519, 1);
	}

	/**
	 * Signs a transfer from this wallet's account of the given suite
	 *
	 * @param body
	 *            the transfer; its sender must be {@link #spendKey(SignatureSuite)} of the suite
	 * @param suite
	 *            the signature scheme
	 * @return the signed transaction
	 * @throws IllegalArgumentException
	 *             when the transfer names another sender, which no signature of this wallet could
	 *             make valid
	 */
	public SignedTransaction sign(final TransactionBody body, final SignatureSuite suite)
	{
		KeyPair keyPair = spendKeyPair(suite);
		Bytes own = TransactionSigner.asBytes(keyPair.getPublic());
		if (!own.equals(body.sender()))
		{
			throw new IllegalArgumentException("this wallet's " + suite.identifier()
				+ " account is " + own + ", and the transfer is from " + body.sender());
		}
		return TransactionSigner.sign(body, suite, keyPair.getPrivate());
	}

	/**
	 * The key that spends a payment made to one of this wallet's one-time destinations.
	 * <p>
	 * Everything it needs is here: the view key recognises the payment, the Ed25519 spend key is
	 * what the one-time key is blinded from. A caller holding only the chain and this wallet can
	 * therefore move what was paid to it without ever learning which published address a
	 * destination belongs to (#21).
	 *
	 * @param destination
	 *            the destination a transfer in the chain paid to
	 * @return the blinded key, which signs through
	 *         {@link TransactionSigner#sign(TransactionBody, Ed25519ExpandedPrivateKey)}
	 * @throws IllegalArgumentException
	 *             when the payment was not made to this wallet
	 */
	public Ed25519ExpandedPrivateKey oneTimeKey(final Destination destination)
	{
		return OneTimeAddresses.oneTimeKey(destination, address(), viewKeyPair().getPrivate(),
			spendKeyPair(SignatureSuite.ED25519).getPrivate());
	}

	/**
	 * Overwrites the entropy and the seed this wallet keeps. From then on every use of it throws an
	 * {@link IllegalStateException}; closing it again does nothing. What it handed out before - a
	 * key pair, the words as characters, shares - is the caller's and stays as it is
	 */
	@Override
	public void close()
	{
		close(copy -> {
		});
	}

	/**
	 * {@link #close()}, handing the entropy and then the seed to {@code held} before they are
	 * overwritten, so that a test can keep them and assert they are zero-filled once this returns
	 *
	 * @param held
	 *            given the two arrays the wallet keeps; nothing when it is already closed
	 */
	synchronized void close(final Consumer<Object> held)
	{
		if (closed)
		{
			return;
		}
		closed = true;
		held.accept(entropy);
		held.accept(seed);
		SecretBuffers.wipe(entropy);
		SecretBuffers.wipe(seed);
	}

	private void requireOpen()
	{
		if (closed)
		{
			throw new IllegalStateException("this wallet is closed: its entropy and its seed are "
				+ "overwritten, and it gives out nothing any more");
		}
	}

	private synchronized KeyPair spendKeyPair(final SignatureSuite suite)
	{
		requireOpen();
		int role = switch (suite)
		{
			case ED25519 -> 0;
			case ML_DSA_65 -> 2;
		};
		return keyPairAt(suite.algorithm(), Curve.ED25519, role);
	}

	/**
	 * The key pair of this wallet at a role below its account. The node the key is taken from is
	 * closed, which overwrites its private key and its chain code. The callers hold the wallet's
	 * lock and have asked whether it is open, since this reads the seed
	 */
	private KeyPair keyPairAt(final String algorithm, final Curve curve, final int role)
	{
		try (Node node = SeedDerivation.derive(curve, seed, PURPOSE, ACCOUNT, role))
		{
			return DeterministicKeys.from(algorithm, node.privateKey());
		}
	}
}
