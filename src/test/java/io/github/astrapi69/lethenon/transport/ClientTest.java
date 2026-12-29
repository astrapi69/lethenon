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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.astrapi69.lethenon.Bytes;

/**
 * The connection a command opens to a node ({@link Handover}, {@link Bootstrap}): it gives up on a
 * node that never says HELLO, and it closes its socket whichever way it ends
 */
class ClientTest
{

	/** How long the far end waits to see the connection closed */
	private static final int CLOSED_WITHIN_MILLIS = 5_000;

	private final Hello hello = Hello.of(testGenesis(Bytes.of(new byte[] { 1 })));

	@Test
	@DisplayName("a node that never says HELLO is given up after the handshake time, and the connection is closed")
	void aNodeThatNeverSaysHello_isGivenUp_andTheConnectionClosed() throws Exception
	{
		try (ServerSocket server = new ServerSocket(0))
		{
			CompletableFuture<Socket> accepted = acceptOn(server, false);
			long started = System.nanoTime();

			assertTimeoutPreemptively(Duration.ofMillis(Node.HANDSHAKE_MILLIS + 5_000L),
				() -> assertThrows(SocketTimeoutException.class, () -> Client
					.open(new PeerAddress("127.0.0.1", server.getLocalPort()), Outbound.DIRECT)));

			long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
			assertTrue(waited >= Node.HANDSHAKE_MILLIS - 100L, "given up after " + waited
				+ " ms, and the handshake time is " + Node.HANDSHAKE_MILLIS + " ms");
			try (Socket far = accepted.get(5, TimeUnit.SECONDS))
			{
				assertClosed(far);
			}
		}
	}

	@Test
	@DisplayName("a client that is closed closes its connection")
	void aClosedClient_closesItsConnection() throws Exception
	{
		try (ServerSocket server = new ServerSocket(0))
		{
			CompletableFuture<Socket> accepted = acceptOn(server, true);
			try (Client client = Client.open(new PeerAddress("127.0.0.1", server.getLocalPort()),
				Outbound.DIRECT))
			{
				assertEquals(hello, client.theirs());
			}
			try (Socket far = accepted.get(5, TimeUnit.SECONDS))
			{
				assertClosed(far);
			}
		}
	}

	/**
	 * Accepts one connection on another thread, since a client reads the HELLO before it returns,
	 * and says this test's HELLO on it when asked to
	 */
	private CompletableFuture<Socket> acceptOn(final ServerSocket server, final boolean sayHello)
	{
		return CompletableFuture.supplyAsync(() -> {
			try
			{
				Socket socket = server.accept();
				if (sayHello)
				{
					DataOutputStream out = new DataOutputStream(socket.getOutputStream());
					Frames.write(out, new Frame(MessageType.HELLO, hello.encode()));
					out.flush();
				}
				return socket;
			}
			catch (IOException failed)
			{
				throw new IllegalStateException(failed);
			}
		});
	}

	/**
	 * The far end reads the end of the stream within {@link #CLOSED_WITHIN_MILLIS}: the client
	 * closed its socket
	 */
	private static void assertClosed(final Socket far) throws IOException
	{
		far.setSoTimeout(CLOSED_WITHIN_MILLIS);
		assertEquals(-1, far.getInputStream().read(), "the client closed the connection");
	}
}
