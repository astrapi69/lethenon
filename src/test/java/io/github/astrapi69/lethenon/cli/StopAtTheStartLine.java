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

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Runs the command line in a JVM of its own, as {@link LethenonCli#main(String[])} does, and begins
 * the JVM's shutdown at the moment the node's start line is printed: the earliest instant at which
 * a person or a script that waits for that line can stop the node (#336). The line is written in
 * full first. The shutdown is begun from a thread of its own, as the JVM's signal handler begins it
 * for SIGTERM and Ctrl-C, and the node gets its next step only once the shutdown is under way, so a
 * node that is not ready for a stop by then is caught every time instead of once in many runs.
 */
final class StopAtTheStartLine
{

	/** The exit status SIGTERM gives a JVM: 128 plus the signal's number, 15 */
	static final int SIGTERM_STATUS = 143;

	private static final String START_LINE = "node on ";

	private StopAtTheStartLine()
	{
	}

	/**
	 * Starts the command line with standard output watched for the start line
	 *
	 * @param args
	 *            the command line, as {@link LethenonCli#main(String[])} takes it
	 */
	public static void main(final String[] args)
	{
		System.setOut(
			new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8)
			{
				@Override
				public void println(final String line)
				{
					super.println(line);
					if (line != null && line.startsWith(START_LINE))
					{
						beginTheShutdown();
					}
				}
			});
		LethenonCli.main(args);
	}

	private static void beginTheShutdown()
	{
		Thread.ofPlatform().name("stop-at-the-start-line").start(() -> System.exit(SIGTERM_STATUS));
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		while (!shutdownIsUnderWay())
		{
			if (System.nanoTime() - deadline > 0)
			{
				throw new IllegalStateException("the shutdown did not begin within 30 s");
			}
			Thread.onSpinWait();
		}
	}

	/**
	 * Whether the JVM has begun to run its shutdown hooks: from then on it neither takes a new one
	 * nor gives one back, which is the only sign of it that {@link Runtime} gives. The shutdown can
	 * begin between taking the probe and giving it back; the refusal to give it back says so as
	 * well, and the probe then runs as an empty hook.
	 */
	private static boolean shutdownIsUnderWay()
	{
		Thread probe = new Thread(() -> {
		});
		try
		{
			Runtime.getRuntime().addShutdownHook(probe);
			Runtime.getRuntime().removeShutdownHook(probe);
			return false;
		}
		catch (IllegalStateException underWay)
		{
			return true;
		}
	}
}
