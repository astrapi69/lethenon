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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Which counters mining tries after the pun, and in which order (#201)
 * <p>
 * The block here is the same in every run, so the counter that first satisfies its difficulty is
 * known before the test mines it: it is found by trying every counter, one block at a time.
 */
class MiningCountersTest
{

	private static final String PUN = "counted, not watched";

	private static final BlockBody UNMINED = new BlockBody(Chain.IDENTIFIER, 1L,
		Bytes.of(new byte[32]), Bytes.of(new byte[] { 5 }), List.of(), 1_759_000_000_000L, 6, PUN);

	private static long smallest;

	@BeforeAll
	static void theSmallestCounter()
	{
		smallest = smallestCounter(0L, 1);
		assertTrue(smallest > 2,
			"the premise: the counters before the one found are tried and refused, " + smallest);
	}

	/** The first counter of first, first + step, first + 2 step, ... that mines the block */
	static long smallestCounter(final long first, final int step)
	{
		long counter = first;
		while (!Blocks.isMined(withCounter(counter)))
		{
			counter += step;
		}
		return counter;
	}

	static BlockBody withCounter(final long counter)
	{
		return new BlockBody(UNMINED.chainIdentifier(), UNMINED.height(), UNMINED.previousHash(),
			UNMINED.beneficiary(), UNMINED.transactions(), UNMINED.timestamp(),
			UNMINED.difficulty(), PUN + " #" + counter);
	}

	@Test
	@DisplayName("mining tries 0, 1, 2 and on after the pun, so the block it finds carries the smallest counter that satisfies the difficulty")
	void mining_findsTheSmallestCounter()
	{
		assertEquals(withCounter(smallest), Blocks.mine(UNMINED, 10_000L).orElseThrow());
	}

	record Attempts(String name, long attempts, boolean found) {
		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<Attempts> attempts()
	{
		return Stream.of(new Attempts("no attempt finds nothing", 0L, false),
			new Attempts("one attempt short of the smallest counter finds nothing", smallest,
				false),
			new Attempts("as many attempts as reach the smallest counter find it", smallest + 1L,
				true));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("attempts")
	@DisplayName("the attempts are counted from 0")
	void theAttempts_areCountedFromZero(final Attempts attempts)
	{
		assertEquals(attempts.found(), Blocks.mine(UNMINED, attempts.attempts()).isPresent());
	}
}
