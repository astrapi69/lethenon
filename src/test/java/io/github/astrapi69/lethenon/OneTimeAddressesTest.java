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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.astrapi69.crypt.api.algorithm.HashAlgorithm;
import io.github.astrapi69.mystic.crypt.key.X25519KeyExchange;

/**
 * Milestone 3: two payments to the same published address have nothing visibly in common, and the
 * recipient finds both.
 * <p>
 * This is the protest's substance rather than its slogan. An address that appears on the chain
 * every time it is paid turns a public ledger into a record about a person; a one-time destination
 * does not. What it does NOT hide is stated with it: the amounts are open, and so is the fact that
 * a transfer happened.
 */
class OneTimeAddressesTest
{

	private final KeyPair view = OneTimeAddresses.newEphemeralKeyPair();

	private final KeyPair spend = TransactionSigner.newKeyPair(SignatureSuite.ED25519);

	private final PublishedAddress address = PublishedAddress.of(view, spend);

	@Test
	@DisplayName("two payments to the same address land on unrelated destinations")
	void twoPayments_areUnlinkable()
	{
		Destination first = OneTimeAddresses.destinationFor(address,
			OneTimeAddresses.newEphemeralKeyPair());
		Destination second = OneTimeAddresses.destinationFor(address,
			OneTimeAddresses.newEphemeralKeyPair());

		assertNotEquals(first.key(), second.key(),
			"the destination is what the chain shows, and it must not repeat");
		assertNotEquals(first.ephemeralKey(), second.ephemeralKey());
		assertNotEquals(address.spendKey(), first.key(),
			"and neither of them is the published key itself");
	}

	@Test
	@DisplayName("the recipient recognises both, with the view key alone")
	void theRecipient_findsItsOwn()
	{
		Destination first = OneTimeAddresses.destinationFor(address,
			OneTimeAddresses.newEphemeralKeyPair());
		Destination second = OneTimeAddresses.destinationFor(address,
			OneTimeAddresses.newEphemeralKeyPair());

		assertTrue(OneTimeAddresses.belongsTo(first, address, view.getPrivate()));
		assertTrue(OneTimeAddresses.belongsTo(second, address, view.getPrivate()),
			"the spending key was never needed - scanning can happen where it does not live");
	}

	@Test
	@DisplayName("somebody else's payment is not recognised as ours")
	void aForeignPayment_isNotOurs()
	{
		PublishedAddress somebodyElse = PublishedAddress.of(OneTimeAddresses.newEphemeralKeyPair(),
			TransactionSigner.newKeyPair(SignatureSuite.ED25519));

		Destination theirs = OneTimeAddresses.destinationFor(somebodyElse,
			OneTimeAddresses.newEphemeralKeyPair());

		assertFalse(OneTimeAddresses.belongsTo(theirs, address, view.getPrivate()));
	}

	@Test
	@DisplayName("a direct destination is never claimed by the stealth check")
	void aDirectDestination_isNotClaimed()
	{
		assertFalse(OneTimeAddresses.belongsTo(Destination.direct(address.spendKey()), address,
			view.getPrivate()));
	}

	@Test
	@DisplayName("the view tag filters without deciding: it matches for ours, rarely for others")
	void theViewTag_isAFilter()
	{
		Destination ours = OneTimeAddresses.destinationFor(address,
			OneTimeAddresses.newEphemeralKeyPair());

		assertTrue(ours.viewTag() >= 0 && ours.viewTag() <= Destination.VIEW_TAG_LIMIT);
		assertTrue(OneTimeAddresses.belongsTo(ours, address, view.getPrivate()));

		int falseTags = 0;
		for (int attempt = 0; attempt < 64; attempt++)
		{
			PublishedAddress other = PublishedAddress.of(OneTimeAddresses.newEphemeralKeyPair(),
				TransactionSigner.newKeyPair(SignatureSuite.ED25519));
			Destination theirs = OneTimeAddresses.destinationFor(other,
				OneTimeAddresses.newEphemeralKeyPair());
			if (theirs.viewTag() == ours.viewTag())
			{
				falseTags++;
			}
			assertFalse(OneTimeAddresses.belongsTo(theirs, address, view.getPrivate()),
				"a matching tag never decides: the destination is derived and compared too");
		}
		assertTrue(falseTags <= 8, "one byte of tag rules out about 255 of every 256 transactions; "
			+ falseTags + " of 64 collided, which would be a filter that filters nothing");
	}

	@Test
	@DisplayName("the tweak is SHA-512 over the domain tag, the shared secret and the spend key")
	void theTweak_hashesTheDomainTag_theSharedSecret_andTheSpendKey()
		throws GeneralSecurityException
	{
		KeyPair ephemeral = OneTimeAddresses.newEphemeralKeyPair();
		ByteArrayOutputStream material = new ByteArrayOutputStream();
		material.writeBytes("lethenon.stealth.v2".getBytes(StandardCharsets.UTF_8));
		material.writeBytes(sharedSecret(ephemeral));
		material.writeBytes(spend.getPublic().getEncoded());

		assertArrayEquals(
			MessageDigest.getInstance(HashAlgorithm.SHA_512.getAlgorithm()).digest(
				material.toByteArray()),
			OneTimeAddresses.tweakFor(address, ephemeral.getPrivate()),
			"a destination on the chain was derived with this tweak, so a wallet of any later "
				+ "version has to arrive at the same one to find and spend it");
	}

	@Test
	@DisplayName("the view tag is the first byte of SHA-256 over its own domain tag and the shared secret")
	void theViewTag_hashesItsDomainTag_andTheSharedSecret() throws GeneralSecurityException
	{
		KeyPair ephemeral = OneTimeAddresses.newEphemeralKeyPair();
		ByteArrayOutputStream material = new ByteArrayOutputStream();
		material.writeBytes("lethenon.stealth.v2.tag".getBytes(StandardCharsets.UTF_8));
		material.writeBytes(sharedSecret(ephemeral));

		assertEquals(
			MessageDigest.getInstance(HashAlgorithm.SHA_256.getAlgorithm())
				.digest(material.toByteArray())[0] & 0xFF,
			OneTimeAddresses.destinationFor(address, ephemeral).viewTag(),
			"the tag is written into every stealth transfer, and a scan compares it first");
	}

	/**
	 * The secret the sender and the recipient agree on, computed the way both sides do, through
	 * mystic-crypt's {@link X25519KeyExchange}, which runs the raw X25519 output through HKDF
	 */
	private byte[] sharedSecret(final KeyPair ephemeral) throws GeneralSecurityException
	{
		return X25519KeyExchange.deriveSharedSecret(ephemeral.getPrivate(), view.getPublic(), 32)
			.getEncoded();
	}

	@Test
	@DisplayName("a transfer to a one-time destination replays like any other")
	void aStealthTransfer_replays()
	{
		KeyPair sender = TransactionSigner.newKeyPair(SignatureSuite.ED25519);
		Bytes senderKey = TransactionSigner.asBytes(sender.getPublic());
		Destination destination = OneTimeAddresses.destinationFor(address,
			OneTimeAddresses.newEphemeralKeyPair());
		SignedTransaction transfer = TransactionSigner.sign(
			new TransactionBody(Chain.TEST_IDENTIFIER, 0L, senderKey, destination,
				Amount.ofLeth(3L), Amount.ZERO, "paid to an address that appears once"),
			SignatureSuite.ED25519, sender.getPrivate());

		List<BlockBody> funded = TestChains.funding(Chain.TEST_IDENTIFIER, senderKey,
			1_759_000_000_000L);
		BlockBody second = Blocks.mine(new BlockBody(Chain.TEST_IDENTIFIER, 2L,
			Blocks.hashOf(funded.get(1)), Bytes.of(new byte[] { 5 }), List.of(transfer),
			1_759_000_120_000L, 8, "nobody can tell who was paid"), 1_000_000L).orElseThrow();

		Replay replay = Replay.verify(CanonicalEncoding.readChain(
			CanonicalEncoding.encodeChain(List.of(funded.get(0), funded.get(1), second))));

		assertEquals(Amount.ofLeth(3L), replay.finalState().balanceOf(destination.key()),
			"the money sits at the one-time destination, which only the recipient can connect to "
				+ "its published address");
		assertEquals(Emission.GENESIS_SUPPLY, replay.finalState().total());
	}
}
