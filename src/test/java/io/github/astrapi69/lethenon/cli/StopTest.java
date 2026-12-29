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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * How a running node learns that it is to stop from outside (#129, #336): a shutdown hook that ends
 * the node's wait and then waits for the stop report. The JVM runs a shutdown hook only when it
 * ends, so the hook's work runs here on a thread of the test's own; NodeShutdownTest stops a node
 * in a JVM of its own
 */
@Timeout(60)
class StopTest
{

	@Test
	@DisplayName("onShutdown registers the hook, and the report withdraws it")
	void theHook_isRegistered_andWithdrawnByTheReport()
	{
		NodeCommand.Stop registered = NodeCommand.Stop.onShutdown();
		try
		{
			assertTrue(Runtime.getRuntime().removeShutdownHook(registered.hook),
				"onShutdown registers the hook");
		}
		finally
		{
			registered.reported();
		}

		NodeCommand.Stop reported = NodeCommand.Stop.onShutdown();
		reported.reported();

		assertFalse(Runtime.getRuntime().removeShutdownHook(reported.hook),
			"the report withdraws it");
	}

	@Test
	@DisplayName("a wait with a limit ends at the limit without a stop, and at the stop with one")
	void aWaitWithALimit_endsAtTheLimitOrAtTheStop() throws Exception
	{
		NodeCommand.Stop stop = NodeCommand.Stop.onShutdown();
		Thread hook = null;
		try
		{
			assertFalse(stop.await(50), "no stop within the limit");

			hook = Thread.ofPlatform().start(stop::stopAndWaitForTheReport);

			assertTrue(stop.await(10_000), "the hook ends the wait before the limit");
		}
		finally
		{
			stop.reported();
			joinIfStarted(hook);
		}
	}

	/**
	 * 0 is the wait NodeCommand.millisUntil gives when there is neither --for nor a status line
	 * due, and the node then waits for nothing but a stop
	 */
	@Test
	@DisplayName("a wait of 0 has no limit: it lasts until the stop")
	void aWaitOfZero_lastsUntilTheStop() throws Exception
	{
		NodeCommand.Stop stop = NodeCommand.Stop.onShutdown();
		FutureTask<Boolean> waiting = new FutureTask<>(() -> stop.await(0));
		Thread waiter = Thread.ofPlatform().start(waiting);
		Thread hook = null;
		try
		{
			assertThrows(TimeoutException.class, () -> waiting.get(500, TimeUnit.MILLISECONDS),
				"0 is no limit, not no wait");

			hook = Thread.ofPlatform().start(stop::stopAndWaitForTheReport);

			assertTrue(waiting.get(10, TimeUnit.SECONDS), "the stop ends it");
		}
		finally
		{
			stop.reported();
			waiter.interrupt();
			waiter.join(Duration.ofSeconds(10));
			joinIfStarted(hook);
		}
	}

	@Test
	@DisplayName("the report ends the hook's wait at once, not after the longest wait")
	void theReport_endsTheHooksWaitAtOnce() throws Exception
	{
		NodeCommand.Stop stop = NodeCommand.Stop.onShutdown();
		Thread hook = Thread.ofPlatform().start(stop::stopAndWaitForTheReport);
		try
		{
			assertTrue(stop.await(10_000), "the hook has ended the wait");

			stop.reported();
			hook.join(Duration.ofSeconds(2));

			assertFalse(hook.isAlive(), "the hook waits " + NodeCommand.Stop.REPORT_MILLIS
				+ " ms only when no report comes");
		}
		finally
		{
			stop.reported();
			joinIfStarted(hook);
		}
	}

	@Test
	@DisplayName("a hook interrupted while it waits for the report ends and keeps the interrupt")
	void anInterruptedHook_endsAndKeepsTheInterrupt() throws Exception
	{
		NodeCommand.Stop stop = NodeCommand.Stop.onShutdown();
		AtomicBoolean interruptKept = new AtomicBoolean();
		Thread hook = Thread.ofPlatform().start(() -> {
			stop.stopAndWaitForTheReport();
			interruptKept.set(Thread.currentThread().isInterrupted());
		});
		try
		{
			assertTrue(stop.await(10_000), "the hook has ended the wait");

			hook.interrupt();
			hook.join(Duration.ofSeconds(2));

			assertFalse(hook.isAlive(), "the interrupt ends the hook's wait");
			assertTrue(interruptKept.get(), "and keeps the interrupt it caught");
		}
		finally
		{
			stop.reported();
			joinIfStarted(hook);
		}
	}

	private static void joinIfStarted(final Thread thread) throws InterruptedException
	{
		if (thread != null)
		{
			thread.join(Duration.ofSeconds(10));
		}
	}
}
