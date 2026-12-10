# Coverage and mutation exceptions

Every mutation the tests do not detect, survived or without coverage, with the reason it stays: one entry per
mutant, with its class, line and reason, as in mystic-crypt (decided by the maintainer on 2026-12-09, #327). A
mutant that is a gap gets a test, not an entry; an entry is for a mutant that is equivalent or cannot be reached,
and it says what was tried.

The list of mutants comes from the job `floor` of `.github/workflows/mutation.yml`, which prints each one that was
not detected, by part, class and line, in its log and its summary (#355). The parts are those of
`gradle/mutation-parts.json`. They are worked through one pull request each, the part with the fewest mutants not
detected first (#327, step 4); a part that has no section here is not worked through yet.

## root-Ca-Co

Measured in run [48528828850](https://github.com/astrapi69/lethenon/actions/runs/48528828850) on 849e6fc6: 89
mutations, 86 detected, 3 survived, 0 without coverage. Two of the three were gaps and have tests now:
`CanonicalEncodingTest.aBlockHeaderOfAnotherVersion_isRefused_insideAChainFileOfTheRightVersion`
for `CanonicalEncoding.readBlockHeader` (line 248, the removed call to `requireKnownVersion`) and
`ConsensusRulesTest.aLineWithARange_admitsOnlyInsideIt` for the lambda in `ConsensusRules.admits` (line 293,
`true` returned for every height). One stays:

- `ConsensusRules.requireAdmitted`, line 321, `ConditionalsBoundaryMutator`: `height < line.get().fromHeight()`
  becomes `height <= line.get().fromHeight()`. Equivalent. Line 321 is reached only when the chain has a line for
  the scheme and that line does not admit the height (line 311). `SchemeActivation` refuses a line whose end is not
  after its start (line 67), and its `admits` is `height >= fromHeight` and, where the line ends,
  `height < untilHeight` (line 120), so every line admits its own `fromHeight`. A height equal to `fromHeight`
  returns at line 311, and the two comparisons differ at no height that reaches line 321. Tried: a block at
  exactly `fromHeight` is admitted before the comparison runs, and a line that does not admit its own start cannot
  be built.

## root-Chain

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 234
mutations, 213 detected, 17 survived, 4 without coverage. Ten of the 21 were gaps and have tests now:

- `ChainIdentifierTest.theReason_namesWhichOfTheTwoChainsTookThePlace` for the lambda in `Chain.retiredBecause`
  (line 80, the condition that picks "main" or "test" negated).
- `ChainFileTest.aDatabaseTheIntegrityCheckFindsFaultWith_isRefused_thoughEveryBlockVerifies` for
  `ChainDatabase.blocks` (line 156, the call to `requireIntegrity` removed): the header counts one free page where
  there is none, which SQLite's integrity check reports and every block still verifies.
- `ChainFileTest.aFileThatOnlyStartsAsADatabase_isRefused_andNothingKeepsItOpen` for `ChainDatabase.open` (line
  463, the close of a connection whose settings were refused removed): the descriptor stayed open on the file.
- `ChainFileTest.aWrite_replacesOnlyTheBlocksAboveTheOnesHeldAlready` for `ChainDatabase.heldAlready` (line 666,
  `height >= 0` becoming `height > 0`; line 668, `setLong` removed; line 671, `stored.next()` negated; line 674, 0
  returned) and `ChainDatabase.storedCount` (line 688, 0 returned). Each of the five deletes and inserts again
  blocks the database holds already, which leaves the same content and was therefore not seen; a trigger the test
  puts on the table records the heights deleted.
- `ChainFileTest.aMigratedDatabaseWithAnotherBlockOfTheSameHeight_isRefused_andNothingIsRenamed` for
  `ChainMigration.requireTheSame` (line 171, the loop over the blocks negated): until now only a database of
  another length reached the comparison, which the count before the loop refuses.
- `ChainExportTest.anExportWhoseChainFileCannotBeWritten_removesThePendingFileItWrote` for `ChainExport.to` (line
  124, the condition negated, and with it the first test that reaches the lines after a failed write).

Eleven stay:

- `ChainDatabase.connect`, line 475, `VoidMethodCallMutator`: the call to `SqliteNativeLibrary.prepare` removed.
  Not reachable from the tests PIT runs. `prepare` acts once per class loader (`prepared`, line 114 of
  `SqliteNativeLibrary`) and once per JVM (the claim, line 129), so in the JVM that runs the tests the first
  connection of any test has prepared the library, and without the call sqlite-jdbc loads its native library the
  way it does without lethenon. `NativeLibraryInClassLoadersTest` tests what `prepare` does, in JVMs of its own,
  which run the classes as they were built and not PIT's mutants. Tried: the call removed, the tests of the three
  classes this section names pass.
- `ChainDatabase.connect`, line 487, `VoidMethodCallMutator`, no coverage: the close of a connection on which
  `PRAGMA busy_timeout` failed. Not reachable: the pragma sets a value of the connection and reads nothing from
  the file, and a path sqlite-jdbc cannot open is refused in `JDBC.createConnection` already (line 479). Tried: a
  file that only starts as a database, the one the new test of line 463 writes, gets past the pragma and is
  refused at the settings of `open`.
- `ChainDatabase.replaceWaiting`, line 704, `VoidMethodCallMutator`: the `setInt` of the position removed.
  Equivalent. `position` is the table's `INTEGER PRIMARY KEY` (line 81), so SQLite gives a row inserted without
  one the next row id, in the order of the inserts, and the one place that reads `position` orders by it (line
  621). Tried: the call removed, the waiting transfers read back in their order.
- `ChainExport.to`, line 116, `VoidMethodCallMutator`: the call to `requireTheSame` removed;
  `ChainExport.requireTheSame`, line 173, `NegateConditionalsMutator`: the loop over the blocks negated;
  `ChainExport.differs`, line 201, `NullReturnValsMutator`, no coverage: null returned. Not reachable: the
  comparison fails only when a file read back differs from the bytes written into it a moment before (lines 111
  to 115), on a file system that loses or changes what it is given. The blocks and transfers come from the
  database the same call has just read and verified, and `CanonicalEncoding` and `LegacyPendingFile` read back
  what they write. Tried: each of the three in turn, the tests of the export pass.
- `ChainExport.to`, line 120, `NegateConditionalsMutator`, no coverage until now: the condition that deletes the
  chain file after a failure negated. Equivalent where it is reached. `chainWritten` is true only after the chain
  file is written (line 115), and the one step after that is the comparison above. Negated, the condition deletes
  the target when the chain file was not written, and the target did not exist then (`requireFree`, line 100).
  Tried: the new test of line 124 reaches line 120 with nothing written, and passes with the mutant as without.
- `ChainMigration.run`, line 90, `VoidMethodCallMutator`: the call to `requireTheSame` removed. Not reachable, as
  in the export: the database was written a moment before, from the same blocks, into a file deleted first (lines
  88 and 89). `finish` compares as well, and the tests of an interrupted migration reach that comparison. Tried:
  the call removed, the tests of the migration pass.
- `ChainMigration.takeThePlace`, line 158, `VoidMethodCallMutator`: the call to `syncDirectory` removed;
  `ChainMigration.syncDirectory`, line 223, `NegateConditionalsMutator`: the condition that leaves out Windows
  negated, so that Linux is left out; line 229, `VoidMethodCallMutator`: `force` removed. Not reachable from the
  tests PIT runs. The three make the renames of a migration durable; without them every file holds what it held,
  and the difference shows only in a power cut. `PowerCutTest` builds power cuts, from a child JVM that runs the
  classes as they were built, and its recorder (`src/test/native/iolog.c`) records writes, truncations, syncs and
  deletions, no renames. A directory that cannot be opened for reading would make `syncDirectory` fail, but only
  for a user other than root, and a test of it would pin an error reported after both renames, not that they are
  durable. Tried: each of the three in turn, the tests of the migration pass.
