package io.github.astrapi69.lethenon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.astrapi69.lethenon.cli.LethenonCli;
import picocli.CommandLine;

/**
 * Holds the README to what goes stale in it unnoticed: the version it tells a reader to use, which
 * still was 0.8.1 six weeks after 0.9.0 was published, the commands it shows, and the mutation
 * score of its badge. The version comes from the CHANGELOG, whose newest heading without
 * "(unreleased)" is the newest release, also on the pull request that makes it.
 */
class ReadmeTest
{

	private static final Pattern RELEASED = Pattern.compile("(?m)^Version (\\d+(?:\\.\\d+)+)$");

	@ParameterizedTest(name = "{0}")
	@DisplayName("Every place that names the latest release names the newest one of the CHANGELOG")
	@CsvSource(delimiter = '|', textBlock = """
		the README's section Status    | README.md       | The latest release is (\\d+(?:\\.\\d+)+)\\.
		the README's line for Gradle   | README.md       | "io\\.github\\.astrapi69:lethenon:([^"]+)"
		the README's lines for Maven   | README.md       | <artifactId>lethenon</artifactId>\\s*<version>([^<]+)</version>
		the download for the test network | docs/testnet.md | (?m)^VERSION=(\\S+)$
		""")
	void everyPlace_namesTheNewestRelease(final String place, final String file,
		final String version) throws IOException
	{
		String newest = firstOf(RELEASED, "CHANGELOG.md");

		assertEquals(newest, firstOf(Pattern.compile(version), file), place);
	}

	@Test
	@DisplayName("The README shows every command in use")
	void theReadme_showsEveryCommand() throws IOException
	{
		Set<String> commands = new TreeSet<>(
			new CommandLine(new LethenonCli()).getSubcommands().keySet());
		assertTrue(commands.contains("wallet"), "the commands of the command line: " + commands);
		String readme = Files.readString(Path.of("README.md"));

		List<String> missing = commands.stream()
			.filter(command -> !readme.contains("\nlethenon " + command + " ")).toList();

		assertEquals(List.of(), missing);
	}

	@Test
	@DisplayName("The README's badge names the mutation score the exceptions page measured, rounded")
	void theBadge_namesTheMeasuredMutationScore() throws IOException
	{
		String measured = firstOf(Pattern.compile("\\| Mutation score \\| (\\d+\\.\\d) %"),
			"docs/COVERAGE_EXCEPTIONS.md");

		assertEquals(String.valueOf(Math.round(Double.parseDouble(measured))),
			firstOf(Pattern.compile("badge/mutation%20score-(\\d+)%25"), "README.md"));
	}

	private static String firstOf(final Pattern pattern, final String file) throws IOException
	{
		return pattern.matcher(Files.readString(Path.of(file))).results().findFirst()
			.map((final MatchResult match) -> match.group(1))
			.orElseThrow(() -> new AssertionError("nothing in " + file + " matches " + pattern));
	}
}
