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
package io.github.astrapi69.lethenon.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What a PEERS answer may carry: 0 to {@link PeerList#LIMIT} addresses, and nothing after them
 */
class PeerListTest
{

	private static List<PeerAddress> addresses(final int count)
	{
		return IntStream.rangeClosed(1, count)
			.mapToObj(port -> new PeerAddress("198.51.100.7", port)).toList();
	}

	@ParameterizedTest(name = "{0} addresses are read")
	@ValueSource(ints = { 0, 1, PeerList.LIMIT })
	void anAnswerOf0ToTheLimit_isRead(final int count) throws ProtocolViolation
	{
		List<PeerAddress> addresses = addresses(count);

		assertEquals(addresses, PeerList.decode(new PeerList(addresses).encode()).addresses());
	}

	@ParameterizedTest(name = "a count of {0} is refused")
	@ValueSource(ints = { Integer.MIN_VALUE, -1, PeerList.LIMIT + 1, Integer.MAX_VALUE })
	void aCountOutside0ToTheLimit_isRefused(final int count)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		Wire.writeInt(out, count);

		ProtocolViolation refused = assertThrows(ProtocolViolation.class,
			() -> PeerList.decode(out.toByteArray()));

		assertEquals("PEERS with " + count + " addresses, outside 0 to " + PeerList.LIMIT,
			refused.getMessage());
	}

	@Test
	@DisplayName("an answer with bytes after its last address is refused, and the reason counts them")
	void anAnswerWithBytesAfterItsEnd_isRefused()
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(new PeerList(addresses(2)).encode());
		out.write(0);

		ProtocolViolation refused = assertThrows(ProtocolViolation.class,
			() -> PeerList.decode(out.toByteArray()));

		assertEquals("PEERS carries 1 bytes after its end", refused.getMessage());
	}
}
