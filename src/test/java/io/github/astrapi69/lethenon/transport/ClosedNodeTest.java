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

import static io.github.astrapi69.lethenon.transport.Networks.testGenesis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.sun.management.HotSpotDiagnosticMXBean;

import io.github.astrapi69.lethenon.BlockBody;
import io.github.astrapi69.lethenon.Bytes;
import jdk.management.VirtualThreadSchedulerMXBean;

/**
 * What a node's ports do once {@link Node#close()} has returned (#325). A listener whose accept
 * runs on a virtual thread is not closed when ServerSocket.close() returns: the JDK finishes the
 * close on the accepting thread, and until that thread has run, the port completes handshakes into
 * its backlog and resets them afterwards. A dial right after close() then reads "Connection reset"
 * instead of being refused, which is how FailedDialTest failed under load: the ports of the nodes
 * it closed took the newcomer's dials
 */
class ClosedNodeTest
{

	private static final int DIALS = 40;

	private static final int CLOSES = 10;

	private static final long PARKED_WITHIN_MILLIS = 20_000L;

	/** Long for a close() that does not wait, and well below the five seconds close() waits */
	private static final long RETURNS_WITHIN_MILLIS = 1_000L;

	/**
	 * An accepting thread of a node that is blocked in accept(), as the JSON thread dump shows it:
	 * a stack with the JDK's accept above Node.accept or Node.acceptAnonymously
	 */
	private static final Pattern PARKED_IN_ACCEPT = Pattern
		.compile("\"stack\"\\s*:\\s*\\[[^\\]]*NioSocketImpl\\.accept[^\\]]*"
			+ "transport\\.Node\\.accept(?:Anonymously)?\\(");

	private static final PeerAddress ONION = PeerAddress
		.parse("cccccccccccccccccccccccccccccccccccccccccccccccccccccccc.onion:18484");

	private final List<BlockBody> genesis = testGenesis(Bytes.of(new byte[] { 1 }));

	/** A listener of a node: it starts listening, and says on which port */
	interface Listener
	{
		int listen(Node node) throws IOException;
	}

	/** The node's two listeners, by name */
	record Port(String name, Listener listener) {
		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<Port> ports()
	{
		return Stream.of(new Port("the clearnet port", node -> node.listen(0)),
			new Port("the onion service's port",
				node -> node.anonymityZone(Outbound.through(new PeerAddress("127.0.0.1", 1)), 2)
					.listenAnonymously(ONION, 0, 16)));
	}

	/**
	 * Of {@value #DIALS} nodes closed one after the other, no dial right after close() reaches the
	 * port: close() waits until the accepting threads have ended. Before, at least one did; on
	 * develop ed2ac66, 139 of 200 without load and 64 of 200 with every core busy. The accepting
	 * thread is blocked in accept() when close() starts, which the test waits for in a thread dump
	 * and no longer for a few milliseconds: a thread that had not reached accept() yet leaves
	 * nothing for ServerSocket.close() to finish on it, and a run of the mutation test in which
	 * that happened for every node did not see the missing wait (#384)
	 */
	@ParameterizedTest(name = "{0} refuses a dial right after the node closed")
	@MethodSource("ports")
	void aPortRefusesADial_rightAfterTheNodeClosed(final Port port, @TempDir final Path dumps)
		throws IOException, InterruptedException
	{
		int taken = 0;
		for (int dial = 0; dial < DIALS; dial++)
		{
			Node node = Node.on(genesis);
			int listening = port.listener().listen(node);
			awaitAcceptBlocked(dumps.resolve("dump-" + dial + ".json"));
			node.close();
			if (taken(listening))
			{
				taken++;
			}
		}
		assertEquals(0, taken, "dials of " + DIALS + " taken right after close()");
	}

	/**
	 * close() does not return while an accepting thread still has to end, whatever the scheduler
	 * does: the test holds every carrier thread of the virtual threads, so the accepting thread
	 * cannot end before the test lets go of them. The dial of the test above only sees a missing
	 * wait when it comes before the accepting thread has ended, and a run of the mutation test in
	 * which no dial did saw nothing (#384)
	 */
	@ParameterizedTest(name = "closing {0} waits for its accepting thread")
	@MethodSource("ports")
	void closeDoesNotReturn_whileAnAcceptingThreadCannotEnd(final Port port,
		@TempDir final Path dumps) throws IOException, InterruptedException
	{
		Node node = Node.on(genesis);
		int listening = port.listener().listen(node);
		awaitAcceptBlocked(dumps.resolve("dump.json"));
		AtomicBoolean released = new AtomicBoolean();
		Thread closing = Thread.ofPlatform().unstarted(node::close);
		boolean returned;
		try
		{
			holdEveryCarrier(released);
			closing.start();
			returned = closing.join(Duration.ofMillis(RETURNS_WITHIN_MILLIS));
		}
		finally
		{
			released.set(true);
		}
		closing.join();
		assertFalse(returned, "close() returned before the accepting thread had ended");
		assertFalse(taken(listening), "a dial was taken after close()");
		assertEquals(List.of(), node.refusals());
	}

	/**
	 * A listener closes within the time close() gives it, so an ordinary close records nothing: the
	 * refusal that a listener was still accepting is for one that has not ended after
	 * {@code LISTENER_CLOSE_MILLIS}, not for one that has not ended yet when close() starts waiting
	 */
	@ParameterizedTest(name = "{0} closes without a refusal")
	@MethodSource("ports")
	void aPortThatCloses_leavesNoRefusal(final Port port) throws IOException, InterruptedException
	{
		for (int closing = 0; closing < CLOSES; closing++)
		{
			Node node = Node.on(genesis);
			port.listener().listen(node);
			// the accepting thread reaches accept(), as a node's that has been running has
			Thread.sleep(5);
			node.close();
			assertEquals(List.of(), node.refusals(), "close " + closing);
		}
	}

	/**
	 * A caller interrupted while close() waits for the listeners keeps its interrupt: close() stops
	 * waiting and returns, and the caller still sees that it was interrupted
	 */
	@ParameterizedTest(name = "a caller interrupted while {0} closes keeps its interrupt")
	@MethodSource("ports")
	void aCallerInterruptedWhileClosing_keepsItsInterrupt(final Port port)
		throws IOException, InterruptedException
	{
		for (int closing = 0; closing < CLOSES; closing++)
		{
			Node node = Node.on(genesis);
			port.listener().listen(node);
			Thread.sleep(5);
			try
			{
				Thread.currentThread().interrupt();
				node.close();
			}
			finally
			{
				assertTrue(Thread.interrupted(), "interrupted after close " + closing);
			}
		}
	}

	/**
	 * Waits until a thread of this JVM is blocked in accept() on a node's listener, read from the
	 * thread dump in JSON format that HotSpotDiagnosticMXBean.dumpThreads writes (JDK 21 and later,
	 * module jdk.management), which lists virtual threads with their stacks, unlike
	 * Thread.getAllStackTraces()
	 */
	private static void awaitAcceptBlocked(final Path dump) throws IOException, InterruptedException
	{
		HotSpotDiagnosticMXBean diagnostics = ManagementFactory
			.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
		long deadline = System.nanoTime() + PARKED_WITHIN_MILLIS * 1_000_000L;
		do
		{
			Files.deleteIfExists(dump);
			diagnostics.dumpThreads(dump.toString(), HotSpotDiagnosticMXBean.ThreadDumpFormat.JSON);
			if (PARKED_IN_ACCEPT.matcher(Files.readString(dump)).find())
			{
				return;
			}
			Thread.sleep(2);
		}
		while (System.nanoTime() < deadline);
		throw new AssertionError(
			"no thread of a node blocked in accept() within " + PARKED_WITHIN_MILLIS + " ms");
	}

	/**
	 * Occupies every carrier thread of the virtual threads until {@code released} is set: a virtual
	 * thread is not preempted, so one that spins keeps its carrier, and no other virtual thread
	 * runs
	 */
	private static void holdEveryCarrier(final AtomicBoolean released) throws InterruptedException
	{
		int carriers = ManagementFactory.getPlatformMXBean(VirtualThreadSchedulerMXBean.class)
			.getParallelism();
		CountDownLatch held = new CountDownLatch(carriers);
		for (int carrier = 0; carrier < carriers; carrier++)
		{
			Thread.ofVirtual().start(() -> {
				held.countDown();
				while (!released.get())
				{
					Thread.onSpinWait();
				}
			});
		}
		assertTrue(held.await(PARKED_WITHIN_MILLIS, TimeUnit.MILLISECONDS),
			"held " + (carriers - held.getCount()) + " of " + carriers + " carrier threads");
	}

	/**
	 * Whether the loopback port took a dial's handshake. A port that no longer listens refuses it
	 * ("Connection refused"). One that took it and reset it before connect() returned fails the
	 * connect with "Connection reset by peer": a reset of an established connection, which only a
	 * taken handshake has
	 */
	private static boolean taken(final int port) throws IOException
	{
		try (Socket dial = new Socket())
		{
			dial.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2_000);
			return true;
		}
		catch (ConnectException refused)
		{
			return false;
		}
		catch (SocketException reset)
		{
			return true;
		}
	}
}
