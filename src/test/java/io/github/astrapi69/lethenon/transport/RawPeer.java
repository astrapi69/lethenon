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

import static io.github.astrapi69.lethenon.transport.Networks.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;

/**
 * A peer that speaks the protocol by hand, frame by frame, so that a test reads the very frame a
 * node sends next, or its disconnect, instead of what a second node makes of it
 */
final class RawPeer implements AutoCloseable
{

	private final Socket socket;

	private final DataInputStream in;

	private final DataOutputStream out;

	/**
	 * Connects to a node on this machine and shakes hands
	 *
	 * @param port
	 *            the node's listening port
	 * @param hello
	 *            what this peer says it is
	 */
	RawPeer(final int port, final Hello hello) throws IOException
	{
		socket = new Socket("127.0.0.1", port);
		socket.setSoTimeout(10_000);
		in = new DataInputStream(socket.getInputStream());
		out = new DataOutputStream(socket.getOutputStream());
		send(MessageType.HELLO, hello.encode());
		expect(MessageType.HELLO);
	}

	void send(final MessageType type, final byte[] payload) throws IOException
	{
		Frames.write(out, new Frame(type, payload));
	}

	/** The next frame the node sends, whatever it is */
	Frame read() throws IOException
	{
		return Frames.read(in, Frames.MAXIMUM_FRAME);
	}

	/** The next frame the node sends, which has to be of the given type */
	Frame expect(final MessageType type) throws IOException
	{
		Frame frame = read();
		assertEquals(type, frame.type());
		return frame;
	}

	/**
	 * The node closes the connection without sending another frame, and records a reason that
	 * contains the given text
	 */
	void expectDisconnect(final Node node, final String reason) throws IOException
	{
		try
		{
			Frame frame = read();
			fail("the node sent " + frame.type() + " instead of disconnecting");
		}
		catch (EOFException closed)
		{
			await("a refusal that says '" + reason + "', among " + node.refusals(),
				() -> node.refusals().stream().anyMatch(refusal -> refusal.contains(reason)));
		}
	}

	@Override
	public void close() throws IOException
	{
		socket.close();
	}
}
