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

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.lethenon.Bytes;

/**
 * How a peer is named in a reason: by the address it listens on where that is known, which for a
 * peer reached through a proxy is its own and not the proxy's, otherwise by the remote end of the
 * socket
 */
class PeerTest
{

	/** What the node knows of where the peer listens, and why the case is here */
	record Known(String why, Optional<PeerAddress> listening) {
		@Override
		public String toString()
		{
			return why;
		}
	}

	static Stream<Known> listening()
	{
		return Stream.of(
			new Known("a peer whose listening address is known is named by it",
				Optional.of(new PeerAddress("198.51.100.7", 18480))),
			new Known("a peer that listens nowhere is named by the remote end of its socket",
				Optional.empty()));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("listening")
	void aReason_namesThePeer(final Known known) throws IOException
	{
		List<String> reasons = new CopyOnWriteArrayList<>();
		try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
			Socket ours = new Socket(InetAddress.getLoopbackAddress(), server.getLocalPort());
			Socket theirs = server.accept())
		{
			String name = known.listening().map(PeerAddress::toString)
				.orElse(String.valueOf(ours.getRemoteSocketAddress()));
			Peer peer = new Peer(ours, new DataInputStream(ours.getInputStream()),
				new DataOutputStream(ours.getOutputStream()),
				Hello.of(testGenesis(Bytes.of(new byte[] { 1 }))), Node.ANSWER_MILLIS, reasons::add,
				known.listening());

			for (int index = 0; index <= Peer.QUEUE_LIMIT; index++)
			{
				peer.send(new Frame(MessageType.GET_CHAIN, new byte[0]));
			}

			assertEquals(List.of(name + " was disconnected: " + Peer.QUEUE_LIMIT
				+ " frames waited for it, and it does not read them"), reasons);
		}
	}
}
