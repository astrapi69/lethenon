# Coverage and mutation exceptions

Every mutation the tests do not detect, survived or without coverage, with the reason it stays: one entry per
mutant, with its class, line and reason, as in mystic-crypt (decided by the maintainer on 2026-12-09, #327). A
mutant that is a gap gets a test, not an entry; an entry is for a mutant that is equivalent or cannot be reached,
and it says what was tried. The line numbers are those of the code, compared last on 7e0e67e; code that is gone keeps
the number it had in the run its section names.

The list of mutants comes from the job `floor` of `.github/workflows/mutation.yml`, which prints each one that was
not detected, by part, class and line, in its log and its summary (#355). The parts are those of
`gradle/mutation-parts.json`. They are worked through one pull request each, the part with the fewest mutants not
detected first (#327, step 4); a part that has no section here is not worked through yet.

## The numbers

What was measured, with the commit it was measured on; the README's badge of the mutation score names this one, and
`ReadmeTest` holds the two together.

| Number | Value | Commit | Where from |
|---|---|---|---|
| Mutation score | 96.1 % (2165 of 2252 mutants detected) | f9ddabf | [run 51855843171](https://github.com/astrapi69/lethenon/actions/runs/51855843171), job `floor` of `mutation.yml` |

A run can differ from the one before by a few mutants without a change of the code (#384). The workflow measures every
Monday; the line here changes when the rounded score does.

## The mutation ratchet

The floor says how many mutants are detected, not which. The ratchet of
[mutation-ratchet](https://github.com/astrapi69/mutation-ratchet) (the action, pinned to the commit of v1.4.0 in
`.github/workflows/mutation.yml`) keeps the detected mutants themselves in `mutation-baseline.txt` at the root of the
repository, one line per mutant, one file for all parts. The job `floor` writes the `mutations.xml` of every part
merged into one file (`pit_floor.py floor <parts> <reports> merged/mutations.xml`, only when no part has a problem),
and the ratchet checks that file after the floor. The floor of 85 % stays as it is; the ratchet is a second check.

The strictness is lenient (decided by the maintainer on 2026-12-15): the job turns red only when a mutant the file
lists as detected is no longer detected. A mutant that is gone from the report (its code was deleted or renamed) or
that is new and detected is printed as information and fails nothing, so the file can be behind the code. Every check
writes all changed mutants as a page, `mutation-ratchet.html`, into the artifact `mutation-report` of its run.

To accept a state (the first file, a deleted test class, new code with tests): start the workflow by hand with the
input `ratchet-mode` set to `update` (on the branch of the change), download the artifact `mutation-baseline` of that
run into a new empty directory, and commit the file as `mutation-baseline.txt`. The new lines stand in the pull
request's diff, so every accepted change is reviewed. A run whose check found a regression uploads the same file as
the run would write it, which accepts the regression: do that only on purpose. Nobody runs PIT on a machine for it.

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

## root-A-B

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 157 mutations, 144 detected, 12 survived, 1 without coverage. Ten were gaps and have tests now:

- `AddressTextTest.theForm_isCheckedPartByPart` refuses a text of one part and one of two parts whose first part
  is no network, for the lambda in `AddressText.readOldForm` (line 277, `true` returned for every part): until
  now only a text of four parts reached that refusal, and the number of parts alone refuses it there.
- `AddressTextTest.theTwoOldForms_areNotTakenForEachOther` for `AddressText.readOldForm` (line 287, the condition
  that picks the message negated): the old key of an account read as a published address, and an old address
  read as an account, each with its own message.
- `AddressTextTest.keysThatAreNoKeys_areRefused` refuses an address whose spend key is no Ed25519 key, naming
  part 3, for `AddressText.Written.publishedAddress` (line 426, the removed call to `requireDecodes`, and
  `firstKeyPart + 1` becoming `firstKeyPart - 1`).
- `AmountTest.theHashCode_followsTheAmount` and the new `BytesTest.theHashCode_followsTheContent` for the two
  `hashCode` methods (`Amount`, line 227, and `Bytes`, line 107, 0 returned). Both keep the contract of
  `hashCode` with the mutant; what they lose is the spread. `Bytes` is the key of the balances and nonces of
  `ChainState` and the senders of `TransactionPool`, all in hash maps, and is not comparable, so a map whose keys
  all collide finds a key by walking every entry.
- `BlocksTest.aPunOfExactlyTheLimit_isTaken` for the constructor of `BlockBody` (line 82, `pun.length() >
  PUN_LIMIT` becomes `>=`): until now only a pun one character beyond the limit was built, which both refuse.
- The new `BlockLimitsTest` for the constructor of `BlockLimits` (line 59, `futureMillis < 0L` becoming
  `<= 0L`, and line 64, `maximumBytes < 1` becoming `<= 1`): no time in the future and one byte are taken, one
  below each is refused with its message.
- `BlocksTest.aCounterThatReachesTheLimitExactly_isStillMined` for `Blocks.mine` (line 176, `pun.length() >
  BlockBody.PUN_LIMIT` becomes `>=`): the pun a counter brings exactly to the limit is mined, one character more
  is not.

Two are not in this part any more, each removed by a pull request of its own:

- `Amount.parse`, line 102, `ConditionalsBoundaryMutator`: `point < 0` became `point <= 0`. The two differed for
  a text that starts with the point, which both refused, by a `NumberFormatException` that did not name the
  text. Looking at it showed that `parse` took texts `toString` never writes, such as "1.-0000001" for
  0.99999999 LETH; #371 made it refuse them, with the text, and `parse` now checks the whole text against what
  `toString` writes before it looks for the point.
- `Blocks.utf8`, line 195, `NullReturnValsMutator`: no coverage, because nothing called the method. #369
  removed it.

One stays:

- `AddressText.normalised`, line 219, `ConditionalsBoundaryMutator`: `codePoint < 0x80` becomes
  `codePoint <= 0x80`. Equivalent. The two differ only at U+0080, a C1 control character, for which
  `Character.isLetterOrDigit` is false, so `asciiLetterOrDigit` is false either way and line 220 refuses the
  character with its position and code point. Tried:
  `AddressTextTest.anInvisibleCharacter_isRefusedWithItsPositionAndCodePoint` has the case U+0080 now, and it
  passes with the mutant in place as it does without.

## transport-A-B-C

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 72 mutations, 62 detected (17 by timeout), 9 survived, 1 without coverage. Nine were gaps and have
tests now:

- `AnonymityZoneTest.aTransferHandedOverThroughTheOnionService_isRelayedInTheClear` for `AnonymityZone.isMember`
  (line 86, `false` returned): a command connected through the onion service is a zone peer without a node
  identity, and its transfer came from the zone, so it is relayed in the clear rather than taken for the node's own.
- `AnonymousInboundTest.aFullZone_doesNotDialWhatItLearns` for `AnonymityZone.outgoing` (line 116, `0` returned): a
  zone of one connection that has it leaves an onion address it learns in the book, rather than dialling it only to
  be refused for its own limit.
- `AnonymityZoneTest.anOwnTransfer_goesOnlyToTheZone` asserts now that nothing says the transfer waits, for
  `AnonymityZone.send` (line 151, `false` returned after the transfer went out).
- `AnonymityZoneTest.aWaitingTransfer_goesOutOnce` for `AnonymityZone.joined` (line 161, the removed call that
  empties the waiting transfers).
- `SyncMessagesTest.aPayloadWithAByteAfterItsEnd_isRefused` for `BlockRequest.decode` (line 56) and
  `ChainEntry.decode` (line 79), the removed calls to `Wire.requireEnd`. The same test covers `Locator.decode`
  (line 104) of the part transport-L-M-NoRoom-O.
- `ClientTest.aNodeThatNeverSaysHello_isGivenUp_andTheConnectionClosed` for `Client.open` (line 74, the removed
  handshake time, and line 88, the removed `close` when the HELLO does not come) and
  `ClientTest.aClosedClient_closesItsConnection` for `Client.close` (line 131).

The tenth stayed in that run and has a test since, by the maintainer's decision of 2026-12-11 that a call of a
method with callers is pinned by a test rather than listed:

- `Bootstrap.genesisFrom`, line 107, `VoidMethodCallMutator`: the call to `Client.closeInOrder` removed.
  `closeInOrder` closes the client's direction and reads until the peer closes the other (lines 112 to 125 of
  `Client`). Without the call the `try` with resources (line 92) closes the socket once the answer is checked, and
  what the peer sends after that fails. `BootstrapTest.theBootstrap_readsWhatAPeerStillSends_andEndsOnceThePeerHasClosed`
  takes a peer that relays a block after it has seen the bootstrap's direction end, and asserts that the block goes
  out and that `genesisFrom` returns only once the peer is closing its side. The entry here called the mutant
  equivalent, because what `genesisFrom` returns is the same either way; what the peer sees is not. The mutant
  survived again in run [53153051673](https://github.com/astrapi69/lethenon/actions/runs/53153051673): the relayed
  block had 1 KiB, which fits into the client's receive buffer between the end of its direction and the close of its
  socket, so the peer could be done first. It has 2 MiB now, more than the buffers of both sockets take. Tried: the
  call removed, with sixteen busy processes on four cores beside the test: it fails in 5000 runs out of 5000, the
  peer's relayed block with `java.net.SocketException: Broken pipe`; with 1 KiB it passed in 1151 of 5000.

## transport-R-S-T-W

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) on 6e978fc: 104
mutations, 82 detected (8 of them by a timeout), 18 survived, 4 without coverage. Of the 22 not
detected, fourteen were gaps and have tests now, one went with #376, and seven stay; an eighth came with #388.

The gaps and their tests:

- `Redials`, line 77, `ConditionalsBoundaryMutator`: `longest.compareTo(first) < 0` becomes `<= 0`, and the
  constructor would refuse a longest pause equal to the first. `RedialTest.theLongestPause_mayBeTheFirst`.
- `Redials.tick`, line 110, `NegateConditionalsMutator`:
  `RedialTest.theLoop_looksAgainAfterTheFirstPause_butAtLeastEverySecond`, with first pauses of 100, 1000 and
  5000 ms.
- `Redials.disconnected`, line 172, `MathMutator` (`+` becomes `-`):
  `RedialTest.aPeerWhoseConnectionEnded_isDueAfterTheFirstPause`, which asserts that the peer is not due one
  millisecond before the first pause has passed and is due when it has.
- `Sync.waitForTheTip`, line 224, `NegateConditionalsMutator` (a refused handshake would read as a peer that broke
  off): `SyncTest.aPeerOnAnotherGenesis_isRefused` now asserts " refused the handshake: ".
- `Sync.waitForTheTip`, line 229, the removed call to `pause`, and `Sync.pause`, line 264, the removed call to
  `Thread.sleep`: `SyncTest.anInterruptedSync_ends_andTheThreadStaysInterrupted` waits until the syncing thread
  sleeps, which a loop without its pause never does.
- `Sync.pause`, line 268, the removed call to `Thread.interrupt`: the same test asserts that the thread is still
  interrupted after the sync ended.
- `Sync.holds`, line 242, `ConditionalsBoundaryMutator` (`>= 0` becomes `> 0`):
  `SyncTest.aPeerOnAForkWithAsMuchWork_endsTheSyncAtOnce`.
- `Sync.holds`, line 246, `BooleanFalseReturnValsMutator`, in the method and in its lambda:
  `SyncTest.aPeerThatAnnouncesATipTheFileHolds_endsTheSyncAtOnce`.
- `Sync.reached`, line 251, `EmptyObjectReturnValsMutator` and `MathMutator`:
  `SyncTest.aPeerThatNeverSendsItsTip_failsWhenTheTimeIsUp` now asserts the whole end of the message, with the
  height the chain reached.
- `Sync.refusalsOf`, line 257, `EmptyObjectReturnValsMutator` and `NegateConditionalsMutator`:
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
- `Sync.sharedPrefix`, line 171, `ConditionalsBoundaryMutator`: `shared < after.size()` becomes `<=`. Not reachable:
  the two differ only when the chain after the sync is the beginning of the one before it and shorter, where the
  mutant reads past its end. The node starts from the chain of the file and changes to another only when that one
  carries more work (`LocalChain.consider`, line 170), and the beginning of a chain carries less. Tried: every test
  of `SyncTest` and `SyncCommandTest` passes with the mutant; the same change to `shared < before.size()` on that
  line fails three of them.
- `Sync.genesisFrom`, line 185, `EmptyObjectReturnValsMutator`, no coverage: `List.of(anchored.get())` becomes an
  empty list. Not reachable: `ConsensusRules.LETHENON` is built with the constructor of two lists, which passes no
  anchors (`ConsensusRules`, line 100), so `anchorFor(Chain.TEST_IDENTIFIER)` is empty and the sync takes its
  genesis block from the peer. Tried: `SyncTest.anEmptyFile_takesThePeersWholeChain` starts from an empty file
  and passes through `genesisFrom`, past this line. The line is reached once the test chain has a genesis block
  fixed in the code.
- `Sync.waitForTheTip`, line 210, `ConditionalsBoundaryMutator`: `System.nanoTime() - deadline < 0` becomes
  `<= 0`. Equivalent: the two differ only in the one nanosecond at which the clock reads the deadline exactly,
  where the mutant looks once more before it gives up, and no test can make `nanoTime` return a given value.
  Tried: every test of `SyncTest` passes with the mutant.

## root-D-to-R

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 171 mutations, 163 detected (1 by timeout), 6 survived, 2 without coverage. Five were gaps and have
tests now:

- `OneTimeAddressesTest.theTweak_hashesTheDomainTag_theSharedSecret_andTheSpendKey` for `OneTimeAddresses.tweakOf`
  (lines 211 and 213, the removed calls that write the domain tag and the spend key) and
  `OneTimeAddressesTest.theViewTag_hashesItsDomainTag_andTheSharedSecret` for `OneTimeAddresses.viewTagOf` (line
  240, the removed call that writes the tag's own domain). Sender and recipient derive both through the same
  methods, so a test that only lets the one find what the other made cannot see a part missing from both. The new
  tests compute the shared secret through mystic-crypt's `X25519KeyExchange`, as both sides do, and the two hashes
  from their parts.
- `EmissionTest.aDivisorOfOne_isTheSmallestThatExists_andPaysTheWholePool` for the constructor of
  `EmissionSchedule` (line 51, `divisor < 1L` becomes `divisor <= 1L`).
- `FutureTimestampTest.aBlockMoreThanTwoHoursAhead_isRejected` asserts the distance its refusal names now, not
  only the words "in the future", for `Replay.requireLimits` (line 192, `block.timestamp() - now` becomes
  `block.timestamp() + now`).

One more was a gap that the first run did not show. In run
[48642442598](https://github.com/astrapi69/lethenon/actions/runs/48642442598) on 5d7e56e, with the tests above,
`Replay.verify`, line 132, the removed call to `requireThat` for `block.height() == height`, survived; in the
first run it counted as detected, and that run's one detection by a timeout is the likely reason, since this
run had none (not measured: the job `floor` names only what was not detected). With the call removed by hand, every test of the project passed, so nothing else refuses a block
that names its predecessor and claims a height past its place: `ReplayTest.aBlockClaimingAnotherHeight_isRefused`
mines such a block and asserts "block 1 claims height 2".

Three stay:

- `DifficultyRule.stepFor`, line 137, `ConditionalsBoundaryMutator`: `actual <= 0` becomes `actual < 0`.
  Equivalent. The two differ only at `actual == 0`. There the mutant goes on to the loop at line 142, whose
  condition `actual * (1L << (faster + 1)) <= expected` reads `0 <= expected`; the only caller (line 97) passes
  `(INTERVAL - 1) * TARGET_BLOCK_MILLIS`, 3,480,000 ms, so the loop runs to `MAXIMUM_STEP` and line 148 returns
  it, which is what line 139 returns. Tried: `DifficultyRuleTest` has the case of 30 blocks with one timestamp
  now ("12, 0, 14"), and it passes with the mutant in place as it does without.
- `Genesis.candidate`, line 124, `NullReturnValsMutator` in the lambda that builds the `IllegalStateException`: no
  coverage. Cannot be reached. The lambda runs only when `Blocks.mine` finds no pun in `ATTEMPTS`, 10,000,000
  attempts, at the genesis difficulty, which is `DifficultyRule.MINIMUM`, 8 leading zero bits (line 86 of
  `DifficultyRule`). An attempt meets 8 bits with a probability of 1 in 256, so all of them fail with a probability
  of (255/256) to the power of 10,000,000, about 10 to the power of -16998. Tried: `candidate` takes neither the
  number of attempts nor the difficulty, so a test cannot lower either.
- `Mining.fitting`, line 151, `EmptyObjectReturnValsMutator` on `return waiting`: no coverage. Cannot be reached.
  The branch is taken for a chain without block limits (line 149). `fitting` is private, its only caller is
  `nextBlock` (line 136), which refuses every identifier other than `Chain.IDENTIFIER` and `Chain.TEST_IDENTIFIER`
  before it gets there (line 112), and `ConsensusRules.LETHENON` gives both of them limits (lines 60 and 62 of
  `ConsensusRules`). Tried: another identifier is refused before `fitting`, which
  `ChainIdentifierTest.anUnknownIdentifier_isRefused` shows for five of them; the branch keeps a third chain
  without limits working, and a test would need that chain to exist.

## transport-L-M-NoRoom-O

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 129 mutations, 110 detected (17 by timeout), 16 survived, 3 without coverage. Twelve were gaps and have
tests now:

- `LocalChainTest.aFetchWhoseBaseIsGone_isStale` takes a base one above the tip as well, for `LocalChain.consider`
  (line 164, `>=` became `>`, which reads a hash past the end).
- `LocalChainTest.aLocatorAnsweredFromALongChain_getsTheFullLimit` for `LocalChain.answer` (line 204, `shared + 1`
  became `shared - 1`): from a chain of 502 blocks the answer carries all 500 hashes after the shared block.
- `LocalChainTest.blocksThatFillAFrameToTheByte_goInOneFrame` for `LocalChain.blocksFor` (line 224, `room < 0`
  became `room <= 0`): blocks that fill a BLOCKS frame to the byte go together, and that frame is exactly as long
  as `Frames.MAXIMUM_FRAME` allows.
- `LocalChainTest.anAnswerBeyondTheTip_isAViolation` asserts the message now, for `LocalChain.plan` (line 245).
- `LocalChainTest.aCandidateWithMoreWork_becomesTheChain` asserts the locator after the switch, for
  `LocalChain.forgetAbove` (line 299, the removed `clear` that drops the hashes of the dropped blocks).
- `SyncMessagesTest.aLocatorOfOneHashUpToTheLimit_isTaken` for `Locator.decode` (line 95): a locator of one hash
  and one of `Locator.LIMIT` hashes are taken, so both boundaries are held.
- `Locator.decode`, line 104, the removed call to `Wire.requireEnd`, is covered by
  `SyncMessagesTest.aPayloadWithAByteAfterItsEnd_isRefused` of the part transport-A-B-C (#368).
- `MinerTest.aMiner_countsTheBlocksTheNodeAdopted` for `Miner.minedBlocks` (line 169, `0` returned) and
  `Miner.mine` (line 190, the negated result of `submitBlock`).
- `MinerTest.aThread_takesItsCountersLookAfterLook` for `Miner.minePart` (line 252, `done * threads` became
  `done / threads`): the second of two threads finds its block in its second look and is told two looks, where the
  mutant needs four.
- `MinerTest.closingOnAnInterruptedThread_keepsTheInterrupt` for `Miner.close` (line 278, the removed
  `interrupt` that keeps the caller's interrupt).
- `MinerTest.aClosedMiner_leavesNoMiningThreadRunning` for `Miner.close` (line 282, the removed `shutdown` that
  ends the mining threads).

Seven stay:

- `LocalChain.blocksFor`, line 224, `ConditionalsBoundaryMutator` on `fitting > first`: equivalent for every chain a
  node holds. `fitting >= first` is true on every pass of the loop, so the mutant breaks off before the first block
  as well, and that differs only when the first block alone is larger than a frame's room for blocks, 4,194,294
  bytes. A chain reaches `LocalChain` verified (`Node.on` and `Node.serving`, lines 226 and 251 of `Node`, and
  `verified` before every change, lines 174 and 274 of `LocalChain`), and a verified block is at most
  `BlockLimits.MAXIMUM_BLOCK_BYTES`, 300,000 bytes (`Replay`, line 195). Tried:
  `blocksThatFillAFrameToTheByte_goInOneFrame` passes with the mutant in place.
- `Miner.round`, line 203, the `roundOver` of a thread: `true` returned, and each of its two conditions negated.
  Equivalent in what the miner produces. While the miner runs, each of the three ends a thread's round after its
  first look of `ATTEMPTS_PER_LOOK` counters; the next round mines a new block from counter 0 with a new time, and
  the blocks found, the count of those adopted and `triedByThread` do not depend on how many looks a round takes.
  What differs is how often the tip is read, and, with `running` negated, that a closed miner finishes its round of
  `ATTEMPTS_PER_ROUND` counters before it stops, which `close` waits for. A test that sees either needs a round the
  node's difficulty does not end in one look, and the miner takes the difficulty from the node's chain, which starts
  at `DifficultyRule.MINIMUM`, 8 bits. Tried: `MinerTest` passes with each of the three in place.
- `Miner.round`, lines 217 and 218, without coverage: the `catch` of an `InterruptedException` while the miner's
  thread waits for its parts. Cannot be reached from a test: the thread is a virtual thread that `start` starts and
  never hands out, `Thread.getAllStackTraces` does not list virtual threads, and `close` stops it through
  `running` rather than by interrupting it. The two lines stay so that an interrupt, should anything send one, ends
  the miner and is not lost.
- `Outbound.open`, line 117, `VoidMethodCallMutator`: the removed `close` of a socket whose connect failed.
  Equivalent on JDK 25, whose socket closes itself when its connect fails: measured with a probe, `isClosed()` is
  true after a direct connect that is refused, a SOCKS proxy that refuses, and a SOCKS proxy that does not answer
  within the timeout. The socket does not leave `open` on that path, so no test can see it. The call stays, since it
  costs nothing on a closed socket and keeps the promise on a runtime that does not close it.

## transport-G-H

Measured in run [48573075943](https://github.com/astrapi69/lethenon/actions/runs/48573075943) (attempt 2) on
6e978fcb: 130 mutations, 115 detected (56 by timeout), 10 survived, 5 without coverage. Fourteen were gaps and
have tests now. The tests of `Gossip` talk to a node through `RawPeer`, a peer that speaks the protocol frame by
frame, so that the frame the node sends next, or its disconnect, is what they read. While a synchronisation runs
a CHAIN answer is taken; once it has ended, the next one is a CHAIN answer nobody asked for and disconnects the
peer, which is how most of them see that it ended:

- `SyncEndTest.blocksWithoutABlock_endTheSynchronisation` for `Gossip.onBlocks` (line 298, the removed
  `endSynchronising` after BLOCKS without a block, which no test sent).
- `SyncEndTest.blocksWithABlockThePeerDidNotAnnounce_areRefusedAtItsHeight` for `Gossip.onBlocks` (line 307, the
  negated loop condition that skips the check of the hashes, and line 311, `asked.first() + index` becoming a
  subtraction): the second block is not the one announced, so the refusal names height 3, where the mutant of
  line 311 names height 1.
- `SyncEndTest.blocksForAForkPointTheChainLeft_endTheSynchronisation` for `Gossip.onBlocks` (line 318, the removed
  `endSynchronising` after a stale fetch): a second peer moves the chain away from the first peer's fork point
  while the first peer's blocks are on their way.
- `SyncEndTest.aForkWithNoMoreWork_isRecordedAndEndsTheSynchronisation` for `Gossip.continueFetching` (line 341,
  `rest.base() + 1` becoming a subtraction; line 343, the negated `rest.more()` that adds "within one CHAIN
  answer"; line 344, the removed `endSynchronising`). `ForkChoiceTest.aForkDeeperThanOneChainAnswer_isRecordedAndNotFollowed`
  asserts the whole record now as well, with the remark.
- `SyncEndTest.aForkTakenWhole_endsTheSynchronisation` and
  `SyncEndTest.afterAFullChainAnswer_blocksBeforeTheNextAnswerWereNotAskedFor` for `Gossip.continueFetching`
  (line 346, the negated `rest.more()`, one test for each direction), the second also for line 348 (the removed
  `peer.fetch(null)`, after which BLOCKS that come before the next CHAIN answer are read against the fetch that
  ended).
- `ServedChainFileTest.aServedFileThatCannotBeWritten_isNamedInARefusal` for `Gossip.write` (line 429, the negated
  `withChain` in the refusal and the removed `refusals.add`): a directory takes the place of the served file, and
  the chain and the pool each name what could not be written.
- `ServedChainFileTest.aDoubleSpendWrittenIntoAServedFile_isNotSentOn` for `Gossip.takeIn` (line 450, `true`
  returned for a transfer the pool refused, which then went to the peers as the node's own).
- `HandshakeTest.aListeningPortFrom0To65535_isTaken` and `HandshakeTest.aListeningPortOutside0To65535_isRefused`
  for the constructor of `Hello` (line 87, `listenPort > 65_535` becoming `>=`).
- `HandshakeTest.aHelloThatEndsEarly_isRefusedForWhatItLacks` for `Hello.decode` (line 220, `payload.length <
  MAGIC_BYTES.length` becoming `<=`): the magic alone is refused where the version should begin, the magic
  without its last byte for the missing magic.

One stays:

- `Gossip.write`, line 414, `VoidMethodCallMutator`: the removed `takenIn.clear()` at the start of the function
  given to `ChainFile.writeMerging`. Equivalent. `takenIn` is a new list in each call of `write` (line 407), and
  the function runs once per call: `ChainDatabase.changeMerging` applies it once, inside one transaction that
  `inTransaction` opens once and does not repeat (lines 222 to 235 and 336 to 375 of `ChainDatabase`). The list is
  empty whenever the clear runs; the clear keeps the function right for a transaction that is tried again, which
  no write does. Tried: no write in the tests or the main code runs the function twice, so no test can see a list
  that was not cleared.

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
  130, the condition negated, and with it the first test that reaches the lines after a failed write).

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
- `ChainExport.to`, line 122, `VoidMethodCallMutator`: the call to `requireTheSame` removed;
  `ChainExport.requireTheSame`, line 207, `NegateConditionalsMutator`: the loop over the blocks negated;
  `ChainExport.differs`, line 235, `NullReturnValsMutator`, no coverage: null returned. Not reachable: the
  comparison fails only when a file read back differs from the bytes written into it a moment before (lines 117
  to 121), on a file system that loses or changes what it is given. The blocks and transfers come from the
  database the same call has just read and verified, and `CanonicalEncoding` and `LegacyPendingFile` read back
  what they write. Tried: each of the three in turn, the tests of the export pass.
- `ChainExport.to`, line 126, `NegateConditionalsMutator`, no coverage until now: the condition that deletes the
  chain file after a failure negated. Equivalent where it is reached. `chainWritten` is true only after the chain
  file is written (line 121), and the one step after that is the comparison above. Negated, the condition deletes
  the target when the chain file was not written, and the target did not exist then (`requireFree`, line 106).
  Tried: the new test of line 130 reaches line 126 with nothing written, and passes with the mutant as without.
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

## transport-Node-returns

Measured in run [48683164996](https://github.com/astrapi69/lethenon/actions/runs/48683164996) (attempt 2) on
b4065fc: 56 mutations, 49 detected (23 of them by a timeout), 7 survived, 0 without coverage. Four were gaps and
have tests now:

- `Node.incomingConnections`, line 480, 0 returned: `LimitsTest.atMostSixteenIncomingConnections` reads the count
  the node command's status line shows, sixteen after the seventeenth connection was refused.
- `Node.admit`, line 675, `true` returned for a refused second connection, which then stayed open outside the peers
  and held a slot at both ends: `DuplicateConnectionTest.aSecondConnectionThatIsNotKept_isClosedAtBothEnds`.
  `theConnectionBothKeep_isTheOneTheSmallerIdentityDialled` detected it only when the node that dialled first had
  the smaller identity, which is drawn anew in every run; the new test dials the same node twice, a connection both
  ends refuse whichever identity is the smaller.
- `Node$1.outgoing`, line 173, 0 returned, so that discovery took addresses while the node was full:
  `PeerExchangeTest.aNodeKeepsAtMostTwelveOutgoing_howeverManyItLearnsOf` checks that no learnt address was refused
  for the node's own limit. Its assertion before held for any refusal.
- `Node$1.handshaking`, line 185, an empty set returned, so that the fill after a dial took the address again while
  its handshake was open: `FailedDialTest.anAddressInItsHandshake_isNotDialledASecondTime`.

Three stay:

- `Node.admit`, line 669, `BooleanTrueReturnValsMutator`; line 675, `BooleanFalseReturnValsMutator`; line 682,
  `BooleanTrueReturnValsMutator`. Equivalent. Each line returns the constant the mutator writes in its place:
  `return true` on lines 669 and 682, `return false` on line 675, so the mutated method returns what the method
  returns, in every case. Nothing to try: there is no behaviour a test could tell apart.

## transport-P

Measured in run [48683164996](https://github.com/astrapi69/lethenon/actions/runs/48683164996) (attempt 2) on
b4065fc: 164 mutations, 139 detected (31 of them by a timeout), 20 survived, 5 without coverage, in `Peer`,
`PeerAddress`, `PeerBook` and `PeerList`, which a573bd8 carries unchanged. Nineteen were gaps and have tests now:

- `Peer.address`, line 176, and its lambda, line 177, "" returned: `PeerTest.aReason_namesThePeer` reads the reason a
  full queue gives, which names the peer by the address it listens on where that is known and by the remote end of
  its socket otherwise.
- `PeerAddress`, line 62, a bound of the port moved: `PeerAddressTest` takes ports 1 and 65535 and refuses 0 and 65536
  with the message, so either bound moved fails it. Line 70, the count in the refusal of an onion name, the
  subtraction becoming an addition: `OnionAddressTest.aNameThatIsNotAV3OnionAddress_isRefused` compares the whole
  message now, with the count of each case; before it looked for "56" only. Line 86, `colon <= 0` becoming
  `colon < 0`, which let ":18484" through to the constructor's "a peer needs a host":
  `PeerAddressTest.aTextThatIsNotHostAndPort_isRefused_andNamed`. Line 136, each of the two conditions on the
  brackets negated: `LocalAddressesTest` gains `[fe80::1%eth0]`, which is local only when the brackets come off
  before the scope is cut; `InetAddress.ofLiteral` takes brackets itself, so `[::1]` did not tell the difference.
- `PeerBook.confirmed`, line 209, and `PeerBook.heard`, line 225, the call to `trim` removed, and `PeerBook.trim`,
  line 442 (the boundary, and a condition negated without coverage), line 445 (the removal, no coverage) and line
  446 (both conditions negated, no coverage): `PeerBookTest.confirmedAddresses_areHeldUpToTheirLimit`,
  `addressesHeardOf_areHeldUpToTheirLimit` and `anAddressPushedOutByTheLimit_stopsWaiting_andComesBackFresh`. The
  last one is for line 446: an address the limit pushes out takes its attempts with it, so it does not wait and its
  next failure is a first one.
- `PeerBook.droppable`, line 421, `failures >= MAXIMUM_FAILURES` becoming `>`, and line 422, the day's comparison
  becoming `>= 0`: `PeerBookTest.theTenthCountedFailure_dropsAnAddress_onlyPastADay`, with the tenth failure exactly a
  day after the last success and a second later. The test before counted an eleventh failure after the day.
- `PeerBook$Failure.describe`, line 130, "" returned for a dropped address, no coverage:
  `PeerBookTest.aFailure_isDescribedForTheRefusalLog`, for the three forms of the description.
- `PeerList.decode`, line 70, either bound of the count, and line 90, the call to `requireEnd` removed: `PeerListTest`,
  which reads 0, 1 and 250 addresses, refuses -1 and 251 with the message, and refuses a byte after the last address.

Six stay:

- `Peer.awaitAnswersFor`, line 245, `VoidMethodCallMutator`: the close after a failed `setSoTimeout` removed.
  Equivalent in effect. `setSoTimeout` fails only on a socket that is closed already (measured on JDK 25.0.5.1: it
  takes the value after the far end reset the connection, after a read saw the reset and after `shutdownInput`, and
  throws "Socket is closed" after `close`). A closed socket ends the peer's reader at its next read, and the end of
  the reader closes the peer, its writer included (`Node.serve`, line 592, and `Node.serveAnonymously`, line 1158).
  The call only closes earlier what is closed in any case. Tried: the call removed, the 23 tests of `PeerTest`,
  `PeerWriterTest`, `LimitsTest` and `SyncTest` pass.
- `Peer.write`, line 273, `VoidMethodCallMutator`: the interrupt not restored after an `InterruptedException`.
  Equivalent: `write` is the whole task of a virtual thread of its own (`startWriting` submits it to the node's
  executor, which starts a thread per task), and it returns right after the catch. The thread ends with it, and
  nothing reads its interrupt status afterwards. Tried: the call removed, the 11 tests of `PeerTest`,
  `PeerWriterTest`, `ClosedNodeTest` and `LimitsTest` pass.
- `PeerAddress.parse`, line 86, `MathMutator`: `text.length() - 1` becoming `+ 1`. Equivalent: the condition
  refuses a text that ends in its colon, and with the mutant such a text goes on to `Integer.parseInt("")`, whose
  `NumberFormatException` the method turns into the same refusal, with the same message. Tried: the mutant,
  `PeerAddressTest`'s case "no port after the colon" passes.
- `PeerAddress.literal`, line 142, `ConditionalsBoundaryMutator`: `scope < 0` becoming `scope <= 0`. Equivalent: the
  two differ only for a host that starts with `%`, for which the method asks `InetAddress.ofLiteral` for "" and the
  mutant for the whole host. Both are refused (measured: `ofLiteral("")` and `ofLiteral("%eth0")` throw
  `IllegalArgumentException` on JDK 25.0.5.1), so the host is a name either way. Tried: the mutant,
  `LocalAddressesTest` passes.
- `PeerBook.pause`, line 396, `ConditionalsBoundaryMutator`: `pause.compareTo(LONGEST_PAUSE) < 0` becoming `<= 0`,
  and line 400, `> 0` becoming `>= 0`. Equivalent: each differs from the method only for a pause equal to
  `LONGEST_PAUSE`, an hour, and the doubling never reaches one: 60 s doubled six times is 3,840 s, after 1,920 s. On
  line 400 the mutant returns `LONGEST_PAUSE` for a pause equal to it, the same value; on line 396 it would double
  such a pause once more, which line 400 cuts back to an hour. Tried: both, the 31 tests of `PeerBookTest` pass; the
  other boundary of line 396, `counted <= failures`, fails 15 of them, so the run's survivor on that line is the
  comparison.

## transport-Node-calls-and-arithmetic

Measured in run [48683164996](https://github.com/astrapi69/lethenon/actions/runs/48683164996) (attempt 2) on
b4065fc: 94 mutations, 70 detected (52 of them by a timeout), 20 survived, 4 without coverage, all of them in
`Node`, which a573bd8 carries unchanged. Eighteen were gaps and have tests now:

- `Node.serve`, line 561, and `Node.serveAnonymously`, line 1140, the call that ends a configured peer's failures
  once it is connected removed: `RedialTest.aConfiguredPeerThatWasConnected_recordsItsNextFailureAgain` and
  `aConfiguredOnionAddressThatWasConnected_recordsItsNextFailureAgain`; without the call the first failure after
  the connection counts as a second one and is not recorded.
- `Node.serve`, line 592, the close of a peer that disconnected removed, which left its writer waiting for the next
  frame until the node closed: `PeerWriterTest.theWriterOfAPeerThatDisconnects_endsWithTheConnection`, which counts
  the threads in `Peer.write` from a thread dump; the writers run on virtual threads, which
  `Thread.getAllStackTraces()` leaves out.
- `Node.admit`, line 678, the close of the connection a second one replaces removed, and line 680, the refusal that
  records it removed: `DuplicateConnectionTest.aSecondConnectionTheSmallerIdentityDials_replacesTheFirst`. It reads
  both identities first, from the HELLO a node sends on a connection, so that the first connection is always the
  one neither end keeps.
- `Node.shakeHands`, line 723, the refusal that names a first frame other than HELLO removed, no coverage:
  `HandshakeTest.aFirstFrameOtherThanHello_isRefused_andNamed`. Line 731, the call that forgets a learnt address
  which is this node removed: `PeerExchangeTest.aLearntAddressThatIsThisNode_isForgotten`. Line 747, the time limit
  of the handshake not lifted after it: `LimitsTest.aQuietPeer_staysConnected` waited one second, now past
  `HANDSHAKE_MILLIS`.
- `Node.markTheFile`, line 857, and `Node.unmarkTheFile`, line 880, the refusal for a chain file that cannot be
  marked or unmarked removed, no coverage: `ServedChainFileTest.aNodeWhoseFileCannotBeMarked_listensAllTheSame` and
  `aNodeWhoseMarkCannotBeRemoved_saysSo`, with a directory in the place of the file, as the test of an unwritable
  served file has it.
- `Node.acceptAnonymously`, line 1053, the close of a connection above the onion service's limit removed, which left
  it open without a HELLO: the test of a limit of one in `AnonymousInboundTest` now dials a third time and reads the
  end of the stream. `Node.connectAnonymously`, line 1096, the zone slot of a dial that failed not given back:
  `anOnionAddressTheRouteCannotReach_givesItsZoneSlotBack`. `Node.serveAnonymously`, lines 1157 and 1158, a zone
  peer that disconnects not leaving the zone, and not closed:
  `aZonePeerThatDisconnects_leavesTheZone_andItsWriterEnds`. Line 1161, the close of a zone connection whose HELLO
  was refused removed: `aZoneConnectionWhoseHelloIsRefused_isClosed`.
- `Node.discoverPeers`, line 1222, the call that switches discovery's dialling removed:
  `PeerExchangeTest.aNodeThatStaysWithItsPeers_learnsAnAddress_andDoesNotDialIt`.
- `Node.awaitTheAcceptingThreads`, line 1420, the deadline in the past:
  `ClosedNodeTest.aPortThatCloses_leavesNoRefusal`, ten closes of each port, none of which records a listener still
  accepting. Line 1439, the interrupt of the caller not restored, no coverage:
  `ClosedNodeTest.aCallerInterruptedWhileClosing_keepsItsInterrupt`.

One more is detected by a test of the part transport-Node-returns: `Node.admit`, line 673, the refusal of a second
connection that is not kept removed, which
`DuplicateConnectionTest.aSecondConnectionThatIsNotKept_isClosedAtBothEnds` reads.

Five stay:

- `Node.redial`, line 396, `VoidMethodCallMutator`: the `Thread.sleep` between two looks at the configured peers
  removed. Equivalent in what the node does: `Redials.due` decides which peer is due, by the time it is given, and
  the sleep only spaces the looks (`Redials.tick`, at most a second). Without it the loop asks without a pause, at
  the cost of a core, and dials a due peer less than a tick earlier; a test that told the two apart would measure a
  busy thread or a moment, not a behaviour. Tried: nothing beyond the run, in which every test that reaches the line
  passed.
- `Node.listen`, line 826, `VoidMethodCallMutator`: `setReuseAddress(true)` removed. Equivalent on Linux, where the
  tests and the mutation runs take place: the JDK opens a server socket with SO_REUSEADDR set already (measured:
  `new ServerSocket().getReuseAddress()` returns true on JDK 25.0.5.1, Linux). The call is for a system whose
  default differs. `ListenAgainTest` checks what it is for, a node that listens again on its port while the last
  connections of the port wait in TIME_WAIT (#247), and passes with the mutant on Linux for the same reason.
- `Node.close`, line 1406, `VoidMethodCallMutator`: the call to `awaitTheAcceptingThreads` removed. Detected by
  chance only: `ClosedNodeTest.aPortRefusesADial_rightAfterTheNodeClosed` sees it when one of its dials comes before
  the accepting thread has run. Measured locally with the call removed: 0 of 40 dials taken on the clearnet port and
  7 of 40 on the onion port in one run, 3 and 6 of 40 in another; in run 48683164996, none. Tried: a thread dump
  right after close() that counts the threads in `Node.accept`. It sees the accepting thread while the node listens,
  but with the call removed the thread has ended by the time the dump is written, so the test passed with the
  mutant as without and was not kept.
- `Node.close`, line 1409, `VoidMethodCallMutator`: the close of the open connections removed. Equivalent in effect:
  every socket in `open` belongs to a connection a thread of the node's executor serves, blocked on that socket or
  about to be, and `threads.shutdownNow()` two lines on interrupts those threads; a virtual thread interrupted in a
  blocking operation on a socket closes the socket (JEP 444). The connections then close a moment after close()
  returns instead of before it. Tried: the call removed, the 36 tests of `ClosedNodeTest`, `PeerWriterTest`,
  `DuplicateConnectionTest`, `AnonymousInboundTest` and `LimitsTest` pass.
- `Node.awaitTheAcceptingThreads`, line 1433, `VoidMethodCallMutator`: the refusal for a listener still accepting
  after `LISTENER_CLOSE_MILLIS` removed. Not reachable: a listener ends within milliseconds of its close (the test
  of line 1420 closes twenty listeners without that refusal), and the five seconds are a bound for a machine that
  stalls. Tried: nothing; no test can make a JDK listener outlive its close by five seconds without changing the
  code.

## root-S

Measured in run [48683164996](https://github.com/astrapi69/lethenon/actions/runs/48683164996) (attempt 2) on
b4065fc: 229 mutations, 202 detected (12 of them by a timeout), 16 survived, 11 without coverage. 23 of the 27 are in
`SqliteNativeLibrary`, whose tests ran in JVMs of their own (`NativeLibraryInClassLoadersTest`), which PIT does not
see: a child JVM loads the classes as they were built, not the mutant. Three of its methods were reachable only
through `prepare`, two of them because they worked on what they read from the JVM itself, and are reachable now in
the test's own JVM (51937e9): `cacheHome` takes `XDG_CACHE_HOME` and the home directory, `awaitTheClaimant` the
property that says the claimant is done and the longest wait, and `placed` is package-private. Fourteen were
gaps and have tests now:

- `SqliteNativeLibrary.awaitTheClaimant`: the deadline in the past, the subtraction in its comparison becoming an
  addition, that comparison negated, the condition on the interrupt negated (all without coverage before but the
  first): `SqliteNativeLibraryTest.aLethenon_waitsUntilItsClaimantIsDone` and
  `aClaimantThatNeverFinishes_isWaitedForTheWholeTime_withoutSpinning`, which waits on a property of its own; the
  park removed (no coverage): the same test, which reads the thread's CPU time. Without the change the wait used at
  most 32 per mille of its time, measured ten times each with no load and with eight spinning threads on four cores;
  with the park removed it used 0.496 s in 0.500 s. The test allows a quarter.
- `SqliteNativeLibrary.cacheHome`: either of the conditions on `XDG_CACHE_HOME` negated and null returned (no
  coverage): `SqliteNativeLibraryTest.theCache_isXdgCacheHomeWhenAbsolute_elseInTheHomeDirectory`, over an absolute
  path, none, an empty one, a blank one and a relative one.
- `SqliteNativeLibrary.placed`: each of its three conditions negated (two without coverage):
  `SqliteNativeLibraryTest.aLibraryNotYetThere_isWritten_andNothingElseIsLeft`,
  `aLibraryWithTheSameBytes_isKeptAsItIs`, which reads the file's time of change, and
  `aFileThatIsNotTheLibrary_isReplaced`.
- `Scheme.all`, line 69, an empty list returned: `ConsensusRulesTest.all_isEverySchemeOfEveryBuildingBlock_once`; the
  test that iterated over it passed with an empty list.
- `SeedPhrase$TypedWords.afterTheNumber`, line 570, `digits < to` becoming `<=`, which reads past the end of a phrase
  that ends in a number: `TypedPhraseTest` reads "a number alone behind the last word, ending the phrase".
- `Sweeps.isAlreadyOnItsWay`, its lambda, line 119, true returned:
  `SweepsTest.aTransferWaitingFromOneDestination_leavesTheOthersToTheSweep`.

Thirteen stay:

- `SqliteNativeLibrary.prepare`, line 114, `if (prepared)` negated; line 119, `!= null` negated; line 120, `== null`
  negated (no coverage); line 129, `!= null` negated; line 131, the call to `awaitTheClaimant` removed; line 136, the
  call to `cachedAndLoaded` removed. `SqliteNativeLibrary.cachedAndLoaded`, line 150, `library == null` negated; line
  154, the call to `placed` removed; line 162, the call to `loadedFrom` removed. `SqliteNativeLibrary.loadedFrom`,
  line 173, `!= null` negated, and line 191, `hostName == null` negated. Detected outside PIT's sight, by
  `NativeLibraryInClassLoadersTest`, whose scenarios run in JVMs of their own. They have to: `prepare` acts once per
  class loader, sets JVM-wide properties, and has sqlite-jdbc load its native library, which the JDK binds to one
  class loader for the life of the JVM. In the JVM PIT runs a mutant in, `prepare` acts once at most, and what the
  eleven change is where sqlite-jdbc takes its library from and what a later class loader finds; a chain opens
  either way, which is all a test in that JVM sees. Tried: each of the eleven in turn, written into the code and
  built, and `NativeLibraryInClassLoadersTest` run: each fails one test of it or more. Line 120 fails only the
  scenario of a host that set `org.sqlite.lib.path`, line 131 only the claim nobody finishes, and line 162 only
  `NativeLibraryInClassLoadersTest.theFirstLethenon_mapsTheCopyInTheCache` and the scenario with a library name of
  the host's own.
- `SqliteNativeLibrary.awaitTheClaimant`, line 217, `ConditionalsBoundaryMutator`: `System.nanoTime() - giveUp < 0`
  becoming `<= 0`. Equivalent: the two differ only in the one nanosecond at which the difference is zero, where the
  mutant parks once more, a millisecond, before it gives up. Tried: the mutant, the 14 tests of
  `SqliteNativeLibraryTest` pass.
- `SeedPhrase$TypedWords.indexInTheList`, line 535, `ConditionalsBoundaryMutator`: `order < 0` becoming `order <= 0`.
  Equivalent: the condition before it returns at `order == 0`, so the two never see a zero. Tried: the mutant, the
  225 tests of `SeedPhraseTest` and `TypedPhraseTest` pass.

## cli

Measured in run [48683164996](https://github.com/astrapi69/lethenon/actions/runs/48683164996) (attempt 2) on b4065fc
and in run [48704745578](https://github.com/astrapi69/lethenon/actions/runs/48704745578) on a573bd8, whose `cli`
packages are the one this change starts from (ab313f1): 310 mutations, 247 detected (5 of them by a timeout), 50
survived, 13 without coverage, in each. The two runs differ in one mutant each: `MineCommand` line 116 survived in the
second only and `NodeCommand` line 554 (594 below) in the first only, so 64 are listed here. The hook of
`NodeCommand.Stop` and the work it does, `stopAndWaitForTheReport`, are package-private now, so that a test can see
the hook registered and withdrawn and run its work on a thread of its own: a shutdown hook runs only when the JVM
ends. That moved the lines of `NodeCommand` from line 339 on by up to seven; the line numbers below are the code's
after the change. Thirty-six were gaps and have tests now:

- `GenesisCommand.run`, lines 98 and 99, the lines of the words and of the burn account removed:
  `GenesisCommandTest.genesis_printsAValidAnchor` asserts both.
- `ExportCommand.call`, line 70, `waiting() > 0` becoming `>= 0`:
  `ExportOnTheCommandLineTest.export_withNoTransferWaiting_saysSo`.
- `MineCommand.run`: the lambda of line 99, null returned (no coverage), which throws a NullPointerException in place
  of the reason: `MineOnTheCommandLineTest.attemptsThatRunOut_areRefusedWithTheDifficulty_andNothingIsWritten`, with
  `--attempts 0`; line 116, the line of a genesis block mined removed:
  `MineOnTheCommandLineTest.aGenesisBlockMined_saysItPaysTheBurnAccount`; line 130, the replay line removed:
  `MineOnTheCommandLineTest.aMinedBlock_isFollowedByItsChainAndTheReplay`.
- `NodeCommand.run`, line 273, the subtraction becoming an addition, and line 274, `notKept > 0` negated and becoming
  `>= 0`: `NodeStatusLineTest.theStatusLine_countsRefusalsWithoutTheirAddresses` asserts that the one refusal of its
  node is kept. Line 276, the line of the refusals not kept removed (no coverage):
  `NodeStatusLineTest.moreRefusalsThanKept_areCounted`, a node that dials 101 ports nobody listens on and keeps 100
  refusals (`Refusals.KEPT`).
- `NodeCommand.statusLine`, line 333, the condition on `--tx-proxy` negated:
  `NodeStatusLineTest.aRunningNode_printsAStatusLineAtTheInterval` asserts that a node without an anonymity zone
  counts no anonymity peers. Line 339, the subtraction becoming an addition:
  `theStatusLine_countsRefusalsWithoutTheirAddresses` asserts 0 refusals on every line after the first.
- `NodeCommand.startTheOnionService`, line 448, `colon <= 0` becoming `< 0`:
  `AnonymousInboundOnTheCommandLineTest.aMalformedAnonymousInbound_isRefused` takes a local address without a host,
  `:18485`.
- `NodeCommand.start`, line 537, the line of the genesis block mined removed, and `NodeCommand.runUntilStopped`, line
  594, the miner's close removed, and line 597, 0 returned for the blocks mined:
  `NodeCommandTest.mineOnAnEmptyFile_startsATestChainAndMines` asserts the line, that the stop line counts every block
  after the genesis block as mined, and that the miner's threads end within 10 seconds of the node.
- `NodeCommand.runUntilStopped`, line 570, the multiplication of the interval becoming a division; line 572, the
  first line's time a subtraction; line 582, `nextLine += interval` becoming `-=`: each prints more than one line a
  second, and `aRunningNode_printsAStatusLineAtTheInterval` allows at most three in three seconds. Line 571,
  `seconds > 0` becoming `>= 0`; line 575, `>= 0` becoming `> 0`; line 588, the interrupt removed (no coverage):
  `NodeStatusLineTest.withoutFor_theNodeWaitsUntilItIsStopped` runs a node without `--for` and without status lines
  on a thread of its own, sees it wait in `Stop.await`, interrupts it, and asserts the stop line and the interrupt
  kept. Line 578, the subtraction becoming an addition, which prints a line whenever a wait ends:
  `NodeStatusLineTest.forEndingBeforeTheFirstLine_printsNone`.
- `NodeCommand$Stop`: line 372, the hook not registered; line 382, the wait not ended; line 389, the interrupt
  removed (no coverage); line 402, `millis > 0` becoming `>= 0`; line 404, false returned; line 406, the wait
  without a limit removed (no coverage); line 407, false returned (no coverage); line 413, the report not counted
  down: `StopTest`, five tests.
- `SweepCommand.sweep`, line 95, the line of what a sweep shows the chain removed:
  `StealthOnTheCommandLineTest.aPaymentToAnAddress_isSweptOntoTheAccount` asserts it.
- `WalletCommand$Create.call`, line 88, the reason removed, and line 89, 0 returned for the refusal (both no
  coverage): `SecretLinesOnTheCommandLineTest.create_refusesAMissingOrBlankPasswordLine_andWritesNoFile`.
  `WalletCommand$Create.write`, line 138, and `WalletCommand$Restore.restored`, line 217, the line naming the file
  removed: `create_printsTheWordsOnOneLine_theWordsTheFileHolds` and
  `restore_readsTheWordsAndThePassword_whateverEndsTheirLines` in the same class assert them.

Twenty-eight stay:

- Twenty mutants that replace an exit code with 0. `PrimitiveReturnsMutator`: `BalanceCommand.run` and its lambda
  (line 62), `FaucetCommand.run` and its lambda (line 66), `FaucetCommand.pay` (line 84), `HistoryCommand.run` and
  its lambda (line 65), `SendCommand.run` and its lambda (line 57), `SweepCommand.run` and its lambda (line 69),
  `ChainCommand.withWallet` (line 122), `WalletCommand$Create.created` (line 113) and
  `WalletCommand$Restore.restored` (line 219). `EmptyObjectReturnValsMutator`: the `call` of `ChainCommand` (line
  86), `GenesisCommand` (line 72), `NodeCommand` (line 147), `SyncCommand` (line 76), `WalletCommand$Create` (line
  84) and `WalletCommand$Restore` (line 187). Equivalent. Each returns the exit code of the method it calls, and
  every success in the package returns 0: a refusal is an exception, which a `call` turns into 1 in its `catch`.
  Read: `git grep -n 'return [1-9]' -- src/main/java/io/github/astrapi69/lethenon/cli/` names eight returns, each
  the 1 of a `catch`.
- `LethenonCli.main`, line 78, `VoidMethodCallMutator`, no coverage: `System.exit` removed. Not reachable from the
  tests PIT runs: `main` ends the JVM, so the tests drive `execute`, which is what `main` calls. Detected outside
  PIT's sight, by `LethenonCliMainTest.main_endsTheJvmWithTheCommandsExitCode`, which runs `main` in a JVM of its
  own; such a JVM loads the classes as they were built, not PIT's mutant.
- `MineCommand.run`, line 95, `NegateConditionalsMutator`: the condition that names the test chain for the next
  block negated. Equivalent. A next block is mined only on a chain that `Replay.verify` accepted (line 89), and that
  is a test chain: a main chain without its genesis anchor is refused (#161), and this build files none. On a test
  chain `Mining.nextBlock(blocks, ...)` takes the chain from the genesis block (line 76 of `Mining`) and
  `Mining.nextBlock(Chain.TEST_IDENTIFIER, blocks, ...)` names it, so both build the same block. Tried: the condition
  negated, the tests that mine pass.
- `MineCommand.run`, line 110, `VoidMethodCallMutator`, no coverage; `NodeCommand.start`, line 519,
  `VoidMethodCallMutator`, and line 521, `EmptyObjectReturnValsMutator`, both no coverage: the line of a chain
  started from the genesis block fixed in the code removed, and an empty chain returned for it. Not reachable while
  `ConsensusRules.LETHENON` fixes no genesis block: it is built with the constructor that takes no anchors (line 98
  of `ConsensusRules`). `GenesisCommand` prints the anchor to be filed, and the change that files it reaches these
  lines.
- `NodeCommand.run`, line 246, `NegateConditionalsMutator`: `discoverPeers(!noDiscovery)` negated. Not reachable
  from a test on one machine. The command line never keeps a loopback or private address
  (`Node.keepingLocalAddresses` is a switch for the tests inside `transport`, #194), so every address a peer of a
  test passes on is dropped whether the node discovers or not; the difference shows with public and onion
  addresses only. Tried: the condition negated, the tests that run a node pass.
- `NodeCommand.run`, line 282, `VoidMethodCallMutator`: the call to `Stop.reported` removed. Not reachable from the
  tests PIT runs: the hook left registered waits `Stop.REPORT_MILLIS` for a report when the JVM ends, and only a
  JVM that ends shows the wait. Detected outside PIT's sight, by
  `NodeShutdownTest.aNodeStoppedByFor_endsItsJvmWithoutTheHooksWait`.
- `NodeCommand.runUntilStopped`, line 578, `ConditionalsBoundaryMutator`: `System.nanoTime() - nextLine >= 0`
  becoming `> 0`. Equivalent in what anybody can see: the two differ only when the clock reads exactly the
  nanosecond a line is due, and then the line comes one wait later, a wait `millisUntil` makes one millisecond.
  Tried: the comparison changed, the tests of the status line pass.
