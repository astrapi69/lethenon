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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The limits a chain sets for its blocks, checked where they are made: a block may lie no time at
 * all in the future, and it may be as small as one byte, but neither limit goes below that.
 */
class BlockLimitsTest
{

	@Test
	@DisplayName("no time in the future and one byte are the smallest limits there are")
	void theSmallestLimits_areTaken()
	{
		BlockLimits smallest = new BlockLimits(Chain.TEST_IDENTIFIER, 0L, 1);

		assertEquals(0L, smallest.futureMillis());
		assertEquals(1, smallest.maximumBytes());
	}

	@ParameterizedTest(name = "{0} ms and {1} bytes: {2}")
	@CsvSource(delimiter = '|', value = { "-1 | 1 | a future limit of -1 ms; it is 0 or more",
			"0 | 0 | a block size limit of 0 bytes; it is 1 or more",
			"-9223372036854775808 | 300000 | a future limit of -9223372036854775808 ms; it is 0 or more",
			"7200000 | -2147483648 | a block size limit of -2147483648 bytes; it is 1 or more" })
	void aLimitBelowItsSmallest_isRefusedWithIt(final long futureMillis, final int maximumBytes,
		final String message)
	{
		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
			() -> new BlockLimits(Chain.TEST_IDENTIFIER, futureMillis, maximumBytes));

		assertEquals(message, refused.getMessage());
	}
}
