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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The parts of {@link SqliteNativeLibrary} that do not depend on the JVM they run in: where the
 * cache is, how the library is put there, and how a lethenon waits for the one that claimed it.
 * What does depend on it, the claim and the properties sqlite-jdbc reads, is tested in JVMs of
 * their own by {@link NativeLibraryInClassLoadersTest} (#241). The waits here read a property of
 * their own, never {@link SqliteNativeLibrary#PREPARED_PROPERTY}
 */
class SqliteNativeLibraryTest
{

	/** A wait long enough that a test returning before it did not wait for it */
	private static final Duration LONG_WAIT = Duration.ofSeconds(10);

	/** A wait a test waits through */
	private static final Duration SHORT_WAIT = Duration.ofMillis(500);

	/** Some bytes for a library */
	private static final byte[] LIBRARY = { 1, 2, 3, 4, 5, 6, 7, 8 };

	@TempDir
	Path directory;

	@ParameterizedTest(name = "{argumentSetName}")
	@MethodSource("cacheHomes")
	@DisplayName("the cache is XDG_CACHE_HOME when it names an absolute path, else .cache in the home directory")
	void theCache_isXdgCacheHomeWhenAbsolute_elseInTheHomeDirectory(final String xdgCacheHome,
		final String expected)
	{
		Path home = directory.resolve("home");

		assertEquals(expected.isEmpty() ? home.resolve(".cache") : Path.of(expected),
			SqliteNativeLibrary.cacheHome(xdgCacheHome, home.toString()));
	}

	/** XDG_CACHE_HOME as the environment may hold it, and the cache it gives; "" for the home's */
	static Stream<Arguments> cacheHomes()
	{
		String absolute = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath()
			.resolve("xdg-cache").toString();
		return Stream.of(Arguments.argumentSet("an absolute path", absolute, absolute),
			Arguments.argumentSet("not set", null, ""), Arguments.argumentSet("empty", "", ""),
			Arguments.argumentSet("blank", "  ", ""),
			Arguments.argumentSet("a relative path", "cache", ""));
	}

	@Test
	@DisplayName("a library not yet in the cache is written there, its directory created, and nothing else is left")
	void aLibraryNotYetThere_isWritten_andNothingElseIsLeft() throws IOException
	{
		Path target = directory.resolve("native").resolve("linux").resolve("libsqlitejdbc.so");

		SqliteNativeLibrary.placed(LIBRARY, target);

		assertArrayEquals(LIBRARY, Files.readAllBytes(target));
		try (Stream<Path> files = Files.list(target.getParent()))
		{
			assertEquals(List.of(target), files.toList(), "no temporary file is left");
		}
	}

	@Test
	@DisplayName("a library already in the cache with the same bytes is kept as it is")
	void aLibraryWithTheSameBytes_isKeptAsItIs() throws IOException
	{
		Path target = directory.resolve("libsqlitejdbc.so");
		Files.write(target, LIBRARY);
		FileTime longAgo = FileTime.fromMillis(86_400_000L);
		Files.setLastModifiedTime(target, longAgo);

		SqliteNativeLibrary.placed(LIBRARY.clone(), target);

		assertEquals(longAgo, Files.getLastModifiedTime(target), "the file was not written again");
		assertArrayEquals(LIBRARY, Files.readAllBytes(target));
	}

	@ParameterizedTest(name = "{argumentSetName}")
	@MethodSource("otherLibraries")
	@DisplayName("a file in the cache that is not the library is replaced by it")
	void aFileThatIsNotTheLibrary_isReplaced(final byte[] there) throws IOException
	{
		Path target = directory.resolve("libsqlitejdbc.so");
		Files.write(target, there);

		SqliteNativeLibrary.placed(LIBRARY, target);

		assertArrayEquals(LIBRARY, Files.readAllBytes(target));
	}

	/** What may be in the cache in the library's place */
	static Stream<Arguments> otherLibraries()
	{
		return Stream.of(
			Arguments.argumentSet("other bytes of the same length",
				(Object)new byte[] { 1, 2, 3, 4, 5, 6, 7, 9 }),
			Arguments.argumentSet("the library cut short", (Object)new byte[] { 1, 2, 3, 4 }),
			Arguments.argumentSet("an empty file", (Object)new byte[0]));
	}

	@Test
	@DisplayName("a lethenon whose claimant is done goes on at once")
	void aClaimantThatIsDone_isNotWaitedFor()
	{
		String done = ownProperty();
		System.setProperty(done, "done");
		try
		{
			long start = System.nanoTime();
			SqliteNativeLibrary.awaitTheClaimant(done, LONG_WAIT);

			assertTrue(elapsed(start).toMillis() < 1_000, "it went on at once");
		}
		finally
		{
			System.clearProperty(done);
		}
	}

	@Test
	@DisplayName("a lethenon waits until its claimant is done, and not longer")
	void aLethenon_waitsUntilItsClaimantIsDone() throws InterruptedException
	{
		String done = ownProperty();
		Thread claimant = Thread.ofPlatform().start(() -> {
			try
			{
				Thread.sleep(200);
			}
			catch (InterruptedException stopped)
			{
				Thread.currentThread().interrupt();
				return;
			}
			System.setProperty(done, "done");
		});
		try
		{
			long start = System.nanoTime();
			SqliteNativeLibrary.awaitTheClaimant(done, LONG_WAIT);
			Duration waited = elapsed(start);

			assertTrue(waited.toMillis() >= 200, () -> "it waited for the claimant: " + waited);
			assertTrue(waited.compareTo(LONG_WAIT.dividedBy(2)) < 0,
				() -> "it went on once the claimant was done: " + waited);
		}
		finally
		{
			claimant.join();
			System.clearProperty(done);
		}
	}

	@Test
	@DisplayName("a lethenon whose claimant never finishes waits the whole time, and sleeps meanwhile instead of spinning")
	void aClaimantThatNeverFinishes_isWaitedForTheWholeTime_withoutSpinning()
	{
		ThreadMXBean threads = ManagementFactory.getThreadMXBean();
		assertTrue(threads.isCurrentThreadCpuTimeSupported(),
			"this JVM measures a thread's CPU time");
		String done = ownProperty();

		long start = System.nanoTime();
		long cpuStart = threads.getCurrentThreadCpuTime();
		SqliteNativeLibrary.awaitTheClaimant(done, SHORT_WAIT);
		Duration cpu = Duration.ofNanos(threads.getCurrentThreadCpuTime() - cpuStart);
		Duration waited = elapsed(start);

		assertTrue(waited.compareTo(SHORT_WAIT) >= 0, () -> "it waited the whole time: " + waited);
		assertTrue(waited.compareTo(LONG_WAIT) < 0, () -> "and stopped then: " + waited);
		assertTrue(cpu.compareTo(waited.dividedBy(4)) < 0,
			() -> "it used " + cpu + " of CPU time in " + waited);
	}

	@Test
	@DisplayName("a lethenon on an interrupted thread goes on at once and keeps its interrupt")
	void anInterruptedLethenon_goesOnAtOnce_andKeepsItsInterrupt()
	{
		String done = ownProperty();
		Thread.currentThread().interrupt();
		long start = System.nanoTime();
		try
		{
			SqliteNativeLibrary.awaitTheClaimant(done, LONG_WAIT);
		}
		finally
		{
			assertTrue(Thread.interrupted(), "the interrupt was kept");
		}

		assertTrue(elapsed(start).toMillis() < 1_000, "it went on at once");
	}

	/** A property of this test's own, so that the JVM's claim is never touched */
	private static String ownProperty()
	{
		return "lethenon.test.claimant." + UUID.randomUUID();
	}

	private static Duration elapsed(final long start)
	{
		return Duration.ofNanos(System.nanoTime() - start);
	}
}
