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

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * lethenon's main in a JVM of its own: the JVM ends with the exit code of the command, which is
 * what a shell and a service manager read. The other tests drive
 * {@link LethenonCli#execute(String...)}, which main calls, because main ends the JVM it runs in
 */
@Timeout(120)
class LethenonCliMainTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', textBlock = """
		a wallet created ends the JVM with 0 | a password | 0 | wallet create --wallet {wallet}
		a refused command ends it with 1     | nothing    | 1 | wallet create --wallet {wallet}
		a usage error ends it with 2         | nothing    | 2 | genesis --testnet
		""")
	@DisplayName("main ends the JVM with the exit code of the command")
	void main_endsTheJvmWithTheCommandsExitCode(final String caseName, final String stdin,
		final int exitCode, final String arguments) throws Exception
	{
		List<String> command = new ArrayList<>(List.of(javaCommand(), "-cp",
			System.getProperty("java.class.path"), LethenonCli.class.getName()));
		for (String argument : arguments.split(" "))
		{
			command.add(argument.replace("{wallet}", directory.resolve("w.wallet").toString()));
		}
		Path stderr = directory.resolve("stderr.txt");
		Process main = new ProcessBuilder(command)
			.redirectOutput(directory.resolve("stdout.txt").toFile()).redirectError(stderr.toFile())
			.start();
		try
		{
			try (OutputStream input = main.getOutputStream())
			{
				if ("a password".equals(stdin))
				{
					input.write((aPassword() + "\n").getBytes(StandardCharsets.UTF_8));
				}
			}
			assertTrue(main.waitFor(60, TimeUnit.SECONDS), caseName + ": the JVM ends");
		}
		finally
		{
			main.destroyForcibly();
		}

		assertEquals(exitCode, main.exitValue(), Files.readString(stderr, StandardCharsets.UTF_8));
	}

	private static String javaCommand()
	{
		return Path.of(System.getProperty("java.home"), "bin", "java").toString();
	}
}
