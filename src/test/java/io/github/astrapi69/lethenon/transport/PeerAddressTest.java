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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What a peer address takes and what it refuses: a port from 1 to 65535, and host:port as text,
 * with the text named in the refusal
 */
class PeerAddressTest
{

	@ParameterizedTest(name = "port {0} is taken")
	@ValueSource(ints = { 1, 18_480, 65_535 })
	void aPortFrom1To65535_isTaken(final int port)
	{
		assertEquals(port, new PeerAddress("198.51.100.7", port).port());
	}

	@ParameterizedTest(name = "port {0} is refused")
	@ValueSource(ints = { Integer.MIN_VALUE, -1, 0, 65_536, Integer.MAX_VALUE })
	void aPortOutside1To65535_isRefused(final int port)
	{
		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
			() -> new PeerAddress("198.51.100.7", port));

		assertEquals("a port is 1 to 65535, not " + port, refused.getMessage());
	}

	@ParameterizedTest(name = "{1}")
	@CsvSource(delimiter = '|', value = { "':18484'|no host before the colon",
			"'198.51.100.7:'|no port after the colon", "'198.51.100.7'|no colon",
			"'198.51.100.7:port'|a port that is no number" })
	void aTextThatIsNotHostAndPort_isRefused_andNamed(final String text, final String why)
	{
		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
			() -> PeerAddress.parse(text));

		assertEquals("a peer is host:port, not '" + text + "'", refused.getMessage());
	}
}
