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
package io.github.astrapi69.lethenon.cli;

import io.github.astrapi69.lethenon.ChainFile;

/**
 * The line a command prints when one of its writes has lifted the tables of a chain database to the
 * version this build writes: the moment after which lethenon 0.9.0, which reads and writes only
 * version 1, can no longer read the chain. So it is said when it happens, on standard output, as
 * the line of a migration is (#219)
 */
final class LiftLine
{

	private LiftLine()
	{
	}

	/**
	 * The line for a lift
	 *
	 * @param lift
	 *            what the write did
	 * @return one line, naming the chain, both versions and who can no longer read it
	 */
	static String of(final ChainFile.Lift lift)
	{
		return "lifted the tables of " + lift.chain() + " from version " + lift.from()
			+ " to version " + lift.to() + "; lethenon 0.9.0 and earlier can no longer read it";
	}
}
