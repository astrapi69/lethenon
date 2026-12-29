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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The mark of the node that serves a chain file (#299): whether its node still runs, told by the
 * process id and the instant that process started
 */
class ServingNodeTest
{

	private static final long THIS_PROCESS = ProcessHandle.current().pid();

	@Test
	@DisplayName("the mark of a node in this process names this process and its start, and its node runs")
	void aMarkOfThisProcess_runs()
	{
		ServingNode mark = ServingNode.inThisProcess("127.0.0.1", 18480);

		assertEquals(THIS_PROCESS, mark.process());
		assertEquals(ProcessHandle.current().info().startInstant()
			.map(instant -> Instant.ofEpochMilli(instant.toEpochMilli())), mark.started());
		assertEquals("127.0.0.1:18480", mark.address());
		assertTrue(mark.isRunning());
	}

	@Test
	@DisplayName("a mark with this process id and another start is a process that ended, whose id was given again")
	void aMarkWithAnotherStart_doesNotRun()
	{
		assertFalse(new ServingNode("127.0.0.1", 18480, THIS_PROCESS, Optional.of(Instant.EPOCH))
			.isRunning());
	}

	@Test
	@DisplayName("a mark without a start runs while a process of its id lives")
	void aMarkWithoutAStart_runsWhileItsProcessLives()
	{
		assertTrue(new ServingNode("127.0.0.1", 18480, THIS_PROCESS, Optional.empty()).isRunning());
	}

	@Test
	@DisplayName("a mark of a process that has ended does not run")
	void aMarkOfAnEndedProcess_doesNotRun() throws Exception
	{
		Process ended = new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(),
			"-version").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
				.start();
		ended.waitFor();
		long process = ended.pid();

		assertFalse(new ServingNode("127.0.0.1", 18480, process, Optional.empty()).isRunning());
	}

	/**
	 * A mark that cannot be one
	 *
	 * @param description
	 *            what is wrong with it
	 * @param port
	 *            its port
	 * @param process
	 *            its process id
	 */
	record InvalidMark(String description, int port, long process) {

		@Override
		public String toString()
		{
			return description;
		}
	}

	static Stream<InvalidMark> invalidMarks()
	{
		return Stream.of(new InvalidMark("port 0", 0, 1L),
			new InvalidMark("port 65536", 65_536, 1L), new InvalidMark("process 0", 1, 0L),
			new InvalidMark("a negative process", 1, -1L));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidMarks")
	@DisplayName("a mark with a port outside 1 to 65535 or a process id that is not positive is refused")
	void anInvalidMark_isRefused(final InvalidMark invalid)
	{
		assertThrows(IllegalArgumentException.class, () -> new ServingNode("127.0.0.1",
			invalid.port(), invalid.process(), Optional.empty()));
	}

	@Test
	@DisplayName("the edges of the port range and process 1 make a mark")
	void theEdgesOfTheRanges_makeAMark()
	{
		assertEquals(1, new ServingNode("127.0.0.1", 1, 1L, Optional.empty()).port());
		assertEquals(65_535, new ServingNode("127.0.0.1", 65_535, 1L, Optional.empty()).port());
	}
}
