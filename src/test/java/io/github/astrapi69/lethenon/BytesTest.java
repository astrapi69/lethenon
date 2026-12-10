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

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bytes are the key of every balance, nonce and sender a chain keeps in a hash map
 * ({@code ChainState}, {@code TransactionPool}), and they are not comparable, so a map cannot fall
 * back on an order when their hash codes collide: the hash code has to follow the content.
 */
class BytesTest
{

	@Test
	@DisplayName("equal bytes share a hash code, and 256 different ones have 256")
	void theHashCode_followsTheContent()
	{
		Set<Integer> hashCodes = IntStream.range(0, 256)
			.mapToObj(value -> Bytes.of(new byte[] { (byte)value }).hashCode())
			.collect(Collectors.toSet());

		assertEquals(Bytes.of(new byte[] { 1, 2 }).hashCode(),
			Bytes.of(new byte[] { 1, 2 }).hashCode());
		assertEquals(256, hashCodes.size());
	}
}
