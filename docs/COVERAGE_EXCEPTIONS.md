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

## transport-D-F

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 49
mutations, 46 detected (11 of them by a timeout), 3 survived, 0 without coverage. All three were gaps and have
tests now, so none stays:

- `Frames.write`, line 60, `>` becomes `>=`, and `Frames.read`, line 89, the boundary of one of its two
  comparisons changed (the log names the line, not which of the two): `FramesTest.aFrameAtAnEdgeOfTheLength_isWrittenAndRead`
  writes and reads a frame of length 1 (the type alone), one of exactly the maximum the reader accepts, and one of
  exactly `Frames.MAXIMUM_FRAME`, so it covers both comparisons.
- `Discovery.isItself`, line 132, the removed call to `PeerBook.isItself`:
  `DiscoveryTest.anAddressThatIsThisNodeItself_isNeverDialledAgain` follows Node's order (isItself, then
  unreachable) and asserts that the address does not wait, is not dialled after the pause, and is not taken up
  again when a peer passes it on.

## transport-Node-conditionals

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 88
mutations, 81 detected (47 of them by a timeout), 7 survived, 0 without coverage. Six were gaps and have tests now:

- `Node.endedDial`, line 436, `if (admitted)` negated, and `Node.serveAnonymously`, line 1163, `peer != null`
  negated: `RedialTest.aConfiguredPeerThatEndsEveryHandshake_waitsLongerEachTime` and
  `RedialTest.aConfiguredOnionAddressThatEndsEveryHandshake_waitsLongerEachTime` let a configured peer end every
  handshake before HELLO and check that the fourth attempt waits the pause after three failures.
- `Node.preferred`, line 692, either comparison negated: `DuplicateConnectionTest.theConnectionBothKeep_isTheOneTheSmallerIdentityDialled`.
  A negated comparison still leaves both ends with the same connection, only the other one, so the existing tests
  of #117 passed; the new one checks which.
- `Node.listenAnonymously`, line 1011, `<` becomes `<=`, and `Node.acceptAnonymously`, line 1048, `>` becomes `>=`:
  `AnonymousInboundTest.anOnionServiceWithALimitOfOne_takesOneZonePeer_andRefusesTheSecond`.

One stays:

- `Node.preferred`, line 692, `ConditionalsBoundaryMutator`: `nodeId < peer.hello().nodeId()` becomes `<=`.
  Equivalent. The two differ only for a peer with this node's own identity, and such a peer never reaches
  `preferred`: its only caller is `admit` (line 671), which runs after `shakeHands` has refused a HELLO with this
  node's identity as "this node itself" (line 728), and an identity of 0, a command's, never counts as a duplicate
  (line 663). Tried: a node's identity is drawn and never 0 (`drawNodeId`, line 202), and no option sets it.

## root-T-W

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 171
mutations, 165 detected, 5 survived, 1 without coverage. The five that survived were gaps and have tests now:

- `TransactionBody`, line 83, `>` becomes `>=`: `CanonicalEncodingTest.aMemo_ofExactlyTheLimit_isKept` builds a
  memo of exactly `MEMO_LIMIT` characters and reads it back through the encoding.
- `Transfers.prepare`, line 78, `<` becomes `<=`: `TransfersTest.exactlyWhatIsStillAvailable_feeIncluded_isPrepared`
  spends exactly what the waiting transfers leave, the fee included.
- `Transfers`, line 105, the filter of `countFrom` returning `true`:
  `TransfersTest.aWaitingTransferOfAnotherAccount_takesNoNonceOfThisOne`.
- `TypedText.asCharacterClass` and its lambda, line 80, `""` returned:
  `TypedTextTest.theCharacterClass_matchesExactlyTheList` compiles the class and compares it with the list at every
  code point. The tests of `SeedPhrase` detect the same mutant in a JVM of their own, yet PIT counted it as
  survived; the likely reason, not measured, is that `SeedPhrase` compiles its pattern once, when its class loads,
  and PIT's minion had loaded it before the mutant was in place. The class is read directly now, so the order no
  longer decides.

One stays:

- `WalletFile.cannotRun`, line 319, `NullReturnValsMutator`: `null` instead of the `IllegalStateException`, so
  `throw` would throw a `NullPointerException`. Not reached by a test, and not reachable on a working installation.
  It runs only when `PassphraseEnvelope` (mystic-crypt 13.15) throws a `GeneralSecurityException` while sealing
  (line 156) or opening (line 289), which it declares for a key that cannot be derived or sealing that fails: the
  JCA without PBKDF2 or AES-GCM. What a caller can cause arrives otherwise: a wrong password or an altered file as a
  `SecurityException`, another format as an `IllegalArgumentException`, and `PassphraseCryptor.decrypt`, which reads
  the files of 0.1.0, declares no `GeneralSecurityException` at all. Tried: taking the provider away in a test would
  take it from every other test in the same JVM.

## transport-R-S-T-W

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 104
mutations, 82 detected (8 of them by a timeout), 18 survived, 4 without coverage. The lines of `Sync` named here
are those of the file after #376, three later than in that run. Of the 22 not detected, fourteen were gaps and have
tests now, one went with #376, and seven stay.

The gaps and their tests:

- `Redials`, line 77, `ConditionalsBoundaryMutator`: `longest.compareTo(first) < 0` becomes `<= 0`, and the
  constructor would refuse a longest pause equal to the first. `RedialTest.theLongestPause_mayBeTheFirst`.
- `Redials.tick`, line 110, `NegateConditionalsMutator`:
  `RedialTest.theLoop_looksAgainAfterTheFirstPause_butAtLeastEverySecond`, with first pauses of 100, 1000 and
  5000 ms.
- `Redials.disconnected`, line 172, `MathMutator` (`+` becomes `-`):
  `RedialTest.aPeerWhoseConnectionEnded_isDueAfterTheFirstPause`, which asserts that the peer is not due one
  millisecond before the first pause has passed and is due when it has.
- `Sync.waitForTheTip`, line 205, `NegateConditionalsMutator` (a refused handshake would read as a peer that broke
  off): `SyncTest.aPeerOnAnotherGenesis_isRefused` now asserts " refused the handshake: ".
- `Sync.waitForTheTip`, line 210, the removed call to `pause`, and `Sync.pause`, line 245, the removed call to
  `Thread.sleep`: `SyncTest.anInterruptedSync_ends_andTheThreadStaysInterrupted` waits until the syncing thread
  sleeps, which a loop without its pause never does.
- `Sync.pause`, line 249, the removed call to `Thread.interrupt`: the same test asserts that the thread is still
  interrupted after the sync ended.
- `Sync.holds`, line 223, `ConditionalsBoundaryMutator` (`>= 0` becomes `> 0`):
  `SyncTest.aPeerOnAForkWithAsMuchWork_endsTheSyncAtOnce`.
- `Sync.holds`, line 227, `BooleanFalseReturnValsMutator`, in the method and in its lambda:
  `SyncTest.aPeerThatAnnouncesATipTheFileHolds_endsTheSyncAtOnce`.
- `Sync.reached`, line 232, `EmptyObjectReturnValsMutator` and `MathMutator`:
  `SyncTest.aPeerThatNeverSendsItsTip_failsWhenTheTimeIsUp` now asserts the whole end of the message, with the
  height the chain reached.
- `Sync.refusalsOf`, line 238, `EmptyObjectReturnValsMutator` and `NegateConditionalsMutator`:
  `SyncTest.aSyncThatRunsOutOfTime_namesWhatTheNodeRefused`, where the peer sends a transfer the node refuses
  without breaking off.

`Sync.once`, line 149 in the run, `ConditionalsBoundaryMutator` (`after.size() > before.size()` becomes `>=`), is
gone with its condition: since #376 the sync writes the file whenever the chain changed.

These stay:

- `Redials.pauseAfter`, line 100, `ConditionalsBoundaryMutator`: `pause.compareTo(longest) < 0` becomes `<= 0`.
  Equivalent. The loop then doubles a pause that has reached the longest once more, and line 104 returns the
  longest for every pause not shorter than it, so the method returns the same `Duration`. Tried: the pauses after
  1 to 40 failures (`RedialTest.thePause_doublesUpToTheLongest`) are the same with the mutant, and every test of
  `RedialTest` passes with it.
- `Redials.pauseAfter`, line 104, `ConditionalsBoundaryMutator`: `pause.compareTo(longest) < 0` becomes `<= 0`.
  Equivalent: the two differ only for a pause equal to the longest, where either branch returns a `Duration` equal
  to it. Tried: every test of `RedialTest` passes with the mutant.
- `Redials.tick`, line 110, `ConditionalsBoundaryMutator`: `first.compareTo(Duration.ofSeconds(1)) < 0` becomes
  `<= 0`. Equivalent: the two differ only for a first pause of exactly one second, where either branch returns one
  second. Tried: the case of 1000 ms in `RedialTest.theLoop_looksAgainAfterTheFirstPause_butAtLeastEverySecond`
  passes with the mutant.
- `Redials.failed`, line 127, and `Redials.full`, line 143, `NullReturnValsMutator` in the lambda of
  `computeIfAbsent`, no coverage. Not reachable from `Node`: `dialConfigured` marks the address with `dialling`
  before it can fail or be refused for room (`Node`, line 364), and `endedDial` returns for an address
  `isConfigured` does not hold (line 432), so both find the state there. `isItself`, the only call that removes a
  state, runs on the handshake, after `connect` has returned. Tried: the run lists both without coverage, so no
  test of the part reaches either lambda; a test that did would have to call `failed` or `full` on an address never
  dialled, and would pin that it becomes a configured peer, which nothing wants.
- `Sync.genesisFrom`, line 166, `EmptyObjectReturnValsMutator`, no coverage: `List.of(anchored.get())` becomes an
  empty list. Not reachable: `ConsensusRules.LETHENON` is built with the constructor of two lists, which passes no
  anchors (`ConsensusRules`, line 100), so `anchorFor(Chain.TEST_IDENTIFIER)` is empty and the sync takes its
  genesis block from the peer. Tried: `SyncTest.anEmptyFile_takesThePeersWholeChain` starts from an empty file
  and passes through `genesisFrom`, past this line. The line is reached once the test chain has a genesis block
  fixed in the code.
- `Sync.waitForTheTip`, line 191, `ConditionalsBoundaryMutator`: `System.nanoTime() - deadline < 0` becomes
  `<= 0`. Equivalent: the two differ only in the one nanosecond at which the clock reads the deadline exactly,
  where the mutant looks once more before it gives up, and no test can make `nanoTime` return a given value.
  Tried: every test of `SyncTest` passes with the mutant.
