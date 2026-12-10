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
