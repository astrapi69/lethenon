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

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * The node that serves a chain file, as it marks the file while it runs (#299, ADR 0006): where a
 * program on the same machine hands it a transfer, and which process it is.
 * <p>
 * A node that ends normally removes its mark; one that is killed or loses its power leaves it
 * behind. {@link #isRunning()} tells the two apart by the process: a process of that id that
 * started at that instant is the node, any other is not, so a process id the operating system has
 * given to another program since does not count.
 *
 * @param host
 *            where a program on this machine reaches the node: the address it listens on, or
 *            127.0.0.1 when it listens on every interface
 * @param port
 *            the port it listens on
 * @param process
 *            the id of its process
 * @param started
 *            when that process started, to the millisecond, as the operating system says; empty
 *            where it does not say
 */
public record ServingNode(String host, int port, long process, Optional<Instant> started) {

	/**
	 * Checks the mark
	 *
	 * @throws NullPointerException
	 *             for a missing host or start
	 * @throws IllegalArgumentException
	 *             for a port outside 1 to 65535 or a process id that is not positive
	 */
	public ServingNode {
		Objects.requireNonNull(host);
		Objects.requireNonNull(started);
		if (port < 1 || port > 65_535)
		{
			throw new IllegalArgumentException("a port is 1 to 65535, not " + port);
		}
		if (process < 1)
		{
			throw new IllegalArgumentException("a process id is positive, not " + process);
		}
	}

	/**
	 * The mark of a node that runs in this process
	 *
	 * @param host
	 *            where a program on this machine reaches it
	 * @param port
	 *            the port it listens on
	 * @return the mark
	 */
	public static ServingNode inThisProcess(final String host, final int port)
	{
		ProcessHandle self = ProcessHandle.current();
		return new ServingNode(host, port, self.pid(), startOf(self));
	}

	/**
	 * Whether the node still runs: a living process of this id that started at this instant
	 *
	 * @return false for a mark that a killed node left behind
	 */
	public boolean isRunning()
	{
		return ProcessHandle.of(process).filter(ProcessHandle::isAlive)
			.map(handle -> started.isEmpty() || started.equals(startOf(handle))).orElse(false);
	}

	/**
	 * The address a transfer is handed to
	 *
	 * @return host:port
	 */
	public String address()
	{
		return host + ":" + port;
	}

	private static Optional<Instant> startOf(final ProcessHandle process)
	{
		return process.info().startInstant()
			.map(instant -> Instant.ofEpochMilli(instant.toEpochMilli()));
	}
}
