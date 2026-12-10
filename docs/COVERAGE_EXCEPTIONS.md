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
