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

import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The one encoder, and the only one.
 * <p>
 * Two encoders that disagree by a byte produce a chain split: the same transaction hashes
 * differently on two machines, the signatures stop verifying across them, and the network forks
 * over an implementation detail. So there is one, it is deterministic - every field in a fixed
 * order, every variable length prefixed, big endian throughout - and it carries its own version in
 * the first byte, so a build that meets a newer encoding refuses rather than guesses.
 */
public final class CanonicalEncoding
{

	/**
	 * The version of the transaction encoding, the first byte of a transfer's bytes and so of every
	 * signing payload. Unchanged by lethenon#23: nothing about a transaction changed, and no
	 * signature should have to change with a block format
	 */
	public static final byte TRANSACTION_VERSION = 1;

	/**
	 * The version of the block and chain encoding, the first byte of a block header and of a chain
	 * file. Version 2 added the beneficiary to the block header (lethenon#23); a version 1 chain
	 * cannot be replayed without being told who was paid, so it is refused rather than guessed
	 */
	public static final byte BLOCK_VERSION = 2;

	private CanonicalEncoding()
	{
	}

	/**
	 * The canonical bytes of a transfer
	 *
	 * @param body
	 *            the transfer
	 * @return its bytes
	 */
	public static byte[] encode(final TransactionBody body)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		bytes.write(TRANSACTION_VERSION);
		writeText(bytes, body.chainIdentifier());
		writeLong(bytes, body.nonce());
		writeBytes(bytes, body.sender());
		writeDestination(bytes, body.recipient());
		writeLong(bytes, body.amount().lethe());
		writeLong(bytes, body.fee().lethe());
		writeText(bytes, body.memo());
		return bytes.toByteArray();
	}

	/**
	 * The canonical bytes of a block: its header, with the Merkle root standing for the
	 * transactions it carries. The pun is in here like every other field - a pun the hash did not
	 * cover would prove nothing when it is mined
	 *
	 * @param body
	 *            the block
	 * @param merkleRoot
	 *            the root over its transactions
	 * @return its bytes
	 */
	public static byte[] encode(final BlockBody body, final Bytes merkleRoot)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		bytes.write(BLOCK_VERSION);
		writeText(bytes, body.chainIdentifier());
		writeLong(bytes, body.height());
		writeBytes(bytes, body.previousHash());
		writeBytes(bytes, body.beneficiary());
		writeBytes(bytes, merkleRoot);
		writeLong(bytes, body.timestamp());
		writeLong(bytes, body.difficulty());
		writeText(bytes, body.pun());
		return bytes.toByteArray();
	}

	/**
	 * The canonical bytes of a signed transfer: the transfer, the suite that signed it and the
	 * signature
	 *
	 * @param transaction
	 *            the signed transfer
	 * @return its bytes
	 */
	public static byte[] encode(final SignedTransaction transaction)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		writeBytes(bytes, Bytes.of(encode(transaction.body())));
		writeText(bytes, transaction.suite().identifier());
		writeBytes(bytes, transaction.signature());
		return bytes.toByteArray();
	}

	/**
	 * The canonical bytes of a whole chain: every block with the transactions it carries, so that
	 * another process can replay exactly what this one wrote
	 *
	 * @param chain
	 *            the blocks, lowest height first
	 * @return its bytes
	 */
	public static byte[] encodeChain(final List<BlockBody> chain)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		bytes.write(BLOCK_VERSION);
		writeLong(bytes, chain.size());
		for (BlockBody block : chain)
		{
			writeBlock(bytes, block);
		}
		return bytes.toByteArray();
	}

	/**
	 * The size of a block: the bytes it takes in {@link #encodeChain(List)}, its header, its
	 * transfer count and every transfer; what the consensus block size limit counts (#99)
	 *
	 * @param block
	 *            the block
	 * @return its size in bytes
	 */
	public static int blockSize(final BlockBody block)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		writeBlock(bytes, block);
		return bytes.size();
	}

	/**
	 * The bytes one transfer adds to a block's size: its encoding and the length in front of it
	 *
	 * @param transaction
	 *            the signed transfer
	 * @return its size in a block
	 */
	public static int sizeInBlock(final SignedTransaction transaction)
	{
		return Integer.BYTES + encode(transaction).length;
	}

	private static void writeBlock(final ByteArrayOutputStream bytes, final BlockBody block)
	{
		writeBytes(bytes, Bytes.of(encode(block, Blocks.merkleRoot(block))));
		writeLong(bytes, block.transactions().size());
		for (SignedTransaction transaction : block.transactions())
		{
			writeBytes(bytes, Bytes.of(encode(transaction)));
		}
	}

	/**
	 * Reads back what {@link #encodeChain(List)} wrote
	 *
	 * @param encoded
	 *            the bytes
	 * @return the blocks, lowest height first
	 * @throws IllegalArgumentException
	 *             if the bytes carry a version this build does not know
	 */
	public static List<BlockBody> readChain(final byte[] encoded)
	{
		try
		{
			ByteBuffer buffer = ByteBuffer.wrap(encoded);
			requireKnownVersion(buffer.get());
			int blocks = (int)buffer.getLong();
			List<BlockBody> chain = new java.util.ArrayList<>();
			for (int height = 0; height < blocks; height++)
			{
				byte[] header = readBytes(buffer).toByteArray();
				int count = (int)buffer.getLong();
				List<SignedTransaction> transactions = new java.util.ArrayList<>();
				for (int index = 0; index < count; index++)
				{
					transactions.add(readSignedTransaction(readBytes(buffer).toByteArray()));
				}
				chain.add(readBlockHeader(header, transactions));
			}
			return chain;
		}
		catch (BufferUnderflowException ended)
		{
			throw endedEarly(ended);
		}
	}

	/**
	 * Reads what {@link #encode(SignedTransaction)} wrote
	 *
	 * @param encoded
	 *            the bytes of one signed transfer
	 * @return the signed transfer
	 * @throws IllegalArgumentException
	 *             for an unknown transaction version, signature suite or address scheme
	 */
	public static SignedTransaction readSignedTransaction(final byte[] encoded)
	{
		try
		{
			ByteBuffer buffer = ByteBuffer.wrap(encoded);
			TransactionBody body = readTransaction(readBytes(buffer).toByteArray());
			SignatureSuite suite = SignatureSuite.withIdentifier(readText(buffer));
			return new SignedTransaction(body, suite, readBytes(buffer));
		}
		catch (BufferUnderflowException ended)
		{
			throw endedEarly(ended);
		}
	}

	private static BlockBody readBlockHeader(final byte[] encoded,
		final List<SignedTransaction> transactions)
	{
		ByteBuffer buffer = ByteBuffer.wrap(encoded);
		requireKnownVersion(buffer.get());
		String chainIdentifier = readText(buffer);
		long height = buffer.getLong();
		Bytes previousHash = readBytes(buffer);
		Bytes beneficiary = readBytes(buffer);
		// the Merkle root is not read back: it is recomputed from the transactions, so a chain
		// whose root does not match its transactions fails the hash check rather than being
		// believed
		readBytes(buffer);
		long timestamp = buffer.getLong();
		int difficulty = (int)buffer.getLong();
		String pun = readText(buffer);
		return new BlockBody(chainIdentifier, height, previousHash, beneficiary, transactions,
			timestamp, difficulty, pun);
	}

	private static void requireKnownVersion(final byte version)
	{
		if (version != BLOCK_VERSION)
		{
			throw new IllegalArgumentException("this build reads block encoding version "
				+ BLOCK_VERSION + " and the bytes carry version " + version);
		}
	}

	/**
	 * Reads back what {@link #encode(TransactionBody)} wrote
	 *
	 * @param encoded
	 *            the bytes
	 * @return the transfer
	 * @throws IllegalArgumentException
	 *             if the bytes carry a version this build does not know
	 */
	public static TransactionBody readTransaction(final byte[] encoded)
	{
		try
		{
			ByteBuffer buffer = ByteBuffer.wrap(encoded);
			byte version = buffer.get();
			if (version != TRANSACTION_VERSION)
			{
				throw new IllegalArgumentException("this build reads transaction encoding version "
					+ TRANSACTION_VERSION + " and the bytes carry version " + version
					+ "; what a newer version added cannot be guessed");
			}
			String chainIdentifier = readText(buffer);
			long nonce = buffer.getLong();
			Bytes sender = readBytes(buffer);
			Destination recipient = readDestination(buffer);
			Amount amount = Amount.ofLethe(buffer.getLong());
			Amount fee = Amount.ofLethe(buffer.getLong());
			String memo = readText(buffer);
			return new TransactionBody(chainIdentifier, nonce, sender, recipient, amount, fee,
				memo);
		}
		catch (BufferUnderflowException ended)
		{
			throw endedEarly(ended);
		}
	}

	private static void writeDestination(final ByteArrayOutputStream bytes,
		final Destination destination)
	{
		writeText(bytes, destination.scheme().identifier());
		writeBytes(bytes, destination.key());
		writeBytes(bytes, destination.ephemeralKey());
		bytes.write(destination.viewTag());
	}

	private static Destination readDestination(final ByteBuffer buffer)
	{
		AddressScheme scheme = AddressScheme.withIdentifier(readText(buffer));
		Bytes key = readBytes(buffer);
		Bytes ephemeralKey = readBytes(buffer);
		int viewTag = Byte.toUnsignedInt(buffer.get());
		return new Destination(scheme, key, ephemeralKey, viewTag);
	}

	private static void writeLong(final ByteArrayOutputStream bytes, final long value)
	{
		bytes.writeBytes(ByteBuffer.allocate(Long.BYTES).putLong(value).array());
	}

	private static void writeBytes(final ByteArrayOutputStream bytes, final Bytes value)
	{
		byte[] content = value.toByteArray();
		bytes.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(content.length).array());
		bytes.writeBytes(content);
	}

	private static void writeText(final ByteArrayOutputStream bytes, final String text)
	{
		writeBytes(bytes, Bytes.of(text.getBytes(StandardCharsets.UTF_8)));
	}

	private static Bytes readBytes(final ByteBuffer buffer)
	{
		// the bytes may come from a peer (#80): the announced length is checked against what is
		// left before anything is allocated, so a length prefix cannot decide how much memory the
		// decoder reserves
		int length = buffer.getInt();
		if (length < 0 || length > buffer.remaining())
		{
			throw new IllegalArgumentException(
				"a field announces " + length + " bytes and " + buffer.remaining() + " are left");
		}
		byte[] content = new byte[length];
		buffer.get(content);
		return Bytes.of(content);
	}

	private static IllegalArgumentException endedEarly(final BufferUnderflowException ended)
	{
		return new IllegalArgumentException("the bytes end before the structure they encode does",
			ended);
	}

	private static String readText(final ByteBuffer buffer)
	{
		return new String(readBytes(buffer).toByteArray(), StandardCharsets.UTF_8);
	}
}
