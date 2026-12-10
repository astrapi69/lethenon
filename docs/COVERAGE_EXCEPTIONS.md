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
