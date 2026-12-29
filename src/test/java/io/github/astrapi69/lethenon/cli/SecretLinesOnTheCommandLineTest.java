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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.astrapi69.lethenon.Wallet;
import io.github.astrapi69.lethenon.WalletFile;

/**
 * The secrets the wallet commands read from standard input and print to standard output: the 24
 * words and the passwords. A line ends at a line feed, a carriage return, both, or the end of the
 * input; what stands on it is taken as it stands, spaces included; a missing or blank line is
 * refused, naming what was expected, and no file is written
 */
class SecretLinesOnTheCommandLineTest extends AbstractCliTest
{

	@TempDir
	Path directory;

	private final Wallet original = Wallet.create();

	/**
	 * Standard input of {@code wallet restore}: the words, then the password
	 *
	 * @param name
	 *            what is typed differently
	 * @param beforeWords
	 *            what stands on the first line before the words
	 * @param afterWords
	 *            what stands after the words, the end of their line included
	 * @param aroundPassword
	 *            what stands before and after the password on its line, and is part of it
	 * @param afterPassword
	 *            what ends the password's line
	 */
	record Lines(String name, String beforeWords, String afterWords, String aroundPassword,
		String afterPassword) {

		@Override
		public String toString()
		{
			return name;
		}
	}

	/**
	 * Standard input that {@code wallet restore} refuses
	 *
	 * @param name
	 *            what is missing
	 * @param stdin
	 *            the words, to what standard input holds
	 * @param refusal
	 *            what standard error has to contain
	 */
	record Refused(String name, UnaryOperator<String> stdin, String refusal) {

		@Override
		public String toString()
		{
			return name;
		}
	}

	static Stream<Lines> lines()
	{
		return Stream.of(new Lines("a line feed after each line", "", "\n", "", "\n"),
			new Lines("a carriage return and a line feed after each line", "", "\r\n", "", "\r\n"),
			new Lines("a carriage return alone between the two lines", "", "\r", "", ""),
			new Lines("no line break after the password", "", "\n", "", ""),
			new Lines("the words indented, spaces and a tab after them", "  ", " \t\n", "", "\n"),
			new Lines("a password with spaces around it", "", "\n", "  ", "\n"));
	}

	static Stream<Refused> refused()
	{
		return Stream.of(
			new Refused("nothing on standard input", words -> "",
				"expected the 24 words on standard input"),
			new Refused("a blank first line", words -> " \t\na password\n",
				"expected the 24 words on standard input"),
			new Refused("the words without a password line", words -> words + "\n",
				"expected the new wallet's password on standard input"),
			new Refused("a blank password line", words -> words + "\n \n",
				"expected the new wallet's password on standard input"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("lines")
	@DisplayName("restore reads the words and the password whatever ends their lines")
	void restore_readsTheWordsAndThePassword_whateverEndsTheirLines(final Lines typed)
		throws Exception
	{
		String password = typed.aroundPassword() + aPassword() + typed.aroundPassword();
		Path restored = directory.resolve("restored.lethenon");
		String stdin = typed.beforeWords() + original.phrase() + typed.afterWords() + password
			+ typed.afterPassword();

		assertEquals(0, run(stdin, "wallet", "restore", "--wallet", restored.toString()), err);

		assertEquals(original.address(),
			WalletFile.read(restored, password.toCharArray()).address());
		assertTrue(out.contains("wallet restored to " + restored), out);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("refused")
	@DisplayName("restore refuses a missing or blank line, naming it, and writes no file")
	void restore_refusesAMissingOrBlankLine_andWritesNoFile(final Refused typed)
	{
		Path restored = directory.resolve("restored.lethenon");

		assertEquals(1, run(typed.stdin().apply(original.phrase()), "wallet", "restore", "--wallet",
			restored.toString()));

		assertTrue(err.contains(typed.refusal()), err);
		assertFalse(Files.exists(restored), "no file is written");
	}

	static Stream<Named<String>> refusedPasswordLines()
	{
		return Stream.of(Named.of("nothing on standard input", ""),
			Named.of("a blank password line", " \t\n"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("refusedPasswordLines")
	@DisplayName("create refuses a missing or blank password line, naming it, and writes no file")
	void create_refusesAMissingOrBlankPasswordLine_andWritesNoFile(final String stdin)
	{
		Path created = directory.resolve("created.lethenon");

		assertEquals(1, run(stdin, "wallet", "create", "--wallet", created.toString()), out);

		assertTrue(err.contains("expected the new wallet's password on standard input"), err);
		assertFalse(Files.exists(created), "no file is written");
	}

	@ParameterizedTest(name = "the password line ends with {0}")
	@ValueSource(strings = { "LF", "CRLF", "nothing" })
	@DisplayName("create prints the 24 words on one line, the words the file holds")
	void create_printsTheWordsOnOneLine_theWordsTheFileHolds(final String ending) throws Exception
	{
		String password = aPassword();
		Path created = directory.resolve("created.lethenon");
		String stdin = password + switch (ending)
		{
			case "LF" -> "\n";
			case "CRLF" -> "\r\n";
			default -> "";
		};

		assertEquals(0, run(stdin, "wallet", "create", "--wallet", created.toString()), err);

		assertTrue(out.contains("wallet written to " + created), out);
		List<String> printed = out.lines().toList();
		int before = printed
			.indexOf(printed.stream().filter(line -> line.startsWith("write these 24 words down"))
				.findFirst().orElseThrow());
		assertEquals(WalletFile.read(created, password.toCharArray()).phrase(),
			printed.get(before + 1));
	}
}
