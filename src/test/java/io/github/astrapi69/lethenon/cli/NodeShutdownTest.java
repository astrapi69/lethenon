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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A node stopped from outside - SIGTERM, or Ctrl-C in a terminal, which takes the same way out of
 * the JVM - prints its stop line and its refusals, as a stop through --for does (#129). The node
 * runs in a JVM of its own, because the signal ends the whole process.
 */
class NodeShutdownTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private int nobodyListens;

	private Path stdout;

	private Path stderr;

	@Test
	@DisplayName("a node stopped with SIGTERM prints its stop line and its refusals")
	void aNodeStoppedWithSigterm_printsItsStopLineAndRefusals() throws Exception
	{
		Process node = startANode(LethenonCli.class);
		try
		{
			awaitLine(stdout, "node on ", node);

			node.destroy();

			assertTrue(node.waitFor(30, TimeUnit.SECONDS), "the node ends after SIGTERM");
		}
		finally
		{
			node.destroyForcibly();
		}
		assertTheStopIsReported();
	}

	/**
	 * The line a caller waits for promises the stop report: the JVM begins its shutdown while that
	 * line is being printed, before the node takes its next step, and the node still reports. The
	 * window SIGTERM met there once in many runs (#336) is met here every time.
	 */
	@Test
	@DisplayName("a node stopped the moment its start line is out still prints its stop line and its refusals")
	void aNodeStoppedAtItsStartLine_stillPrintsItsStopLineAndRefusals() throws Exception
	{
		Process node = startANode(StopAtTheStartLine.class);
		try
		{
			assertTrue(node.waitFor(60, TimeUnit.SECONDS), "the node ends after its shutdown");
		}
		finally
		{
			node.destroyForcibly();
		}
		assertEquals(StopAtTheStartLine.SIGTERM_STATUS, node.exitValue(),
			"the shutdown begun at the start line ends the node");
		assertTheStopIsReported();
	}

	/**
	 * A node that stops by --for withdraws its stop hook before its JVM ends, so the JVM ends once
	 * the node is closed, not after the hook has waited {@link NodeCommand.Stop#REPORT_MILLIS} for
	 * a report given already. A second less than that wait is allowed from the stop line to the
	 * end.
	 */
	@Test
	@DisplayName("a node stopped by --for ends its JVM without the stop hook's wait")
	void aNodeStoppedByFor_endsItsJvmWithoutTheHooksWait() throws Exception
	{
		Process node = startANode(LethenonCli.class, "--for", "1");
		long stopLineSeen;
		try
		{
			stopLineSeen = awaitTheStopLine(node);
			assertTrue(node.waitFor(60, TimeUnit.SECONDS), "the node ends after --for");
		}
		finally
		{
			node.destroyForcibly();
		}
		long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - stopLineSeen);

		assertEquals(0, node.exitValue(), Files.readString(stderr, StandardCharsets.UTF_8));
		assertTrue(millis < NodeCommand.Stop.REPORT_MILLIS - 1_000L,
			"the JVM ended " + millis + " ms after the stop line");
		assertTheStopIsReported();
	}

	/**
	 * Mines a chain of one block on the test network and starts a node on it in a JVM of its own,
	 * listening on any free port and dialling one port nobody listens on, so that its stop report
	 * holds a refusal
	 *
	 * @param more
	 *            further options of the node
	 */
	private Process startANode(final Class<?> mainClass, final String... more) throws IOException
	{
		Path chain = directory.resolve("c.lethenon");
		String password = aPassword();
		String wallet = directory.resolve("w.wallet").toString();
		assertEquals(0, run(password, "wallet", "create", "--wallet", wallet), err);
		assertEquals(0,
			run(password, "mine", "--testnet", "--chain", chain.toString(), "--wallet", wallet),
			err);
		try (ServerSocket probe = new ServerSocket(0))
		{
			nobodyListens = probe.getLocalPort();
		}
		stdout = directory.resolve("stdout.txt");
		stderr = directory.resolve("stderr.txt");
		List<String> command = new ArrayList<>(
			List.of(javaCommand(), "-cp", System.getProperty("java.class.path"),
				mainClass.getName(), "node", "--chain", chain.toString(), "--listen", "0",
				"--no-discovery", "--peer", "127.0.0.1:" + nobodyListens));
		command.addAll(List.of(more));
		return new ProcessBuilder(command).redirectOutput(stdout.toFile())
			.redirectError(stderr.toFile()).start();
	}

	/**
	 * Waits until the stop line is in the node's standard output, looking every 20 ms
	 *
	 * @return System.nanoTime when it was seen
	 */
	private long awaitTheStopLine(final Process node) throws IOException, InterruptedException
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
		while (System.nanoTime() < deadline)
		{
			boolean ended = !node.isAlive();
			if (linesStartingWith(Files.readString(stdout, StandardCharsets.UTF_8),
				"stopped at height") > 0)
			{
				return System.nanoTime();
			}
			if (ended)
			{
				throw new AssertionError("the node ended without its stop line: exit "
					+ node.exitValue() + ", " + Files.readString(stderr, StandardCharsets.UTF_8));
			}
			Thread.sleep(20);
		}
		throw new AssertionError("no stop line within 60 s");
	}

	private void assertTheStopIsReported() throws IOException
	{
		String printed = Files.readString(stdout, StandardCharsets.UTF_8);
		String refused = Files.readString(stderr, StandardCharsets.UTF_8);
		assertTrue(printed.contains("stopped at height 0"), printed);
		assertTrue(refused.contains("127.0.0.1:" + nobodyListens + " was not connected"), refused);
		assertEquals(1, linesStartingWith(printed, "stopped at height"),
			"the stop line is printed once: " + printed);
	}

	private static String javaCommand()
	{
		return Path.of(System.getProperty("java.home"), "bin", "java").toString();
	}

	private static void awaitLine(final Path file, final String start, final Process process)
		throws IOException, InterruptedException
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
		while (System.nanoTime() < deadline)
		{
			if (linesStartingWith(Files.readString(file, StandardCharsets.UTF_8), start) > 0)
			{
				return;
			}
			if (!process.isAlive())
			{
				throw new AssertionError(
					"the node ended before it started: exit " + process.exitValue());
			}
			Thread.sleep(100);
		}
		throw new AssertionError("no line starting with '" + start + "' within 60 s");
	}

	private static long linesStartingWith(final String text, final String start) throws IOException
	{
		List<String> lines = new ArrayList<>();
		try (BufferedReader reader = new BufferedReader(new java.io.StringReader(text)))
		{
			String line;
			while ((line = reader.readLine()) != null)
			{
				lines.add(line);
			}
		}
		return lines.stream().filter(line -> line.startsWith(start)).count();
	}
}
