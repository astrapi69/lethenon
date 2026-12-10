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
